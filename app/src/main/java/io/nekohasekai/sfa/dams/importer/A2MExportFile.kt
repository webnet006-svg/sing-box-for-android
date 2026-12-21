package io.nekohasekai.sfa.dams.importer

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters

/**
 * Format `.a2m` versionné.
 *
 * La version 1 reste lisible pour compatibilité historique. Son mode codé est
 * uniquement GZIP + Base64URL et ne doit pas être présenté comme chiffré.
 * La version 2 protégée chiffre le payload avec AES-256-GCM et dérive la clé
 * depuis le code avec Argon2id.
 */
object A2MExportFile {
    const val EXTENSION = ".a2m"
    const val MIME_TYPE = "application/octet-stream"

    private const val FORMAT = "a2m"
    private const val VERSION_V1 = 1
    private const val VERSION_V2 = 2
    private const val MAX_ENTRIES = 500
    private const val MAX_DECODED_BYTES = 16 * 1024 * 1024
    private const val CRYPTO_VERSION = "a2m-v2-aes256gcm-argon2id"
    private const val KDF_ALGORITHM = "argon2id"
    private const val KDF_MEMORY_KIB = 64 * 1024
    private const val KDF_ITERATIONS = 3
    private const val KDF_PARALLELISM = 1
    private const val KDF_KEY_LENGTH = 32
    private const val SALT_LENGTH = 16
    private const val NONCE_LENGTH = 12
    private const val TAG_LENGTH = 16

