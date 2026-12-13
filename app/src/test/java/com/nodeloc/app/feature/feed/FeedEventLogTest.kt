package com.nodeloc.app.feature.feed

import com.nodeloc.app.core.model.NodeSort
import com.nodeloc.app.core.network.FeedEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedEventLogTest {
    @Test
    fun `a row is seen once per load and every opening counts`() {
        val log = FeedEventLog()
        log.seen("hot", 7, 0)
        log.seen("hot", 8, 1)
        // Scrolled away and back.
        log.seen("hot", 7, 0)
        log.opened("hot", 8, 1)
        log.opened("hot", 8, 1)
        val batches = log.drain()
        assertEquals(1, batches.size)
        assertEquals("hot", batches[0].first)
        assertEquals(
            listOf(
                FeedEvent(7, FeedEvent.IMPRESSION, 0),
                FeedEvent(8, FeedEvent.IMPRESSION, 1),
                FeedEvent(8, FeedEvent.CLICK, 1),
                FeedEvent(8, FeedEvent.CLICK, 1),
            ),
            batches[0].second,
        )
        // Nothing is sent twice, and a row already seen stays seen.
        assertTrue(log.drain().isEmpty())
        log.seen("hot", 7, 0)
        assertTrue(log.drain().isEmpty())
    }

    @Test
    fun `lists are kept apart and a reload counts again`() {
        val log = FeedEventLog()
        log.seen("hot", 7, 0)
        // The same topic in another list is another sighting.
        log.seen("personalized", 7, 3)
        assertEquals(listOf("hot", "personalized"), log.drain().map { it.first })

        log.reloaded("hot")
        log.seen("hot", 7, 0)
        log.seen("personalized", 7, 3)
        val again = log.drain()
        assertEquals(listOf("hot" to listOf(FeedEvent(7, FeedEvent.IMPRESSION, 0))), again)
    }

    @Test
    fun `lists of one name are kept apart by scope and sent under the name`() {
        val log = FeedEventLog()
        // The same topic under two tags is two sightings; back under the
        // first, it has been seen.
        assertTrue(log.seen("tag", 7, 0, scope = "vps"))
        assertTrue(log.seen("tag", 7, 4, scope = "ipv6"))
        assertFalse(log.seen("tag", 7, 0, scope = "vps"))
        // An opening is not held back by anything seen anywhere.
        log.opened("tag", 7, 4)
        assertEquals(
            listOf(
                "tag" to listOf(
                    FeedEvent(7, FeedEvent.IMPRESSION, 0),
                    FeedEvent(7, FeedEvent.IMPRESSION, 4),
                    FeedEvent(7, FeedEvent.CLICK, 4),
                ),
            ),
            log.drain(),
        )

        // Reloading one tag's page leaves the other's sightings standing,
        // and those of a list without a scope.
        log.seen("hot", 7, 0)
        log.drain()
        log.reloaded("tag", "vps")
        assertTrue(log.seen("tag", 7, 0, scope = "vps"))
        assertFalse(log.seen("tag", 7, 4, scope = "ipv6"))
        assertFalse(log.seen("hot", 7, 0))
        assertEquals(listOf("tag" to listOf(FeedEvent(7, FeedEvent.IMPRESSION, 0))), log.drain())
    }

    @Test
    fun `only the lists used most recently are remembered`() {
        val log = FeedEventLog()
        log.seen("search", 7, 0, scope = "first")
        repeat(FeedEventLog.MAX_SCOPES - 1) { log.seen("search", 7, 0, scope = "q$it") }
        // Looked at again, so it is not the one to go.
        assertFalse(log.seen("search", 7, 0, scope = "first"))
        log.seen("search", 7, 0, scope = "one more")
        assertFalse(log.seen("search", 7, 0, scope = "first"))
        // The oldest untouched one went, and counts again if it comes back.
        assertTrue(log.seen("search", 7, 0, scope = "q0"))
    }

    @Test
    fun `a long scroll goes out in requests the server accepts`() {
        val log = FeedEventLog()
        repeat(250) { log.seen("latest", it + 1, it) }
        // A row the list no longer holds has no position to report.
        log.seen("latest", 999, -1)
        log.opened("latest", 999, -1)
        val batches = log.drain()
        assertEquals(listOf(100, 100, 50), batches.map { it.second.size })
        assertTrue(batches.all { it.first == "latest" })
        assertEquals(249, batches.last().second.last().position)
    }

    @Test
    fun `home lists carry the server's names`() {
        assertEquals("personalized", FeedEventLog.listFor(NodeSort.Best))
        assertEquals("hot", FeedEventLog.listFor(NodeSort.Hot))
        assertEquals("hot", FeedEventLog.listFor(NodeSort.Top))
        assertEquals("latest", FeedEventLog.listFor(NodeSort.Latest))
        assertEquals("fresh", FeedEventLog.listFor(NodeSort.Fresh))
        assertEquals("rising", FeedEventLog.listFor(NodeSort.Rising))
        assertEquals("featured", FeedEventLog.listFor(NodeSort.Featured))
        assertEquals("following", FeedEventLog.listFor(NodeSort.Following))
        // 新主题 is a list the server keeps no figures on.
        assertNull(FeedEventLog.listFor(NodeSort.New))
    }

    @Test
    fun `half a row on screen counts as seen`() {
        // Fully visible, half visible at the bottom edge, and just under half.
        assertTrue(FeedEventLog.halfOnScreen(offset = 100, size = 200, start = 0, end = 1000))
        assertTrue(FeedEventLog.halfOnScreen(offset = 900, size = 200, start = 0, end = 1000))
        assertFalse(FeedEventLog.halfOnScreen(offset = 901, size = 200, start = 0, end = 1000))
        // Sliding out under the header.
        assertTrue(FeedEventLog.halfOnScreen(offset = -100, size = 200, start = 0, end = 1000))
        assertFalse(FeedEventLog.halfOnScreen(offset = -101, size = 200, start = 0, end = 1000))
        // Taller than the screen: half the screen is enough.
        assertTrue(FeedEventLog.halfOnScreen(offset = 500, size = 3000, start = 0, end = 1000))
        assertFalse(FeedEventLog.halfOnScreen(offset = 501, size = 3000, start = 0, end = 1000))
        // Off screen, or nothing to see through.
        assertFalse(FeedEventLog.halfOnScreen(offset = 1200, size = 200, start = 0, end = 1000))
        assertFalse(FeedEventLog.halfOnScreen(offset = 0, size = 200, start = 0, end = 0))
    }

    @Test
    fun `a row that knows only how much of itself shows follows the same rule`() {
        assertTrue(FeedEventLog.halfShown(visible = 60, size = 120, screen = 2000))
        assertFalse(FeedEventLog.halfShown(visible = 59, size = 120, screen = 2000))
        // Taller than the screen: half the screen is enough.
        assertTrue(FeedEventLog.halfShown(visible = 1000, size = 3000, screen = 2000))
        assertFalse(FeedEventLog.halfShown(visible = 999, size = 3000, screen = 2000))
        // Clipped away entirely, or not laid out yet.
        assertFalse(FeedEventLog.halfShown(visible = 0, size = 120, screen = 2000))
        assertFalse(FeedEventLog.halfShown(visible = 0, size = 0, screen = 2000))
        assertFalse(FeedEventLog.halfShown(visible = 0, size = 120, screen = 0))
    }
}
