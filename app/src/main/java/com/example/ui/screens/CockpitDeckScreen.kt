package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SettingsEthernet
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppLanguage
import com.example.model.AudioRoutingMode
import com.example.model.ConnectionState
import com.example.model.HardwareStatusSnapshot
import com.example.model.ReceiverConfig
import com.example.protocol.WifiDirectApInfo
import com.example.ui.MonjaroStrings
import com.example.ui.components.CockpitCard
import com.example.ui.components.CockpitSectionHeader
import com.example.ui.components.StatusPulseBadge
import com.example.ui.components.TelemetryChip
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitSurface
import com.example.ui.theme.CockpitSurfaceHigh
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSearching
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun CockpitDeckScreen(
    strings: MonjaroStrings,
    config: ReceiverConfig,
    connectionState: ConnectionState,
    hardwareStatus: HardwareStatusSnapshot,
    wifiDirectApInfo: WifiDirectApInfo,
    wirelessPermissionsMissing: Boolean,
    onRequestWirelessPermissions: () -> Unit,
    onToggleLanguage: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onScanUsb: () -> Unit,
    onTriggerNativeWireless: () -> Unit,
    onConnectWifiDirect: (String) -> Unit,
    onToggleAudioMode: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    var hostIpInput by rememberSaveable(config.lastHostIp) { mutableStateOf(config.lastHostIp) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        val isWideCockpit = maxWidth >= 720.dp

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Monjaro 2025 Cockpit Banner
            MonjaroHeroHeader(
                strings = strings,
                config = config,
                connectionState = connectionState,
                hardwareStatus = hardwareStatus,
                onToggleLanguage = onToggleLanguage,
                onStartListening = onStartListening,
                onStopListening = onStopListening,
                onOpenFullScreen = onOpenFullScreen,
                onDisconnect = onDisconnect
            )

            // Dual Transport Cards (side-by-side on Monjaro 12.3" landscape, stacked on compact portrait)
            if (isWideCockpit) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    UsbAoaReceiverCard(
                        strings = strings,
                        hardwareStatus = hardwareStatus,
                        config = config,
                        onScanUsb = onScanUsb,
                        onToggleAudioMode = onToggleAudioMode,
                        modifier = Modifier.weight(1f)
                    )
                    WirelessReceiverCard(
                        strings = strings,
                        config = config,
                        connectionState = connectionState,
                        hardwareStatus = hardwareStatus,
                        wifiDirectApInfo = wifiDirectApInfo,
                        hostIpInput = hostIpInput,
                        onHostIpChange = { hostIpInput = it },
                        wirelessPermissionsMissing = wirelessPermissionsMissing,
                        onRequestWirelessPermissions = onRequestWirelessPermissions,
                        onTriggerNativeWireless = onTriggerNativeWireless,
                        onUseGateway = { hostIpInput = hardwareStatus.gatewayIpAddress },
                        onConnectDirect = { onConnectWifiDirect(hostIpInput) },
                        modifier = Modifier.weight(1.25f)
                    )
                }
            } else {
                WirelessReceiverCard(
                    strings = strings,
                    config = config,
                    connectionState = connectionState,
                    hardwareStatus = hardwareStatus,
                    wifiDirectApInfo = wifiDirectApInfo,
                    hostIpInput = hostIpInput,
                    onHostIpChange = { hostIpInput = it },
                    wirelessPermissionsMissing = wirelessPermissionsMissing,
                    onRequestWirelessPermissions = onRequestWirelessPermissions,
                    onTriggerNativeWireless = onTriggerNativeWireless,
                    onUseGateway = { hostIpInput = hardwareStatus.gatewayIpAddress },
                    onConnectDirect = { onConnectWifiDirect(hostIpInput) },
                    modifier = Modifier.fillMaxWidth()
                )
                UsbAoaReceiverCard(
                    strings = strings,
                    hardwareStatus = hardwareStatus,
                    config = config,
                    onScanUsb = onScanUsb,
                    onToggleAudioMode = onToggleAudioMode,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun MonjaroHeroHeader(
    strings: MonjaroStrings,
    config: ReceiverConfig,
    connectionState: ConnectionState,
    hardwareStatus: HardwareStatusSnapshot,
    onToggleLanguage: () -> Unit,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onDisconnect: () -> Unit
) {
    val (badgeLabel, badgeColor, isPulsing) = when (connectionState) {
        is ConnectionState.Idle -> Triple(strings.statusIdle, TextMuted, false)
        is ConnectionState.Listening -> Triple(strings.statusListening, AuroraTeal, true)
        is ConnectionState.Handshaking -> Triple(strings.statusHandshaking, StatusSearching, true)
        is ConnectionState.Connected -> Triple(strings.statusConnected, StatusConnected, false)
        is ConnectionState.Error -> Triple(strings.statusError, StatusError, false)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(CockpitSurface)
            .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_monjaro_cockpit_1796511637990),
            contentDescription = strings.appTitle,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .matchParentSize()
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            ObsidianBg.copy(alpha = 0.94f),
                            ObsidianBg.copy(alpha = 0.78f),
                            ObsidianBg.copy(alpha = 0.88f)
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPulseBadge(
                    label = badgeLabel,
                    color = badgeColor,
                    pulsing = isPulsing,
                    modifier = Modifier.testTag("receiver_status_badge")
                )

                OutlinedButton(
                    onClick = onToggleLanguage,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("toggle_language_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (config.language == AppLanguage.AR) "EN" else "العربية",
                        color = ChampagneGold
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.heroReadyTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val dynamicSub = when (connectionState) {
                    is ConnectionState.Handshaking ->
                        if (config.language == AppLanguage.AR) connectionState.stageAr else connectionState.stageEn
                    is ConnectionState.Error ->
                        if (config.language == AppLanguage.AR) connectionState.messageAr else connectionState.messageEn
                    is ConnectionState.Connected ->
                        "${connectionState.telemetry.peerEndpoint} • ${connectionState.telemetry.videoWidth}×${connectionState.telemetry.videoHeight} • ${connectionState.telemetry.fps.toInt()} FPS"
                    else -> strings.heroReadyDesc
                }
                Text(
                    text = dynamicSub,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (connectionState is ConnectionState.Error) StatusError else TextSecondary
                )
            }

            // Primary Action Row (Large driving-safe 54dp targets)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (connectionState) {
                    is ConnectionState.Connected -> {
                        Button(
                            onClick = onOpenFullScreen,
                            modifier = Modifier
                                .height(54.dp)
                                .weight(1f)
                                .testTag("open_fullscreen_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuroraTeal,
                                contentColor = ObsidianBg
                            )
                        ) {
                            Icon(Icons.Filled.Fullscreen, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.enterFullScreenBtn, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("disconnect_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Filled.LinkOff, contentDescription = null, tint = StatusError)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.disconnectBtn, color = StatusError)
                        }
                    }

                    is ConnectionState.Listening -> {
                        FilledTonalButton(
                            onClick = onStopListening,
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("pause_receiver_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.pauseListeningBtn)
                        }
                        TelemetryChip(
                            icon = Icons.Outlined.SettingsEthernet,
                            label = "TCP :${config.tcpPort}",
                            value = hardwareStatus.localIpAddress,
                            accentColor = AuroraTeal
                        )
                    }

                    else -> {
                        Button(
                            onClick = onStartListening,
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("start_receiver_button"),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AuroraTeal,
                                contentColor = ObsidianBg
                            )
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(strings.startListeningBtn, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UsbAoaReceiverCard(
    strings: MonjaroStrings,
    hardwareStatus: HardwareStatusSnapshot,
    config: ReceiverConfig,
    onScanUsb: () -> Unit,
    onToggleAudioMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    CockpitCard(modifier = modifier) {
        CockpitSectionHeader(
            icon = Icons.Filled.Usb,
            title = strings.usbCardTitle,
            subtitle = strings.usbCardSubtitle,
            accent = AuroraTeal
        )
        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TelemetryChip(
                icon = Icons.Filled.Usb,
                label = strings.usbDevicesLabel,
                value = if (hardwareStatus.attachedUsbCount > 0) {
                    "${hardwareStatus.attachedUsbCount} (${hardwareStatus.attachedUsbSummary.take(18)})"
                } else {
                    if (hardwareStatus.usbHostSupported) strings.usbReadyTag else strings.usbUnsupportedTag
                },
                accentColor = if (hardwareStatus.attachedUsbCount > 0) StatusConnected else AuroraTeal,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onScanUsb,
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("usb_scan_connect_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AuroraTeal,
                    contentColor = ObsidianBg
                )
            ) {
                Icon(Icons.Filled.Usb, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.usbScanBtn, fontWeight = FontWeight.Bold)
            }

            OutlinedButton(
                onClick = onToggleAudioMode,
                modifier = Modifier
                    .height(52.dp)
                    .testTag("quick_audio_toggle_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                val isCarBt = config.audioMode == AudioRoutingMode.CAR_BLUETOOTH
                Icon(
                    imageVector = if (isCarBt) Icons.Filled.BluetoothAudio else Icons.Filled.Speaker,
                    contentDescription = strings.audioModeShort,
                    tint = ChampagneGold,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isCarBt) strings.audioCarBt else strings.audioDirectPcm,
                    color = ChampagneGold
                )
            }
        }
    }
}

@Composable
private fun WirelessReceiverCard(
    strings: MonjaroStrings,
    config: ReceiverConfig,
    connectionState: ConnectionState,
    hardwareStatus: HardwareStatusSnapshot,
    wifiDirectApInfo: WifiDirectApInfo,
    hostIpInput: String,
    onHostIpChange: (String) -> Unit,
    wirelessPermissionsMissing: Boolean,
    onRequestWirelessPermissions: () -> Unit,
    onTriggerNativeWireless: () -> Unit,
    onUseGateway: () -> Unit,
    onConnectDirect: () -> Unit,
    modifier: Modifier = Modifier
) {
    CockpitCard(
        modifier = modifier,
        accentBorder = ChampagneGold.copy(alpha = 0.35f)
    ) {
        CockpitSectionHeader(
            icon = Icons.Filled.Wifi,
            title = strings.wifiCardTitle,
            subtitle = strings.wifiCardSubtitle,
            accent = ChampagneGold
        )
        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            TelemetryChip(
                icon = Icons.Filled.Router,
                label = strings.wifiNativeApLabel,
                value = if (wifiDirectApInfo.active) {
                    wifiDirectApInfo.ssid
                } else {
                    "${hardwareStatus.localIpAddress}:${config.tcpPort}"
                },
                accentColor = if (wifiDirectApInfo.active) StatusConnected else ChampagneGold,
                modifier = Modifier.weight(1f)
            )
            val btActive = (connectionState as? ConnectionState.Listening)?.btTriggerRunning == true
            TelemetryChip(
                icon = Icons.Outlined.Speed,
                label = if (wifiDirectApInfo.active && wifiDirectApInfo.passphrase.isNotBlank()) {
                    if (config.language == AppLanguage.AR) "الرقم السري للشبكة" else "AP Password"
                } else {
                    if (btActive) strings.btTriggerActive else strings.btTriggerInactive
                },
                value = if (wifiDirectApInfo.active && wifiDirectApInfo.passphrase.isNotBlank()) {
                    wifiDirectApInfo.passphrase
                } else {
                    "${config.resolutionPreset.width}×${config.resolutionPreset.height} @${config.fps}"
                },
                accentColor = if (wifiDirectApInfo.active) AuroraTeal else if (btActive) StatusConnected else TextSecondary,
                modifier = Modifier.weight(1f)
            )
        }

        if (wirelessPermissionsMissing) {
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = onRequestWirelessPermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("grant_wireless_permissions_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = ChampagneGold)
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.grantNearbyWifiPermission, color = ChampagneGold)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Primary Action: Native Zero-Phone-Server Wireless Handshake
        Button(
            onClick = onTriggerNativeWireless,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("trigger_native_wireless_button"),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = ChampagneGold,
                contentColor = ObsidianBg
            )
        ) {
            Icon(Icons.Filled.Wifi, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text(strings.wifiNativeTriggerBtn, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Optional Direct IP fallback
        Text(
            text = strings.wifiDirectConnectLabel,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = hostIpInput,
                onValueChange = onHostIpChange,
                label = { Text(strings.phoneIpLabel) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ChampagneGold,
                    unfocusedBorderColor = CockpitBorder,
                    focusedContainerColor = CockpitSurfaceHigh,
                    unfocusedContainerColor = CockpitSurfaceHigh
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("phone_ip_input")
            )

            FilledTonalButton(
                onClick = onUseGateway,
                modifier = Modifier
                    .height(52.dp)
                    .testTag("use_gateway_ip_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = hardwareStatus.gatewayIpAddress,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily)
                )
            }

            OutlinedButton(
                onClick = onConnectDirect,
                modifier = Modifier
                    .height(52.dp)
                    .testTag("connect_wifi_direct_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(strings.connectNowBtn, color = ChampagneGold)
            }
        }
    }
}
