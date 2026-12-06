package com.example.media

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Hardware-accelerated (with Software fallback) H.264 MediaCodec decoder
 * tuned for low-latency Android Auto projection on Geely Monjaro 12.3" screens.
 */
class H264VideoDecoder(
    private val width: Int,
    private val height: Int,
    private val preferSoftware: Boolean,
    private val onLog: (String) -> Unit,
    private val onMetricsUpdate: (fps: Float, totalFrames: Long, bitrateKbps: Int) -> Unit
) {
    private var codec: MediaCodec? = null
    private var currentSurface: Surface? = null
    private var cachedSpsPps: ByteArray? = null
    private val running = AtomicBoolean(false)
    private val lock = Any()

    private val totalFrames = AtomicLong(0L)
    private var windowStartMs = System.currentTimeMillis()
    private var windowFrames = 0
    private var windowBytes = 0L

    fun attachSurface(surface: Surface?) {
        synchronized(lock) {
            if (currentSurface === surface) return
            releaseCodecLocked()
            currentSurface = surface
            if (surface != null && surface.isValid) {
                initCodecLocked(surface)
                cachedSpsPps?.let { csd ->
                    queuePacketLocked(csd, 0L, MediaCodec.BUFFER_FLAG_CODEC_CONFIG)
                }
            }
        }
    }

    fun feedNalPacket(data: ByteArray, presentationTimeUs: Long) {
        if (data.isEmpty()) return
        synchronized(lock) {
            if (isCodecConfigNal(data)) {
                cachedSpsPps = data.copyOf()
            }
            windowBytes += data.size
            if (codec == null) {
                val surface = currentSurface
                if (surface != null && surface.isValid) {
                    initCodecLocked(surface)
                } else {
                    return
                }
            }
            val flags = if (isCodecConfigNal(data)) MediaCodec.BUFFER_FLAG_CODEC_CONFIG else 0
            queuePacketLocked(data, presentationTimeUs, flags)
            drainOutputLocked()
        }
    }

    private fun initCodecLocked(surface: Surface) {
        try {
            val codecName = selectAvcDecoderName(preferSoftware)
            val created = if (codecName != null) {
                onLog("VIDEO: Initializing H.264 decoder ($codecName) ${width}x${height}")
                MediaCodec.createByCodecName(codecName)
            } else {
                onLog("VIDEO: Initializing default AVC decoder ${width}x${height}")
                MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            }

            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, width * height)
            // Low-latency hint where supported on Snapdragon 8155 / Android 11+
            runCatching { format.setInteger("low-latency", 1) }

            created.configure(format, surface, null, 0)
            created.start()
            codec = created
            running.set(true)
            windowStartMs = System.currentTimeMillis()
            windowFrames = 0
            windowBytes = 0L
        } catch (e: Exception) {
            onLog("VIDEO: Decoder init error (${e.message}), trying fallback")
            runCatching {
                val fallback = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
                fallback.configure(format, surface, null, 0)
                fallback.start()
                codec = fallback
                running.set(true)
            }.onFailure { fallbackErr ->
                onLog("VIDEO: Fallback decoder failed: ${fallbackErr.message}")
            }
        }
    }

    private fun queuePacketLocked(data: ByteArray, ptsUs: Long, flags: Int) {
        val c = codec ?: return
        try {
            val inputIndex = c.dequeueInputBuffer(8_000L)
            if (inputIndex >= 0) {
                val inputBuf = c.getInputBuffer(inputIndex) ?: return
                inputBuf.clear()
                val copyLen = data.size.coerceAtMost(inputBuf.capacity())
                inputBuf.put(data, 0, copyLen)
                c.queueInputBuffer(inputIndex, 0, copyLen, ptsUs, flags)
            }
        } catch (e: Exception) {
            onLog("VIDEO: Queue buffer error (${e.message})")
        }
    }

    private fun drainOutputLocked() {
        val c = codec ?: return
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val outIndex = c.dequeueOutputBuffer(info, 0L)
                if (outIndex >= 0) {
                    c.releaseOutputBuffer(outIndex, true)
                    val total = totalFrames.incrementAndGet()
                    windowFrames++
                    val now = System.currentTimeMillis()
                    val elapsed = now - windowStartMs
                    if (elapsed >= 1000L) {
                        val fps = (windowFrames * 1000f) / elapsed.coerceAtLeast(1L)
                        val kbps = ((windowBytes * 8L) / elapsed.coerceAtLeast(1L)).toInt()
                        onMetricsUpdate(fps, total, kbps)
                        windowStartMs = now
                        windowFrames = 0
                        windowBytes = 0L
                    }
                } else {
                    break
                }
            }
        } catch (_: Exception) {
            // Surface may have been destroyed mid-frame
        }
    }

    private fun isCodecConfigNal(data: ByteArray): Boolean {
        if (data.size < 5) return false
        val nalByte = when {
            data[0] == 0.toByte() && data[1] == 0.toByte() && data[2] == 0.toByte() && data[3] == 1.toByte() ->
                data[4].toInt() and 0x1F
            data[0] == 0.toByte() && data[1] == 0.toByte() && data[2] == 1.toByte() ->
                data[3].toInt() and 0x1F
            else -> return false
        }
        return nalByte == 7 || nalByte == 8 // SPS (7) or PPS (8)
    }

    fun release() {
        synchronized(lock) {
            releaseCodecLocked()
            currentSurface = null
            cachedSpsPps = null
        }
    }

    private fun releaseCodecLocked() {
        running.set(false)
        codec?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        codec = null
    }

    companion object {
        fun selectAvcDecoderName(preferSoftware: Boolean): String? {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            var hwCandidate: String? = null
            var swCandidate: String? = null
            for (info in list.codecInfos) {
                if (info.isEncoder) continue
                if (!info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) {
                    continue
                }
                val lower = info.name.lowercase()
                val isSw = lower.startsWith("omx.google.") || lower.startsWith("c2.android.") || lower.contains(".sw.")
                if (isSw && swCandidate == null) {
                    swCandidate = info.name
                } else if (!isSw && hwCandidate == null) {
                    hwCandidate = info.name
                }
            }
            return if (preferSoftware) (swCandidate ?: hwCandidate) else (hwCandidate ?: swCandidate)
        }
    }
}