    enum class ErrorReason {
        INVALID_FORMAT,
        UNSUPPORTED_VERSION,
        ACCESS_CODE_REQUIRED,
        EXPIRED,
        INVALID_CRYPTO_PARAMETERS,
        AUTHENTICATION_FAILED,
        INVALID_PAYLOAD,
        INTEGRITY_FAILED,
    }

    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }
    private val compactJson = Json { ignoreUnknownKeys = true; isLenient = true }

    data class Entry(val name: String, val config: String)

    sealed class Decoded {
        data class Success(
            val entries: List<Entry>,
            val encoding: String,
            val version: Int = VERSION_V1,
            val expiresAt: Instant? = null,
            val warning: String? = null,
        ) : Decoded()

        data class Error(
            val message: String,
            val reason: ErrorReason = ErrorReason.INVALID_PAYLOAD,
        ) : Decoded()
    }

    fun isA2M(text: String): Boolean = parseRoot(text)?.string("format") == FORMAT

    fun requiresAccessCode(text: String): Boolean =
        parseRoot(text)?.let { it.int("version") == VERSION_V2 } == true

    /** Version 1 lisible : les configurations restent des objets JSON. */
    fun encodeSimple(entries: List<Entry>): String {
        requireEntries(entries)
        val canonical = canonicalEntries(entries)
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION_V1)
            put("encoding", "json")
            put("entries", readableEntries(entries))
            put("sha256", sha256(canonical))
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** Version 1 compacte : GZIP + Base64URL, sans chiffrement. */
    fun encodeCoded(entries: List<Entry>): String {
        requireEntries(entries)
        val canonical = canonicalEntries(entries)
        val payload = Base64.UrlSafe.encode(gzip(canonical.toByteArray(Charsets.UTF_8)))
        val root = buildJsonObject {
            put("format", FORMAT)
            put("version", VERSION_V1)
            put("encoding", "gzip+base64url")
            put("payload", payload)
            put("sha256", sha256(canonical))
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** Crée un export v2 chiffré avec code d'accès et date d'expiration. */
    fun encodeProtected(
        entries: List<Entry>,
        accessCode: String,
        expiresAt: Instant,
        now: Instant = Instant.now(),
    ): String {
        requireEntries(entries)
        require(accessCode.isNotBlank()) { "Le code d'accès est obligatoire." }
        require(expiresAt.isAfter(now)) { "La date d'expiration doit être dans le futur." }

        val salt = ByteArray(SALT_LENGTH).also(secureRandom::nextBytes)
        val nonce = ByteArray(NONCE_LENGTH).also(secureRandom::nextBytes)
        val createdAt = now
        val exportId = UUID.randomUUID().toString()
        val metadata = protectedMetadata(createdAt, expiresAt, exportId, salt, nonce)
        val aad = compactJson.encodeToString(JsonObject.serializer(), metadata).toByteArray(Charsets.UTF_8)
        val plaintext = gzip(canonicalEntries(entries).toByteArray(Charsets.UTF_8))
        val encrypted = encrypt(plaintext, deriveKey(accessCode, salt), nonce, aad)
        require(encrypted.size > TAG_LENGTH) { "Chiffrement .a2m invalide." }
        val ciphertext = encrypted.copyOfRange(0, encrypted.size - TAG_LENGTH)
        val tag = encrypted.copyOfRange(encrypted.size - TAG_LENGTH, encrypted.size)
        val root = buildJsonObject {
            metadata.forEach { (key, value) -> put(key, value) }
            put("ciphertext", Base64.UrlSafe.encode(ciphertext))
            put("tag", Base64.UrlSafe.encode(tag))
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    /** Décode v1, ou v2 si le code d'accès est fourni. */
    fun decode(text: String, accessCode: String? = null, now: Instant = Instant.now()): Decoded {
        val root = parseRoot(text)
            ?: return Decoded.Error("Fichier .a2m illisible.", ErrorReason.INVALID_FORMAT)
        if (root.string("format") != FORMAT) {
            return Decoded.Error("Ce fichier n'est pas un export A2M.", ErrorReason.INVALID_FORMAT)
        }
        return when (val version = root.int("version")) {
            VERSION_V1 -> decodeV1(root)
            VERSION_V2 -> decodeV2(root, accessCode, now)
            else -> Decoded.Error("Version .a2m non prise en charge : $version.", ErrorReason.UNSUPPORTED_VERSION)
        }
    }

    private fun decodeV1(root: JsonObject): Decoded {
        val expected = root.string("sha256").lowercase()
        if (expected.isBlank()) return Decoded.Error("Somme de contrôle absente.", ErrorReason.INTEGRITY_FAILED)
        val encoding = root.string("encoding").ifBlank { "json" }
        val canonical = when (encoding) {
            "json" -> {
                val array = root["entries"] as? JsonArray
                    ?: return Decoded.Error("Liste de serveurs absente.", ErrorReason.INVALID_PAYLOAD)
                canonicalFromArray(array)
            }
            "gzip+base64url" -> {
                val payload = root.string("payload")
                if (payload.isBlank()) return Decoded.Error("Charge codée absente.", ErrorReason.INVALID_PAYLOAD)
                val decoded = runCatching { gunzipLimited(Base64.UrlSafe.decode(payload), MAX_DECODED_BYTES) }
                    .getOrNull() ?: return Decoded.Error("Charge codée invalide.", ErrorReason.INVALID_PAYLOAD)
                val array = runCatching { compactJson.parseToJsonElement(decoded).jsonArray }.getOrNull()
                    ?: return Decoded.Error("Contenu .a2m invalide.", ErrorReason.INVALID_PAYLOAD)
                canonicalFromArray(array)
            }
            else -> return Decoded.Error("Encodage .a2m inconnu : $encoding.", ErrorReason.INVALID_PAYLOAD)
        } ?: return Decoded.Error("Entrées .a2m invalides.", ErrorReason.INVALID_PAYLOAD)
        if (canonical.entries.isEmpty()) return Decoded.Error("Aucun serveur dans le fichier.", ErrorReason.INVALID_PAYLOAD)
        if (canonical.entries.size > MAX_ENTRIES) {
            return Decoded.Error("Trop de serveurs dans le fichier (maximum $MAX_ENTRIES).", ErrorReason.INVALID_PAYLOAD)
        }
        val actual = sha256(canonical.text)
        if (!MessageDigest.isEqual(expected.toByteArray(), actual.toByteArray())) {
            return Decoded.Error(
                "Intégrité .a2m invalide : le fichier a été modifié ou corrompu.",
                ErrorReason.INTEGRITY_FAILED,
            )
        }
        return Decoded.Success(
            entries = canonical.entries,
            encoding = encoding,
            version = VERSION_V1,
            warning = "Ce fichier .a2m v1 n'est pas chiffré. Utilisez un export protégé pour partager des secrets.",
        )
    }

    private fun decodeV2(root: JsonObject, accessCode: String?, now: Instant): Decoded {
        val createdAt = runCatching { Instant.parse(root.string("created_at")) }.getOrNull()
            ?: return Decoded.Error("Date de création .a2m invalide.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        val expiresAt = runCatching { Instant.parse(root.string("expires_at")) }.getOrNull()
            ?: return Decoded.Error("Date d'expiration .a2m invalide.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        if (!expiresAt.isAfter(createdAt)) {
            return Decoded.Error("Date d'expiration .a2m incohérente.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        }
        if (!expiresAt.isAfter(now)) return Decoded.Error("Fichier .a2m expiré.", ErrorReason.EXPIRED)
        if (accessCode.isNullOrBlank()) {
            return Decoded.Error("Code d'accès .a2m requis.", ErrorReason.ACCESS_CODE_REQUIRED)
        }
        if (root.string("crypto_version") != CRYPTO_VERSION || root.string("encoding") != "aes-256-gcm+argon2id") {
            return Decoded.Error("Paramètres cryptographiques .a2m non pris en charge.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        }
        val kdf = root["kdf"] as? JsonObject
            ?: return Decoded.Error("Paramètres KDF .a2m absents.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        val salt = decodeBytes(kdf.string("salt"), SALT_LENGTH)
            ?: return Decoded.Error("Sel cryptographique .a2m invalide.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        val nonce = decodeBytes(root.string("nonce"), NONCE_LENGTH)
            ?: return Decoded.Error("Nonce cryptographique .a2m invalide.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        val ciphertext = decodeBytes(root.string("ciphertext"), 1)
            ?: return Decoded.Error("Charge chiffrée .a2m absente ou invalide.", ErrorReason.INVALID_PAYLOAD)
        val tag = decodeBytes(root.string("tag"), TAG_LENGTH)
            ?: return Decoded.Error("Tag d'authentification .a2m invalide.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        val memory = kdf.int("memory_kib")
        val iterations = kdf.int("iterations")
        val parallelism = kdf.int("parallelism")
        if (kdf.string("algorithm") != KDF_ALGORITHM || memory !in 8 * 1024..256 * 1024 ||
            iterations !in 1..10 || parallelism !in 1..4 || kdf.int("key_length") != KDF_KEY_LENGTH
        ) {
            return Decoded.Error("Paramètres KDF .a2m invalides.", ErrorReason.INVALID_CRYPTO_PARAMETERS)
        }
        val metadata = protectedMetadata(createdAt, expiresAt, root.string("export_id"), salt, nonce)
        val aad = compactJson.encodeToString(JsonObject.serializer(), metadata).toByteArray(Charsets.UTF_8)
        val plaintext = runCatching {
            decrypt(ciphertext + tag, deriveKey(accessCode, salt, memory, iterations, parallelism), nonce, aad)
        }.getOrNull() ?: return Decoded.Error(
            "Code d'accès incorrect ou fichier authentifié invalide.",
            ErrorReason.AUTHENTICATION_FAILED,
        )
        val canonical = runCatching {
            compactJson.parseToJsonElement(gunzipLimited(plaintext, MAX_DECODED_BYTES)).jsonArray
        }.getOrNull()?.let(::canonicalFromArray)
            ?: return Decoded.Error("Contenu déchiffré .a2m invalide.", ErrorReason.INVALID_PAYLOAD)
        if (canonical.entries.isEmpty() || canonical.entries.size > MAX_ENTRIES) {
            return Decoded.Error("Nombre de serveurs .a2m invalide.", ErrorReason.INVALID_PAYLOAD)
        }
        return Decoded.Success(canonical.entries, "aes-256-gcm+argon2id", VERSION_V2, expiresAt)
    }

    private fun protectedMetadata(
        createdAt: Instant,
        expiresAt: Instant,
        exportId: String,
        salt: ByteArray,
        nonce: ByteArray,
    ): JsonObject = buildJsonObject {
        put("format", FORMAT)
        put("version", VERSION_V2)
        put("encoding", "aes-256-gcm+argon2id")
        put("crypto_version", CRYPTO_VERSION)
        put("created_at", createdAt.toString())
        put("expires_at", expiresAt.toString())
        put("export_id", exportId)
        put("kdf", buildJsonObject {
            put("algorithm", KDF_ALGORITHM)
            put("memory_kib", KDF_MEMORY_KIB)
            put("iterations", KDF_ITERATIONS)
            put("parallelism", KDF_PARALLELISM)
            put("key_length", KDF_KEY_LENGTH)
            put("salt", Base64.UrlSafe.encode(salt))
        })
        put("nonce", Base64.UrlSafe.encode(nonce))
    }

    private fun deriveKey(
        accessCode: String,
        salt: ByteArray,
        memory: Int = KDF_MEMORY_KIB,
        iterations: Int = KDF_ITERATIONS,
        parallelism: Int = KDF_PARALLELISM,
    ): ByteArray {
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withSalt(salt)
            .withMemoryAsKB(memory)
            .withIterations(iterations)
            .withParallelism(parallelism)
            .build()
        return ByteArray(KDF_KEY_LENGTH).also {
            Argon2BytesGenerator().apply { init(parameters) }.generateBytes(accessCode.toCharArray(), it)
        }
    }

    private fun encrypt(plaintext: ByteArray, key: ByteArray, nonce: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LENGTH * 8, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    private fun decrypt(ciphertext: ByteArray, key: ByteArray, nonce: ByteArray, aad: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_LENGTH * 8, nonce))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun decodeBytes(value: String, minimum: Int): ByteArray? =
        runCatching { Base64.UrlSafe.decode(value) }.getOrNull()?.takeIf { it.size >= minimum }

    private fun requireEntries(entries: List<Entry>) {
        require(entries.isNotEmpty()) { "Aucun serveur à exporter." }
        require(entries.size <= MAX_ENTRIES) { "Trop de serveurs (maximum $MAX_ENTRIES)." }
    }

    private data class Canonical(val entries: List<Entry>, val text: String)

    private fun parseRoot(text: String): JsonObject? =
        runCatching { compactJson.parseToJsonElement(text.replace("\uFEFF", "").trim()).jsonObject }.getOrNull()

    private fun canonicalEntries(entries: List<Entry>): String = compactJson.encodeToString(
        JsonElement.serializer(),
        buildJsonArray {
            entries.forEach { entry ->
                add(buildJsonObject {
                    put("name", entry.name.ifBlank { "Serveur" })
                    put("config", canonicalConfig(entry.config))
                })
            }
        },
    )

    private fun readableEntries(entries: List<Entry>): JsonArray = buildJsonArray {
        entries.forEach { entry ->
            add(buildJsonObject {
                put("name", entry.name.ifBlank { "Serveur" })
                val parsed = runCatching { compactJson.parseToJsonElement(entry.config) }.getOrNull()
                if (parsed != null) put("config", parsed) else put("config", entry.config)
            })
        }
    }

    private fun canonicalFromArray(array: JsonArray): Canonical? {
        if (array.size > MAX_ENTRIES) return null
        val entries = array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val name = obj.string("name").ifBlank { "Serveur" }
            val configElement = obj["config"] ?: return@mapNotNull null
            val config = when (configElement) {
                is JsonPrimitive -> configElement.contentOrNull ?: return@mapNotNull null
                else -> compactJson.encodeToString(JsonElement.serializer(), configElement)
            }.trim()
            if (config.isBlank()) return@mapNotNull null
            Entry(name, canonicalConfig(config))
        }
        if (entries.size != array.size) return null
        return Canonical(entries, canonicalEntries(entries))
    }

    private fun canonicalConfig(config: String): String {
        val parsed = runCatching { compactJson.parseToJsonElement(config.trim()) }.getOrNull()
        return if (parsed != null) compactJson.encodeToString(JsonElement.serializer(), parsed) else config.trim()
    }

    private fun sha256(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun gzip(text: ByteArray): ByteArray = ByteArrayOutputStream().also { output ->
        GZIPOutputStream(output).use { it.write(text) }
    }.toByteArray()

    private fun gunzipLimited(compressed: ByteArray, maxBytes: Int): String =
        gunzipLimitedBytes(compressed, maxBytes).toString(Charsets.UTF_8)

    private fun gunzipLimitedBytes(compressed: ByteArray, maxBytes: Int): ByteArray {
        GZIPInputStream(compressed.inputStream()).use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxBytes) throw IllegalArgumentException("Fichier .a2m trop volumineux.")
                output.write(buffer, 0, read)
            }
            return output.toByteArray()
        }
    }

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.int(key: String): Int = (this[key] as? JsonPrimitive)?.intOrNull ?: 0
}
