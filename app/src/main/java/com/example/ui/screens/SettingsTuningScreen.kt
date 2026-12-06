package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.model.AudioRoutingMode
import com.example.model.NightModePolicy
import com.example.model.ReceiverConfig
import com.example.model.ResolutionPreset
import com.example.ui.MonjaroStrings
import com.example.ui.components.CockpitCard
import com.example.ui.components.CockpitSectionHeader
import com.example.ui.theme.AuroraTeal
import com.example.ui.theme.AuroraTealContainer
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.ChampagneGoldContainer
import com.example.ui.theme.CockpitBorder
import com.example.ui.theme.CockpitSurfaceHigh
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextSecondary
import kotlin.math.roundToInt

@Composable
fun SettingsTuningScreen(
    strings: MonjaroStrings,
    config: ReceiverConfig,
    micPermissionMissing: Boolean,
    onRequestMicPermission: () -> Unit,
    onSelectResolution: (ResolutionPreset) -> Unit,
    onDpiChange: (Int) -> Unit,
    onFpsChange: (Int) -> Unit,
    onSoftwareDecoderChange: (Boolean) -> Unit,
    onAudioModeChange: (AudioRoutingMode) -> Unit,
    onAutoFullScreenChange: (Boolean) -> Unit,
    onAutoUsbChange: (Boolean) -> Unit,
    onAutoWirelessChange: (Boolean) -> Unit,
    onAutoWifiLaunchChange: (Boolean) -> Unit,
    onNightModePolicyChange: (NightModePolicy) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = strings.settingsTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        // 1. Display & Resolution Presets for Monjaro 12.3"
        CockpitCard {
            CockpitSectionHeader(
                icon = Icons.Filled.AspectRatio,
                title = strings.displaySectionTitle,
                accent = AuroraTeal
            )
            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = strings.resolutionLabel,
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ResolutionPreset.entries.forEach { preset ->
                    val selected = config.resolutionPreset == preset
                    SelectableOptionRow(
                        title = if (config.language == AppLanguage.AR) preset.labelAr else preset.labelEn,
                        subtitle = "${preset.width} × ${preset.height} px",
                        selected = selected,
                        accent = AuroraTeal,
                        testTag = "res_preset_${preset.name.lowercase()}",
                        onClick = { onSelectResolution(preset) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.dpiLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary
                )
                Text(
                    text = "${config.dpi} DPI",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                    color = AuroraTeal
                )
            }
            Slider(
                value = config.dpi.toFloat(),
                onValueChange = { onDpiChange((it / 10f).roundToInt() * 10) },
                valueRange = 120f..240f,
                steps = 11,
                colors = SliderDefaults.colors(
                    thumbColor = AuroraTeal,
                    activeTrackColor = AuroraTeal
                ),
                modifier = Modifier.testTag("dpi_slider")
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.fpsLabel,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(30, 60).forEach { fps ->
                        FilterChip(
                            selected = config.fps == fps,
                            onClick = { onFpsChange(fps) },
                            label = {
                                Text(
                                    text = "$fps FPS",
                                    fontFamily = JetBrainsMonoFamily
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AuroraTealContainer,
                                selectedLabelColor = AuroraTeal
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("fps_chip_$fps")
                        )
                    }
                }
            }
        }

        // 2. Audio Routing (Car Bluetooth default vs Direct PCM)
        CockpitCard(accentBorder = ChampagneGold.copy(alpha = 0.35f)) {
            CockpitSectionHeader(
                icon = Icons.Filled.BluetoothAudio,
                title = strings.audioSectionTitle,
                accent = ChampagneGold
            )
            Spacer(modifier = Modifier.height(12.dp))

            SelectableOptionRow(
                title = strings.audioCarBt,
                subtitle = strings.audioCarBtDesc,
                selected = config.audioMode == AudioRoutingMode.CAR_BLUETOOTH,
                accent = ChampagneGold,
                testTag = "audio_mode_car_bt",
                onClick = { onAudioModeChange(AudioRoutingMode.CAR_BLUETOOTH) }
            )
            Spacer(modifier = Modifier.height(8.dp))
            SelectableOptionRow(
                title = strings.audioDirectPcm,
                subtitle = strings.audioDirectPcmDesc,
                selected = config.audioMode == AudioRoutingMode.DIRECT_PCM,
                accent = AuroraTeal,
                testTag = "audio_mode_direct_pcm",
                onClick = { onAudioModeChange(AudioRoutingMode.DIRECT_PCM) }
            )

            if (config.audioMode == AudioRoutingMode.DIRECT_PCM && micPermissionMissing) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onRequestMicPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("grant_mic_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null, tint = AuroraTeal)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(strings.grantMicPermission, color = AuroraTeal)
                }
            }
        }

        // 3. Video Decoder (Snapdragon 8155 Hardware vs Software Fallback)
        CockpitCard {
            CockpitSectionHeader(
                icon = Icons.Filled.Memory,
                title = strings.codecSectionTitle,
                accent = AuroraTeal
            )
            Spacer(modifier = Modifier.height(12.dp))
            ToggleSettingRow(
                title = strings.softwareDecoderLabel,
                subtitle = strings.softwareDecoderDesc,
                checked = config.useSoftwareDecoder,
                testTag = "software_decoder_switch",
                onCheckedChange = onSoftwareDecoderChange
            )
        }

        // 4. Receiver Automation & Map Theme
        CockpitCard {
            CockpitSectionHeader(
                icon = Icons.Filled.Tune,
                title = strings.behaviorSectionTitle,
                accent = AuroraTeal
            )
            Spacer(modifier = Modifier.height(12.dp))

            ToggleSettingRow(
                title = strings.autoFullScreenLabel,
                checked = config.autoFullScreen,
                testTag = "auto_fullscreen_switch",
                onCheckedChange = onAutoFullScreenChange
            )
            ToggleSettingRow(
                title = strings.autoUsbLabel,
                checked = config.autoConnectUsb,
                testTag = "auto_usb_switch",
                onCheckedChange = onAutoUsbChange
            )
            ToggleSettingRow(
                title = strings.autoWirelessLabel,
                checked = config.autoListenWireless,
                testTag = "auto_wireless_switch",
                onCheckedChange = onAutoWirelessChange
            )
            ToggleSettingRow(
                title = strings.autoWifiLaunchLabel,
                checked = config.autoConnectWifiOnLaunch,
                testTag = "auto_wifi_launch_switch",
                onCheckedChange = onAutoWifiLaunchChange
            )

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = strings.nightModeLabel,
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    NightModePolicy.AUTO to strings.nightAuto,
                    NightModePolicy.NIGHT to strings.nightAlways,
                    NightModePolicy.DAY to strings.dayAlways
                ).forEach { (policy, label) ->
                    FilterChip(
                        selected = config.nightModePolicy == policy,
                        onClick = { onNightModePolicyChange(policy) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AuroraTealContainer,
                            selectedLabelColor = AuroraTeal
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("night_policy_${policy.name.lowercase()}")
                    )
                }
            }
        }

        // 5. Language Switch
        CockpitCard {
            CockpitSectionHeader(
                icon = Icons.Filled.Language,
                title = strings.languageSectionTitle,
                accent = ChampagneGold
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = config.language == AppLanguage.AR,
                    onClick = { onLanguageChange(AppLanguage.AR) },
                    label = { Text("العربية (RTL)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ChampagneGoldContainer,
                        selectedLabelColor = ChampagneGold
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("lang_ar_chip")
                )
                FilterChip(
                    selected = config.language == AppLanguage.EN,
                    onClick = { onLanguageChange(AppLanguage.EN) },
                    label = { Text("English (LTR)") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ChampagneGoldContainer,
                        selectedLabelColor = ChampagneGold
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("lang_en_chip")
                )
            }
        }
    }
}

@Composable
private fun SelectableOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else CockpitSurfaceHigh,
        border = BorderStroke(1.dp, if (selected) accent else CockpitBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Speaker,
                    contentDescription = null,
                    tint = Color.Transparent
                )
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = AuroraTeal
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}
