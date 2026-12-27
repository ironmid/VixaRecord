package io.github.midvella.vixarecord.domain

/** Encoded, immutable payload. Track zero is always video. */
data class Sample(val track: Int, val pts: Long, val key: Boolean, val data: ByteArray)

class ReplayWindow(seconds: Int, private val byteLimit: Long) {
    private val span = seconds * 1_000_000L
    private val samples = ArrayDeque<Sample>()
    private val sync = ArrayDeque<Long>()
    private var latest = 0L
    var bytes = 0L
        private set

    init { require(seconds > 0 && byteLimit > 0) }

    fun add(sample: Sample) {
        latest = maxOf(latest, sample.pts)
        if (sample.track == 0 && sample.key) sync.addLast(sample.pts)
        if (sync.isEmpty() || sample.pts < sync.first()) return
        samples.addLast(sample)
        bytes += sample.data.size
        // A P-frame cannot be decoded if its reference pictures were evicted.
        while (samples.isNotEmpty() && (sync.isEmpty() || sync.first() < latest - span ||
                bytes > byteLimit || samples.first().pts < sync.first() ||
                samples.first().track != 0 || !samples.first().key)) {
            val old = samples.removeFirst()
            bytes -= old.data.size
            if (old.track == 0 && old.key) sync.removeFirst()
        }
    }

    // Only the list is copied. A single export may hold immutable payloads during rollover.
    fun snapshot(nowUs: Long): List<Sample> {
        val start = sync.firstOrNull { it >= maxOf(nowUs, latest) - span } ?: return emptyList()
        return samples.dropWhile { it.track != 0 || !it.key || it.pts < start }
            .filter { it.pts >= start }
    }

    companion object {
        fun budget(heap: Long) = minOf(128L * 1024 * 1024, heap / 4)
    }
}
