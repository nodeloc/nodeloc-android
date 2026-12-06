package com.nodeloc.app.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The server rebuilds these strings to verify signatures, so they are protocol, not detail. */
class AppAttestationTest {

    @Test
    fun checkinMessage() {
        assertEquals("nodeloc-attest:v1:checkin:abc", AppAttestation.message(AppAttestation.PURPOSE_CHECKIN, "abc"))
    }

    @Test
    fun registerMessageCarriesKeyAndDevice() {
        assertEquals(
            "nodeloc-attest:v1:register:abc:key:hint",
            AppAttestation.message(AppAttestation.PURPOSE_REGISTER, "abc", "key", "hint"),
        )
    }

    @Test
    fun keyIdIsUnpaddedBase64UrlSha256() {
        assertEquals("47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU", AppAttestation.sha256Url(ByteArray(0)))
    }

    @Test
    fun aliasIsStablePerUserAndHidesTheName() {
        val alias = AppAttestation.alias("alice")
        assertEquals(alias, AppAttestation.alias("alice"))
        assertTrue(alias != AppAttestation.alias("bob"))
        assertTrue(!alias.contains("alice"))
    }

    @Test
    fun checkinAnswerReadsBonusAndVerdict() {
        val result = NodelocApi.json.decodeFromString<ApiCheckinResult>(
            """{"points":15,"balance":120,"day":"2026-12-06","app_bonus":5,"attestation":{"status":"ok"}}""",
        )
        assertEquals(5, result.appBonus)
        assertEquals("ok", result.attestation?.status)

        val bare = NodelocApi.json.decodeFromString<ApiCheckinResult>("""{"points":10}""")
        assertNull(bare.appBonus)
        assertNull(bare.attestation)
    }
}
