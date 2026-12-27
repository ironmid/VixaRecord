package io.github.midvella.vixarecord.domain

/** All media timestamps use the same monotonic origin, in microseconds. */
class Timeline(private val origin: Long) {
    private var excluded = 0L
    private var frozen: Long? = null
    val paused get() = frozen != null
    fun elapsed(now: Long) = ((frozen ?: now) - origin - excluded).coerceAtLeast(0L)
    fun pause(now: Long) { if (!paused) frozen = now }
    fun resume(now: Long) {
        frozen?.let { excluded += now - it }
        frozen = null
    }
}

class AudioClock(private val hz: Int, private val retainedUs: Long = 0L) {
    private var samples = 0L
    private var start = 0L
    fun next(count: Int, nowUs: Long): Long {
        val position = samples * 1_000_000 / hz
        val arrival = (nowUs - count * 1_000_000L / hz).coerceAtLeast(0)
        // After a stall, AudioRecord still holds a ring of older PCM. Dating its
        // first sample at the arrival of the newest one would push AAC ahead.
        if (samples == 0L) start = arrival
        else if (arrival > start + position + maxOf(150_000, retainedUs))
            start = arrival - position - retainedUs
        samples += count
        return start + position
    }
}

fun blend(a: Short, b: Short): Short = ((a.toInt() + b.toInt()) * 0.7)
    .toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

/** Prefer the surface timestamp, so encoder latency does not push the picture behind AAC. */
class VideoClock(private val timeline: Timeline) {
    private var relativeBase: Long? = null
    private var previous = -1L

    fun resume() { relativeBase = null }

    fun next(surfaceUs: Long, receivedUs: Long): Long {
        val position = if (surfaceUs in (receivedUs - 5_000_000)..receivedUs) {
            timeline.elapsed(surfaceUs)
        } else {
            // Vendor codecs may instead start their timestamps at zero.
            val offset = relativeBase ?: (surfaceUs - if (previous < 0) 0 else timeline.elapsed(receivedUs))
                .also { relativeBase = it }
            surfaceUs - offset
        }
        // Stretch the first frame back to zero instead of inserting a black lead-in.
        previous = if (previous < 0) 0 else maxOf(previous + 1, position)
        return previous
    }
}
