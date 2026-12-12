package com.nodeloc.app.feature.media

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the swipe feed reports as watched is time the player really ran. */
class WatchMeterTest {

    @Test
    fun `only stretches the player ran through are counted`() {
        val meter = WatchMeter()
        // Buffering before the first frame, with no length known yet.
        meter.tick(1_000, playing = false, lengthMs = Long.MIN_VALUE + 1)
        meter.tick(1_250, playing = false, lengthMs = -1)
        assertEquals(0, meter.playedMs)
        assertEquals(0, meter.durationMs)
        // Running for half a second.
        meter.tick(1_500, playing = true, lengthMs = 31_000)
        meter.tick(1_750, playing = true, lengthMs = 31_000)
        meter.tick(2_000, playing = true, lengthMs = 31_000)
        assertEquals(500, meter.playedMs)
        // Paused for ten seconds, then another quarter second. The stretch
        // that ends in the pause is not counted, nor the one that ends it.
        meter.tick(2_250, playing = false, lengthMs = 31_000)
        meter.tick(12_250, playing = true, lengthMs = 31_000)
        meter.tick(12_500, playing = true, lengthMs = 31_000)
        assertEquals(750, meter.playedMs)
        assertEquals(31_000, meter.durationMs)
    }

    @Test
    fun `a looping clip can be watched for longer than it lasts`() {
        val meter = WatchMeter()
        for (now in 0L..20_000L step 250) meter.tick(now, playing = true, lengthMs = 8_000)
        assertEquals(20_000, meter.playedMs)
        // The length survives the player being released under it.
        meter.tick(20_250, playing = false, lengthMs = -1)
        assertEquals(8_000, meter.durationMs)
    }
}
