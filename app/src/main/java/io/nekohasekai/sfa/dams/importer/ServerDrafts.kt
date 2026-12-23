package io.nekohasekai.sfa.dams.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.IDN
import java.net.InetAddress
import java.util.UUID

/**
 * Éditeur de serveur « en mode texte » : un brouillon de champs lisibles
 * (nom, adresse, port, UUID, TLS…) converti en configuration sing-box.
 *
 * Toutes les fonctions sont pures (testables sur JVM) et ne journalisent
 * jamais les secrets.
 */
data class ServerDraft(
    val name: String = "",
    val protocol: Importer.Protocol = Importer.Protocol.VLESS,
    val host: String = "",
    val port: Int = 443,
    val identity: String = "",
    val security: String = "none",
    val sni: String = "",
    val alpn: String = "",
    val fingerprint: String = "",
    val realityPublicKey: String = "",
    val realityShortId: String = "",
    val flow: String = "",
    val vmessSecurity: String = "auto",
    val alterId: Int = 0,
    val vmessPacketEncoding: String = "",
    val vmessGlobalPadding: Boolean = false,
    val vmessAuthenticatedLength: Boolean = false,
    val transport: String = "tcp",
    val path: String = "",
    val hostHeader: String = "",
    val serviceName: String = "",
    val allowInsecure: Boolean = false,
    val sshUser: String = "",
    val sshPrivateKey: String = "",
    val sshPrivateKeyPassphrase: String = "",
    val sshHostKey: String = "",
    val shadowsocksMethod: String = "aes-256-gcm",
    val shadowsocksPlugin: String = "",
    val shadowsocksPluginOptions: String = "",
    val hysteriaObfs: String = "",
    val hysteriaObfsPassword: String = "",
    val tuicPassword: String = "",
    val tuicCongestionControl: String = "bbr",
    val tuicRelayMode: String = "native",
    internal val sourceConfig: String = "",
    internal val sourceOutboundIndex: Int = -1,
) {
    val identityLabel: String
        get() =
            when (protocol) {
                Importer.Protocol.TROJAN -> "Mot de passe"
                Importer.Protocol.SSH -> "Mot de passe (facultatif si clé)"
                Importer.Protocol.HYSTERIA2 -> "Mot de passe"
                Importer.Protocol.SHADOWSOCKS -> "Mot de passe"
                Importer.Protocol.TUIC -> "UUID TUIC"
                else -> "UUID"
            }
}

object ServerDrafts {
    private const val MAX_NAME_LENGTH = 80

    private val modeledOutboundKeys =
        setOf(
            "type", "tag", "server", "server_port", "uuid", "flow", "security", "alter_id",
            "packet_encoding", "global_padding", "authenticated_length",
            "password", "user", "private_key", "private_key_passphrase", "host_key", "method",
            "plugin", "plugin_opts", "obfs", "congestion_control", "udp_relay_mode", "tls", "transport",
        )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // Keep this list aligned with sing-box's outbound Shadowsocks schema.
    // Accepting an arbitrary method only postpones the failure until startup.
    private val SHADOWSOCKS_METHODS =
        setOf(
            "none", "aes-128-gcm", "aes-192-gcm", "aes-256-gcm",
            "chacha20-ietf-poly1305", "xchacha20-ietf-poly1305",
            "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm",
            "2022-blake3-chacha20-poly1305", "aes-128-ctr", "aes-192-ctr",
            "aes-256-ctr", "aes-128-cfb", "aes-192-cfb", "aes-256-cfb",
            "rc4-md5", "chacha20-ietf", "xchacha20",
        )

    private val TUIC_CONGESTION_CONTROLS = setOf("cubic", "new_reno", "bbr")
    private val TUIC_RELAY_MODES = setOf("native", "quic")

    private val SUPPORTED_TRANSPORTS =
        setOf("tcp", "ws", "grpc", "httpupgrade", "http")

