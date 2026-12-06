package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.DiagnosticEntry
import com.example.model.HardwareStatusSnapshot
import com.example.model.LogSeverity
import com.example.model.ReceiverConfig
import com.example.ui.MonjaroStrings
import com.example.ui.components.CockpitCard
import com.example.ui.components.CockpitSectionHeader
import com.example.ui.components.TelemetryChip
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitSurfaceHigh
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusConnected
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusInfo
import com.example.ui.theme.StatusSearching
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextSecondary

@Composable
fun DiagnosticsScreen(
    strings: MonjaroStrings,
    config: ReceiverConfig,
    hardwareStatus: HardwareStatusSnapshot,
    logs: List<DiagnosticEntry>,
    tcpProbeResult: String?,
    onRefreshProbe: () -> Unit,
    onRunTcpProbe: () -> Unit,
    onClearLogs: () -> Unit,
    onExportLogsText: () -> String,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.diagnosticsTitle,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            OutlinedButton(
                onClick = onRefreshProbe,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("refresh_probe_button"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = AuroraTeal)
                Spacer(modifier = Modifier.width(6.dp))
                Text(strings.refreshProbeBtn, color = AuroraTeal)
            }
        }

        // Hardware & Network Telemetry Grid
        CockpitCard {
            CockpitSectionHeader(
                icon = Icons.Filled.Memory,
                title = strings.hardwareSummaryTitle,
                accent = AuroraTeal
            )
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryChip(
                    icon = Icons.Filled.Usb,
                    label = "USB Host / AOA",
                    value = if (hardwareStatus.usbHostSupported) {
                        "OK (${hardwareStatus.attachedUsbCount} dev)"
                    } else "Unavailable",
                    accentColor = if (hardwareStatus.usbHostSupported) StatusConnected else StatusError,
                    modifier = Modifier.weight(1f)
                )
                TelemetryChip(
                    icon = Icons.Filled.Wifi,
                    label = "Wi-Fi Local / GW",
                    value = "${hardwareStatus.localIpAddress} -> ${hardwareStatus.gatewayIpAddress}",
                    accentColor = if (hardwareStatus.wifiConnected) AuroraTeal else StatusSearching,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TelemetryChip(
                    icon = Icons.Filled.Bluetooth,
                    label = "Bluetooth Stack",
                    value = when {
                        !hardwareStatus.bluetoothAvailable -> "None"
                        hardwareStatus.bluetoothEnabled -> "ON (RFCOMM)"
                        else -> "OFF"
                    },
                    accentColor = if (hardwareStatus.bluetoothEnabled) StatusConnected else StatusSearching,
                    modifier = Modifier.weight(1f)
                )
                TelemetryChip(
                    icon = Icons.Filled.Memory,
                    label = "H.264 Decoder",
                    value = if (config.useSoftwareDecoder) {
                        hardwareStatus.softwareH264DecoderName
                    } else {
                        hardwareStatus.hardwareH264DecoderName
                    },
                    accentColor = ChampagneGold,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onRunTcpProbe,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("test_tcp_5277_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ChampagneGold,
                        contentColor = ObsidianBg
                    )
                ) {
                    Icon(Icons.Filled.NetworkCheck, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("${strings.testTcp5277Btn} (${config.lastHostIp})", fontWeight = FontWeight.Bold)
                }

                if (!tcpProbeResult.isNullOrBlank()) {
                    Text(
                        text = tcpProbeResult,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = if (tcpProbeResult.startsWith("OK")) StatusConnected else StatusSearching,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Live AAP Protocol Log Console
        CockpitCard(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = null,
                        tint = AuroraTeal,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = strings.liveLogTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { clipboard.setText(AnnotatedString(onExportLogsText())) },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("copy_logs_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = strings.copyLogsBtn, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.copyLogsBtn)
                    }
                    OutlinedButton(
                        onClick = onClearLogs,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("clear_logs_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.DeleteSweep, contentDescription = strings.clearLogsBtn, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.clearLogsBtn)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (logs.isEmpty()) {
                Text(
                    text = strings.emptyLogsHint,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(ObsidianBg)
                        .border(1.dp, CockpitBorder, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(logs, key = { it.id }) { entry ->
                        val sevColor = when (entry.severity) {
                            LogSeverity.SUCCESS -> StatusConnected
                            LogSeverity.WARN -> StatusSearching
                            LogSeverity.ERROR -> StatusError
                            LogSeverity.INFO -> StatusInfo
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = entry.timestamp,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextMuted
                            )
                            Text(
                                text = "[${entry.layer}]",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = sevColor
                            )
                            Text(
                                text = entry.message,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = TextSecondary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}
