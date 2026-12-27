package io.github.midvella.vixarecord

import io.github.midvella.vixarecord.domain.*
import org.junit.Assert.*
import org.junit.Test

class CapturePolicyTest {
    private val phone = Frame(1080, 2400)
    private fun estimate(p: Profile) = Selection(p, 60f, false).estimatePerMinute(phone)

    @Test fun decimalBitrateIncludesEachSelectedTrack() {
        val p = Profile(mbps = 30, fps = 60, shortEdge = 1080, audioKbps = 256)
        assertEquals(225L, estimate(p))
        assertEquals(227L, estimate(p.copy(sound = Sound.MIX)))
        assertEquals(229L, estimate(p.copy(sound = Sound.SEPARATE)))
        assertEquals(listOf(Sound.DEVICE, Sound.VOICE), Sound.SEPARATE.inputs)
        assertEquals(listOf(Sound.MIX), Sound.MIX.inputs)
    }

    @Test fun automaticEstimateUsesNegotiatedRateWhenAvailable() {
        val selection = Selection(Profile(), 120f, false)
        val plan = Encoding("avc", Codec.AVC, true, phone, 30, 4_000_000, true)
        assertEquals(30L, selection.estimatePerMinute(phone, plan))
        assertTrue(estimate(Profile(fps = 30)) < estimate(Profile(fps = 60)))
        assertTrue(estimate(Profile(shortEdge = 720)) < estimate(Profile()))
    }

    @Test fun reserveCannotBeDisabledOrOverrunByLargeSamples() {
        assertTrue(Controls.reserves.all { it >= 500 })
        assertFalse(DiskBudget(1).allow(0, 0) { 499_999_999 })
        assertFalse(DiskBudget(500).allow(8_000_000, 0) { 520_000_000 })
        assertFalse(DiskBudget(2000).allow(0, 0) { 1_999_999_999 })
        assertTrue(DiskBudget(500).allow(1, 0) { 150_000_000_000 })
    }

    @Test fun checksAreSpacedAndReactToExternalWriters() {
        val budget = DiskBudget(500)
        var checks = 0
        repeat(2000) { ms -> assertTrue(budget.allow(1024, ms.toLong()) { checks++; 900_000_000 }) }
        assertEquals(1, checks)
        assertFalse(budget.allow(1024, 2000) { 510_000_000 })
    }

    @Test fun rationalFrameClockHasNoAccumulatedDrift() {
        for (fps in listOf(24, 30, 60, 90, 120)) {
            val clock = Cadence(fps)
            var previous = clock.frame()
            repeat(3600 * fps) {
                val now = clock.frame()
                assertTrue(now - previous in (1_000_000L / fps)..(1_000_000L / fps + 1))
                previous = now
            }
            assertEquals(3_600_000_000L, previous)
        }
    }
}
