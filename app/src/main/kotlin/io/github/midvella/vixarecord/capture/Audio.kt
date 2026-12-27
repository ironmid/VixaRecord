package io.github.midvella.vixarecord.capture

import android.annotation.SuppressLint
import android.media.*
import android.media.projection.MediaProjection
import io.github.midvella.vixarecord.domain.*
import java.nio.ByteOrder

/** Nonblocking PCM reads keep capture, encoding and MP4 writes on one worker. */
private class Input(val reader: AudioRecord) {
    val data = ShortArray(1024)
    var count = 0
    fun collect() {
        if (count == data.size) return
        val received = reader.read(data, count, data.size - count, AudioRecord.READ_NON_BLOCKING)
        check(received >= 0) { "AudioRecord returned $received" }
        count += received
    }
}

class Audio private constructor(val encoder: MediaCodec, private val clock: AudioClock) : AutoCloseable {
    private val sources = mutableListOf<Input>()
    private val samples = ShortArray(1024)
    private var ready = 0

    fun setRunning(active: Boolean) {
        ready = 0
        sources.forEach {
            it.count = 0
            if (active) {
                it.reader.startRecording()
                check(it.reader.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            } else it.reader.stop()
        }
    }

    fun feed(now: Long) {
        repeat(4) {
            if (!feedOne(now)) return
        }
    }

    private fun feedOne(now: Long): Boolean {
        if (ready == 0) {
            sources.forEach { it.collect() }
            if (sources.any { it.count < samples.size }) return false
            val primary = sources.first().data
            if (sources.size == 1) primary.copyInto(samples)
            else for (index in samples.indices) samples[index] = blend(primary[index], sources[1].data[index])
            ready = samples.size
            sources.forEach { it.count = 0 }
        }
        val slot = encoder.dequeueInputBuffer(0)
        if (slot < 0) return false
        val buffer = checkNotNull(encoder.getInputBuffer(slot)).order(ByteOrder.nativeOrder()).asShortBuffer()
        val count = minOf(buffer.remaining(), ready)
        buffer.put(samples, samples.size - ready, count)
        encoder.queueInputBuffer(slot, 0, count * 2, clock.next(count, now), 0)
        ready -= count
        return true
    }

    override fun close() {
        sources.forEach { it.reader.release() }
        encoder.release()
    }

    companion object {
        @SuppressLint("MissingPermission") // Activity and service both check RECORD_AUDIO.
        fun open(profile: Profile, projection: MediaProjection, sound: Sound): Audio {
            val rate = profile.sampleRate
            val pcm = AudioFormat.Builder().setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build()
            val bytes = AudioRecord.getMinBufferSize(rate, pcm.channelMask, pcm.encoding)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, profile.audioKbps * 1000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 4096)
            }
            val capacity = maxOf(bytes * 2, rate / 2)
            val audio = Audio(MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC),
                AudioClock(rate, capacity * 1_000_000L / (2 * rate)))
            try {
                audio.encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                audio.encoder.start()
                fun builder() = AudioRecord.Builder().setAudioFormat(pcm).setBufferSizeInBytes(capacity)
                if (sound.playback) {
                    val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
                    audio.sources += Input(builder().setAudioPlaybackCaptureConfig(config).build())
                }
                if (sound.mic) audio.sources += Input(builder().setAudioSource(MediaRecorder.AudioSource.MIC).build())
                audio.setRunning(true)
                return audio
            } catch (failure: Exception) {
                audio.close()
                throw failure
            }
        }
    }
}
