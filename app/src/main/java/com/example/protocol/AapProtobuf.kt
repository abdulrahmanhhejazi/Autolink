package com.example.protocol

import com.example.model.AudioRoutingMode
import com.example.model.ReceiverConfig
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lightweight, zero-dependency Protobuf Wire-Format encoder/decoder and
 * Android Auto Protocol (AAP) message builder/parser.
 */
object AapChannels {
    const val CONTROL: Int = 0
    const val INPUT: Int = 1
    const val SENSOR: Int = 2
    const val VIDEO: Int = 3
    const val AUDIO_MEDIA: Int = 4
    const val AUDIO_GUIDANCE: Int = 5
    const val AUDIO_SYSTEM: Int = 6
    const val MICROPHONE: Int = 7
}

object AapControlMsg {
    const val VERSION_REQUEST = 0x0001
    const val VERSION_RESPONSE = 0x0002
    const val SSL_HANDSHAKE = 0x0003
    const val AUTH_COMPLETE = 0x0004
    const val SERVICE_DISCOVERY_REQUEST = 0x0005
    const val SERVICE_DISCOVERY_RESPONSE = 0x0006
    const val CHANNEL_OPEN_REQUEST = 0x0007
    const val CHANNEL_OPEN_RESPONSE = 0x0008
    const val PING_REQUEST = 0x000B
    const val PING_RESPONSE = 0x000C
    const val NAV_FOCUS_REQUEST = 0x000D
    const val NAV_FOCUS_RESPONSE = 0x000E
    const val BYEBYE_REQUEST = 0x000F
    const val BYEBYE_RESPONSE = 0x0010
    const val AUDIO_FOCUS_REQUEST = 0x0012
    const val AUDIO_FOCUS_NOTIFICATION = 0x0013
}

object AapMediaMsg {
    const val MEDIA_DATA_WITH_TIMESTAMP = 0x0000
    const val MEDIA_DATA = 0x0001
    const val SETUP_REQUEST = 0x8000
    const val START_INDICATION = 0x8001
    const val STOP_INDICATION = 0x8002
    const val SETUP_RESPONSE = 0x8003
    const val MEDIA_ACK = 0x8004
    const val MICROPHONE_REQUEST = 0x8005
    const val MICROPHONE_RESPONSE = 0x8006
    const val VIDEO_FOCUS_REQUEST = 0x8007
    const val VIDEO_FOCUS_NOTIFICATION = 0x8008
}

object AapSensorMsg {
    const val SENSOR_START_REQUEST = 0x8001
    const val SENSOR_START_RESPONSE = 0x8002
    const val SENSOR_EVENT_INDICATION = 0x8003

    const val SENSOR_DRIVING_STATUS = 13
    const val SENSOR_NIGHT_MODE = 10
}

object AapInputMsg {
    const val INPUT_EVENT_INDICATION = 0x8001
    const val BINDING_REQUEST = 0x8002
    const val BINDING_RESPONSE = 0x8003
}

class ProtoWriter {
    private val out = ByteArrayOutputStream()

    private fun writeTag(fieldNumber: Int, wireType: Int) {
        writeVarint(((fieldNumber shl 3) or wireType).toLong())
    }

    fun writeVarint(value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write((v and 0x7FL).toInt())
    }

    fun writeUInt32(fieldNumber: Int, value: Int) {
        writeTag(fieldNumber, 0)
        writeVarint(value.toLong() and 0xFFFFFFFFL)
    }

    fun writeInt32(fieldNumber: Int, value: Int) {
        writeTag(fieldNumber, 0)
        writeVarint(value.toLong())
    }

    fun writeUInt64(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, 0)
        writeVarint(value)
    }

    fun writeBool(fieldNumber: Int, value: Boolean) {
        writeTag(fieldNumber, 0)
        out.write(if (value) 1 else 0)
    }

    fun writeString(fieldNumber: Int, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeBytes(fieldNumber, bytes)
    }

    fun writeBytes(fieldNumber: Int, bytes: ByteArray) {
        writeTag(fieldNumber, 2)
        writeVarint(bytes.size.toLong())
        out.write(bytes)
    }

    fun writeMessage(fieldNumber: Int, build: ProtoWriter.() -> Unit) {
        val child = ProtoWriter()
        child.build()
        writeBytes(fieldNumber, child.toByteArray())
    }

    fun toByteArray(): ByteArray = out.toByteArray()
}

