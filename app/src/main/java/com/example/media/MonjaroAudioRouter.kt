package com.example.media

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.example.model.AudioRoutingMode
import com.example.protocol.AapChannels
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Dual-mode audio router for Geely Monjaro 2025:
 * - CAR_BLUETOOTH (default): Keeps Monjaro's factory Bluetooth A2DP/HFP undisturbed.
 * - DIRECT_PCM: Plays AAP Media (48kHz stereo), Guidance & System (16kHz mono) via AudioTrack,
 *   and captures 16kHz mono microphone audio for Google Assistant when triggered.
 */
class MonjaroAudioRouter(
    initialMode: AudioRoutingMode,
    private val onLog: (String) -> Unit
) {
    @Volatile
    var mode: AudioRoutingMode = initialMode
        private set

    private var mediaTrack: AudioTrack? = null
    private var guidanceTrack: AudioTrack? = null
    private var systemTrack: AudioTrack? = null

    private val micRunning = AtomicBoolean(false)
    private var micRecord: AudioRecord? = null

    fun setRoutingMode(newMode: AudioRoutingMode) {
        if (mode == newMode) return
        mode = newMode
        if (newMode == AudioRoutingMode.CAR_BLUETOOTH) {
            releaseTracks()
            stopMicrophone()
            onLog("AUDIO: Switched to Car Bluetooth Pass-Through (Monjaro native audio)")
        } else {
            onLog("AUDIO: Switched to Direct App PCM AudioTrack mode")
        }
    }

    fun writePcm(channelId: Int, pcmBytes: ByteArray) {
        if (mode != AudioRoutingMode.DIRECT_PCM || pcmBytes.isEmpty()) return
        val track = when (channelId) {
            AapChannels.AUDIO_MEDIA -> ensureTrack(mediaTrack, 48000, true, AudioAttributes.USAGE_MEDIA).also {
                mediaTrack = it
            }
            AapChannels.AUDIO_GUIDANCE -> ensureTrack(
                guidanceTrack,
                16000,
                false,
                AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
            ).also {
                guidanceTrack = it
            }
            else -> ensureTrack(systemTrack, 16000, false, AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).also {
                systemTrack = it
            }
        }
        runCatching {
            track?.write(pcmBytes, 0, pcmBytes.size, AudioTrack.WRITE_NON_BLOCKING)
        }
    }

    @SuppressLint("MissingPermission")
    fun startMicrophone(onPcmChunk: (ByteArray) -> Unit) {
        if (mode != AudioRoutingMode.DIRECT_PCM) return
        if (!micRunning.compareAndSet(false, true)) return

        val minBuf = AudioRecord.getMinBufferSize(
            16000,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(2048)

        try {
            val recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                micRunning.set(false)
                recorder.release()
                onLog("AUDIO: Microphone unavailable (check RECORD_AUDIO permission)")
                return
            }
            micRecord = recorder
            recorder.startRecording()
            onLog("AUDIO: Microphone capture started (16kHz PCM)")
            Thread({
                val buf = ByteArray(1024)
                while (micRunning.get()) {
                    val read = try {
                        recorder.read(buf, 0, buf.size)
                    } catch (_: Exception) {
                        -1
                    }
                    if (read > 0) {
                        onPcmChunk(buf.copyOf(read))
                    } else if (read < 0) {
                        break
                    }
                }
            }, "MonjaroMicCapture").start()
        } catch (se: SecurityException) {
            micRunning.set(false)
            onLog("AUDIO: RECORD_AUDIO permission required for direct app microphone")
        } catch (e: Exception) {
            micRunning.set(false)
            onLog("AUDIO: Mic start error (${e.message})")
        }
    }

    fun stopMicrophone() {
        micRunning.set(false)
        micRecord?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        micRecord = null
    }

    private fun ensureTrack(
        existing: AudioTrack?,
        sampleRate: Int,
        stereo: Boolean,
        usage: Int
    ): AudioTrack? {
        if (existing != null && existing.state == AudioTrack.STATE_INITIALIZED) {
            if (existing.playState != AudioTrack.PLAYSTATE_PLAYING) {
                runCatching { existing.play() }
            }
            return existing
        }
        return try {
            val chMask = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
            val minBuf = AudioTrack.getMinBufferSize(sampleRate, chMask, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(4096)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(usage)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(chMask)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.play()
            track
        } catch (e: Exception) {
            onLog("AUDIO: AudioTrack init failed (${e.message})")
            null
        }
    }

    private fun releaseTracks() {
        listOf(mediaTrack, guidanceTrack, systemTrack).forEach { track ->
            track?.let {
                runCatching { it.stop() }
                runCatching { it.release() }
            }
        }
        mediaTrack = null
        guidanceTrack = null
        systemTrack = null
    }

    fun release() {
        stopMicrophone()
        releaseTracks()
    }
}
