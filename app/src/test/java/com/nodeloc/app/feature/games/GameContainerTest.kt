package com.nodeloc.app.feature.games

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pure parts of the game container: the checks that decide whether a
 * file is served, a package trusted, a bridge call allowed.
 */
class GameContainerTest {

    @Test
    fun `package paths can't leave the package`() {
        assertEquals(listOf("assets", "deal.mp3"), GameZip.safeComponents("assets/deal.mp3"))
        assertEquals(listOf("index.html"), GameZip.safeComponents("./index.html".removePrefix("./")))
        assertNull(GameZip.safeComponents("../secret"))
        assertNull(GameZip.safeComponents("assets/../../secret"))
        assertNull(GameZip.safeComponents("/etc/passwd"))
        assertNull(GameZip.safeComponents("assets\\deal.mp3"))
        assertNull(GameZip.safeComponents("a/./b"))
        assertNull(GameZip.safeComponents("a\u0000b"))
    }

    @Test
    fun `byte ranges are single and inside the file`() {
        assertEquals(0..99, GameWebView.byteRange("bytes=0-99", 1000))
        assertEquals(900..999, GameWebView.byteRange("bytes=900-", 1000))
        assertEquals(900..999, GameWebView.byteRange("bytes=-100", 1000))
        assertEquals(990..999, GameWebView.byteRange("bytes=990-5000", 1000))
        assertNull(GameWebView.byteRange("bytes=1000-", 1000))
        assertNull(GameWebView.byteRange("bytes=0-1,5-6", 1000))
        assertNull(GameWebView.byteRange("items=0-1", 1000))
        assertNull(GameWebView.byteRange("bytes=5-1", 1000))
    }

    @Test
    fun `client versions compare numerically`() {
        assertTrue(GamePackageManager.isVersion("2.0.4", olderThan = "2.1"))
        assertTrue(GamePackageManager.isVersion("2.9", olderThan = "2.10"))
        assertFalse(GamePackageManager.isVersion("2.1.0", olderThan = "2.1"))
        assertFalse(GamePackageManager.isVersion("3.0", olderThan = "2.10"))
    }

    @Test
    fun `bridge methods need a granted scope`() {
        assertNull(GameBridge.requiredScopes("system.getInfo"))
        assertNull(GameBridge.requiredScopes("ready"))
        assertEquals(setOf("game.audio"), GameBridge.requiredScopes("audio.play"))
        assertEquals(setOf("game.identity"), GameBridge.requiredScopes("auth.getToken"))
        // Reading the wallet comes with any energy scope; confirming a stake only with stake.
        assertTrue("game.energy.pay" in GameBridge.requiredScopes("energy.getWallet")!!)
        assertEquals(setOf("game.energy.stake"), GameBridge.requiredScopes("energy.confirmStake"))
        assertEquals(setOf("game.energy.stake", "game.energy.pay"), GameBridge.requiredScopes("energy.deposit"))
    }

    @Test
    fun `consent is per scope set, in any order`() {
        assertEquals(
            GameGate.consentKey("doudizhu", listOf("game.identity", "game.audio")),
            GameGate.consentKey("doudizhu", listOf("game.audio", "game.identity")),
        )
        assertFalse(
            GameGate.consentKey("doudizhu", listOf("game.audio")) ==
                GameGate.consentKey("doudizhu", listOf("game.audio", "game.energy.stake")),
        )
    }

    @Test
    fun `signatures verify against the right key only`() {
        // RFC 8032 §7.1, test 1: the empty message.
        val key = hex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val signature = hex(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
        )
        assertTrue(GameSignature.verify(ByteArray(0), signature, listOf(key)))
        // The server writes it as base64 text.
        val text = java.util.Base64.getEncoder().encodeToString(signature).toByteArray()
        assertTrue(GameSignature.verify(ByteArray(0), text, listOf(key)))
        assertFalse(GameSignature.verify("x".toByteArray(), signature, listOf(key)))
        assertFalse(GameSignature.verify(ByteArray(0), signature, GameSignature.trustedKeys))
    }

    @Test
    fun `the signed file list is read as lowercase hex`() {
        val list = GameSignature.parseFileList("""{"algorithm":"sha256","files":{"index.html":"ABCDEF"}}""".toByteArray())
        assertEquals(mapOf("index.html" to "abcdef"), list)
    }

    @Test
    fun `manifest colours are six-digit hex`() {
        assertEquals(androidx.compose.ui.graphics.Color(0xFF0B0F0E), parseCssHex("#0b0f0e"))
        assertNull(parseCssHex("#fff"))
        assertNull(parseCssHex("red"))
    }

    @Test
    fun `a stake prompt is blocked by limits, balance or a pause`() {
        fun wallet(balance: Long, stakeToday: Long = 0, netLossToday: Long = 0) = GameWallet(
            balance = balance,
            limits = GameWallet.Limits(stakeToday = stakeToday, stakeCap = 1000, netLossToday = netLossToday, netLossCap = 500),
        )
        assertFalse(GameStakePrompt(10, 100, null, wallet(500)).blocked)
        assertTrue(GameStakePrompt(10, 100, null, wallet(50)).isShortOfBalance)
        assertTrue(GameStakePrompt(10, 100, null, wallet(500, stakeToday = 995)).isOverLimits)
        assertTrue(GameStakePrompt(10, 100, null, wallet(500, netLossToday = 500)).isOverLimits)
        // Without a wallet the server decides.
        assertFalse(GameStakePrompt(10, 100, null, null).blocked)
    }

    private fun hex(text: String) = ByteArray(text.length / 2) { text.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
