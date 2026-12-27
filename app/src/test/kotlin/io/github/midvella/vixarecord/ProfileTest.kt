package io.github.midvella.vixarecord

import io.github.midvella.vixarecord.domain.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ProfileTest {
    @Test fun nativeUsesEveryPixelOnAlignedDisplays() {
        for (frame in listOf(Frame(1080,2400),Frame(2560,1600),Frame(2208,1840),Frame(1920,1080)))
            assertEquals(frame, frame.fit(0))
    }

    @Test fun phonesAndTabletsKeepTheirShape() {
        assertEquals(Frame(720,1600), Frame(1080,2400).fit(720))
        assertEquals(Frame(1600,720), Frame(2400,1080).fit(720))
        assertEquals(Frame(1440,1080), Frame(2048,1536).fit(1080))
        assertEquals(Frame(720,720), Frame(1760,1760).fit(720))
        assertEquals(Frame(720,1640), Frame(720,1640).fit(2160))
    }

    @Test fun constrainedEncoderFindsAnExactRatio() {
        val match = Frame(1080,2400).candidates(0,2,2).first { it.height <= 2048 }
        assertEquals(Frame(918,2040), match)
    }

    @Test fun fallbackRespectsEncoderAlignment() {
        val original = Frame(1221,2713)
        val choices = original.candidates(1080, 8, 16).toList()
        assertTrue(choices.size > 5)
        for (size in choices) {
            assertTrue(size.width <= 1080 && size.height <= original.height)
            assertEquals(0, size.width % 8)
            assertEquals(0, size.height % 16)
            assertTrue(abs(size.width - size.height * 1221.0 / 2713) <= 8)
        }
    }

    @Test fun rotationSwapsDimensionsWithoutSubstitutingAnAspectRatio() {
        val frame = Frame(1080,2520)
        assertEquals(Frame(2520,1080),frame.oriented(Direction.WIDE))
        assertEquals(frame,frame.oriented(Direction.FOLLOW))
        assertEquals(frame,frame.oriented(Direction.WIDE).oriented(Direction.UPRIGHT))
    }

    @Test fun bitrateAndFpsCanBeOverridden() {
        assertEquals(120,Profile().targetRate(144f))
        assertEquals(30,Profile(fps=30).targetRate(90f))
        assertEquals(8_000_000,Profile(mbps=8).bitrate(Frame(2160,3840),120))
        assertTrue(Profile().bitrate(Frame(2160,3840),120) <= 80_000_000)
    }
}
