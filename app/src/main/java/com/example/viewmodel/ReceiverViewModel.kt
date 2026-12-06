package com.example.viewmodel

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ReceiverSettingsRepository
import com.example.model.AppDestination
import com.example.model.AppLanguage
import com.example.model.AspectScaleMode
import com.example.model.AudioRoutingMode
import com.example.model.ConnectionState
import com.example.model.DiagnosticEntry
import com.example.model.HardwareStatusSnapshot
import com.example.model.LogSeverity
import com.example.model.NightModePolicy
import com.example.model.ReceiverConfig
import com.example.model.ResolutionPreset
import com.example.model.TransportKind
import com.example.protocol.AapSessionEngine
import com.example.protocol.AapTransport
import com.example.protocol.BluetoothWirelessTrigger
import com.example.protocol.MonjaroWifiDirectAp
import com.example.protocol.UsbAoaHelper
import com.example.protocol.UsbAoaTransport
import com.example.protocol.WifiDirectApInfo
import com.example.protocol.WifiSocketTransport
import com.example.receiver.HardwareDiagnosticsProbe
import com.example.receiver.MonjaroReceiverService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

class ReceiverViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        const val ACTION_USB_PERMISSION = "com.aistudio.monjarolink.USB_PERMISSION"
    }

    private val appContext = application.applicationContext
    private val settingsRepo = ReceiverSettingsRepository(appContext)
    private val probe = HardwareDiagnosticsProbe(appContext)
    private val usbManager = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val btTrigger = BluetoothWirelessTrigger(appContext) { msg ->
        appendLog("BT", LogSeverity.INFO, msg)
    }
    private val wifiDirectAp = MonjaroWifiDirectAp(appContext) { msg ->
        appendLog("WIFI-AP", LogSeverity.INFO, msg)
    }

    val wifiDirectApInfo: StateFlow<WifiDirectApInfo> = wifiDirectAp.apInfo

    val config: StateFlow<ReceiverConfig> = settingsRepo.configFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = ReceiverConfig()
    )

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _destination = MutableStateFlow(AppDestination.COCKPIT)
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _hardwareStatus = MutableStateFlow(probe.collectSnapshot())
    val hardwareStatus: StateFlow<HardwareStatusSnapshot> = _hardwareStatus.asStateFlow()

    private val _logs = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val logs: StateFlow<List<DiagnosticEntry>> = _logs.asStateFlow()

    private val _tcpProbeResult = MutableStateFlow<String?>(null)
    val tcpProbeResult: StateFlow<String?> = _tcpProbeResult.asStateFlow()

    private val logCounter = AtomicLong(0L)
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.US)

    private var activeSession: AapSessionEngine? = null
    private var attachedSurface: Surface? = null
    private var wifiServerSocket: ServerSocket? = null
    private var wifiListenerJob: Job? = null
    private var autoWifiDialJob: Job? = null
    private var usbReceiverRegistered = false

    private val usbBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device = extractUsbDevice(intent)
                    if (granted && device != null) {
                        appendLog("USB", LogSeverity.SUCCESS, "USB permission granted for ${device.productName ?: device.deviceName}")
                        handleAuthorizedUsbDevice(device)
                    } else {
                        appendLog("USB", LogSeverity.WARN, "USB permission denied by user")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = extractUsbDevice(intent)
                    refreshHardwareStatus()
                    if (device != null && config.value.autoConnectUsb) {
                        appendLog("USB", LogSeverity.INFO, "USB device attached: ${device.productName ?: device.deviceName}")
                        requestUsbDeviceConnection(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    refreshHardwareStatus()
                    appendLog("USB", LogSeverity.WARN, "USB device detached")
                    val state = _connectionState.value
                    if (state is ConnectionState.Connected && state.telemetry.transport == TransportKind.USB_AOA) {
                        disconnectSession()
                    }
                }
            }
        }
    }

    init {
        registerUsbReceiver()
        appendLog("SYS", LogSeverity.INFO, "Monjaro Link initialized — Geely Monjaro 2025 (Al Wallan)")
        viewModelScope.launch {
            val initialCfg = settingsRepo.configFlow.first()
            refreshHardwareStatus()
            if (initialCfg.autoListenWireless || initialCfg.autoConnectUsb) {
                startReceiverListeners()
            }
        }
    }

    fun navigateTo(dest: AppDestination) {
        _destination.value = dest
    }

    fun refreshHardwareStatus() {
        val snap = probe.collectSnapshot()
        _hardwareStatus.value = snap
        val current = _connectionState.value
        if (current is ConnectionState.Listening) {
            _connectionState.value = current.copy(
                localIp = snap.localIpAddress,
                detectedGatewayIp = snap.gatewayIpAddress,
                attachedUsbDevices = snap.attachedUsbCount
            )
        }
    }

    fun startReceiverListeners() {
        if (activeSession != null) return
        val cfg = config.value
        val snap = probe.collectSnapshot()
        _hardwareStatus.value = snap

        var wifiStarted = false
        var btStarted = false

        if (cfg.autoListenWireless) {
            wifiDirectAp.startGroup()
            wifiStarted = startWifiServerListener(cfg.tcpPort)
            btStarted = btTrigger.startListening(
                apInfoProvider = { wifiDirectAp.apInfo.value },
                fallbackIpProvider = { probe.collectSnapshot().localIpAddress },
                tcpPort = cfg.tcpPort
            )
            if (btStarted) {
                triggerBtOnceApReady(cfg.tcpPort)
            }
        }

        _connectionState.value = ConnectionState.Listening(
            usbListening = cfg.autoConnectUsb && snap.usbHostSupported,
            wifiServerRunning = wifiStarted,
            btTriggerRunning = btStarted,
            localIp = snap.localIpAddress,
            detectedGatewayIp = snap.gatewayIpAddress,
            port = cfg.tcpPort,
            attachedUsbDevices = snap.attachedUsbCount
        )

        MonjaroReceiverService.start(
            appContext,
            "USB AOA & Native Wireless :${cfg.tcpPort}"
        )

        if (cfg.autoConnectUsb) {
            scanAndConnectUsb(silentIfEmpty = true)
        }
        if (cfg.autoConnectWifiOnLaunch) {
            startAutoWifiDialLoop()
        }
    }

    private fun triggerBtOnceApReady(port: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            // Wait up to 4.5s for Monjaro Wi-Fi Direct AP SSID & passphrase to become available
            var checks = 0
            while (checks < 15 && (!wifiDirectAp.apInfo.value.active || wifiDirectAp.apInfo.value.ssid.isBlank())) {
                delay(300L)
                checks++
            }
            if (activeSession == null) {
                btTrigger.triggerPairedPhones(
                    apInfoProvider = { wifiDirectAp.apInfo.value },
                    fallbackIpProvider = { probe.collectSnapshot().localIpAddress },
                    tcpPort = port
                )
            }
        }
    }

    fun triggerNativeWirelessHandshake() {
        val cfg = config.value
        wifiDirectAp.startGroup()
        startWifiServerListener(cfg.tcpPort)
        btTrigger.startListening(
            apInfoProvider = { wifiDirectAp.apInfo.value },
            fallbackIpProvider = { probe.collectSnapshot().localIpAddress },
            tcpPort = cfg.tcpPort
        )
        triggerBtOnceApReady(cfg.tcpPort)
    }

    fun stopReceiverListeners() {
        stopWifiListener()
        stopAutoWifiDialLoop()
        btTrigger.stop()
        wifiDirectAp.stopGroup()
        if (activeSession == null) {
            _connectionState.value = ConnectionState.Idle
            MonjaroReceiverService.stop(appContext)
            appendLog("SYS", LogSeverity.INFO, "Receiver listeners paused")
        }
    }

    private fun startAutoWifiDialLoop() {
        stopAutoWifiDialLoop()
        autoWifiDialJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && activeSession == null && config.value.autoConnectWifiOnLaunch) {
                val snap = probe.collectSnapshot()
                if (snap.wifiConnected) {
                    val port = config.value.tcpPort
                    val candidates = linkedSetOf<String>().apply {
                        if (snap.gatewayIpAddress.isNotBlank() && snap.gatewayIpAddress != "0.0.0.0") {
                            add(snap.gatewayIpAddress)
                        }
                        if (config.value.lastHostIp.isNotBlank() && config.value.lastHostIp != "0.0.0.0") {
                            add(config.value.lastHostIp.trim())
                        }
                    }
                    for (ip in candidates) {
                        if (!isActive || activeSession != null) break
                        val reachable = probe.probeTcpEndpoint(ip, port).isSuccess
                        if (reachable && activeSession == null) {
                            appendLog("WIFI", LogSeverity.SUCCESS, "Auto-detected phone Android Auto server at $ip:$port — launching immediately")
                            try {
                                val transport = WifiSocketTransport.connectClient(ip, port, timeoutMs = 3500)
                                settingsRepo.updateConfig { it.copy(lastHostIp = ip) }
                                startAapSession(transport)
                                return@launch
                            } catch (e: Exception) {
                                appendLog("WIFI", LogSeverity.WARN, "Auto-connect attempt to $ip:$port failed: ${e.message}")
                            }
                        }
                    }
                }
                delay(4000L)
            }
        }
    }

    private fun stopAutoWifiDialLoop() {
        autoWifiDialJob?.cancel()
        autoWifiDialJob = null
    }

    private fun startWifiServerListener(port: Int): Boolean {
        if (wifiListenerJob?.isActive == true) return true
        stopWifiListener()
        return try {
            val server = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(port))
            }
            wifiServerSocket = server
            appendLog("WIFI", LogSeverity.SUCCESS, "Listening for Android Auto Wireless on TCP port $port")

            wifiListenerJob = viewModelScope.launch(Dispatchers.IO) {
                while (isActive && !server.isClosed) {
                    val transport = try {
                        WifiSocketTransport.acceptServer(server)
                    } catch (_: Exception) {
                        break
                    }
                    appendLog("WIFI", LogSeverity.SUCCESS, "Incoming Android Auto connection from ${transport.peerDescription}")
                    startAapSession(transport)
                    break
                }
            }
            true
        } catch (e: Exception) {
            appendLog("WIFI", LogSeverity.ERROR, "Unable to bind TCP port $port: ${e.message}")
            false
        }
    }

    private fun stopWifiListener() {
        wifiListenerJob?.cancel()
        wifiListenerJob = null
        runCatching { wifiServerSocket?.close() }
        wifiServerSocket = null
    }

    /**
     * Direct Wi-Fi Head Unit Server connection (connects from Monjaro screen to Phone IP:5277).
     */
    fun connectToPhoneWifiServer(hostIp: String, port: Int = config.value.tcpPort) {
        val cleanIp = hostIp.trim()
        if (cleanIp.isBlank()) {
            appendLog("WIFI", LogSeverity.WARN, "Target phone IP is empty")
            return
        }
        viewModelScope.launch {
            settingsRepo.updateConfig { it.copy(lastHostIp = cleanIp, tcpPort = port) }
        }
        if (activeSession != null) {
            disconnectSession()
        }
        stopWifiListener()
        stopAutoWifiDialLoop()
        _connectionState.value = ConnectionState.Handshaking(
            transport = TransportKind.WIFI_CLIENT,
            stageAr = "جارٍ الاتصال بخادم الجوال $cleanIp:$port ...",
            stageEn = "Connecting to phone server $cleanIp:$port ...",
            peerAddress = "$cleanIp:$port"
        )
        appendLog("WIFI", LogSeverity.INFO, "Dialing phone Android Auto Head Unit Server at $cleanIp:$port")

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val transport = WifiSocketTransport.connectClient(cleanIp, port, timeoutMs = 4500)
                appendLog("WIFI", LogSeverity.SUCCESS, "TCP connected to $cleanIp:$port")
                startAapSession(transport)
            } catch (e: Exception) {
                appendLog("WIFI", LogSeverity.ERROR, "TCP connect failed ($cleanIp:$port): ${e.message}")
                _connectionState.value = ConnectionState.Error(
                    messageAr = "تعذر الاتصال بـ $cleanIp:$port — تأكد من تفعيل Head Unit Server على الجوال وربط الشاشة بنقطة الاتصال.",
                    messageEn = "Could not reach $cleanIp:$port — ensure Android Auto Head Unit Server is running on your phone.",
                    technicalDetail = e.message ?: "Connection refused / timeout"
                )
            }
        }
    }

    fun scanAndConnectUsb(silentIfEmpty: Boolean = false) {
        val mgr = usbManager
        if (mgr == null) {
            if (!silentIfEmpty) appendLog("USB", LogSeverity.WARN, "USB Host service unavailable on this device")
            return
        }
        val devices = mgr.deviceList.values.toList()
        refreshHardwareStatus()
        if (devices.isEmpty()) {
            if (!silentIfEmpty) {
                appendLog("USB", LogSeverity.WARN, "No USB phone detected on front data port")
            }
            return
        }
        val phoneDevices = devices.filter { UsbAoaHelper.isLikelyAndroidPhone(it) }
        if (phoneDevices.isEmpty()) {
            if (!silentIfEmpty) {
                appendLog("USB", LogSeverity.WARN, "No Android phone detected on front data USB port (${devices.size} internal/other USB devices ignored)")
            }
            return
        }
        // Prefer already-switched AOA device first
        val aoaDevice = phoneDevices.firstOrNull { UsbAoaHelper.isAoaDevice(it) }
        val target = aoaDevice ?: phoneDevices.first()
        requestUsbDeviceConnection(target)
    }

    fun handleUsbIntentDevice(device: UsbDevice) {
        refreshHardwareStatus()
        appendLog("USB", LogSeverity.INFO, "USB intent received for ${device.productName ?: device.deviceName}")
        requestUsbDeviceConnection(device)
    }

    private fun requestUsbDeviceConnection(device: UsbDevice) {
        val mgr = usbManager ?: return
        if (mgr.hasPermission(device)) {
            handleAuthorizedUsbDevice(device)
        } else {
            appendLog("USB", LogSeverity.INFO, "Requesting USB permission for ${device.productName ?: device.deviceName}")
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pi = PendingIntent.getBroadcast(appContext, 0, Intent(ACTION_USB_PERMISSION), flags)
            mgr.requestPermission(device, pi)
        }
    }

    private fun handleAuthorizedUsbDevice(device: UsbDevice) {
        val mgr = usbManager ?: return
        viewModelScope.launch(Dispatchers.IO) {
            if (UsbAoaHelper.isAoaDevice(device)) {
                appendLog("USB", LogSeverity.SUCCESS, "Opening AOA 2.0 bulk pipes on ${device.productName ?: "Phone"}")
                val transport = UsbAoaTransport.open(mgr, device)
                if (transport != null) {
                    startAapSession(transport)
                } else {
                    appendLog("USB", LogSeverity.ERROR, "Failed to claim AOA bulk endpoints")
                    _connectionState.value = ConnectionState.Error(
                        messageAr = "تعذر فتح قناة USB AOA مع الجوال. أعد توصيل الكابل بمنفذ البيانات الأمامي.",
                        messageEn = "Failed to open USB AOA bulk endpoints. Reconnect cable to the front data USB port.",
                        technicalDetail = "UsbInterface claim failed"
                    )
                }
            } else {
                _connectionState.value = ConnectionState.Handshaking(
                    transport = TransportKind.USB_AOA,
                    stageAr = "تحويل الجوال إلى وضع Android Auto USB (AOA)...",
                    stageEn = "Switching phone into Android Auto USB (AOA) mode...",
                    peerAddress = device.productName ?: device.deviceName
                )
                val switched = UsbAoaHelper.switchPhoneToAoaMode(mgr, device) { msg ->
                    appendLog("USB", LogSeverity.INFO, msg)
                }
                if (!switched) {
                    _connectionState.value = ConnectionState.Error(
                        messageAr = "الجهاز المتصل لم يستجب لبروتوكول AOA. تأكد أن الكابل يدعم نقل البيانات وأن الجوال مفتوح.",
                        messageEn = "Connected USB device did not accept AOA switch. Check data cable & unlock phone.",
                        technicalDetail = "AOA_GET_PROTOCOL rejected"
                    )
                }
            }
        }
    }

    private fun startAapSession(transport: AapTransport) {
        activeSession?.disconnect()
        stopWifiListener()
        stopAutoWifiDialLoop()

        val cfg = config.value
        _connectionState.value = ConnectionState.Handshaking(
            transport = transport.kind,
            stageAr = "بدء جلسة Android Auto...",
            stageEn = "Starting Android Auto session...",
            peerAddress = transport.peerDescription
        )

        val engine = AapSessionEngine(
            transport = transport,
            config = cfg,
            scope = viewModelScope,
            onStageChange = { ar, en ->
                _connectionState.value = ConnectionState.Handshaking(
                    transport = transport.kind,
                    stageAr = ar,
                    stageEn = en,
                    peerAddress = transport.peerDescription
                )
            },
            onConnected = { telemetry ->
                _connectionState.value = ConnectionState.Connected(telemetry)
                MonjaroReceiverService.start(appContext, "Connected: ${telemetry.peerEndpoint}")
                if (config.value.autoFullScreen) {
                    _destination.value = AppDestination.PROJECTION
                }
            },
            onTelemetryUpdate = { telemetry ->
                val cur = _connectionState.value
                if (cur is ConnectionState.Connected) {
                    _connectionState.value = ConnectionState.Connected(telemetry)
                }
            },
            onSessionClosed = { reasonAr, reasonEn, detail ->
                activeSession = null
                appendLog("AAP", LogSeverity.WARN, "$reasonEn ($detail)")
                if (_destination.value == AppDestination.PROJECTION) {
                    _destination.value = AppDestination.COCKPIT
                }
                startReceiverListeners()
            },
            onLog = { layer, severity, message ->
                appendLog(layer, severity, message)
            }
        )

        activeSession = engine
        attachedSurface?.let { engine.attachSurface(it) }
        engine.start()
    }

    fun attachProjectionSurface(surface: Surface?) {
        attachedSurface = surface
        activeSession?.attachSurface(surface)
    }

    fun forwardTouchEvent(action: Int, actionIndex: Int, pointers: List<Triple<Int, Int, Int>>) {
        activeSession?.sendTouchEvent(action, actionIndex, pointers)
    }

    fun forwardSteeringKey(keyCode: Int, isDown: Boolean) {
        activeSession?.sendKeyEvent(keyCode, isDown)
    }

    fun disconnectSession() {
        activeSession?.disconnect()
        activeSession = null
        if (_destination.value == AppDestination.PROJECTION) {
            _destination.value = AppDestination.COCKPIT
        }
        appendLog("SYS", LogSeverity.INFO, "Disconnected active Android Auto session")
        startReceiverListeners()
    }

    fun runTcpDiagnosticProbe(host: String, port: Int) {
        viewModelScope.launch {
            _tcpProbeResult.value = "..."
            appendLog("DIAG", LogSeverity.INFO, "Probing TCP $host:$port ...")
            val result = probe.probeTcpEndpoint(host, port)
            result.onSuccess { rttMs ->
                val msg = "OK — $host:$port reachable (${rttMs}ms)"
                _tcpProbeResult.value = msg
                appendLog("DIAG", LogSeverity.SUCCESS, msg)
            }.onFailure { err ->
                val msg = "UNREACHABLE — $host:$port (${err.message})"
                _tcpProbeResult.value = msg
                appendLog("DIAG", LogSeverity.WARN, msg)
            }
        }
    }

    // Settings mutators
    fun setLanguage(lang: AppLanguage) = updateSetting { it.copy(language = lang) }
    fun setResolutionPreset(preset: ResolutionPreset) = updateSetting { it.copy(resolutionPreset = preset) }
    fun setDpi(dpi: Int) = updateSetting { it.copy(dpi = dpi.coerceIn(120, 240)) }
    fun setFps(fps: Int) = updateSetting { it.copy(fps = if (fps >= 60) 60 else 30) }
    fun setSoftwareDecoder(enabled: Boolean) = updateSetting { it.copy(useSoftwareDecoder = enabled) }
    fun setAutoFullScreen(enabled: Boolean) = updateSetting { it.copy(autoFullScreen = enabled) }
    fun setAutoConnectUsb(enabled: Boolean) = updateSetting { it.copy(autoConnectUsb = enabled) }
    fun setAutoListenWireless(enabled: Boolean) = updateSetting { it.copy(autoListenWireless = enabled) }
    fun setAutoConnectWifiOnLaunch(enabled: Boolean) {
        updateSetting { it.copy(autoConnectWifiOnLaunch = enabled) }
        if (enabled && activeSession == null) {
            startAutoWifiDialLoop()
        } else if (!enabled) {
            stopAutoWifiDialLoop()
        }
    }
    fun setAspectMode(mode: AspectScaleMode) = updateSetting { it.copy(aspectMode = mode) }
    fun setTcpPort(port: Int) = updateSetting { it.copy(tcpPort = port.coerceIn(1024, 65535)) }
    fun setLastHostIp(ip: String) = updateSetting { it.copy(lastHostIp = ip) }

    fun setAudioMode(mode: AudioRoutingMode) {
        updateSetting { it.copy(audioMode = mode) }
        activeSession?.updateAudioMode(mode)
    }

    fun setNightModePolicy(policy: NightModePolicy) {
        updateSetting { it.copy(nightModePolicy = policy) }
        val isNight = policy != NightModePolicy.DAY
        activeSession?.updateNightMode(isNight)
    }

    fun toggleLiveNightMode() {
        val currentNight = (connectionState.value as? ConnectionState.Connected)?.telemetry?.isNightModeActive
            ?: (config.value.nightModePolicy != NightModePolicy.DAY)
        val next = !currentNight
        setNightModePolicy(if (next) NightModePolicy.NIGHT else NightModePolicy.DAY)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun exportLogsText(): String = _logs.value.joinToString("\n") {
        "[${it.timestamp}] [${it.layer}/${it.severity}] ${it.message}"
    }

    private fun updateSetting(transform: (ReceiverConfig) -> ReceiverConfig) {
        viewModelScope.launch {
            settingsRepo.updateConfig(transform)
        }
    }

    private fun appendLog(layer: String, severity: LogSeverity, message: String) {
        val entry = DiagnosticEntry(
            id = logCounter.incrementAndGet(),
            timestamp = timeFormatter.format(Date()),
            layer = layer,
            severity = severity,
            message = message
        )
        _logs.update { current -> (listOf(entry) + current).take(120) }
    }

    private fun registerUsbReceiver() {
        if (usbReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(usbBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(usbBroadcastReceiver, filter)
        }
        usbReceiverRegistered = true
    }

    @Suppress("DEPRECATION")
    private fun extractUsbDevice(intent: Intent): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }

    override fun onCleared() {
        super.onCleared()
        activeSession?.disconnect()
        stopWifiListener()
        stopAutoWifiDialLoop()
        btTrigger.stop()
        wifiDirectAp.stopGroup()
        if (usbReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(usbBroadcastReceiver) }
            usbReceiverRegistered = false
        }
    }
}
