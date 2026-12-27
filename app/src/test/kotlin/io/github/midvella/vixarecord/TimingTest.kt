package io.github.midvella.vixarecord

import io.github.midvella.vixarecord.domain.*
import org.junit.Assert.*
import org.junit.Test

class TimingTest {
    @Test fun pauseIsIdempotentAndDoesNotAdvanceTheClock() {
        val t = Timeline(500)
        t.pause(1500)
        t.pause(1700)
        assertEquals(1000L, t.elapsed(2200))
        t.resume(3500)
        t.resume(3700)
        assertEquals(1200L, t.elapsed(3700))
        t.pause(3900)
        t.resume(4100)
        assertEquals(1600L, t.elapsed(4300))
    }

    @Test fun sampleClockDoesNotAccumulateRoundingError() {
        for (rate in Profile.samples) {
            val clock = AudioClock(rate)
            repeat(10000) { i ->
                val target = (i * 1024L * 1_000_000L) / rate
                assertEquals(target, clock.next(1024,target + 500))
            }
        }
    }

    @Test fun bufferedPcmKeepsItsAgeAfterAStall() {
        val clock = AudioClock(48000, 250_000)
        clock.next(480, 10_000)
        assertEquals(10_000L, clock.next(480, 230_000))
        assertEquals(740_000L, clock.next(480, 1_000_000))
    }

    @Test fun reanchorsAfterInputLoss() {
        val clock = AudioClock(48000)
        clock.next(480,10000)
        assertEquals(990000,clock.next(480,1000000))
    }

    @Test fun mixSaturatesRatherThanWrapping() {
        assertEquals(Short.MAX_VALUE, blend(Short.MAX_VALUE,Short.MAX_VALUE))
        assertEquals(Short.MIN_VALUE, blend(Short.MIN_VALUE,Short.MIN_VALUE))
        assertEquals(0.toShort(),blend(122,-122))
    }

    @Test fun videoUsesCaptureTimeWithoutAnEncoderDelayOrPausedGap() {
        val time = Timeline(10_000_000)
        val video = VideoClock(time)
        assertEquals(0L, video.next(10_001_000, 11_250_000))
        assertEquals(100_000L, video.next(10_100_000, 11_260_000))
        time.pause(12_000_000)
        time.resume(15_000_000)
        video.resume()
        assertEquals(2_100_000L, video.next(15_100_000, 15_400_000))
    }

    @Test fun zeroBasedCodecTimestampsAreMonotonic() {
        val video = VideoClock(Timeline(30_000_000))
        assertEquals(0L, video.next(0, 30_050_000))
        assertEquals(100L, video.next(100, 30_050_100))
        assertEquals(101L, video.next(80, 30_050_200))
    }
}
