package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AppLanguage
import com.example.model.AspectScaleMode
import com.example.model.AudioRoutingMode
import com.example.model.NightModePolicy
import com.example.model.ReceiverConfig
import com.example.model.ResolutionPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.receiverDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "monjaro_link_prefs"
)

class ReceiverSettingsRepository(private val context: Context) {

    private object Keys {
        val RESOLUTION = stringPreferencesKey("resolution_preset")
        val DPI = intPreferencesKey("dpi")
        val FPS = intPreferencesKey("fps")
        val AUDIO_MODE = stringPreferencesKey("audio_mode")
        val SOFTWARE_DECODER = booleanPreferencesKey("use_software_decoder")
        val AUTO_FULL_SCREEN = booleanPreferencesKey("auto_full_screen")
        val AUTO_CONNECT_USB = booleanPreferencesKey("auto_connect_usb")
        val AUTO_LISTEN_WIRELESS = booleanPreferencesKey("auto_listen_wireless")
        val AUTO_CONNECT_WIFI_ON_LAUNCH = booleanPreferencesKey("auto_connect_wifi_on_launch")
        val NIGHT_MODE_POLICY = stringPreferencesKey("night_mode_policy")
        val ASPECT_MODE = stringPreferencesKey("aspect_mode")
        val LAST_HOST_IP = stringPreferencesKey("last_host_ip")
        val TCP_PORT = intPreferencesKey("tcp_port")
        val LANGUAGE = stringPreferencesKey("language")
    }

    val configFlow: Flow<ReceiverConfig> = context.receiverDataStore.data.map { prefs ->
        ReceiverConfig(
            resolutionPreset = prefs[Keys.RESOLUTION]
                ?.let { runCatching { ResolutionPreset.valueOf(it) }.getOrNull() }
                ?: ResolutionPreset.MONJARO_WIDE_1920x720,
            dpi = (prefs[Keys.DPI] ?: 160).coerceIn(120, 240),
            fps = if ((prefs[Keys.FPS] ?: 60) == 30) 30 else 60,
            audioMode = prefs[Keys.AUDIO_MODE]
                ?.let { runCatching { AudioRoutingMode.valueOf(it) }.getOrNull() }
                ?: AudioRoutingMode.CAR_BLUETOOTH,
            useSoftwareDecoder = prefs[Keys.SOFTWARE_DECODER] ?: false,
            autoFullScreen = prefs[Keys.AUTO_FULL_SCREEN] ?: true,
            autoConnectUsb = prefs[Keys.AUTO_CONNECT_USB] ?: true,
            autoListenWireless = prefs[Keys.AUTO_LISTEN_WIRELESS] ?: true,
            autoConnectWifiOnLaunch = prefs[Keys.AUTO_CONNECT_WIFI_ON_LAUNCH] ?: true,
            nightModePolicy = prefs[Keys.NIGHT_MODE_POLICY]
                ?.let { runCatching { NightModePolicy.valueOf(it) }.getOrNull() }
                ?: NightModePolicy.NIGHT,
            aspectMode = prefs[Keys.ASPECT_MODE]
                ?.let { runCatching { AspectScaleMode.valueOf(it) }.getOrNull() }
                ?: AspectScaleMode.FILL_WIDE,
            lastHostIp = prefs[Keys.LAST_HOST_IP]?.takeIf { it.isNotBlank() } ?: "192.168.43.1",
            tcpPort = (prefs[Keys.TCP_PORT] ?: 5277).coerceIn(1024, 65535),
            language = prefs[Keys.LANGUAGE]
                ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.AR
        )
    }

    suspend fun updateConfig(transform: (ReceiverConfig) -> ReceiverConfig) {
        context.receiverDataStore.edit { prefs ->
            val current = ReceiverConfig(
                resolutionPreset = prefs[Keys.RESOLUTION]
                    ?.let { runCatching { ResolutionPreset.valueOf(it) }.getOrNull() }
                    ?: ResolutionPreset.MONJARO_WIDE_1920x720,
                dpi = prefs[Keys.DPI] ?: 160,
                fps = prefs[Keys.FPS] ?: 60,
                audioMode = prefs[Keys.AUDIO_MODE]
                    ?.let { runCatching { AudioRoutingMode.valueOf(it) }.getOrNull() }
                    ?: AudioRoutingMode.CAR_BLUETOOTH,
                useSoftwareDecoder = prefs[Keys.SOFTWARE_DECODER] ?: false,
                autoFullScreen = prefs[Keys.AUTO_FULL_SCREEN] ?: true,
                autoConnectUsb = prefs[Keys.AUTO_CONNECT_USB] ?: true,
                autoListenWireless = prefs[Keys.AUTO_LISTEN_WIRELESS] ?: true,
                autoConnectWifiOnLaunch = prefs[Keys.AUTO_CONNECT_WIFI_ON_LAUNCH] ?: true,
                nightModePolicy = prefs[Keys.NIGHT_MODE_POLICY]
                    ?.let { runCatching { NightModePolicy.valueOf(it) }.getOrNull() }
                    ?: NightModePolicy.NIGHT,
                aspectMode = prefs[Keys.ASPECT_MODE]
                    ?.let { runCatching { AspectScaleMode.valueOf(it) }.getOrNull() }
                    ?: AspectScaleMode.FILL_WIDE,
                lastHostIp = prefs[Keys.LAST_HOST_IP] ?: "192.168.43.1",
                tcpPort = prefs[Keys.TCP_PORT] ?: 5277,
                language = prefs[Keys.LANGUAGE]
                    ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                    ?: AppLanguage.AR
            )
            val updated = transform(current)
            prefs[Keys.RESOLUTION] = updated.resolutionPreset.name
            prefs[Keys.DPI] = updated.dpi
            prefs[Keys.FPS] = updated.fps
            prefs[Keys.AUDIO_MODE] = updated.audioMode.name
            prefs[Keys.SOFTWARE_DECODER] = updated.useSoftwareDecoder
            prefs[Keys.AUTO_FULL_SCREEN] = updated.autoFullScreen
            prefs[Keys.AUTO_CONNECT_USB] = updated.autoConnectUsb
            prefs[Keys.AUTO_LISTEN_WIRELESS] = updated.autoListenWireless
            prefs[Keys.AUTO_CONNECT_WIFI_ON_LAUNCH] = updated.autoConnectWifiOnLaunch
            prefs[Keys.NIGHT_MODE_POLICY] = updated.nightModePolicy.name
            prefs[Keys.ASPECT_MODE] = updated.aspectMode.name
            prefs[Keys.LAST_HOST_IP] = updated.lastHostIp.trim()
            prefs[Keys.TCP_PORT] = updated.tcpPort
            prefs[Keys.LANGUAGE] = updated.language.name
        }
    }
}
