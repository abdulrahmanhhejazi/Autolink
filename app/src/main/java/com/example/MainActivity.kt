package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.AppDestination
import com.example.model.AppLanguage
import com.example.model.AspectScaleMode
import com.example.model.AudioRoutingMode
import com.example.model.ConnectionState
import com.example.ui.screens.CockpitDeckScreen
import com.example.ui.screens.DiagnosticsScreen
import com.example.ui.screens.MonjaroGuideScreen
import com.example.ui.screens.ProjectionScreen
import com.example.ui.screens.SettingsTuningScreen
import com.example.ui.stringsFor
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraTealContainer
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.MonjaroLinkTheme
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.ReceiverViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: ReceiverViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = false
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = false

        handleIncomingUsbIntent(intent)

        setContent {
            MonjaroLinkTheme {
                MonjaroLinkApp(
                    viewModel = viewModel,
                    onImmersiveModeChanged = { immersive -> applyImmersiveSystemBars(immersive) }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingUsbIntent(intent)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (isForwardableSteeringKey(keyCode) && viewModel.connectionState.value is ConnectionState.Connected) {
            viewModel.forwardSteeringKey(keyCode, isDown = true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (isForwardableSteeringKey(keyCode) && viewModel.connectionState.value is ConnectionState.Connected) {
            viewModel.forwardSteeringKey(keyCode, isDown = false)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun isForwardableSteeringKey(keyCode: Int): Boolean = keyCode in setOf(
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_VOICE_ASSIST,
        KeyEvent.KEYCODE_CALL,
        KeyEvent.KEYCODE_ENDCALL
    )

    @Suppress("DEPRECATION")
    private fun handleIncomingUsbIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            device?.let { viewModel.handleUsbIntentDevice(it) }
        }
    }

    private fun applyImmersiveSystemBars(immersive: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (immersive) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private data class NavTabItem(
    val destination: AppDestination,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun MonjaroLinkApp(
    viewModel: ReceiverViewModel,
    onImmersiveModeChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val config by viewModel.config.collectAsStateWithLifecycle()
    val connectionState by viewModel.connectionState.collectAsStateWithLifecycle()
    val destination by viewModel.destination.collectAsStateWithLifecycle()
    val hardwareStatus by viewModel.hardwareStatus.collectAsStateWithLifecycle()
    val wifiDirectApInfo by viewModel.wifiDirectApInfo.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val tcpProbeResult by viewModel.tcpProbeResult.collectAsStateWithLifecycle()

    val strings = remember(config.language) { stringsFor(config.language) }
    val layoutDirection = if (config.language == AppLanguage.AR) LayoutDirection.Rtl else LayoutDirection.Ltr

    fun computeWirelessPermissionsMissing(): Boolean {
        val btMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        val wifiP2pMissing = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        }
        return btMissing || wifiP2pMissing
    }

    var wirelessPermissionsMissing by remember { mutableStateOf(computeWirelessPermissionsMissing()) }
    var micPermissionMissing by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        )
    }

    val wirelessPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        wirelessPermissionsMissing = computeWirelessPermissionsMissing()
        viewModel.startReceiverListeners()
    }

    val requestWirelessPerms = {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
                add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
        wirelessPermissionLauncher.launch(perms.toTypedArray())
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micPermissionMissing = !granted
    }

    LaunchedEffect(destination) {
        onImmersiveModeChanged(destination == AppDestination.PROJECTION)
    }
    DisposableEffect(Unit) {
        onDispose { onImmersiveModeChanged(false) }
    }

    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        if (destination == AppDestination.PROJECTION) {
            ProjectionScreen(
                strings = strings,
                config = config,
                connectionState = connectionState,
                onAttachSurface = viewModel::attachProjectionSurface,
                onTouchEvent = viewModel::forwardTouchEvent,
                onToggleAudioMode = {
                    val next = if (config.audioMode == AudioRoutingMode.CAR_BLUETOOTH) {
                        AudioRoutingMode.DIRECT_PCM
                    } else {
                        AudioRoutingMode.CAR_BLUETOOTH
                    }
                    viewModel.setAudioMode(next)
                },
                onToggleNightMode = viewModel::toggleLiveNightMode,
                onToggleAspectMode = {
                    val next = if (config.aspectMode == AspectScaleMode.FILL_WIDE) {
                        AspectScaleMode.FIT_CONTAIN
                    } else {
                        AspectScaleMode.FILL_WIDE
                    }
                    viewModel.setAspectMode(next)
                },
                onReturnToDashboard = { viewModel.navigateTo(AppDestination.COCKPIT) },
                onDisconnect = viewModel::disconnectSession
            )
        } else {
            if (destination != AppDestination.COCKPIT) {
                BackHandler { viewModel.navigateTo(AppDestination.COCKPIT) }
            }

            val navItems = buildList {
                add(
                    NavTabItem(
                        destination = AppDestination.COCKPIT,
                        label = strings.navCockpit,
                        selectedIcon = Icons.Filled.DirectionsCar,
                        unselectedIcon = Icons.Outlined.DirectionsCar,
                        testTag = "nav_cockpit"
                    )
                )
                if (connectionState is ConnectionState.Connected) {
                    add(
                        NavTabItem(
                            destination = AppDestination.PROJECTION,
                            label = strings.navProjection,
                            selectedIcon = Icons.Filled.Fullscreen,
                            unselectedIcon = Icons.Outlined.Fullscreen,
                            testTag = "nav_projection"
                        )
                    )
                }
                add(
                    NavTabItem(
                        destination = AppDestination.SETTINGS,
                        label = strings.navSettings,
                        selectedIcon = Icons.Filled.Tune,
                        unselectedIcon = Icons.Outlined.Tune,
                        testTag = "nav_settings"
                    )
                )
                add(
                    NavTabItem(
                        destination = AppDestination.DIAGNOSTICS,
                        label = strings.navDiagnostics,
                        selectedIcon = Icons.Filled.MonitorHeart,
                        unselectedIcon = Icons.Outlined.MonitorHeart,
                        testTag = "nav_diagnostics"
                    )
                )
                add(
                    NavTabItem(
                        destination = AppDestination.GUIDE,
                        label = strings.navGuide,
                        selectedIcon = Icons.Filled.HelpOutline,
                        unselectedIcon = Icons.Outlined.HelpOutline,
                        testTag = "nav_guide"
                    )
                )
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBg)
            ) {
                // Automotive 12.3" landscape / tablet uses side NavigationRail; portrait uses bottom NavigationBar
                val useNavigationRail = maxWidth >= 680.dp

                if (useNavigationRail) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        NavigationRail(
                            containerColor = CockpitSurface,
                            modifier = Modifier.fillMaxHeight()
                        ) {
                            navItems.forEach { item ->
                                val selected = destination == item.destination
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { viewModel.navigateTo(item.destination) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                            contentDescription = item.label
                                        )
                                    },
                                    label = { Text(item.label, style = MaterialTheme.typography.bodySmall) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = AuroraTeal,
                                        selectedTextColor = AuroraTeal,
                                        indicatorColor = AuroraTealContainer,
                                        unselectedIconColor = TextSecondary,
                                        unselectedTextColor = TextSecondary
                                    ),
                                    modifier = Modifier.testTag(item.testTag)
                                )
                            }
                        }

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            DestinationContent(
                                destination = destination,
                                strings = strings,
                                config = config,
                                connectionState = connectionState,
                                hardwareStatus = hardwareStatus,
                                wifiDirectApInfo = wifiDirectApInfo,
                                logs = logs,
                                tcpProbeResult = tcpProbeResult,
                                wirelessPermissionsMissing = wirelessPermissionsMissing,
                                micPermissionMissing = micPermissionMissing,
                                onRequestWirelessPermissions = requestWirelessPerms,
                                onRequestMicPermission = {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                viewModel = viewModel
                            )
                        }
                    }
                } else {
                    Scaffold(
                        containerColor = ObsidianBg,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        bottomBar = {
                            NavigationBar(
                                containerColor = CockpitSurface,
                                tonalElevation = 0.dp,
                                windowInsets = WindowInsets.navigationBars
                            ) {
                                navItems.forEach { item ->
                                    val selected = destination == item.destination
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { viewModel.navigateTo(item.destination) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        },
                                        label = { Text(item.label, style = MaterialTheme.typography.bodySmall) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = AuroraTeal,
                                            selectedTextColor = AuroraTeal,
                                            indicatorColor = AuroraTealContainer,
                                            unselectedIconColor = TextSecondary,
                                            unselectedTextColor = TextSecondary
                                        ),
                                        modifier = Modifier.testTag(item.testTag)
                                    )
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            DestinationContent(
                                destination = destination,
                                strings = strings,
                                config = config,
                                connectionState = connectionState,
                                hardwareStatus = hardwareStatus,
                                wifiDirectApInfo = wifiDirectApInfo,
                                logs = logs,
                                tcpProbeResult = tcpProbeResult,
                                wirelessPermissionsMissing = wirelessPermissionsMissing,
                                micPermissionMissing = micPermissionMissing,
                                onRequestWirelessPermissions = requestWirelessPerms,
                                onRequestMicPermission = {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                },
                                viewModel = viewModel
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationContent(
    destination: AppDestination,
    strings: com.example.ui.MonjaroStrings,
    config: com.example.model.ReceiverConfig,
    connectionState: ConnectionState,
    hardwareStatus: com.example.model.HardwareStatusSnapshot,
    wifiDirectApInfo: com.example.protocol.WifiDirectApInfo,
    logs: List<com.example.model.DiagnosticEntry>,
    tcpProbeResult: String?,
    wirelessPermissionsMissing: Boolean,
    micPermissionMissing: Boolean,
    onRequestWirelessPermissions: () -> Unit,
    onRequestMicPermission: () -> Unit,
    viewModel: ReceiverViewModel
) {
    when (destination) {
        AppDestination.COCKPIT -> CockpitDeckScreen(
            strings = strings,
            config = config,
            connectionState = connectionState,
            hardwareStatus = hardwareStatus,
            wifiDirectApInfo = wifiDirectApInfo,
            wirelessPermissionsMissing = wirelessPermissionsMissing,
            onRequestWirelessPermissions = onRequestWirelessPermissions,
            onToggleLanguage = {
                val next = if (config.language == AppLanguage.AR) AppLanguage.EN else AppLanguage.AR
                viewModel.setLanguage(next)
            },
            onStartListening = viewModel::startReceiverListeners,
            onStopListening = viewModel::stopReceiverListeners,
            onScanUsb = { viewModel.scanAndConnectUsb(silentIfEmpty = false) },
            onTriggerNativeWireless = viewModel::triggerNativeWirelessHandshake,
            onConnectWifiDirect = { ip -> viewModel.connectToPhoneWifiServer(ip, config.tcpPort) },
            onToggleAudioMode = {
                val next = if (config.audioMode == AudioRoutingMode.CAR_BLUETOOTH) {
                    AudioRoutingMode.DIRECT_PCM
                } else {
                    AudioRoutingMode.CAR_BLUETOOTH
                }
                viewModel.setAudioMode(next)
            },
            onOpenFullScreen = { viewModel.navigateTo(AppDestination.PROJECTION) },
            onDisconnect = viewModel::disconnectSession
        )

        AppDestination.SETTINGS -> SettingsTuningScreen(
            strings = strings,
            config = config,
            micPermissionMissing = micPermissionMissing,
            onRequestMicPermission = onRequestMicPermission,
            onSelectResolution = viewModel::setResolutionPreset,
            onDpiChange = viewModel::setDpi,
            onFpsChange = viewModel::setFps,
            onSoftwareDecoderChange = viewModel::setSoftwareDecoder,
            onAudioModeChange = viewModel::setAudioMode,
            onAutoFullScreenChange = viewModel::setAutoFullScreen,
            onAutoUsbChange = viewModel::setAutoConnectUsb,
            onAutoWirelessChange = viewModel::setAutoListenWireless,
            onAutoWifiLaunchChange = viewModel::setAutoConnectWifiOnLaunch,
            onNightModePolicyChange = viewModel::setNightModePolicy,
            onLanguageChange = viewModel::setLanguage
        )

        AppDestination.DIAGNOSTICS -> DiagnosticsScreen(
            strings = strings,
            config = config,
            hardwareStatus = hardwareStatus,
            logs = logs,
            tcpProbeResult = tcpProbeResult,
            onRefreshProbe = viewModel::refreshHardwareStatus,
            onRunTcpProbe = { viewModel.runTcpDiagnosticProbe(config.lastHostIp, config.tcpPort) },
            onClearLogs = viewModel::clearLogs,
            onExportLogsText = viewModel::exportLogsText
        )

        AppDestination.GUIDE -> MonjaroGuideScreen(
            strings = strings,
            language = config.language
        )

        AppDestination.PROJECTION -> Unit
    }
}
