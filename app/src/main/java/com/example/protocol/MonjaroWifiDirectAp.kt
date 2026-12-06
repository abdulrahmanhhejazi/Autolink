package com.example.protocol

import android.annotation.SuppressLint
import android.content.Context
import android.net.wifi.p2p.WifiP2pGroup
import android.net.wifi.p2p.WifiP2pManager
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

data class WifiDirectApInfo(
    val active: Boolean = false,
    val ssid: String = "",
    val passphrase: String = "",
    val bssid: String = "", // Empty when redacted by Android (never send fake 02:00:00:00:00:00)
    val ipAddress: String = "192.168.49.1"
)

/**
 * Turns the Geely Monjaro Android head unit into a native Wi-Fi Direct Group Owner AP
 * so paired Android phones can auto-join and stream Wireless Android Auto directly
 * to TCP port 5277 — with ZERO Developer Mode and ZERO Head Unit Server on the phone!
 */
class MonjaroWifiDirectAp(
    private val context: Context,
    private val onLog: (String) -> Unit
) {
    private val manager: WifiP2pManager? =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null

    private val _apInfo = MutableStateFlow(WifiDirectApInfo())
    val apInfo: StateFlow<WifiDirectApInfo> = _apInfo.asStateFlow()

    @SuppressLint("MissingPermission")
    fun startGroup() {
        val mgr = manager ?: run {
            onLog("WIFI-AP: WifiP2pManager unavailable on this hardware")
            return
        }
        val ch = channel ?: mgr.initialize(context, Looper.getMainLooper(), null).also {
            channel = it
        }
        if (ch == null) {
            onLog("WIFI-AP: Failed to initialize Wi-Fi P2P channel")
            return
        }

        try {
            mgr.requestGroupInfo(ch) { existing ->
                if (existing != null && existing.isGroupOwner && !existing.networkName.isNullOrBlank()) {
                    publishGroup(existing)
                } else {
                    createFreshGroup(mgr, ch)
                }
            }
        } catch (se: SecurityException) {
            onLog("WIFI-AP: Missing Nearby Wi-Fi permission to start native Wireless AP")
        } catch (e: Exception) {
            onLog("WIFI-AP: Group query error (${e.message})")
        }
    }

    @SuppressLint("MissingPermission")
    private fun createFreshGroup(mgr: WifiP2pManager, ch: WifiP2pManager.Channel) {
        try {
            mgr.createGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    onLog("WIFI-AP: Created native Wi-Fi Direct AP on Monjaro screen")
                    // Query immediately and retry briefly if interface IP/SSID is still coming up
                    fetchGroupDetails(mgr, ch, retriesLeft = 4)
                }

                override fun onFailure(reason: Int) {
                    val reasonName = when (reason) {
                        WifiP2pManager.P2P_UNSUPPORTED -> "P2P_UNSUPPORTED"
                        WifiP2pManager.BUSY -> "BUSY"
                        else -> "ERROR($reason)"
                    }
                    onLog("WIFI-AP: createGroup returned $reasonName — checking active group")
                    fetchGroupDetails(mgr, ch, retriesLeft = 3)
                }
            })
        } catch (se: SecurityException) {
            onLog("WIFI-AP: Permission required to create Wi-Fi Direct AP")
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchGroupDetails(mgr: WifiP2pManager, ch: WifiP2pManager.Channel, retriesLeft: Int) {
        runCatching {
            mgr.requestGroupInfo(ch) { group ->
                if (group != null && !group.networkName.isNullOrBlank()) {
                    publishGroup(group)
                } else if (retriesLeft > 0) {
                    android.os.Handler(Looper.getMainLooper()).postDelayed(
                        { fetchGroupDetails(mgr, ch, retriesLeft - 1) },
                        600L
                    )
                }
            }
        }
    }

    private fun publishGroup(group: WifiP2pGroup) {
        val ssid = group.networkName ?: return
        val pass = group.passphrase ?: ""
        val ownerMac = group.owner?.deviceAddress
            ?.uppercase()
            ?.takeIf { isRealMacAddress(it) }
            ?: resolveRealP2pMac()
        val ip = resolveP2pIpv4()

        _apInfo.value = WifiDirectApInfo(
            active = true,
            ssid = ssid,
            passphrase = pass,
            bssid = ownerMac,
            ipAddress = ip
        )
        val macNote = if (ownerMac.isNotBlank()) "BSSID=$ownerMac" else "BSSID=auto"
        onLog("WIFI-AP: Active AP '$ssid' @ $ip ($macNote)")
    }

    fun stopGroup() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.removeGroup(ch, null)
        }
        _apInfo.value = WifiDirectApInfo(active = false)
    }

    private fun isRealMacAddress(mac: String): Boolean {
        val upper = mac.trim().uppercase()
        if (!upper.matches(Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$"))) return false
        if (upper == "02:00:00:00:00:00" || upper == "00:00:00:00:00:00" || upper == "FF:FF:FF:FF:FF:FF") {
            return false
        }
        return true
    }

    private fun resolveRealP2pMac(): String {
        // 1. Try NetworkInterface hardwareAddress for p2p* interface
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val p2p = interfaces.firstOrNull { it.name.startsWith("p2p") && it.hardwareAddress != null }
            val macBytes = p2p?.hardwareAddress
            if (macBytes != null && macBytes.size == 6) {
                val formatted = macBytes.joinToString(":") { b -> "%02X".format(b) }
                if (isRealMacAddress(formatted)) return formatted
            }
        }
        // 2. Try /sys/class/net/p2p*/address (often readable on Android head units)
        runCatching {
            val netDir = File("/sys/class/net")
            val p2pDir = netDir.listFiles()?.firstOrNull { it.name.startsWith("p2p") }
            val addrFile = p2pDir?.let { File(it, "address") }
            if (addrFile != null && addrFile.canRead()) {
                val raw = addrFile.readText().trim().uppercase()
                if (isRealMacAddress(raw)) return raw
            }
        }
        // Return empty so WifiInfoResponse omits BSSID rather than sending Android's fake 02:00:00:00:00:00
        return ""
    }

    private fun resolveP2pIpv4(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val p2p = interfaces.firstOrNull { it.name.startsWith("p2p") && it.isUp }
            p2p?.inetAddresses?.toList()
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
                ?: "192.168.49.1"
        }.getOrDefault("192.168.49.1")
    }
}
