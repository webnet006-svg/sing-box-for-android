package io.nekohasekai.sfa.dams.importer

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerDraftsTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun outboundOf(config: String): JsonObject =
        json.parseToJsonElement(config).jsonObject["outbounds"]!!
            .jsonArray
            .map { it.jsonObject }
            .first { it["server"] != null }

    @Test
    fun buildsVlessRealityWithVision() {
        val draft =
            ServerDraft(
                name = "Mon serveur",
                protocol = Importer.Protocol.VLESS,
                host = "exemple.com",
                port = 443,
                identity = "11111111-2222-3333-4444-555555555555",
                security = "reality",
                sni = "cdn.exemple.com",
                fingerprint = "chrome",
                realityPublicKey = "CLE_PUBLIQUE",
                realityShortId = "abcd",
                flow = "xtls-rprx-vision",
            )
        val profile = ServerDrafts.build(draft)
        assertEquals("Mon serveur", profile.displayName)
        assertEquals(Importer.Protocol.VLESS, profile.protocol)
        assertEquals("exemple.com", profile.host)
        assertEquals(443, profile.port)

        val outbound = outboundOf(ServerDrafts.buildConfig(draft))
        assertEquals("vless", outbound["type"]!!.jsonPrimitive.content)
        assertEquals("11111111-2222-3333-4444-555555555555", outbound["uuid"]!!.jsonPrimitive.content)
        assertEquals("xtls-rprx-vision", outbound["flow"]!!.jsonPrimitive.content)
        val tls = outbound["tls"]!!.jsonObject
        assertTrue(tls["enabled"]!!.jsonPrimitive.boolean)
        assertEquals("cdn.exemple.com", tls["server_name"]!!.jsonPrimitive.content)
        assertEquals("chrome", tls["utls"]!!.jsonObject["fingerprint"]!!.jsonPrimitive.content)
        val reality = tls["reality"]!!.jsonObject
        assertEquals("CLE_PUBLIQUE", reality["public_key"]!!.jsonPrimitive.content)
        assertEquals("abcd", reality["short_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun buildsTrojanAndVmess() {
        val trojan =
            ServerDrafts.build(
                ServerDraft(
                    protocol = Importer.Protocol.TROJAN,
                    host = "t.exemple.com",
                    port = 8443,
                    identity = "secret",
                    security = "tls",
                ),
            )
        assertEquals("secret", trojan.outbound["password"]!!.jsonPrimitive.content)
        assertEquals("t.exemple.com", trojan.outbound["server"]!!.jsonPrimitive.content)
        assertEquals(8443, trojan.outbound["server_port"]!!.jsonPrimitive.int)

        val vmess =
            ServerDrafts.build(
                ServerDraft(
                    protocol = Importer.Protocol.VMESS,
                    host = "v.exemple.com",
                    port = 443,
                    identity = "550e8400-e29b-41d4-a716-446655440001",
                    security = "tls",
                    vmessSecurity = "aes-128-gcm",
                    alterId = 4,
                    vmessPacketEncoding = "xudp",
                    vmessGlobalPadding = true,
                    vmessAuthenticatedLength = true,
                    transport = "ws",
                    path = "/ray",
                    hostHeader = "v.exemple.com",
                ),
            )
        assertEquals("aes-128-gcm", vmess.outbound["security"]!!.jsonPrimitive.content)
        assertEquals(4, vmess.outbound["alter_id"]!!.jsonPrimitive.int)
        assertEquals("xudp", vmess.outbound["packet_encoding"]!!.jsonPrimitive.content)
        assertTrue(vmess.outbound["global_padding"]!!.jsonPrimitive.boolean)
        assertTrue(vmess.outbound["authenticated_length"]!!.jsonPrimitive.boolean)
        val transport = vmess.outbound["transport"]!!.jsonObject
        assertEquals("ws", transport["type"]!!.jsonPrimitive.content)
        assertEquals("/ray", transport["path"]!!.jsonPrimitive.content)
        assertEquals(
            "v.exemple.com",
            transport["headers"]!!.jsonObject["Host"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun usesLegacyPathAsVmessGrpcServiceOnly() {
        val grpc = ServerDrafts.build(
            ServerDraft(
                protocol = Importer.Protocol.VMESS,
                host = "grpc.example.com",
                identity = "550e8400-e29b-41d4-a716-446655440001",
                security = "tls",
                transport = "grpc",
                path = "legacy-service",
            ),
        )
        val grpcTransport = grpc.outbound["transport"]!!.jsonObject
        assertEquals("legacy-service", grpcTransport["service_name"]!!.jsonPrimitive.content)

        val websocket = ServerDrafts.build(
            ServerDraft(
                protocol = Importer.Protocol.VMESS,
                host = "ws.example.com",
                identity = "550e8400-e29b-41d4-a716-446655440001",
                security = "tls",
                transport = "ws",
                path = "/websocket",
            ),
        )
        assertFalse(websocket.outbound["transport"]!!.jsonObject.containsKey("service_name"))
    }

    @Test
    fun buildsAndRestoresSshWithPinnedHostKey() {
        val draft =
            ServerDraft(
                protocol = Importer.Protocol.SSH,
                host = "ssh.exemple.com",
                port = 22,
                identity = "secret",
                sshUser = "tunnel",
                sshHostKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFake",
            )
        val config = ServerDrafts.buildConfig(draft)
        val outbound = outboundOf(config)
        assertEquals("ssh", outbound["type"]!!.jsonPrimitive.content)
        assertEquals("tunnel", outbound["user"]!!.jsonPrimitive.content)
        assertNotNull(outbound["host_key"])
        val restored = ServerDrafts.fromConfig(config)
        assertEquals(Importer.Protocol.SSH, restored?.protocol)
        assertEquals("tunnel", restored?.sshUser)
    }

    @Test
    fun buildsSshWithPrivateKeyOnly() {
        val draft =
            ServerDraft(
                protocol = Importer.Protocol.SSH,
                host = "ssh.exemple.com",
                port = 22,
                sshUser = "tunnel",
                sshPrivateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nkey\n-----END OPENSSH PRIVATE KEY-----",
                sshHostKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFake",
            )

        val outbound = outboundOf(ServerDrafts.buildConfig(draft))
        assertFalse(outbound.containsKey("password"))
        assertEquals("tunnel", outbound["user"]!!.jsonPrimitive.content)
        assertTrue(outbound["private_key"]!!.jsonPrimitive.content.startsWith("-----BEGIN"))
    }

    @Test
    fun buildsHysteria2AndTuicWithRequiredTls() {
        val hysteria =
            ServerDrafts.build(
                ServerDraft(
                    protocol = Importer.Protocol.HYSTERIA2,
                    host = "hy.example.com",
                    identity = "secret",
                    security = "tls",
                    sni = "hy.example.com",
                    hysteriaObfs = "salamander",
                    hysteriaObfsPassword = "obfs-secret",
                ),
            )
        assertEquals("hysteria2", hysteria.outbound["type"]!!.jsonPrimitive.content)
        assertTrue(hysteria.outbound["tls"]!!.jsonObject["enabled"]!!.jsonPrimitive.boolean)

        val tuic =
            ServerDrafts.build(
                ServerDraft(
                    protocol = Importer.Protocol.TUIC,
                    host = "tuic.example.com",
                    identity = "11111111-2222-3333-4444-555555555555",
                    tuicPassword = "secret",
                    security = "tls",
                ),
            )
        assertEquals("tuic", tuic.outbound["type"]!!.jsonPrimitive.content)
        assertEquals("secret", tuic.outbound["password"]!!.jsonPrimitive.content)
    }

    @Test
    fun roundTripsThroughConfig() {
        val draft =
            ServerDraft(
                name = "Aller-retour",
                protocol = Importer.Protocol.VLESS,
                host = "rt.exemple.com",
                port = 2053,
                identity = "00000000-0000-0000-0000-000000000001",
                security = "tls",
                sni = "sni.exemple.com",
                alpn = "h2,http/1.1",
                fingerprint = "firefox",
                transport = "grpc",
                serviceName = "mon-service",
                allowInsecure = true,
            )
        val restored = ServerDrafts.fromConfig(ServerDrafts.buildConfig(draft))
        assertNotNull(restored)
        restored!!
        assertEquals(Importer.Protocol.VLESS, restored.protocol)
        assertEquals("rt.exemple.com", restored.host)
        assertEquals(2053, restored.port)
        assertEquals("00000000-0000-0000-0000-000000000001", restored.identity)
        assertEquals("tls", restored.security)
        assertEquals("sni.exemple.com", restored.sni)
        assertEquals("h2,http/1.1", restored.alpn)
        assertEquals("firefox", restored.fingerprint)
        assertEquals("grpc", restored.transport)
        assertEquals("mon-service", restored.serviceName)
        assertTrue(restored.allowInsecure)
    }

    @Test
    fun editingProfilePreservesRoutesOtherOutboundsAndAdvancedOptions() {
        val source =
            """
            {
              "log":{"level":"debug"},
              "route":{"final":"custom-outbound"},
              "outbounds":[
                {"type":"direct","tag":"custom-outbound"},
                {
                  "type":"vless","tag":"my-proxy","server":"old.example.com","server_port":443,
                  "uuid":"550e8400-e29b-41d4-a716-446655440000","multiplex":{"enabled":true},
                  "tls":{"enabled":true,"server_name":"old.example.com","min_version":"1.2",
                    "utls":{"enabled":true,"fingerprint":"chrome","custom_option":"keep"}},
                  "transport":{"type":"ws","path":"/old","headers":{"Host":"old.example.com","X-Custom":"keep"},
                    "early_data_header_name":"Sec-WebSocket-Protocol"}
                }
              ]
            }
            """.trimIndent()

        val restored = ServerDrafts.fromConfig(source)
        assertNotNull(restored)
        val updated =
            ServerDrafts.buildConfig(
                restored!!.copy(
                    host = "new.example.com",
                    sni = "new.example.com",
                    hostHeader = "new.example.com",
                ),
            )
        val root = json.parseToJsonElement(updated).jsonObject
        assertEquals("debug", root["log"]!!.jsonObject["level"]!!.jsonPrimitive.content)
        assertEquals("custom-outbound", root["route"]!!.jsonObject["final"]!!.jsonPrimitive.content)
        val outbounds = root["outbounds"]!!.jsonArray
        assertEquals("direct", outbounds[0].jsonObject["type"]!!.jsonPrimitive.content)
        val edited = outbounds[1].jsonObject
        assertEquals("my-proxy", edited["tag"]!!.jsonPrimitive.content)
        assertEquals("new.example.com", edited["server"]!!.jsonPrimitive.content)
        assertTrue(edited["multiplex"]!!.jsonObject["enabled"]!!.jsonPrimitive.boolean)
        val tls = edited["tls"]!!.jsonObject
        assertEquals("1.2", tls["min_version"]!!.jsonPrimitive.content)
        assertEquals("keep", tls["utls"]!!.jsonObject["custom_option"]!!.jsonPrimitive.content)
        val transport = edited["transport"]!!.jsonObject
        assertEquals("Sec-WebSocket-Protocol", transport["early_data_header_name"]!!.jsonPrimitive.content)
        val headers = transport["headers"]!!.jsonObject
        assertEquals("new.example.com", headers["Host"]!!.jsonPrimitive.content)
        assertEquals("keep", headers["X-Custom"]!!.jsonPrimitive.content)
    }

    @Test
    fun rejectsIncompleteDrafts() {
        val base = ServerDraft(host = "exemple.com", port = 443, identity = "uuid")
        assertThrows(IllegalArgumentException::class.java) {
            ServerDrafts.build(base.copy(host = " "))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerDrafts.build(base.copy(port = 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerDrafts.build(base.copy(identity = ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerDrafts.build(base.copy(security = "reality", realityPublicKey = ""))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerDrafts.build(base.copy(transport = "kcp"))
        }
    }

    @Test
    fun validatesServerAddressesWithoutRejectingIpv6() {
        val base = ServerDraft(protocol = Importer.Protocol.SSH, port = 22, sshUser = "tunnel", sshHostKey = "ssh-ed25519 key", identity = "secret")
        assertEquals("2001:db8::1", ServerDrafts.build(base.copy(host = "[2001:db8::1]")).host)
        assertEquals("proxy.example.com", ServerDrafts.build(base.copy(host = "proxy.example.com")).host)
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(base.copy(host = "proxy.example.com/path")) }
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(base.copy(host = "999.1.1.1")) }
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(base.copy(host = "2001:::1")) }
    }

    @Test
    fun rejectsNegativeVmessAlterId() {
        val draft =
            ServerDraft(
                protocol = Importer.Protocol.VMESS,
                host = "vm.example.com",
                identity = "550e8400-e29b-41d4-a716-446655440000",
                security = "tls",
                alterId = -1,
            )
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(draft) }
    }

    @Test
    fun vmessEditorOptionsMatchImporterValidation() {
        assertEquals(
            listOf("auto", "none", "zero", "aes-128-cfb", "aes-128-gcm", "chacha20-poly1305"),
            Importer.vmessSecurityOptions,
        )
        Importer.vmessSecurityOptions.forEach { security ->
            assertTrue(Importer.isSupportedVmessSecurity(security))
        }
        assertEquals(listOf("packetaddr", "xudp"), Importer.vmessPacketEncodingOptions)
    }

    @Test
    fun vmessAdvancedOptionsRoundTripThroughConfig() {
        val original =
            ServerDraft(
                protocol = Importer.Protocol.VMESS,
                host = "vmess.example.com",
                port = 443,
                identity = "550e8400-e29b-41d4-a716-446655440000",
                security = "tls",
                vmessPacketEncoding = "packetaddr",
                vmessGlobalPadding = true,
                vmessAuthenticatedLength = true,
            )
        val restored = ServerDrafts.fromConfig(ServerDrafts.buildConfig(original))

        assertNotNull(restored)
        assertEquals("packetaddr", restored!!.vmessPacketEncoding)
        assertTrue(restored.vmessGlobalPadding)
        assertTrue(restored.vmessAuthenticatedLength)
        assertThrows(IllegalArgumentException::class.java) {
            ServerDrafts.build(original.copy(vmessPacketEncoding = "unsupported"))
        }
    }

    @Test
    fun rejectsSshPassphraseWithoutPrivateKey() {
        val draft =
            ServerDraft(
                protocol = Importer.Protocol.SSH,
                host = "ssh.example.com",
                port = 22,
                identity = "password",
                sshUser = "tunnel",
                sshHostKey = "ssh-ed25519 key",
                sshPrivateKeyPassphrase = "passphrase",
            )
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(draft) }
    }

    @Test
    fun rejectsUnsupportedShadowsocksAndTuicOptions() {
        val shadowsocks =
            ServerDraft(
                protocol = Importer.Protocol.SHADOWSOCKS,
                host = "ss.example.com",
                identity = "secret",
                shadowsocksMethod = "made-up-cipher",
            )
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(shadowsocks) }

        val tuic =
            ServerDraft(
                protocol = Importer.Protocol.TUIC,
                host = "tuic.example.com",
                identity = "11111111-2222-3333-4444-555555555555",
                tuicPassword = "secret",
                security = "tls",
                tuicCongestionControl = "reno",
            )
        assertThrows(IllegalArgumentException::class.java) { ServerDrafts.build(tuic) }
    }

    @Test
    fun fromConfigIgnoresUnsupportedOutbounds() {
        assertNull(ServerDrafts.fromConfig("pas du json"))
        assertNull(ServerDrafts.fromConfig("""{"outbounds":[{"type":"direct","tag":"direct"}]}"""))
    }

    @Test
    fun examplesAreBuildable() {
        ServerDrafts.examples.forEach { (label, draft) ->
            val config = ServerDrafts.buildConfig(draft)
            assertNotNull(label, ServerDrafts.fromConfig(config))
        }
        assertFalse(ServerDrafts.examples.isEmpty())
    }

    @Test
    fun draftFromConfigFallsBackToRawTransport() {
        val config =
            """
            {"outbounds":[{"type":"vless","tag":"proxy","server":"a.exemple.com","server_port":443,
            "uuid":"u","transport":{"type":"raw"}}]}
            """.trimIndent()
        val draft = ServerDrafts.fromConfig(config)
        assertNotNull(draft)
        assertEquals("tcp", draft!!.transport)
    }

    @Test
    fun emptyOutboundsAreRejected() {
        assertNull(ServerDrafts.fromConfig("""{"outbounds":[]}"""))
        assertNull(ServerDrafts.fromConfig("""{"outbounds":[{"type":"vless","tag":"proxy"}]}"""))
    }
}
