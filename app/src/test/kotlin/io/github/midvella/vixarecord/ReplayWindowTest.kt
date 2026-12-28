package io.github.midvella.vixarecord

import io.github.midvella.vixarecord.domain.*
import org.junit.Assert.*
import org.junit.Test

class ReplayWindowTest {
    private fun frame(s: Int, sync: Boolean, size: Int = 10) = Sample(0, s * 1_000_000L, sync, ByteArray(size))
    private fun audio(s: Int, track: Int) = Sample(track, s * 1_000_000L, false, ByteArray(2))

    @Test fun silenceUntilFirstDecodableVideo() {
        val ring = ReplayWindow(15, 40)
        ring.add(audio(0, 1))
        ring.add(frame(1, false))
        assertTrue(ring.snapshot(1_000_000L).isEmpty())
        ring.add(frame(2, true))
        ring.add(audio(1, 1))
        ring.add(audio(2, 1))
        ring.add(audio(2, 2))
        assertEquals(listOf(0, 1, 2), ring.snapshot(2_000_000L).map { it.track })
    }

    @Test fun rollsByTimeAndRetainsBothAudioTracks() {
        val ring = ReplayWindow(30, 50_000)
        for (second in 0..92) {
            ring.add(frame(second, second % 2 == 0))
            ring.add(audio(second, 1))
            ring.add(audio(second, 2))
        }
        val clip = ring.snapshot(92_700_000)
        assertEquals(64_000_000L, clip.first().pts)
        assertEquals(29 * 3, clip.size)
        assertTrue(clip.first().key)
        assertTrue(ring.snapshot(130_000_000).isEmpty())
    }

    @Test fun memoryPressureDropsWholeGroupsAndNeverMutatesExports() {
        val ring = ReplayWindow(30, 30)
        ring.add(frame(0, true))
        ring.add(frame(1, false))
        ring.add(frame(2, true))
        val saved = ring.snapshot(2_000_000)
        ring.add(frame(3, false))
        assertEquals(20L, ring.bytes)
        assertEquals(2_000_000L, ring.snapshot(3_000_000).first().pts)
        ring.add(frame(4, true, 100))
        assertEquals(0L, ring.bytes)
        assertEquals(3, saved.size)
        assertEquals(0L, saved.first().pts)
    }

    @Test fun staleAudioAfterInterleavedVideoIsExcluded() {
        val ring = ReplayWindow(15, 1000)
        ring.add(frame(0, true))
        ring.add(frame(5, true))
        ring.add(audio(4, 1))
        ring.add(frame(19, false))
        assertTrue(ring.snapshot(19_000_000).all { it.pts >= 5_000_000L })
    }

    @Test fun repeatedSavesShareFramesWithoutDrainingTheLiveWindow() {
        for (seconds in listOf(15, 30)) {
            val ring = ReplayWindow(seconds, 10_000)
            fun feed(s: Int) {
                ring.add(frame(s, s % 2 == 0))
                ring.add(audio(s, 1))
            }
            for (s in 0..seconds) feed(s)
            val first = ring.snapshot(seconds * 1_000_000L)
            val again = ring.snapshot(seconds * 1_000_000L)
            assertEquals(first, again)
            for (s in seconds + 1..seconds + 4) feed(s)
            val later = ring.snapshot((seconds + 4) * 1_000_000L)
            assertTrue(later.first().key)
            assertEquals(4_000_000L, later.first().pts)
            assertSame(first[8], later.first())
            assertSame(first[9], later[1])
            assertEquals((seconds + 4) * 1_000_000L, later.last().pts)
            assertEquals(0L, first.first().pts)
            assertEquals(seconds * 1_000_000L, first.last().pts)
        }
    }

    @Test fun heapBudgetCapsTheLiveWindow() {
        assertEquals(32_000_000L, ReplayWindow.budget(128_000_000L))
        assertEquals(128L * 1024 * 1024, ReplayWindow.budget(2_000_000_000L))
    }
}
