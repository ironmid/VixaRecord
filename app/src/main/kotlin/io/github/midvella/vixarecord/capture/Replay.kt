package io.github.midvella.vixarecord.capture

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import io.github.midvella.vixarecord.domain.DiskBudget
import io.github.midvella.vixarecord.domain.Sample
import io.github.midvella.vixarecord.storage.Clips
import java.nio.ByteBuffer

/** Same primary external volume as Clips. No scan of the library or file sizes. */
class RecordingSpace(reserveMb: Int) {
    private val budget = DiskBudget(reserveMb)
    @Suppress("DEPRECATION")
    private fun free() = StatFs(Environment.getExternalStorageDirectory().path).availableBytes

    fun check(bytes: Int = 0) {
        val allowed = during(Problem.WRITE) {
            budget.allow(bytes, SystemClock.elapsedRealtime(), ::free)
        }
        if (!allowed) throw CaptureFailure(Problem.RESERVE)
    }
}

class ReplayClip(private val formats: List<MediaFormat>, private val samples: List<Sample>) {
    fun save(context: Context, pattern: String, reserveMb: Int): Uri {
        val clips = Clips(context)
        val space = RecordingSpace(reserveMb)
        val total = samples.sumOf { it.data.size }
        RecordingSpace(reserveMb).check(total)
        val uri = during(Problem.OPEN_FILE) { clips.create(pattern) }
        try {
            val muxer = during(Problem.OPEN_FILE) {
                checkNotNull(context.contentResolver.openFileDescriptor(uri, "rw")).use {
                    MediaMuxer(it.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                }
            }
            try {
                during(Problem.WRITE) {
                    val used = samples.mapTo(mutableSetOf()) { it.track }
                    val tracks = formats.mapIndexed { i, format ->
                        if (i in used) muxer.addTrack(format) else -1
                    }
                    val info = MediaCodec.BufferInfo()
                    val start = samples.first().pts
                    muxer.start()
                    for (sample in samples) {
                        space.check(sample.data.size)
                        info.set(0, sample.data.size, sample.pts - start,
                            if (sample.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                        muxer.writeSampleData(tracks[sample.track], ByteBuffer.wrap(sample.data), info)
                    }
                }
                during(Problem.FINALIZE) { muxer.stop() }
            } finally {
                runCatching { muxer.release() }
            }
            during(Problem.PUBLISH) { clips.publish(uri) }
            return uri
        } catch (e: Exception) {
            clips.delete(uri)
            throw e
        }
    }
}