    val examples: List<Pair<String, ServerDraft>> =
        listOf(
            "VLESS + REALITY (TCP)" to
                ServerDraft(
                    name = "Exemple REALITY",
                    protocol = Importer.Protocol.VLESS,
                    host = "exemple.com",
                    port = 443,
                    identity = "00000000-0000-0000-0000-000000000000",
                    security = "reality",
                    sni = "exemple.com",
                    fingerprint = "chrome",
                    realityPublicKey = "REMPLACER_PAR_LA_CLE_PUBLIQUE",
                    realityShortId = "0123abcd",
                    flow = "xtls-rprx-vision",
                ),
            "VLESS + TLS + WebSocket" to
                ServerDraft(
                    name = "Exemple WebSocket",
                    protocol = Importer.Protocol.VLESS,
                    host = "exemple.com",
                    port = 443,
                    identity = "00000000-0000-0000-0000-000000000000",
                    security = "tls",
                    sni = "exemple.com",
                    transport = "ws",
                    path = "/ws",
                    hostHeader = "exemple.com",
                ),
            "VMess + TLS + WebSocket" to
                ServerDraft(
                    name = "Exemple VMess",
                    protocol = Importer.Protocol.VMESS,
                    host = "exemple.com",
                    port = 443,
                    identity = "00000000-0000-0000-0000-000000000000",
                    security = "tls",
                    sni = "exemple.com",
                    transport = "ws",
                    path = "/vmess",
                    hostHeader = "exemple.com",
                ),
            "Trojan + TLS (TCP)" to
                ServerDraft(
                    name = "Exemple Trojan",
                    protocol = Importer.Protocol.TROJAN,
                    host = "exemple.com",
                    port = 443,
                    identity = "mot-de-passe",
                    security = "tls",
                    sni = "exemple.com",
                ),
        )

