package io.nekohasekai.sfa.bg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLogStoreTest {
    @Test
    fun redactsCommonSecretAssignmentsAndUriCredentials() {
        val sanitized = SessionLogStore.redact(
            "password=secret token: abc123 Authorization: BearerXYZ https://user:pass@example.org/path",
        )

        assertFalse(sanitized.contains("secret"))
        assertFalse(sanitized.contains("abc123"))
        assertFalse(sanitized.contains("BearerXYZ"))
        assertFalse(sanitized.contains("user:pass"))
        assertTrue(sanitized.contains("[REDACTED]"))
    }

    @Test
    fun preservesOrdinaryDiagnosticText() {
        assertEquals(
            "connection failed: network is unreachable",
            SessionLogStore.redact("connection failed: network is unreachable"),
        )
    }
}
