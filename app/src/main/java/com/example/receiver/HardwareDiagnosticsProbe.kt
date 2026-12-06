package com.example.receiver

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.media.H264VideoDecoder
import com.example.model.HardwareStatusSnapshot
import com.example.protocol.UsbAoaHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Probes real hardware and network interfaces on the Geely Monjaro head unit:
 * USB Host & attached Android handsets, Wi-Fi IPv4 + Hotspot Gateway IP,
 * Bluetooth readiness, Hardware/Software H.264 MediaCodecs, and TCP 5277 ping.
 */
class HardwareDiagnosticsProbe(private val context: Context) {

    fun collectSnapshot(): HardwareStatusSnapshot {
        val usbHostSupported = context.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        val usbDevices = usbManager?.deviceList?.values?.toList().orEmpty()
        val usbSummary = if (usbDevices.isEmpty()) {
            ""
        } else {
            usbDevices.joinToString(", ") { dev ->
                val aoaTag = if (UsbAoaHelper.isAoaDevice(dev)) " [AOA]" else ""
                val name = dev.productName ?: "VID:${dev.vendorId.toString(16)}"
                "$name$aoaTag"
            }
        }

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(activeNet)
        val wifiConnected = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

        val localIp = findLocalIpv4Address()
        val gatewayIp = detectGatewayIpv4(cm, localIp)

        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = btManager?.adapter

        return HardwareStatusSnapshot(
            usbHostSupported = usbHostSupported,
            attachedUsbCount = usbDevices.size,
            attachedUsbSummary = usbSummary,
            wifiConnected = wifiConnected,
            localIpAddress = localIp,
            gatewayIpAddress = gatewayIp,
            bluetoothAvailable = btAdapter != null,
            bluetoothEnabled = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false),
            hardwareH264DecoderName = H264VideoDecoder.selectAvcDecoderName(preferSoftware = false) ?: "Default AVC",
            softwareH264DecoderName = H264VideoDecoder.selectAvcDecoderName(preferSoftware = true) ?: "OMX.google.h264"
        )
    }

    suspend fun probeTcpEndpoint(host: String, port: Int): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val start = System.currentTimeMillis()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host.trim(), port), 1800)
            }
            (System.currentTimeMillis() - start).toInt().coerceAtLeast(1)
        }
    }

    private fun findLocalIpv4Address(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            val preferred = interfaces
                .filter { it.isUp && !it.isLoopback }
                .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("ap") }
            for (iface in preferred) {
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank()) return@runCatching ip
                    }
                }
            }
            "0.0.0.0"
        }.getOrDefault("0.0.0.0")
    }

    private fun detectGatewayIpv4(cm: ConnectivityManager?, localIp: String): String {
        runCatching {
            val activeNet = cm?.activeNetwork
            val linkProps = cm?.getLinkProperties(activeNet)
            val gw = linkProps?.routes
                ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }
                ?.gateway?.hostAddress
            if (!gw.isNullOrBlank() && gw != "0.0.0.0") {
                return gw
            }
        }
        // Derive likely hotspot gateway (x.y.z.1) from local IP if route info is restricted
        val parts = localIp.split(".")
        if (parts.size == 4 && localIp != "0.0.0.0") {
            return "${parts[0]}.${parts[1]}.${parts[2]}.1"
        }
        return "192.168.43.1"
    }
}