    /** Construit le profil à partir du brouillon (léve IllegalArgumentException si invalide). */
    fun build(draft: ServerDraft): Importer.ParsedProfile {
        val inputHost = draft.host.trim()
        val host = validateServerHost(inputHost)
        if (host.isBlank()) throw IllegalArgumentException("Adresse du serveur requise.")
        if (draft.port !in 1..65535) throw IllegalArgumentException("Port invalide (1 à 65535).")
        val identity = draft.identity.trim()
        if (identity.isBlank() && draft.protocol != Importer.Protocol.SSH) {
            throw IllegalArgumentException(
                if (draft.protocol in setOf(Importer.Protocol.TROJAN, Importer.Protocol.HYSTERIA2, Importer.Protocol.SHADOWSOCKS)) {
                    "Mot de passe requis."
                } else {
                    "UUID requis."
                },
            )
        }
        if (draft.protocol == Importer.Protocol.VLESS || draft.protocol == Importer.Protocol.VMESS || draft.protocol == Importer.Protocol.TUIC) {
            val validUuid = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$").matches(identity) &&
                runCatching { UUID.fromString(identity) }.isSuccess
            if (!validUuid) throw IllegalArgumentException(if (draft.protocol == Importer.Protocol.TUIC) "UUID TUIC invalide." else "UUID invalide.")
        }
        if (draft.protocol == Importer.Protocol.SSH) {
            if (draft.sshUser.trim().isBlank()) throw IllegalArgumentException("Utilisateur SSH requis.")
            if (identity.isBlank() && draft.sshPrivateKey.trim().isBlank()) {
                throw IllegalArgumentException("Mot de passe ou clé privée SSH requis.")
            }
            if (draft.sshHostKey.trim().isBlank()) throw IllegalArgumentException("Empreinte/clé d'hôte SSH requise.")
            if (draft.sshPrivateKeyPassphrase.isNotBlank() && draft.sshPrivateKey.isBlank()) {
                throw IllegalArgumentException("La passphrase SSH nécessite une clé privée.")
            }
        }
        val transport = draft.transport.trim().lowercase().ifBlank { "tcp" }
        if (draft.protocol in setOf(Importer.Protocol.VLESS, Importer.Protocol.VMESS, Importer.Protocol.TROJAN) && transport !in SUPPORTED_TRANSPORTS) {
            throw IllegalArgumentException("Transport inconnu : ${draft.transport}.")
        }
        val security = draft.security.trim().lowercase().ifBlank { "none" }
        if (draft.protocol == Importer.Protocol.TROJAN && security == "none") {
            throw IllegalArgumentException("Trojan nécessite TLS.")
        }
        if (draft.protocol in setOf(Importer.Protocol.HYSTERIA2, Importer.Protocol.TUIC) && security != "tls") {
            throw IllegalArgumentException("${draft.protocol.label} nécessite TLS.")
        }
        if (draft.protocol == Importer.Protocol.SHADOWSOCKS && security != "none") {
            throw IllegalArgumentException("Shadowsocks n'utilise pas ce bloc TLS.")
        }
        if (draft.protocol == Importer.Protocol.SHADOWSOCKS) {
            val method = draft.shadowsocksMethod.trim().lowercase()
            if (method !in SHADOWSOCKS_METHODS) {
                throw IllegalArgumentException("Méthode Shadowsocks non supportée : ${draft.shadowsocksMethod}.")
            }
        }
        if (security !in setOf("none", "tls", "reality")) {
            throw IllegalArgumentException("Sécurité inconnue : ${draft.security}.")
        }
        if (security == "reality" && draft.realityPublicKey.trim().isBlank()) {
            throw IllegalArgumentException("Clé publique REALITY requise.")
        }

        val tlsEnabled = security != "none"
        val reality =
            if (security == "reality") {
                Importer.Reality(draft.realityPublicKey.trim(), draft.realityShortId.trim())
            } else {
                null
            }
        val sni =
            draft.sni.trim().ifBlank { draft.hostHeader.trim() }.ifBlank { host }
        val alpn = draft.alpn.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        val flow =
            draft.flow.trim().let { value ->
                if (transport == "tcp" && draft.protocol == Importer.Protocol.VLESS) value else ""
            }
        val vmessSecurity =
            draft.vmessSecurity.trim().lowercase().ifBlank { "auto" }.let {
                if (Importer.isSupportedVmessSecurity(it)) it else throw IllegalArgumentException("Chiffrement VMess non supporté : $it")
            }
        if (draft.protocol == Importer.Protocol.VMESS && draft.alterId < 0) {
            throw IllegalArgumentException("Alter ID VMess ne peut pas être négatif.")
        }
        val vmessPacketEncoding = draft.vmessPacketEncoding.trim().lowercase()
        if (draft.protocol == Importer.Protocol.VMESS &&
            vmessPacketEncoding.isNotBlank() && vmessPacketEncoding !in Importer.vmessPacketEncodingOptions
        ) {
            throw IllegalArgumentException("Encodage des paquets VMess non supporté : ${draft.vmessPacketEncoding}.")
        }

        val outbound =
            try {
                Importer.outbound(draft.protocol.key, host, draft.port) {
                    when (draft.protocol) {
                        Importer.Protocol.VLESS -> {
                            put("uuid", identity)
                            if (flow.isNotBlank()) put("flow", flow)
                        }
                        Importer.Protocol.VMESS -> {
                            put("uuid", identity)
                            put("security", vmessSecurity)
                            if (draft.alterId > 0) put("alter_id", draft.alterId)
                            if (vmessPacketEncoding.isNotBlank()) put("packet_encoding", vmessPacketEncoding)
                            if (draft.vmessGlobalPadding) put("global_padding", true)
                            if (draft.vmessAuthenticatedLength) put("authenticated_length", true)
                        }
                        Importer.Protocol.TROJAN -> {
                            put("password", identity)
                        }
                        Importer.Protocol.SSH -> {
                            put("user", draft.sshUser.trim())
                            if (identity.isNotBlank()) put("password", identity)
                            if (draft.sshPrivateKey.trim().isNotBlank()) put("private_key", draft.sshPrivateKey.trim())
                            if (draft.sshPrivateKeyPassphrase.trim().isNotBlank()) put("private_key_passphrase", draft.sshPrivateKeyPassphrase.trim())
                            put("host_key", kotlinx.serialization.json.buildJsonArray { add(JsonPrimitive(draft.sshHostKey.trim())) })
                        }
                        Importer.Protocol.SHADOWSOCKS -> {
                            val method = draft.shadowsocksMethod.trim().lowercase()
                            if (method.isBlank()) throw IllegalArgumentException("Méthode Shadowsocks requise.")
                            put("method", method)
                            put("password", identity)
                            if (draft.shadowsocksPlugin.trim().isNotBlank()) {
                                put("plugin", draft.shadowsocksPlugin.trim())
                                if (draft.shadowsocksPluginOptions.trim().isNotBlank()) {
                                    put("plugin_opts", draft.shadowsocksPluginOptions.trim())
                                }
                            }
                        }
                        Importer.Protocol.HYSTERIA2 -> {
                            put("password", identity)
                            val obfs = draft.hysteriaObfs.trim().lowercase()
                            if (obfs.isNotBlank()) {
                                if (obfs !in setOf("salamander", "gecko")) throw IllegalArgumentException("Obfuscation Hysteria2 non supportée.")
                                if (draft.hysteriaObfsPassword.isBlank()) throw IllegalArgumentException("Mot de passe d'obfuscation Hysteria2 requis.")
                                put("obfs", kotlinx.serialization.json.buildJsonObject {
                                    put("type", obfs)
                                    put("password", draft.hysteriaObfsPassword.trim())
                                })
                            }
                        }
                        Importer.Protocol.TUIC -> {
                            if (draft.tuicPassword.trim().isBlank()) throw IllegalArgumentException("Mot de passe TUIC requis.")
                            put("uuid", identity)
                            put("password", draft.tuicPassword.trim())
                            val congestion = draft.tuicCongestionControl.trim().lowercase().ifBlank { "bbr" }
                            if (congestion !in TUIC_CONGESTION_CONTROLS) {
                                throw IllegalArgumentException("Contrôle de congestion TUIC non supporté : ${draft.tuicCongestionControl}.")
                            }
                            val relayMode = draft.tuicRelayMode.trim().lowercase().ifBlank { "native" }
                            if (relayMode !in TUIC_RELAY_MODES) {
                                throw IllegalArgumentException("Mode relais UDP TUIC non supporté : ${draft.tuicRelayMode}.")
                            }
                            put("congestion_control", congestion)
                            put("udp_relay_mode", relayMode)
                        }
                        else -> throw IllegalArgumentException("Protocole non pris en charge par l'éditeur.")
                    }
                    if (draft.protocol != Importer.Protocol.SSH && draft.protocol != Importer.Protocol.SHADOWSOCKS) Importer.buildTls(
                        enabled = tlsEnabled,
                        serverName = sni,
                        insecure = draft.allowInsecure,
                        alpn = alpn,
                        fingerprint = draft.fingerprint.trim(),
                        reality = reality,
                    )?.let { put("tls", it) }
                    if (draft.protocol in setOf(Importer.Protocol.VLESS, Importer.Protocol.VMESS, Importer.Protocol.TROJAN)) Importer.buildTransport(
                        network = transport,
                        host = draft.hostHeader.trim(),
                        path = draft.path.trim(),
                        serviceName = draft.serviceName.trim().ifBlank {
                            // Compatibilité avec les anciens éditeurs VMess qui
                            // stockent le service gRPC dans le champ path.
                            if (transport == "grpc") draft.path.trim() else ""
                        },
                        tls = tlsEnabled,
                    )?.let { put("transport", it) }
                }
            } catch (e: Exception) {
                throw IllegalArgumentException(e.message ?: "Configuration invalide.")
            }

        val name = draft.name.trim().take(MAX_NAME_LENGTH).ifBlank { host }
        return Importer.ParsedProfile(
            displayName = name,
            protocol = draft.protocol,
            host = host,
            port = draft.port,
            outbound = outbound,
            dedupKey =
                if (draft.protocol == Importer.Protocol.SSH) {
                    "${draft.protocol.key}|${host.lowercase()}|${draft.port}|${draft.sshUser.trim()}|${draft.sshHostKey.trim()}"
                } else {
                    "${draft.protocol.key}|${host.lowercase()}|${draft.port}|$identity"
                },
        )
    }

