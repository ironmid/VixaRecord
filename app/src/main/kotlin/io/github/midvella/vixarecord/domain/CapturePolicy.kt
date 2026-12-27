package io.github.midvella.vixarecord.domain

/** Session controls stay independent of presets, in particular the user's storage reserve. */
data class Controls(
    val replaySeconds: Int = 0,
    val reserveMb: Int = 500,
    val bubbleOpacity: Int = 0,
    val quiet: Boolean = false
) {
    companion object {
        val windows = listOf(0, 15, 30)
        val reserves = listOf(500, 750, 1000, 2000, 5000, 10000)
        val opacities = listOf(0, 40, 65, 90)
    }
}

val Sound.inputs: List<Sound> get() = when (this) {
    Sound.SILENT -> emptyList()
    Sound.SEPARATE -> listOf(Sound.DEVICE, Sound.VOICE)
    else -> listOf(this)
}

fun Profile.bytesPerSecond(videoBits: Int): Long =
    (videoBits.toLong() + sound.inputs.size * audioKbps * 1000L) / 8

fun Selection.estimatePerMinute(screen: Frame, plan: Encoding? = null): Long {
    val p = profile.audioDefaults(null, limited)
    val fallback = p.copy(codec = if (p.codec == Codec.AUTO) Codec.AVC else p.codec)
    val bits = plan?.bits ?: fallback.bitrate(screen.fit(edge(true)), speed(true, 120, null, null))
    return (p.bytesPerSecond(bits) * 60 + 500_000) / 1_000_000
}

/** Account for bytes between statfs checks, the MP4 index and in-flight buffers. */
class DiskBudget(reserveMb: Int) {
    private val floor = reserveMb.coerceAtLeast(500) * 1_000_000L
    private var remaining = 0L
    private var nextCheck = 0L
    private var packets = 0L

    fun allow(bytes: Int, nowMs: Long, available: () -> Long): Boolean {
        require(bytes >= 0)
        val overhead = 16_000_000L + 48 * packets
        if (nowMs >= nextCheck || remaining < bytes + overhead) {
            remaining = available() - floor
            nextCheck = nowMs + 2000
        }
        if (remaining < bytes + overhead) return false
        remaining -= bytes
        packets++
        return true
    }
}

/** Exact rational timing, even at 30 / 60 fps where a microsecond interval is fractional. */
class Cadence(private val fps: Int) {
    init { require(fps in 1..120) }
    var frames = 0L
        private set
    val nextUs get() = frames * 1_000_000L / fps
    fun frame(): Long = nextUs.also { frames++ }
}
