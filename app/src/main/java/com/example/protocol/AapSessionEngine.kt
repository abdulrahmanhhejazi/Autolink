package com.example.protocol

import android.view.Surface
import com.example.media.H264VideoDecoder
import com.example.media.MonjaroAudioRouter
import com.example.model.AudioRoutingMode
import com.example.model.LogSeverity
import com.example.model.NightModePolicy
import com.example.model.ReceiverConfig
import com.example.model.SessionTelemetry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Calendar
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full Android Auto Protocol (AAP) Head Unit Session Engine.
 * Drives Version Negotiation -> TLS Handshake -> Service Discovery ->
 * Video H.264 Decoding, Multi-Touch/Steering Key Input, Sensor Sync, and Audio Routing.
 */
class AapSessionEngine(
    private val transport: AapTransport,
    private val config: ReceiverConfig,
    private val scope: CoroutineScope,
    private val onStageChange: (stageAr: String, stageEn: String) -> Unit,
    private val onConnected: (SessionTelemetry) -> Unit,
    private val onTelemetryUpdate: (SessionTelemetry) -> Unit,
    private val onSessionClosed: (reasonAr: String, reasonEn: String, detail: String) -> Unit,
    private val onLog: (layer: String, severity: LogSeverity, message: String) -> Unit
) {
    private val framer = AapFramer()
    private val tlsEngine = AapTlsEngine()
    private val active = AtomicBoolean(true)

    private val videoWidth = config.resolutionPreset.width
    private val videoHeight = config.resolutionPreset.height
    private var videoSessionId = 0
    private var lastPingSentMs = 0L
    private var currentLatencyMs = 0
    private var isNightMode = resolveInitialNightMode(config.nightModePolicy)

    @Volatile
    private var currentTelemetry = SessionTelemetry(
        transport = transport.kind,
        peerEndpoint = transport.peerDescription,
        videoWidth = videoWidth,
        videoHeight = videoHeight,
        audioRoute = config.audioMode,
        isNightModeActive = isNightMode,
        connectedSinceMs = System.currentTimeMillis()
    )

    private val videoDecoder = H264VideoDecoder(
        width = videoWidth,
        height = videoHeight,
        preferSoftware = config.useSoftwareDecoder,
        onLog = { msg -> onLog("VIDEO", LogSeverity.INFO, msg) },
        onMetricsUpdate = { fps, frames, kbps ->
            currentTelemetry = currentTelemetry.copy(
                fps = fps,
                decodedFrames = frames,
                bitrateKbps = kbps,
                latencyMs = currentLatencyMs
            )
            onTelemetryUpdate(currentTelemetry)
        }
    )

    private val audioRouter = MonjaroAudioRouter(
        initialMode = config.audioMode,
        onLog = { msg -> onLog("AUDIO", LogSeverity.INFO, msg) }
    )

    private var sessionJob: Job? = null
    private var pingJob: Job? = null
    private var handshakeTimeoutJob: Job? = null

    fun attachSurface(surface: Surface?) {
        videoDecoder.attachSurface(surface)
    }

    fun start() {
        handshakeTimeoutJob = scope.launch(Dispatchers.IO) {
            delay(12_000L)
            if (active.get() && !tlsEngine.isHandshakeComplete) {
                onLog("AAP", LogSeverity.WARN, "Handshake timed out after 12s — resetting listener")
                transport.close()
            }
        }
        sessionJob = scope.launch(Dispatchers.IO) {
            try {
                runSessionLoop()
            } catch (e: Exception) {
                if (active.get()) {
                    onLog("AAP", LogSeverity.ERROR, "Session error: ${e.message}")
                    onSessionClosed(
                        "انقطع الاتصال مع الجوال",
                        "Phone session disconnected",
                        e.message ?: "Transport EOF"
                    )
                }
            } finally {
                cleanup()
            }
        }
    }

    private suspend fun runSessionLoop() {
        // Stage 1: AAP Version Negotiation (0x0001 -> 0x0002)
        onStageChange("مصافحة إصدار Android Auto...", "Negotiating AAP version...")
        onLog("AAP", LogSeverity.INFO, "Sending VERSION_REQUEST (1.6) to ${transport.peerDescription}")
        sendRawFrame(AapChannels.CONTROL, AapMessageCodec.buildVersionRequest(1, 6), encrypted = false)

        val versionMsg = framer.readNextMessage(transport::readExact)
            ?: throw IllegalStateException("No VERSION_RESPONSE received from phone")
        val (verId, verBody) = AapMessageCodec.extractMessageId(versionMsg.payload)
        if (verId != AapControlMsg.VERSION_RESPONSE) {
            throw IllegalStateException("Unexpected control message 0x${verId.toString(16)} during version check")
        }
        val major = if (verBody.size >= 2) ((verBody[0].toInt() and 0xFF) shl 8) or (verBody[1].toInt() and 0xFF) else 1
        val minor = if (verBody.size >= 4) ((verBody[2].toInt() and 0xFF) shl 8) or (verBody[3].toInt() and 0xFF) else 6
        onLog("AAP", LogSeverity.SUCCESS, "VERSION_RESPONSE OK (v$major.$minor)")

        // Stage 2: TLS/SSL Handshake (0x0003 -> 0x0004)
        onStageChange("تأمين القناة المشفرة TLS...", "Establishing TLS secure channel...")
        val clientHello = tlsEngine.beginHandshake()
        if (clientHello.isNotEmpty()) {
            sendRawFrame(
                AapChannels.CONTROL,
                AapMessageCodec.wrapWithMessageId(AapControlMsg.SSL_HANDSHAKE, clientHello),
                encrypted = false
            )
            onLog("TLS", LogSeverity.INFO, "Sent TLS ClientHello (${clientHello.size} bytes)")
        }

        while (active.get() && !tlsEngine.isHandshakeComplete) {
            val sslFrame = framer.readNextMessage(transport::readExact)
                ?: throw IllegalStateException("Connection closed during TLS handshake")
            val (msgId, body) = AapMessageCodec.extractMessageId(sslFrame.payload)
            if (msgId == AapControlMsg.SSL_HANDSHAKE) {
                val reply = tlsEngine.processHandshakeInput(body)
                if (reply.isNotEmpty()) {
                    sendRawFrame(
                        AapChannels.CONTROL,
                        AapMessageCodec.wrapWithMessageId(AapControlMsg.SSL_HANDSHAKE, reply),
                        encrypted = false
                    )
                }
            } else {
                onLog("TLS", LogSeverity.WARN, "Non-TLS frame 0x${msgId.toString(16)} during handshake")
            }
        }

        if (!tlsEngine.isHandshakeComplete) {
            throw IllegalStateException("TLS handshake did not complete")
        }
        handshakeTimeoutJob?.cancel()
        sendRawFrame(AapChannels.CONTROL, AapMessageCodec.buildAuthComplete(true), encrypted = false)
        onLog("TLS", LogSeverity.SUCCESS, "TLS channel secured — AUTH_COMPLETE sent")

        // Stage 3: Active Encrypted AAP Multiplexer
        onStageChange("اكتشاف خدمات شاشة مونجارو...", "Running Service Discovery...")
        currentTelemetry = currentTelemetry.copy(connectedSinceMs = System.currentTimeMillis())
        onConnected(currentTelemetry)
        startHeartbeatLoop()

        while (active.get()) {
            val msg = framer.readNextMessage(
                readExact = transport::readExact,
                decryptFn = tlsEngine::decrypt
            ) ?: break
            dispatchMessage(msg)
        }

        if (active.get()) {
            onSessionClosed("تم إنهاء جلسة Android Auto", "Android Auto session ended", "Peer closed stream")
        }
    }

    private fun dispatchMessage(msg: AapMessage) {
        val (msgId, body) = AapMessageCodec.extractMessageId(msg.payload)
        when (msg.channelId) {
            AapChannels.CONTROL -> handleControlMessage(msgId, body)
            AapChannels.SENSOR -> handleSensorMessage(msgId, body)
            AapChannels.INPUT -> handleInputMessage(msgId)
            AapChannels.VIDEO -> handleVideoMessage(msgId, body)
            AapChannels.AUDIO_MEDIA,
            AapChannels.AUDIO_GUIDANCE,
            AapChannels.AUDIO_SYSTEM -> handleAudioMessage(msg.channelId, msgId, body)
            AapChannels.MICROPHONE -> handleMicrophoneMessage(msgId, body)
            else -> {
                if (msgId == AapControlMsg.CHANNEL_OPEN_REQUEST) {
                    sendEncryptedFrame(msg.channelId, AapMessageCodec.buildChannelOpenResponse(true), isControl = true)
                }
            }
        }
    }

    private fun handleControlMessage(msgId: Int, body: ByteArray) {
        when (msgId) {
            AapControlMsg.SERVICE_DISCOVERY_REQUEST -> {
                onLog("AAP", LogSeverity.INFO, "Received SERVICE_DISCOVERY_REQUEST — advertising Geely Monjaro 2025")
                val response = AapMessageCodec.buildServiceDiscoveryResponse(config)
                sendEncryptedFrame(AapChannels.CONTROL, response, isControl = false)
            }
            AapControlMsg.PING_REQUEST -> {
                val ts = AapMessageCodec.parseFirstVarint(body, 1) ?: System.currentTimeMillis()
                sendEncryptedFrame(AapChannels.CONTROL, AapMessageCodec.buildPingResponse(ts), isControl = false)
            }
            AapControlMsg.PING_RESPONSE -> {
                if (lastPingSentMs > 0L) {
                    currentLatencyMs = (System.currentTimeMillis() - lastPingSentMs).toInt().coerceIn(1, 999)
                    currentTelemetry = currentTelemetry.copy(latencyMs = currentLatencyMs)
                    onTelemetryUpdate(currentTelemetry)
                }
            }
            AapControlMsg.AUDIO_FOCUS_REQUEST -> {
                sendEncryptedFrame(AapChannels.CONTROL, AapMessageCodec.buildAudioFocusNotification(1), isControl = false)
            }
            AapControlMsg.NAV_FOCUS_REQUEST -> {
                sendEncryptedFrame(AapChannels.CONTROL, AapMessageCodec.buildNavFocusResponse(2), isControl = false)
            }
            AapControlMsg.BYEBYE_REQUEST -> {
                onLog("AAP", LogSeverity.INFO, "Phone sent BYEBYE_REQUEST")
                sendEncryptedFrame(AapChannels.CONTROL, AapMessageCodec.buildByeByeResponse(), isControl = false)
                active.set(false)
            }
        }
    }

    private fun handleSensorMessage(msgId: Int, body: ByteArray) {
        when (msgId) {
            AapControlMsg.CHANNEL_OPEN_REQUEST -> {
                sendEncryptedFrame(AapChannels.SENSOR, AapMessageCodec.buildChannelOpenResponse(true), isControl = true)
                onLog("AAP", LogSeverity.SUCCESS, "Sensor channel opened")
            }
            AapSensorMsg.SENSOR_START_REQUEST -> {
                val sensorType = AapMessageCodec.parseFirstVarint(body, 1)?.toInt() ?: 0
                sendEncryptedFrame(AapChannels.SENSOR, AapMessageCodec.buildSensorStartResponse(true))
                when (sensorType) {
                    AapSensorMsg.SENSOR_DRIVING_STATUS -> {
                        sendEncryptedFrame(AapChannels.SENSOR, AapMessageCodec.buildDrivingStatusSensorEvent(0))
                    }
                    AapSensorMsg.SENSOR_NIGHT_MODE -> {
                        sendEncryptedFrame(AapChannels.SENSOR, AapMessageCodec.buildNightModeSensorEvent(isNightMode))
                    }
                }
            }
        }
    }

    private fun handleInputMessage(msgId: Int) {
        when (msgId) {
            AapControlMsg.CHANNEL_OPEN_REQUEST -> {
                sendEncryptedFrame(AapChannels.INPUT, AapMessageCodec.buildChannelOpenResponse(true), isControl = true)
                onLog("AAP", LogSeverity.SUCCESS, "Touch & Steering Wheel Input channel opened")
            }
            AapInputMsg.BINDING_REQUEST -> {
                sendEncryptedFrame(AapChannels.INPUT, AapMessageCodec.buildBindingResponse(true))
            }
        }
    }

    private fun handleVideoMessage(msgId: Int, body: ByteArray) {
        when (msgId) {
            AapControlMsg.CHANNEL_OPEN_REQUEST -> {
                sendEncryptedFrame(AapChannels.VIDEO, AapMessageCodec.buildChannelOpenResponse(true), isControl = true)
                onLog("VIDEO", LogSeverity.SUCCESS, "H.264 Video channel opened")
            }
            AapMediaMsg.SETUP_REQUEST -> {
                sendEncryptedFrame(AapChannels.VIDEO, AapMessageCodec.buildMediaSetupResponse(maxUnacked = 4, configIndex = 0))
                sendEncryptedFrame(AapChannels.VIDEO, AapMessageCodec.buildVideoFocusNotification(hasFocus = true))
                onLog("VIDEO", LogSeverity.SUCCESS, "Video setup ready & PROJECTED focus granted")
            }
            AapMediaMsg.START_INDICATION -> {
                videoSessionId = AapMessageCodec.parseFirstVarint(body, 1)?.toInt() ?: 0
                onLog("VIDEO", LogSeverity.INFO, "Video stream started (session=$videoSessionId)")
            }
            AapMediaMsg.VIDEO_FOCUS_REQUEST -> {
                sendEncryptedFrame(AapChannels.VIDEO, AapMessageCodec.buildVideoFocusNotification(hasFocus = true))
            }
            AapMediaMsg.MEDIA_DATA_WITH_TIMESTAMP -> {
                if (body.size > 8) {
                    val pts = ByteBuffer.wrap(body, 0, 8).order(ByteOrder.BIG_ENDIAN).long
                    val nal = body.copyOfRange(8, body.size)
                    videoDecoder.feedNalPacket(nal, pts)
                    sendEncryptedFrame(AapChannels.VIDEO, AapMessageCodec.buildMediaAck(videoSessionId, 1))
                }
            }
            AapMediaMsg.MEDIA_DATA -> {
                if (body.isNotEmpty()) {
                    videoDecoder.feedNalPacket(body, System.nanoTime() / 1000L)
                    sendEncryptedFrame(AapChannels.VIDEO, AapMessageCodec.buildMediaAck(videoSessionId, 1))
                }
            }
        }
    }

    private fun handleAudioMessage(channelId: Int, msgId: Int, body: ByteArray) {
        when (msgId) {
            AapControlMsg.CHANNEL_OPEN_REQUEST -> {
                sendEncryptedFrame(channelId, AapMessageCodec.buildChannelOpenResponse(true), isControl = true)
            }
            AapMediaMsg.SETUP_REQUEST -> {
                sendEncryptedFrame(channelId, AapMessageCodec.buildMediaSetupResponse(maxUnacked = 4, configIndex = 0))
            }
            AapMediaMsg.MEDIA_DATA_WITH_TIMESTAMP -> {
                if (body.size > 8) {
                    val pcm = body.copyOfRange(8, body.size)
                    audioRouter.writePcm(channelId, pcm)
                    sendEncryptedFrame(channelId, AapMessageCodec.buildMediaAck(0, 1))
                }
            }
            AapMediaMsg.MEDIA_DATA -> {
                if (body.isNotEmpty()) {
                    audioRouter.writePcm(channelId, body)
                    sendEncryptedFrame(channelId, AapMessageCodec.buildMediaAck(0, 1))
                }
            }
        }
    }

    private fun handleMicrophoneMessage(msgId: Int, body: ByteArray) {
        when (msgId) {
            AapControlMsg.CHANNEL_OPEN_REQUEST -> {
                sendEncryptedFrame(AapChannels.MICROPHONE, AapMessageCodec.buildChannelOpenResponse(true), isControl = true)
            }
            AapMediaMsg.MICROPHONE_REQUEST -> {
                val openMic = (AapMessageCodec.parseFirstVarint(body, 1) ?: 0L) != 0L
                val respBody = ProtoWriter().apply {
                    writeInt32(1, 0) // OK
                    writeInt32(2, 1) // sessionId
                }.toByteArray()
                sendEncryptedFrame(
                    AapChannels.MICROPHONE,
                    AapMessageCodec.wrapWithMessageId(AapMediaMsg.MICROPHONE_RESPONSE, respBody)
                )
                if (openMic) {
                    audioRouter.startMicrophone { pcmChunk ->
                        if (active.get()) {
                            val packet = AapMessageCodec.wrapWithMessageId(AapMediaMsg.MEDIA_DATA, pcmChunk)
                            sendEncryptedFrame(AapChannels.MICROPHONE, packet)
                        }
                    }
                } else {
                    audioRouter.stopMicrophone()
                }
            }
        }
    }

    fun sendTouchEvent(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) {
        if (!active.get() || !tlsEngine.isHandshakeComplete) return
        scope.launch(Dispatchers.IO) {
            val payload = AapMessageCodec.buildTouchEventIndication(
                timestampMicros = System.nanoTime() / 1000L,
                action = action,
                actionIndex = actionIndex,
                pointers = pointers
            )
            sendEncryptedFrame(AapChannels.INPUT, payload)
        }
    }

    fun sendKeyEvent(keyCode: Int, isDown: Boolean) {
        if (!active.get() || !tlsEngine.isHandshakeComplete) return
        scope.launch(Dispatchers.IO) {
            val payload = AapMessageCodec.buildKeyEventIndication(
                timestampMicros = System.nanoTime() / 1000L,
                keyCode = keyCode,
                isDown = isDown
            )
            sendEncryptedFrame(AapChannels.INPUT, payload)
        }
    }

    fun updateNightMode(night: Boolean) {
        isNightMode = night
        currentTelemetry = currentTelemetry.copy(isNightModeActive = night)
        onTelemetryUpdate(currentTelemetry)
        if (!active.get() || !tlsEngine.isHandshakeComplete) return
        scope.launch(Dispatchers.IO) {
            sendEncryptedFrame(AapChannels.SENSOR, AapMessageCodec.buildNightModeSensorEvent(night))
            onLog("AAP", LogSeverity.INFO, "Sent Night Mode sensor update -> ${if (night) "NIGHT" else "DAY"}")
        }
    }

    fun updateAudioMode(mode: AudioRoutingMode) {
        audioRouter.setRoutingMode(mode)
        currentTelemetry = currentTelemetry.copy(audioRoute = mode)
        onTelemetryUpdate(currentTelemetry)
    }

    fun disconnect() {
        if (!active.compareAndSet(true, false)) return
        scope.launch(Dispatchers.IO) {
            if (tlsEngine.isHandshakeComplete) {
                runCatching {
                    sendEncryptedFrame(AapChannels.CONTROL, AapMessageCodec.buildByeByeRequest(), isControl = false)
                }
            }
            cleanup()
        }
    }

    private fun startHeartbeatLoop() {
        pingJob?.cancel()
        pingJob = scope.launch(Dispatchers.IO) {
            while (isActive && active.get()) {
                delay(5000L)
                lastPingSentMs = System.currentTimeMillis()
                sendEncryptedFrame(AapChannels.CONTROL, AapMessageCodec.buildPingRequest(lastPingSentMs), isControl = false)
            }
        }
    }

    private fun sendRawFrame(channelId: Int, payload: ByteArray, encrypted: Boolean) {
        // Channel 0 VERSION_REQUEST / SSL_HANDSHAKE / AUTH_COMPLETE MUST use flags=0x03 (SPECIFIC, not 0x07)
        val frames = framer.encode(
            channelId = channelId,
            payload = payload,
            isControl = false,
            encryptFn = if (encrypted) tlsEngine::encrypt else null
        )
        frames.forEach { transport.writeBytes(it) }
    }

    private fun sendEncryptedFrame(channelId: Int, payload: ByteArray, isControl: Boolean = false) {
        val frames = framer.encode(
            channelId = channelId,
            payload = payload,
            isControl = isControl,
            encryptFn = tlsEngine::encrypt
        )
        frames.forEach { transport.writeBytes(it) }
    }

    private fun cleanup() {
        active.set(false)
        handshakeTimeoutJob?.cancel()
        pingJob?.cancel()
        videoDecoder.release()
        audioRouter.release()
        tlsEngine.close()
        transport.close()
    }

    private fun resolveInitialNightMode(policy: NightModePolicy): Boolean = when (policy) {
        NightModePolicy.NIGHT -> true
        NightModePolicy.DAY -> false
        NightModePolicy.AUTO -> {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            hour < 6 || hour >= 18
        }
    }
}
