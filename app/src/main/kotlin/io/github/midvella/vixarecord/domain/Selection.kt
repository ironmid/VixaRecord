package io.github.midvella.vixarecord.domain

/** The same decision rules are used with measured capabilities and with test devices. */
data class Encoding(
    val name: String,
    val codec: Codec,
    val hardware: Boolean,
    val size: Frame,
    val fps: Int,
    val bits: Int,
    val guaranteed: Boolean
)

class Selection(val profile: Profile, val refresh: Float, val limited: Boolean) {
    fun edge(hardware: Boolean): Int = when {
        profile.shortEdge != Profile.AUTO_EDGE -> profile.shortEdge
        limited || !hardware -> 720
        else -> 1440
    }

    fun speed(hardware: Boolean, supported: Int, measured: Int?, guaranteed: Int?): Int {
        val request = profile.targetRate(refresh)
        if (profile.fps != 0) return minOf(supported, request)
        val budget = if (limited || !hardware) 30 else 60
        val realistic = guaranteed ?: measured ?: budget
        return minOf(budget, request, supported, realistic.coerceAtLeast(1))
    }

    // Prefer the requested format, then hardware able to sustain a usable frame rate.
    // Compare both codecs before falling back to smaller resolutions or software.
    fun ranked(plans: List<Encoding>): List<Encoding> = plans.sortedWith(
        compareByDescending<Encoding> { it.codec == profile.codec }
            .thenByDescending { it.hardware }
            .thenByDescending { it.fps >= minOf(profile.targetRate(refresh), 30) }
            .thenByDescending { minOf(it.size.width, it.size.height) }
            .thenByDescending { it.fps }
            .thenByDescending { it.guaranteed }
            .thenByDescending { it.codec == Codec.AVC }
    )
}

/** A transient change in insets or the notification shade must not split an MP4. */
fun needsNewSegment(current: Frame, proposed: Frame, display: Frame, fullDisplay: Boolean): Boolean {
    if (current == proposed) return false
    if (fullDisplay && current == display) return false
    val rotated = (current.width > current.height) != (proposed.width > proposed.height)
    if (rotated) return true
    // Allow a genuine change in display shape, e.g. unfolding a device. App-window
    // resizes without a rotation are fitted to the original frame by the compositor.
    if (display != proposed) return false
    val delta = kotlin.math.abs(current.width.toDouble() * proposed.height /
        (current.height.toDouble() * proposed.width) - 1.0)
    return delta > 0.12
}
