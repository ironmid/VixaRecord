package io.github.midvella.vixarecord.capture

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.VideoCapabilities.PerformancePoint
import android.media.MediaCodecList
import android.media.MediaFormat
import android.util.Log
import android.view.Surface
import io.github.midvella.vixarecord.domain.*

private val Codec.mime: String
    get() = when (this) {
        Codec.HEVC -> MediaFormat.MIMETYPE_VIDEO_HEVC
        Codec.AVC -> MediaFormat.MIMETYPE_VIDEO_AVC
        Codec.AUTO -> error("Resolve automatic codec before opening an encoder")
    }

class Picture(
    val encoder: MediaCodec,
    val surface: Surface,
    val encoding: Encoding
) : AutoCloseable {
    override fun close() {
        try { surface.release() } finally { encoder.release() }
    }

    companion object {
        private fun choices(info: MediaCodecInfo, codec: Codec, selection: Selection, goal: Frame): List<Encoding> {
            val caps = info.getCapabilitiesForType(codec.mime)
            if (CodecCapabilities.COLOR_FormatSurface !in caps.colorFormats) return emptyList()
            val video = caps.videoCapabilities ?: return emptyList()
            val hardware = info.isHardwareAccelerated
            val profile = selection.profile.copy(codec = codec)
            val results = mutableListOf<Encoding>()
            val points = runCatching { video.supportedPerformancePoints }.getOrNull()
            val candidates = goal.candidates(selection.edge(hardware),
                maxOf(2, video.widthAlignment), maxOf(2, video.heightAlignment))
            for (size in candidates) {
                if (results.lastOrNull()?.let { size.width > it.size.width * 0.85 } == true) continue
                val (width, height) = size
                if (!video.isSizeSupported(width, height)) continue
                val range = runCatching { video.getSupportedFrameRatesFor(width, height) }.getOrNull() ?: continue
                val measured = runCatching { video.getAchievableFrameRatesFor(width, height)?.upper?.toInt() }
                    .getOrNull()?.takeIf { it > 0 }
                val guaranteed = if (points.isNullOrEmpty()) null else listOf(60, 30, 24).firstOrNull { rate ->
                    points.any { it.covers(PerformancePoint(width, height, rate)) }
                }
                val fps = selection.speed(hardware, range.upper.toInt(), measured, guaranteed)
                if (fps < 1 || !video.areSizeAndRateSupported(width, height, fps.toDouble())) continue
                val bits = video.bitrateRange.clamp(profile.bitrate(size, fps))
                results += Encoding(info.name, codec, hardware, size, fps, bits, (guaranteed ?: 0) >= fps)
                if (results.size >= 5) break
            }
            return results
        }

        private fun configure(plan: Encoding, basic: Boolean, cfr: Boolean, replay: Boolean): Picture {
            val format = MediaFormat.createVideoFormat(plan.codec.mime, plan.size.width, plan.size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, plan.bits)
                setInteger(MediaFormat.KEY_FRAME_RATE, plan.fps)
                // Software CFR reuses independently decodable images on still screens.
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, when {
                    cfr && !plan.hardware -> 0
                    replay -> 1
                    else -> 2
                })
                if (!basic && cfr && !plan.hardware)
                    setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, plan.fps.toFloat())
                if (!basic && !cfr) {
                    setFloat(MediaFormat.KEY_MAX_FPS_TO_ENCODER, plan.fps.toFloat())
                    setLong(MediaFormat.KEY_REPEAT_PREVIOUS_FRAME_AFTER, 250_000)
                }
                if (!basic) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            val encoder = MediaCodec.createByCodecName(plan.name)
            var surface: Surface? = null
            try {
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                surface = encoder.createInputSurface()
                encoder.start()
                return Picture(encoder, surface, plan)
            } catch (failure: Exception) {
                runCatching { surface?.release() }
                runCatching { encoder.release() }
                throw failure
            }
        }

        fun plans(selection: Selection, source: Frame): List<Encoding> {
            val profile = selection.profile
            val goal = source.oriented(profile.direction)
            val options = mutableListOf<Encoding>()
            for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
                if (!info.isEncoder || info.isAlias) continue
                for (codec in listOf(Codec.AVC, Codec.HEVC)) {
                    if (codec.mime !in info.supportedTypes) continue
                    try {
                        options += choices(info, codec, selection, goal)
                    } catch (e: Exception) {
                        Log.w("VixaRecord", "Ignoring invalid capabilities from ${info.name}", e)
                    }
                }
            }
            return selection.ranked(options)
        }

        fun open(selection: Selection, source: Frame, avoid: String?, replay: Boolean): Picture {
            val profile = selection.profile
            var last: Exception? = null
            val plans = plans(selection, source).sortedBy { it.name == avoid }
            for (plan in plans) {
                // Retry without optional keys and reduce throughput before changing resolution.
                for (basic in listOf(false, true)) {
                    val candidate = if (basic) {
                        val rate = minOf(plan.fps, 30)
                        val bits = if (profile.mbps == 0) minOf(plan.bits, profile.copy(codec = plan.codec)
                            .bitrate(plan.size, rate)) else plan.bits
                        plan.copy(fps = rate, bits = bits)
                    } else plan
                    try {
                        return configure(candidate, basic, profile.cfr, replay)
                    } catch (e: Exception) {
                        last = e
                        Log.w("VixaRecord", "Rejected $candidate (basic=$basic)", e)
                    }
                }
            }
            throw IllegalStateException("No usable encoder for $source", last)
        }
    }
}
