package com.example.model

enum class AppLanguage {
    AR,
    EN
}

enum class ResolutionPreset(
    val width: Int,
    val height: Int,
    val aapVideoResolutionCode: Int,
    val labelAr: String,
    val labelEn: String
) {
    MONJARO_WIDE_1920x720(
        width = 1920,
        height = 720,
        aapVideoResolutionCode = 2, // 720p base + widescreen margins / 1080p stream scaled for 8:3 Monjaro 12.3"
        labelAr = "عريض مونجارو 1920×720",
        labelEn = "Monjaro Wide 1920×720"
    ),
    HD_1280x720(
        width = 1280,
        height = 720,
        aapVideoResolutionCode = 2, // VIDEO_1280x720
        labelAr = "قياسي HD 1280×720",
        labelEn = "Standard HD 1280×720"
    ),
    FHD_1920x1080(
        width = 1920,
        height = 1080,
        aapVideoResolutionCode = 3, // VIDEO_1920x1080
        labelAr = "فائق FHD 1920×1080",
        labelEn = "Full HD 1920×1080"
    )
}

enum class AudioRoutingMode {
    CAR_BLUETOOTH,
    DIRECT_PCM
}

enum class NightModePolicy {
    AUTO,
    NIGHT,
    DAY
}

enum class AspectScaleMode {
    FILL_WIDE,
    FIT_CONTAIN
}

enum class TransportKind {
    USB_AOA,
    WIFI_SERVER,
    WIFI_CLIENT
}

enum class LogSeverity {
    INFO,
    SUCCESS,
    WARN,
    ERROR
}

data class ReceiverConfig(
    val resolutionPreset: ResolutionPreset = ResolutionPreset.MONJARO_WIDE_1920x720,
    val dpi: Int = 160,
    val fps: Int = 60,
    val audioMode: AudioRoutingMode = AudioRoutingMode.CAR_BLUETOOTH,
    val useSoftwareDecoder: Boolean = false,
    val autoFullScreen: Boolean = true,
    val autoConnectUsb: Boolean = true,
    val autoListenWireless: Boolean = true,
    val autoConnectWifiOnLaunch: Boolean = true,
    val nightModePolicy: NightModePolicy = NightModePolicy.NIGHT,
    val aspectMode: AspectScaleMode = AspectScaleMode.FILL_WIDE,
    val lastHostIp: String = "192.168.43.1",
    val tcpPort: Int = 5277,
    val language: AppLanguage = AppLanguage.AR
)

data class SessionTelemetry(
    val transport: TransportKind = TransportKind.WIFI_SERVER,
    val peerEndpoint: String = "",
    val videoWidth: Int = 1920,
    val videoHeight: Int = 720,
    val fps: Float = 0f,
    val decodedFrames: Long = 0L,
    val bitrateKbps: Int = 0,
    val latencyMs: Int = 0,
    val audioRoute: AudioRoutingMode = AudioRoutingMode.CAR_BLUETOOTH,
    val isNightModeActive: Boolean = true,
    val connectedSinceMs: Long = 0L
)

sealed interface ConnectionState {
    data object Idle : ConnectionState

    data class Listening(
        val usbListening: Boolean,
        val wifiServerRunning: Boolean,
        val btTriggerRunning: Boolean,
        val localIp: String,
        val detectedGatewayIp: String,
        val port: Int,
        val attachedUsbDevices: Int
    ) : ConnectionState

    data class Handshaking(
        val transport: TransportKind,
        val stageAr: String,
        val stageEn: String,
        val peerAddress: String
    ) : ConnectionState

    data class Connected(
        val telemetry: SessionTelemetry
    ) : ConnectionState

    data class Error(
        val messageAr: String,
        val messageEn: String,
        val technicalDetail: String
    ) : ConnectionState
}

data class DiagnosticEntry(
    val id: Long,
    val timestamp: String,
    val layer: String,
    val severity: LogSeverity,
    val message: String
)

data class HardwareStatusSnapshot(
    val usbHostSupported: Boolean = false,
    val attachedUsbCount: Int = 0,
    val attachedUsbSummary: String = "",
    val wifiConnected: Boolean = false,
    val localIpAddress: String = "0.0.0.0",
    val gatewayIpAddress: String = "192.168.43.1",
    val bluetoothAvailable: Boolean = false,
    val bluetoothEnabled: Boolean = false,
    val hardwareH264DecoderName: String = "",
    val softwareH264DecoderName: String = ""
)

enum class AppDestination {
    COCKPIT,
    PROJECTION,
    SETTINGS,
    DIAGNOSTICS,
    GUIDE
}
