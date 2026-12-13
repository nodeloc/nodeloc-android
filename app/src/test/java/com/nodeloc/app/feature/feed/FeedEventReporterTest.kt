package com.nodeloc.app.feature.feed

import com.nodeloc.app.core.network.FeedEvent
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FeedEventReporterTest {
    private val sent = mutableListOf<Pair<String, List<FeedEvent>>>()
    private var signedIn = true

    private fun TestScope.reporter(fail: Boolean = false) = FeedEventReporter(
        // Its work outlives any one call, like the app's scope it stands for.
        backgroundScope,
        signedIn = { signedIn },
        send = { list, events ->
            if (fail) throw IOException("offline")
            sent += list to events
        },
    )

    @Test
    fun `rows seen wait to be told together`() = runTest {
        val reporter = reporter()
        reporter.seen("hot", 7, 0)
        advanceTimeBy(FeedEventReporter.FLUSH_MS - 1)
        reporter.seen("hot", 8, 1)
        // Seen again while waiting: neither a second count nor a longer wait.
        reporter.seen("hot", 7, 0)
        runCurrent()
        assertTrue(sent.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(
            listOf("hot" to listOf(FeedEvent(7, FeedEvent.IMPRESSION, 0), FeedEvent(8, FeedEvent.IMPRESSION, 1))),
            sent,
        )

        // The wait starts over with the next row.
        reporter.seen("hot", 9, 2)
        advanceTimeBy(FeedEventReporter.FLUSH_MS)
        runCurrent()
        assertEquals(listOf(FeedEvent(9, FeedEvent.IMPRESSION, 2)), sent.last().second)
        assertEquals(2, sent.size)
    }

    @Test
    fun `an opening goes at once and takes what was waiting with it`() = runTest {
        val reporter = reporter()
        reporter.seen("node", 7, 0, scope = "12")
        reporter.opened("node", 7, 0)
        runCurrent()
        assertEquals(
            listOf("node" to listOf(FeedEvent(7, FeedEvent.IMPRESSION, 0), FeedEvent(7, FeedEvent.CLICK, 0))),
            sent,
        )
        // The wait the first row started is over: nothing goes out empty, and
        // a later row gets a full wait of its own.
        advanceTimeBy(FeedEventReporter.FLUSH_MS - 1)
        reporter.seen("node", 8, 1, scope = "12")
        advanceTimeBy(FeedEventReporter.FLUSH_MS - 1)
        runCurrent()
        assertEquals(1, sent.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(FeedEvent(8, FeedEvent.IMPRESSION, 1)), sent.last().second)
    }

    @Test
    fun `going to the background sends what is waiting`() = runTest {
        val reporter = reporter()
        reporter.flush()
        runCurrent()
        assertTrue(sent.isEmpty())

        reporter.seen("tag", 7, 0, scope = "vps")
        reporter.seen("search", 7, 3, scope = "vps|Topics|")
        reporter.flush()
        runCurrent()
        assertEquals(listOf("tag", "search"), sent.map { it.first })
    }

    @Test
    fun `a reload counts the rows again, in its own scope only`() = runTest {
        val reporter = reporter()
        reporter.seen("tag", 7, 0, scope = "vps")
        reporter.seen("tag", 7, 0, scope = "ipv6")
        reporter.flush()
        runCurrent()
        sent.clear()

        reporter.reloaded("tag", "vps")
        reporter.seen("tag", 7, 0, scope = "vps")
        reporter.seen("tag", 7, 0, scope = "ipv6")
        reporter.flush()
        runCurrent()
        assertEquals(listOf("tag" to listOf(FeedEvent(7, FeedEvent.IMPRESSION, 0))), sent)
    }

    @Test
    fun `signed-out readers are not recorded`() = runTest {
        val reporter = reporter()
        signedIn = false
        reporter.seen("hot", 7, 0)
        reporter.opened("hot", 7, 0)
        advanceTimeBy(FeedEventReporter.FLUSH_MS)
        runCurrent()
        assertTrue(sent.isEmpty())

        // Not held against them either: signed in, the row is new.
        signedIn = true
        reporter.seen("hot", 7, 0)
        reporter.flush()
        runCurrent()
        assertEquals(listOf("hot" to listOf(FeedEvent(7, FeedEvent.IMPRESSION, 0))), sent)
    }

    @Test
    fun `a batch that cannot be sent is dropped, and the next one still goes`() = runTest {
        val failing = reporter(fail = true)
        failing.seen("hot", 7, 0)
        failing.seen("latest", 7, 0)
        failing.flush()
        runCurrent()
        assertTrue(sent.isEmpty())

        val reporter = reporter()
        reporter.seen("hot", 8, 1)
        reporter.flush()
        runCurrent()
        assertEquals(listOf("hot" to listOf(FeedEvent(8, FeedEvent.IMPRESSION, 1))), sent)
    }
}