class ProtoReader(private val data: ByteArray, start: Int = 0, private val end: Int = data.size) {
    private var pos = start

    fun hasRemaining(): Boolean = pos < end

    fun readTag(): Pair<Int, Int>? {
        if (pos >= end) return null
        val tag = readVarint().toInt()
        return Pair(tag ushr 3, tag and 0x07)
    }

    fun readVarint(): Long {
        var result = 0L
        var shift = 0
        while (pos < end && shift < 64) {
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return result
    }

    fun readBytes(): ByteArray {
        val len = readVarint().toInt().coerceAtLeast(0)
        val safeLen = len.coerceAtMost(end - pos)
        val slice = data.copyOfRange(pos, pos + safeLen)
        pos += safeLen
        return slice
    }

    fun skipField(wireType: Int) {
        when (wireType) {
            0 -> readVarint()
            1 -> pos = (pos + 8).coerceAtMost(end)
            2 -> {
                val len = readVarint().toInt().coerceAtLeast(0)
                pos = (pos + len).coerceAtMost(end)
            }
            5 -> pos = (pos + 4).coerceAtMost(end)
            else -> pos = end
        }
    }
}

object AapMessageCodec {

    fun wrapWithMessageId(messageId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        val buf = ByteBuffer.allocate(2 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(messageId.toShort())
        buf.put(payload)
        return buf.array()
    }

    fun extractMessageId(framePayload: ByteArray): Pair<Int, ByteArray> {
        if (framePayload.size < 2) return Pair(-1, ByteArray(0))
        val id = ((framePayload[0].toInt() and 0xFF) shl 8) or (framePayload[1].toInt() and 0xFF)
        val body = if (framePayload.size > 2) framePayload.copyOfRange(2, framePayload.size) else ByteArray(0)
        return Pair(id, body)
    }

    fun buildVersionRequest(major: Int = 1, minor: Int = 6): ByteArray {
        val buf = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(AapControlMsg.VERSION_REQUEST.toShort())
        buf.putShort(major.toShort())
        buf.putShort(minor.toShort())
        return buf.array()
    }

    fun buildAuthComplete(statusOk: Boolean = true): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, if (statusOk) 0 else -1)
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.AUTH_COMPLETE, body)
    }

    fun buildPingResponse(timestamp: Long): ByteArray {
        val body = ProtoWriter().apply {
            writeUInt64(1, timestamp)
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.PING_RESPONSE, body)
    }

    fun buildPingRequest(timestamp: Long): ByteArray {
        val body = ProtoWriter().apply {
            writeUInt64(1, timestamp)
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.PING_REQUEST, body)
    }

    fun buildByeByeResponse(): ByteArray {
        return wrapWithMessageId(AapControlMsg.BYEBYE_RESPONSE)
    }

    fun buildByeByeRequest(reason: Int = 1): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, reason)
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.BYEBYE_REQUEST, body)
    }

    fun buildChannelOpenResponse(statusOk: Boolean = true): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, if (statusOk) 0 else -1)
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.CHANNEL_OPEN_RESPONSE, body)
    }

    fun buildAudioFocusNotification(focusState: Int = 1): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, focusState) // 1 = AUDIO_FOCUS_STATE_GAIN
            writeBool(2, false)
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.AUDIO_FOCUS_NOTIFICATION, body)
    }

    fun buildNavFocusResponse(focusType: Int = 2): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, focusType) // 2 = NAV_FOCUS_PROJECTED
        }.toByteArray()
        return wrapWithMessageId(AapControlMsg.NAV_FOCUS_RESPONSE, body)
    }

    fun buildMediaSetupResponse(maxUnacked: Int = 4, configIndex: Int = 0): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, 2) // STATUS_READY = 2
            writeUInt32(2, maxUnacked)
            writeUInt32(3, configIndex)
        }.toByteArray()
        return wrapWithMessageId(AapMediaMsg.SETUP_RESPONSE, body)
    }

    fun buildMediaAck(sessionId: Int, ackCount: Int = 1): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, sessionId)
            writeUInt32(2, ackCount)
        }.toByteArray()
        return wrapWithMessageId(AapMediaMsg.MEDIA_ACK, body)
    }

    fun buildVideoFocusNotification(hasFocus: Boolean = true, unsolicited: Boolean = true): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, if (hasFocus) 1 else 2) // 1 = VIDEO_FOCUS_PROJECTED, 2 = VIDEO_FOCUS_NATIVE
            writeBool(2, unsolicited)
        }.toByteArray()
        return wrapWithMessageId(AapMediaMsg.VIDEO_FOCUS_NOTIFICATION, body)
    }

    fun buildSensorStartResponse(statusOk: Boolean = true): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, if (statusOk) 0 else -1)
        }.toByteArray()
        return wrapWithMessageId(AapSensorMsg.SENSOR_START_RESPONSE, body)
    }

    fun buildDrivingStatusSensorEvent(status: Int = 0): ByteArray {
        // DrivingStatusData: field 13 in SensorEventIndication, field 1 = status (0 = UNRESTRICTED)
        val body = ProtoWriter().apply {
            writeMessage(13) {
                writeInt32(1, status)
            }
        }.toByteArray()
        return wrapWithMessageId(AapSensorMsg.SENSOR_EVENT_INDICATION, body)
    }

    fun buildNightModeSensorEvent(isNight: Boolean): ByteArray {
        // NightModeData: field 10 in SensorEventIndication, field 1 = is_night
        val body = ProtoWriter().apply {
            writeMessage(10) {
                writeBool(1, isNight)
            }
        }.toByteArray()
        return wrapWithMessageId(AapSensorMsg.SENSOR_EVENT_INDICATION, body)
    }

    fun buildBindingResponse(statusOk: Boolean = true): ByteArray {
        val body = ProtoWriter().apply {
            writeInt32(1, if (statusOk) 0 else -1)
        }.toByteArray()
        return wrapWithMessageId(AapInputMsg.BINDING_RESPONSE, body)
    }

    fun buildTouchEventIndication(
        timestampMicros: Long,
        action: Int,
        actionIndex: Int,
        pointers: List<Triple<Int, Int, Int>> // (x, y, pointerId)
    ): ByteArray {
        val body = ProtoWriter().apply {
            writeUInt64(1, timestampMicros)
            writeMessage(3) { // touch_event
                pointers.forEach { (x, y, id) ->
                    writeMessage(1) { // pointer_data
                        writeUInt32(1, x.coerceAtLeast(0))
                        writeUInt32(2, y.coerceAtLeast(0))
                        writeUInt32(3, id)
                    }
                }
                writeUInt32(2, actionIndex)
                writeInt32(3, action) // 0=DOWN, 1=UP, 2=MOVED, 5=POINTER_DOWN, 6=POINTER_UP
            }
        }.toByteArray()
        return wrapWithMessageId(AapInputMsg.INPUT_EVENT_INDICATION, body)
    }

    fun buildKeyEventIndication(
        timestampMicros: Long,
        keyCode: Int,
        isDown: Boolean,
        isLongPress: Boolean = false
    ): ByteArray {
        val body = ProtoWriter().apply {
            writeUInt64(1, timestampMicros)
            writeMessage(4) { // key_event
                writeMessage(1) { // keys
                    writeUInt32(1, keyCode)
                    writeBool(2, isDown)
                    writeUInt32(3, 0) // metastate
                    writeBool(4, isLongPress)
                }
            }
        }.toByteArray()
        return wrapWithMessageId(AapInputMsg.INPUT_EVENT_INDICATION, body)
    }

    /**
     * Builds the complete AAP ServiceDiscoveryResponse advertising Geely Monjaro 2025 capabilities:
     * - Video Sink (H.264 tuned to Monjaro 12.3" preset & DPI)
     * - Touchscreen & Steering Wheel Input Source
     * - Sensor Source (Driving Status & Night Mode)
     * - Audio Sinks & Microphone (dynamically enabled for Direct PCM mode, or minimal/car-BT passthrough)
     */
    fun buildServiceDiscoveryResponse(config: ReceiverConfig): ByteArray {
        val videoWidth = config.resolutionPreset.width
        val videoHeight = config.resolutionPreset.height
        val fpsCode = if (config.fps >= 60) 1 else 2 // 1 = 60fps, 2 = 30fps

        val body = ProtoWriter().apply {
            // Service 1: Input Source (Touchscreen + Steering Wheel Keys)
            writeMessage(1) {
                writeInt32(1, AapChannels.INPUT)
                writeMessage(3) { // input_source_service
                    // Supported keycodes (Home, Back, Call, EndCall, Media Play/Pause/Next/Prev, Voice)
                    val keyCodes = intArrayOf(3, 4, 5, 6, 84, 85, 87, 88, 126, 127, 231)
                    keyCodes.forEach { writeInt32(1, it) }
                    writeMessage(2) { // touchscreen
                        writeInt32(1, videoWidth)
                        writeInt32(2, videoHeight)
                        writeInt32(3, 1) // CAPACITIVE
                    }
                }
            }

            // Service 2: Sensor Source (Driving Status & Night Mode)
            writeMessage(1) {
                writeInt32(1, AapChannels.SENSOR)
                writeMessage(2) { // sensor_source_service
                    writeMessage(1) { writeInt32(1, AapSensorMsg.SENSOR_DRIVING_STATUS) }
                    writeMessage(1) { writeInt32(1, AapSensorMsg.SENSOR_NIGHT_MODE) }
                }
            }

            // Service 3: Media Sink — H.264 Video
            writeMessage(1) {
                writeInt32(1, AapChannels.VIDEO)
                writeMessage(4) { // media_sink_service
                    writeInt32(1, 3) // MEDIA_CODEC_VIDEO_H264_BP
                    writeMessage(4) { // video_configs
                        writeInt32(1, config.resolutionPreset.aapVideoResolutionCode)
                        writeInt32(2, fpsCode)
                        writeUInt32(3, 0) // margin_width
                        writeUInt32(4, 0) // margin_height
                        writeUInt32(5, config.dpi)
                    }
                }
            }

            // Audio Sinks — only advertise PCM sinks when user selects Direct App PCM mode.
            // In CAR_BLUETOOTH mode, omitting PCM media sink routes phone audio naturally through Monjaro's factory BT!
            if (config.audioMode == AudioRoutingMode.DIRECT_PCM) {
                // Media Audio Sink (48kHz Stereo PCM)
                writeMessage(1) {
                    writeInt32(1, AapChannels.AUDIO_MEDIA)
                    writeMessage(4) {
                        writeInt32(1, 1) // MEDIA_CODEC_AUDIO_PCM
                        writeInt32(2, 3) // AUDIO_STREAM_MEDIA
                        writeMessage(3) {
                            writeUInt32(1, 48000)
                            writeUInt32(2, 16)
                            writeUInt32(3, 2)
                        }
                    }
                }
                // Guidance Audio Sink (16kHz Mono PCM)
                writeMessage(1) {
                    writeInt32(1, AapChannels.AUDIO_GUIDANCE)
                    writeMessage(4) {
                        writeInt32(1, 1) // MEDIA_CODEC_AUDIO_PCM
                        writeInt32(2, 1) // AUDIO_STREAM_GUIDANCE
                        writeMessage(3) {
                            writeUInt32(1, 16000)
                            writeUInt32(2, 16)
                            writeUInt32(3, 1)
                        }
                    }
                }
                // System Audio Sink (16kHz Mono PCM)
                writeMessage(1) {
                    writeInt32(1, AapChannels.AUDIO_SYSTEM)
                    writeMessage(4) {
                        writeInt32(1, 1) // MEDIA_CODEC_AUDIO_PCM
                        writeInt32(2, 2) // AUDIO_STREAM_SYSTEM_AUDIO
                        writeMessage(3) {
                            writeUInt32(1, 16000)
                            writeUInt32(2, 16)
                            writeUInt32(3, 1)
                        }
                    }
                }
                // Microphone Media Source (16kHz Mono PCM)
                writeMessage(1) {
                    writeInt32(1, AapChannels.MICROPHONE)
                    writeMessage(5) { // media_source_service
                        writeInt32(1, 1) // MEDIA_CODEC_AUDIO_PCM
                        writeMessage(2) {
                            writeUInt32(1, 16000)
                            writeUInt32(2, 16)
                            writeUInt32(3, 1)
                        }
                    }
                }
            }

            // Head Unit Identity Metadata (Geely Monjaro 2025 Al Wallan)
            writeString(2, "Geely")
            writeString(3, "Monjaro 2025")
            writeString(4, "2025")
            writeString(5, "MONJARO-GCC-2025")
            writeInt32(6, 0) // DRIVER_POSITION_LEFT (KSA / GCC)
            writeString(7, "Geely Auto")
            writeString(8, "Monjaro 12.3 Al Wallan")
            writeString(9, "1.0")
            writeString(10, "MonjaroLink-2025")
            writeBool(11, false) // can_play_native_media_during_vr
            writeBool(13, false) // hide_clock
        }.toByteArray()

        return wrapWithMessageId(AapControlMsg.SERVICE_DISCOVERY_RESPONSE, body)
    }

    /**
     * Native Wireless Android Auto Bluetooth RFCOMM Protocol (WPP) framing:
     * [2B payloadLength BE] [2B msgId BE] [protobuf payload]
     *
     * Message IDs:
     * 1 = WifiStartRequest (HU -> Phone: ip_address, port)
     * 2 = WifiInfoRequest (Phone -> HU)
     * 3 = WifiInfoResponse (HU -> Phone: ssid, key, bssid, security_mode, access_point_type)
     * 4 = WifiVersionRequest / 5 = WifiVersionResponse
     * 6 = WifiConnectStatus (Phone -> HU)
     * 7 = WifiStartResponse (Phone -> HU)
     */
    object WppMsg {
        const val WIFI_START_REQUEST = 1
        const val WIFI_INFO_REQUEST = 2
        const val WIFI_INFO_RESPONSE = 3
        const val WIFI_VERSION_REQUEST = 4
        const val WIFI_VERSION_RESPONSE = 5
        const val WIFI_CONNECT_STATUS = 6
        const val WIFI_START_RESPONSE = 7
    }

    private fun wrapWppPacket(msgId: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(4 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(payload.size.toShort())
        buf.putShort(msgId.toShort())
        buf.put(payload)
        return buf.array()
    }

    fun buildWirelessWifiStartRequest(ipAddress: String, port: Int): ByteArray {
        val body = ProtoWriter().apply {
            writeString(1, ipAddress)
            writeUInt32(2, port)
        }.toByteArray()
        return wrapWppPacket(WppMsg.WIFI_START_REQUEST, body)
    }

    fun buildWirelessWifiInfoResponse(
        ssid: String,
        passphrase: String,
        bssid: String,
        securityMode: Int = 8, // WPA2_PERSONAL
        accessPointType: Int = 1 // DYNAMIC
    ): ByteArray {
        val body = ProtoWriter().apply {
            writeString(1, ssid)
            writeString(2, passphrase)
            val cleanBssid = bssid.trim().uppercase()
            if (cleanBssid.isNotBlank() && cleanBssid != "02:00:00:00:00:00" && cleanBssid != "00:00:00:00:00:00") {
                writeString(3, cleanBssid)
            }
            writeUInt32(4, securityMode)
            writeUInt32(5, accessPointType)
        }.toByteArray()
        return wrapWppPacket(WppMsg.WIFI_INFO_RESPONSE, body)
    }

    fun buildWirelessVersionResponse(major: Int = 1, minor: Int = 1): ByteArray {
        val body = ProtoWriter().apply {
            writeUInt32(1, major)
            writeUInt32(2, minor)
            writeInt32(3, 0) // OK
        }.toByteArray()
        return wrapWppPacket(WppMsg.WIFI_VERSION_RESPONSE, body)
    }

    fun parseFirstVarint(payload: ByteArray, targetField: Int = 1): Long? {
        val reader = ProtoReader(payload)
        while (reader.hasRemaining()) {
            val (field, wire) = reader.readTag() ?: break
            if (field == targetField && wire == 0) {
                return reader.readVarint()
            }
            reader.skipField(wire)
        }
        return null
    }
}
