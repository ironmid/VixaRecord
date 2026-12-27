package io.github.midvella.vixarecord.domain

import kotlin.math.roundToInt

enum class Sound(val playback: Boolean, val mic: Boolean) {
    SILENT(false, false), DEVICE(true, false), VOICE(false, true),
    MIX(true, true), SEPARATE(true, true)
}

enum class Codec(val label: String) { AUTO(""), AVC("H.264"), HEVC("H.265") }

enum class Direction { FOLLOW, UPRIGHT, WIDE }

data class Profile(
    val sound: Sound = Sound.SILENT,
    val sampleRate: Int = 0,
    val audioKbps: Int = 0,
    val codec: Codec = Codec.AUTO,
    val shortEdge: Int = AUTO_EDGE,
    val fps: Int = 0,
    val mbps: Int = 0,
    val direction: Direction = Direction.FOLLOW,
    val delay: Int = 3,
    val lockStop: Boolean = false,
    val pattern: String = "yyyy-MM-dd",
    val limitMinutes: Int = 0,
    val cfr: Boolean = false,
) {
    fun targetRate(refresh: Float) = if (fps == 0) refresh.roundToInt().coerceIn(24, 120) else fps
    fun automatic() = copy(codec = Codec.AUTO, shortEdge = AUTO_EDGE, fps = 0, mbps = 0,
        sampleRate = 0, audioKbps = 0)
    fun audioDefaults(nativeRate: Int?, limited: Boolean) = copy(
        sampleRate = if (sampleRate != 0) sampleRate else if (nativeRate == 44100) 44100 else 48000,
        audioKbps = if (audioKbps != 0) audioKbps else if (limited) 96 else 128
    )

    fun bitrate(size: Frame, speed: Int): Int = if (mbps > 0) mbps * 1_000_000 else
        (size.width.toDouble() * size.height * speed * (if (codec == Codec.HEVC) 0.066 else 0.095))
            .roundToInt().coerceIn(1_500_000, 80_000_000)

    companion object {
        const val AUTO_EDGE = -1
        val resolutions = listOf(AUTO_EDGE, 0, 2160, 1440, 1080, 720, 480)
        val speeds = listOf(0, 120, 90, 60, 30, 24)
        val bitrates = listOf(0, 4, 8, 16, 24, 30, 40, 60)
        val audioRates = listOf(0, 64, 128, 192, 256)
        val samples = listOf(48_000, 44_100)
        val sampleOptions = listOf(0) + samples
        val delays = listOf(0, 3, 5, 10)
        val limits = listOf(0, 1, 5, 10, 15, 30, 60)
        val patterns = listOf("yyyy-MM-dd", "dd-MM-yyyy", "MM-dd-yyyy", "yyyy-dd-MM")
    }
}

data class Frame(val width: Int, val height: Int) {
    init { require(width > 0 && height > 0) }
    private val short get() = minOf(width, height)
    private val long get() = maxOf(width, height)

    fun oriented(direction: Direction): Frame = when (direction) {
        Direction.FOLLOW -> this
        Direction.UPRIGHT -> Frame(short, long)
        Direction.WIDE -> Frame(long, short)
    }

    // Cap the shorter edge. Derive the other from the same scale, never a TV preset.
    fun fit(cap: Int, alignX: Int = 2, alignY: Int = 2): Frame {
        val scale = if (cap in 1 until short) cap.toDouble() / short else 1.0
        fun aligned(edge: Int, step: Int): Int {
            require(edge >= step && step > 0)
            return (edge * scale / step).roundToInt().coerceIn(1, edge / step) * step
        }
        val nearest = Frame(aligned(width, alignX), aligned(height, alignY))
        // Prefer an exact ratio when a codec-aligned multiple is within 2% of the target.
        val divisor = gcd(width, height)
        val x = width / divisor
        val y = height / divisor
        val sx = alignX / gcd(x, alignX)
        val sy = alignY / gcd(y, alignY)
        val step = sx / gcd(sx, sy) * sy
        val factor = (divisor * scale + 1e-8).toInt() / step * step
        if (factor >= divisor * scale * 0.98) return Frame(x * factor, y * factor)
        return nearest
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    fun candidates(cap: Int, alignX: Int, alignY: Int): Sequence<Frame> = sequence {
        val ceiling = if (cap > 0) minOf(cap, short) else short
        yield(fit(ceiling, alignX, alignY))
        // Try nearby sizes before dropping to a lower quality tier.
        for (percent in 98 downTo 10 step 2) {
            val next = ceiling * percent / 100
            if (next < 240) break
            yield(fit(next, alignX, alignY))
        }
    }.distinct()

    override fun toString() = "$width × $height"
}