    /** Checks a domain, IPv4 or IPv6 literal without performing a DNS lookup. */
    private fun validateServerHost(value: String): String {
        if (value.isBlank()) throw IllegalArgumentException("Adresse du serveur requise.")
        if (value.any { it.isWhitespace() || it.isISOControl() } ||
            value.contains("://") || value.any { it in "/?#@" }
        ) {
            throw IllegalArgumentException("Adresse serveur invalide : indiquez un nom d'hôte ou une adresse IP sans chemin.")
        }

        val host = if (value.startsWith("[") && value.endsWith("]")) value.substring(1, value.length - 1) else value
        if (host.startsWith("[") || host.endsWith("]") || host.isBlank()) {
            throw IllegalArgumentException("Adresse IPv6 invalide.")
        }
        if (host.contains(':')) {
            val validIpv6 = runCatching { InetAddress.getByName(host).address.size == 16 }.getOrDefault(false)
            if (!validIpv6) throw IllegalArgumentException("Adresse IPv6 invalide.")
            return host
        }

        if (host.all { it.isDigit() || it == '.' }) {
            val octets = host.split('.')
            if (octets.size != 4 || octets.any { octet ->
                    val value = octet.toIntOrNull()
                    value == null || value !in 0..255
                }
            ) {
                throw IllegalArgumentException("Adresse IPv4 invalide.")
            }
            return host
        }

        val asciiHost = runCatching { IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES) }.getOrNull()
        val labelsHost = asciiHost?.removeSuffix(".")
        if (labelsHost.isNullOrBlank() || labelsHost.length > 253 ||
            labelsHost.split('.').any { label -> label.isEmpty() || label.length > 63 }
        ) {
            throw IllegalArgumentException("Nom d'hôte invalide.")
        }
        return host
    }

    /** Configuration sing-box complète prête à être enregistrée comme profil local. */
    fun buildConfig(draft: ServerDraft): String {
        val generated = Importer.buildConfig(build(draft).outbound)
        val source = draft.sourceConfig.takeIf { it.isNotBlank() } ?: return generated
        val originalRoot = runCatching { json.parseToJsonElement(source).jsonObject }.getOrNull() ?: return generated
        val originalOutbounds = originalRoot["outbounds"] as? JsonArray ?: return generated
        val index = draft.sourceOutboundIndex
        if (index !in originalOutbounds.indices) return generated
        val originalOutbound = originalOutbounds[index] as? JsonObject ?: return generated
        val generatedRoot = runCatching { json.parseToJsonElement(generated).jsonObject }.getOrNull() ?: return generated
        val generatedOutbound = (generatedRoot["outbounds"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return generated
        val mergedOutbound = mergeEditedOutbound(originalOutbound, generatedOutbound)
        val mergedOutbounds = originalOutbounds.toMutableList().also { it[index] = mergedOutbound }
        val mergedRoot = originalRoot.toMutableMap().also { it["outbounds"] = JsonArray(mergedOutbounds) }
        return JsonObject(mergedRoot).toString()
    }

    private fun mergeEditedOutbound(original: JsonObject, generated: JsonObject): JsonObject {
        if (original.string("type") != generated.string("type")) {
            val originalTag = original.string("tag")
            return if (originalTag.isBlank()) generated else JsonObject(generated + ("tag" to JsonPrimitive(originalTag)))
        }

        val preserved = original.filterKeys { it !in modeledOutboundKeys }.toMutableMap()
        val edited = generated.toMutableMap()
        original.string("tag").takeIf { it.isNotBlank() }?.let { edited["tag"] = JsonPrimitive(it) }

        listOf("tls", "transport").forEach { key ->
            val oldValue = original[key] as? JsonObject ?: return@forEach
            val newValue = generated[key] as? JsonObject ?: return@forEach
            edited[key] = mergeNestedOptions(key, oldValue, newValue)
        }
        preserved.putAll(edited)
        return JsonObject(preserved)
    }

    private fun mergeNestedOptions(key: String, original: JsonObject, generated: JsonObject): JsonObject {
        val modeledKeys =
            when (key) {
                "tls" -> setOf("enabled", "server_name", "insecure", "alpn", "utls", "reality")
                "transport" -> setOf("type", "path", "headers", "service_name", "host")
                else -> emptySet()
            }
        val result = original.filterKeys { it !in modeledKeys }.toMutableMap().also { it.putAll(generated) }
        if (key == "transport") {
            val oldHeaders = original["headers"] as? JsonObject
            val newHeaders = generated["headers"] as? JsonObject
            if (oldHeaders != null && newHeaders != null) {
                result["headers"] = JsonObject(oldHeaders.filterKeys { it != "Host" } + newHeaders)
            }
        }
        if (key == "tls") {
            listOf("utls", "reality").forEach { child ->
                val oldChild = original[child] as? JsonObject ?: return@forEach
                val newChild = generated[child] as? JsonObject ?: return@forEach
                val childModeled =
                    if (child == "utls") {
                        setOf("enabled", "fingerprint")
                    } else {
                        setOf("enabled", "public_key", "short_id")
                    }
                result[child] = JsonObject(oldChild.filterKeys { it !in childModeled } + newChild)
            }
        }
        return JsonObject(result)
    }

    /** Relit une configuration existante et reconstruit le brouillon (null si non prise en charge). */
    fun fromConfig(content: String): ServerDraft? {
        val root = runCatching { json.parseToJsonElement(content).jsonObject }.getOrNull() ?: return null
        val outboundEntries = root["outbounds"] as? JsonArray ?: return null
        val selected =
            outboundEntries.withIndex()
                .firstOrNull { (_, entry) ->
                    val candidate = entry as? JsonObject ?: return@firstOrNull false
                    val type = candidate.string("type").lowercase()
                    type in setOf("vless", "vmess", "trojan", "ssh", "shadowsocks", "hysteria2", "tuic") &&
                        candidate.string("server").isNotBlank()
                } ?: return null
        val sourceIndex = selected.index
        val outbound = selected.value as? JsonObject ?: return null

        val protocol =
            when (outbound.string("type").lowercase()) {
                "vless" -> Importer.Protocol.VLESS
                "vmess" -> Importer.Protocol.VMESS
                "ssh" -> Importer.Protocol.SSH
                "shadowsocks" -> Importer.Protocol.SHADOWSOCKS
                "hysteria2" -> Importer.Protocol.HYSTERIA2
                "tuic" -> Importer.Protocol.TUIC
                else -> Importer.Protocol.TROJAN
            }
        val tls = outbound["tls"] as? JsonObject
        val tlsEnabled = tls?.bool("enabled") == true
        val reality = tls?.get("reality") as? JsonObject
        val realityEnabled = reality?.bool("enabled") == true
        val utls = tls?.get("utls") as? JsonObject
        val transport = outbound["transport"] as? JsonObject
        val transportType = transport?.string("type").orEmpty().ifBlank { "tcp" }
        val headers = transport?.get("headers") as? JsonObject

        return ServerDraft(
            name = "",
            protocol = protocol,
            host = outbound.string("server"),
            port = outbound.int("server_port"),
            identity =
                when (protocol) {
                    Importer.Protocol.TROJAN, Importer.Protocol.HYSTERIA2, Importer.Protocol.SHADOWSOCKS -> outbound.string("password")
                    Importer.Protocol.TUIC -> outbound.string("uuid")
                    Importer.Protocol.SSH -> outbound.string("password")
                    else -> outbound.string("uuid")
                },
            security =
                when {
                    realityEnabled -> "reality"
                    tlsEnabled -> "tls"
                    protocol in setOf(Importer.Protocol.HYSTERIA2, Importer.Protocol.TUIC) -> "tls"
                    else -> "none"
                },
            sni = tls?.string("server_name").orEmpty(),
            alpn =
                (tls?.get("alpn") as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.joinToString(",")
                    .orEmpty(),
            fingerprint = utls?.string("fingerprint").orEmpty(),
            realityPublicKey = reality?.string("public_key").orEmpty(),
            realityShortId = reality?.string("short_id").orEmpty(),
            flow = outbound.string("flow"),
            vmessSecurity = outbound.string("security").ifBlank { "auto" },
            alterId = outbound.int("alter_id"),
            vmessPacketEncoding = outbound.string("packet_encoding"),
            vmessGlobalPadding = outbound.bool("global_padding"),
            vmessAuthenticatedLength = outbound.bool("authenticated_length"),
            transport = if (transportType == "raw") "tcp" else transportType,
            path = transport?.string("path").orEmpty(),
            hostHeader =
                headers?.string("Host").orEmpty().ifBlank {
                    (transport?.get("host") as? JsonArray)
                        ?.firstOrNull()
                        ?.let { (it as? JsonPrimitive)?.contentOrNull }
                        .orEmpty()
                        .ifBlank { transport?.string("host").orEmpty() }
                },
            serviceName = transport?.string("service_name").orEmpty(),
            allowInsecure = tls?.bool("insecure") == true,
            sshUser = outbound.string("user"),
            sshPrivateKey = outbound.string("private_key"),
            sshPrivateKeyPassphrase = outbound.string("private_key_passphrase"),
            sshHostKey = (outbound["host_key"] as? JsonArray)?.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            shadowsocksMethod = outbound.string("method").ifBlank { "aes-256-gcm" },
            shadowsocksPlugin = outbound.string("plugin"),
            shadowsocksPluginOptions = outbound.string("plugin_opts"),
            hysteriaObfs = (outbound["obfs"] as? JsonObject)?.string("type").orEmpty(),
            hysteriaObfsPassword = (outbound["obfs"] as? JsonObject)?.string("password").orEmpty(),
            tuicPassword = outbound.string("password").takeIf { protocol == Importer.Protocol.TUIC }.orEmpty(),
            tuicCongestionControl = outbound.string("congestion_control").ifBlank { "bbr" },
            tuicRelayMode = outbound.string("udp_relay_mode").ifBlank { "native" },
            sourceConfig = content,
            sourceOutboundIndex = sourceIndex,
        )
    }

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: 0

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull == true
}
