package com.example.protocol

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import com.example.model.TransportKind
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

interface AapTransport : Closeable {
    val kind: TransportKind
    val peerDescription: String
    fun readExact(length: Int): ByteArray?
    fun writeBytes(data: ByteArray): Boolean
}

/**
 * Wi-Fi TCP Socket Transport (used for both Listening Server on Port 5277
 * and Direct Client to Phone Head Unit Server on Port 5277).
 */
class WifiSocketTransport(
    private val socket: Socket,
    override val kind: TransportKind,
    override val peerDescription: String
) : AapTransport {

    private val input: InputStream
    private val output: OutputStream
    private val writeLock = Any()

    init {
        socket.tcpNoDelay = true
        socket.keepAlive = true
        socket.soTimeout = 0
        input = socket.getInputStream()
        output = socket.getOutputStream()
    }

    override fun readExact(length: Int): ByteArray? {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = try {
                input.read(buf, offset, length - offset)
            } catch (_: Exception) {
                return null
            }
            if (read < 0) return null
            offset += read
        }
        return buf
    }

    override fun writeBytes(data: ByteArray): Boolean {
        synchronized(writeLock) {
            return try {
                output.write(data)
                output.flush()
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        fun connectClient(host: String, port: Int, timeoutMs: Int = 5000): WifiSocketTransport {
            val socket = Socket()
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            return WifiSocketTransport(
                socket = socket,
                kind = TransportKind.WIFI_CLIENT,
                peerDescription = "$host:$port"
            )
        }

        fun acceptServer(serverSocket: ServerSocket): WifiSocketTransport {
            val client = serverSocket.accept()
            val remote = client.inetAddress?.hostAddress ?: "Wi-Fi Phone"
            return WifiSocketTransport(
                socket = client,
                kind = TransportKind.WIFI_SERVER,
                peerDescription = "$remote:${client.port}"
            )
        }
    }
}

/**
 * USB Host Mode — Android Open Accessory (AOA 2.0) Handshake & Bulk Transport.
 * Allows Geely Monjaro's USB data port to switch an attached Android phone into
 * Android Auto Accessory Mode and stream AAP frames directly over USB bulk pipes.
 */
object UsbAoaHelper {
    const val GOOGLE_VID = 0x18D1
    val AOA_PIDS = setOf(0x2D00, 0x2D01, 0x2D04, 0x2D05)

    private const val AOA_GET_PROTOCOL = 51 // 0x33
    private const val AOA_SEND_STRING = 52  // 0x34
    private const val AOA_START_ACCESSORY = 53 // 0x35

    fun isAoaDevice(device: UsbDevice): Boolean =
        device.vendorId == GOOGLE_VID && device.productId in AOA_PIDS

    private val KNOWN_PHONE_VIDS = setOf(
        0x18D1, // Google / Pixel / AOA
        0x04E8, // Samsung
        0x2717, // Xiaomi
        0x2A70, // OnePlus
        0x12D1, // Huawei / Honor
        0x22B8, // Motorola
        0x22D9, // Oppo / Realme
        0x2D95, // Vivo
        0x0FCE, // Sony
        0x05C6, // Qualcomm / Nothing
        0x19D2, // ZTE
        0x0B05  // Asus
    )

    fun isLikelyAndroidPhone(device: UsbDevice): Boolean {
        if (isAoaDevice(device)) return true
        // Skip internal car USB hubs, HID, audio, video, and wireless dongles
        if (device.deviceClass in setOf(
                UsbConstants.USB_CLASS_HUB,
                UsbConstants.USB_CLASS_HID,
                UsbConstants.USB_CLASS_AUDIO,
                UsbConstants.USB_CLASS_VIDEO,
                UsbConstants.USB_CLASS_WIRELESS_CONTROLLER,
                UsbConstants.USB_CLASS_MASS_STORAGE
            )
        ) return false
        return device.vendorId in KNOWN_PHONE_VIDS
    }

    /**
     * Initiates AOA 2.0 mode switch on a standard Android phone connected via USB.
     * Returns true if the device accepted the switch command (it will re-enumerate as an AOA device).
     */
    fun switchPhoneToAoaMode(
        usbManager: UsbManager,
        device: UsbDevice,
        onLog: (String) -> Unit
    ): Boolean {
        val conn = usbManager.openDevice(device) ?: run {
            onLog("USB: Unable to open device ${device.deviceName}")
            return false
        }
        return try {
            val protocolBuf = ByteArray(2)
            val protoResult = conn.controlTransfer(
                0xC0, // DIR_IN | TYPE_VENDOR
                AOA_GET_PROTOCOL,
                0,
                0,
                protocolBuf,
                protocolBuf.size,
                1500
            )
            if (protoResult < 0) {
                onLog("USB: Device ${device.productName ?: device.deviceName} does not report AOA protocol (rc=$protoResult)")
                return false
            }
            val aoaVersion = (protocolBuf[0].toInt() and 0xFF) or ((protocolBuf[1].toInt() and 0xFF) shl 8)
            onLog("USB: AOA version $aoaVersion supported by ${device.productName ?: "Android Phone"}")
            if (aoaVersion < 1) return false

            sendAoaString(conn, 0, "Android")
            sendAoaString(conn, 1, "Android Auto")
            sendAoaString(conn, 2, "Monjaro Link Receiver")
            sendAoaString(conn, 3, "2.0")
            sendAoaString(conn, 4, "https://android.com/auto")
            sendAoaString(conn, 5, "MONJARO-2025-GCC")

            val startRc = conn.controlTransfer(
                0x40, // DIR_OUT | TYPE_VENDOR
                AOA_START_ACCESSORY,
                0,
                0,
                null,
                0,
                1500
            )
            onLog("USB: AOA_START_ACCESSORY sent (rc=$startRc) — waiting for re-enumeration")
            startRc >= 0
        } finally {
            conn.close()
        }
    }

    private fun sendAoaString(conn: UsbDeviceConnection, index: Int, value: String) {
        val bytes = (value + "\u0000").toByteArray(Charsets.UTF_8)
        conn.controlTransfer(0x40, AOA_SEND_STRING, 0, index, bytes, bytes.size, 1500)
    }
}

class UsbAoaTransport(
    private val connection: UsbDeviceConnection,
    private val usbInterface: UsbInterface,
    private val bulkIn: UsbEndpoint,
    private val bulkOut: UsbEndpoint,
    override val peerDescription: String
) : AapTransport {

    override val kind: TransportKind = TransportKind.USB_AOA
    private val readBuffer = ByteArray(16384)
    private var bufPos = 0
    private var bufLen = 0
    private val writeLock = Any()

    override fun readExact(length: Int): ByteArray? {
        val out = ByteArray(length)
        var outPos = 0
        while (outPos < length) {
            if (bufPos >= bufLen) {
                val n = connection.bulkTransfer(bulkIn, readBuffer, readBuffer.size, 2500)
                if (n < 0) {
                    // Timeout or disconnect; retry once if needed, else return null on error
                    val retry = connection.bulkTransfer(bulkIn, readBuffer, readBuffer.size, 2500)
                    if (retry <= 0) return null
                    bufPos = 0
                    bufLen = retry
                } else if (n == 0) {
                    continue
                } else {
                    bufPos = 0
                    bufLen = n
                }
            }
            val toCopy = (length - outPos).coerceAtMost(bufLen - bufPos)
            System.arraycopy(readBuffer, bufPos, out, outPos, toCopy)
            bufPos += toCopy
            outPos += toCopy
        }
        return out
    }

    override fun writeBytes(data: ByteArray): Boolean {
        synchronized(writeLock) {
            var offset = 0
            while (offset < data.size) {
                val chunkLen = (data.size - offset).coerceAtMost(16384)
                val slice = if (offset == 0 && chunkLen == data.size) {
                    data
                } else {
                    data.copyOfRange(offset, offset + chunkLen)
                }
                val written = connection.bulkTransfer(bulkOut, slice, slice.size, 2500)
                if (written <= 0) return false
                offset += written
            }
            return true
        }
    }

    override fun close() {
        runCatching {
            connection.releaseInterface(usbInterface)
            connection.close()
        }
    }

    companion object {
        fun open(usbManager: UsbManager, device: UsbDevice): UsbAoaTransport? {
            val conn = usbManager.openDevice(device) ?: return null
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                var inEp: UsbEndpoint? = null
                var outEp: UsbEndpoint? = null
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK) {
                        if (ep.direction == UsbConstants.USB_DIR_IN) inEp = ep
                        if (ep.direction == UsbConstants.USB_DIR_OUT) outEp = ep
                    }
                }
                if (inEp != null && outEp != null && conn.claimInterface(intf, true)) {
                    return UsbAoaTransport(
                        connection = conn,
                        usbInterface = intf,
                        bulkIn = inEp,
                        bulkOut = outEp,
                        peerDescription = device.productName ?: "USB AOA (${device.deviceName})"
                    )
                }
            }
            conn.close()
            return null
        }
    }
}

/**
 * Full 5-stage Native Wireless Android Auto Bluetooth RFCOMM Handshake
 * (UUID 4de17a00-52cb-11e6-bdf4-0800200c9a66).
 *
 * Allows the Geely Monjaro screen to act as a native factory Wireless Android Auto head unit:
 * 1. Sends WifiStartRequest (IP + Port 5277)
 * 2. Responds to WifiInfoRequest with WifiInfoResponse (SSID, WPA2 key, BSSID, security_mode=WPA2)
 * 3. Receives WifiConnectStatus as the phone automatically joins the Monjaro Wi-Fi Direct AP
 *    and opens TCP 5277 — with ZERO Developer Mode and ZERO Head Unit Server on the phone!
 */
class BluetoothWirelessTrigger(
    private val context: Context,
    private val onLog: (String) -> Unit
) {
    companion object {
        val AA_WIRELESS_UUID: UUID = UUID.fromString("4de17a00-52cb-11e6-bdf4-0800200c9a66")
    }

    private var serverSocket: BluetoothServerSocket? = null
    private val running = AtomicBoolean(false)

    @SuppressLint("MissingPermission")
    fun startListening(apInfoProvider: () -> WifiDirectApInfo, fallbackIpProvider: () -> String, tcpPort: Int): Boolean {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter: BluetoothAdapter = btManager?.adapter ?: run {
            onLog("BT: Adapter unavailable on this device")
            return false
        }
        if (!adapter.isEnabled) {
            onLog("BT: Bluetooth is disabled — wireless BT handshake paused")
            return false
        }
        if (!running.compareAndSet(false, true)) return true

        return try {
            val srv = adapter.listenUsingRfcommWithServiceRecord("AutoLinkAA", AA_WIRELESS_UUID)
            serverSocket = srv
            onLog("BT: Listening on Native AA Wireless UUID 4de17a00-... (Zero phone server mode)")
            Thread({
                while (running.get()) {
                    val client = try {
                        srv.accept()
                    } catch (_: Exception) {
                        break
                    } ?: break
                    handleRfcommSocket(client, apInfoProvider, fallbackIpProvider, tcpPort)
                }
            }, "MonjaroBtWppServer").start()
            true
        } catch (se: SecurityException) {
            running.set(false)
            onLog("BT: Missing BLUETOOTH_CONNECT permission")
            false
        } catch (e: Exception) {
            running.set(false)
            onLog("BT: Unable to open RFCOMM socket (${e.message})")
            false
        }
    }

    /**
     * Actively initiates the native Wireless Android Auto RFCOMM handshake with paired Android phones
     * so projection starts automatically without touching the phone!
     */
    @SuppressLint("MissingPermission")
    fun triggerPairedPhones(apInfoProvider: () -> WifiDirectApInfo, fallbackIpProvider: () -> String, tcpPort: Int) {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter ?: return
        if (!adapter.isEnabled) {
            onLog("BT: Enable Bluetooth to trigger paired phone wirelessly")
            return
        }
        Thread({
            val bonded = try {
                adapter.bondedDevices?.toList().orEmpty()
            } catch (se: SecurityException) {
                onLog("BT: Missing BLUETOOTH_CONNECT permission to list paired phones")
                return@Thread
            }
            if (bonded.isEmpty()) {
                onLog("BT: No paired Bluetooth phones found — pair phone to Monjaro Bluetooth first")
                return@Thread
            }
            onLog("BT: Sending native Wireless Android Auto wake-up to ${bonded.size} paired device(s)...")
            for (device in bonded) {
                try {
                    val sock = device.createRfcommSocketToServiceRecord(AA_WIRELESS_UUID)
                    sock.connect()
                    onLog("BT: RFCOMM connected to paired phone (${device.name ?: device.address})")
                    handleRfcommSocket(sock, apInfoProvider, fallbackIpProvider, tcpPort)
                    break
                } catch (_: Exception) {
                    // Device doesn't currently expose AA wireless listener or is out of range; try next
                }
            }
        }, "MonjaroBtWppDialer").start()
    }

    @SuppressLint("MissingPermission")
    private fun handleRfcommSocket(
        socket: android.bluetooth.BluetoothSocket,
        apInfoProvider: () -> WifiDirectApInfo,
        fallbackIpProvider: () -> String,
        tcpPort: Int
    ) {
        try {
            val remoteName = runCatching { socket.remoteDevice?.name }.getOrNull() ?: "Android Phone"

            // Wait up to 4 seconds for Monjaro Wi-Fi Direct AP to finish starting before sending WifiStartRequest
            var ap = apInfoProvider()
            var waitCount = 0
            while ((!ap.active || ap.ssid.isBlank()) && waitCount < 16) {
                Thread.sleep(250L)
                ap = apInfoProvider()
                waitCount++
            }

            val targetIp = if (ap.active && ap.ipAddress.isNotBlank()) ap.ipAddress else fallbackIpProvider()
            val out = socket.outputStream
            val input = socket.inputStream

            onLog("BT: Starting WPP handshake with $remoteName -> $targetIp:$tcpPort (AP=${ap.ssid.ifBlank { "fallback" }})")
            out.write(AapMessageCodec.buildWirelessWifiStartRequest(targetIp, tcpPort))
            out.flush()

            // Process incoming WPP messages and keep RFCOMM open while phone joins Wi-Fi Direct
            val header = ByteArray(4)
            var rounds = 0
            var sentWifiInfo = false
            while (rounds < 12) {
                rounds++
                if (!readFully(input, header)) break
                val payloadLen = ((header[0].toInt() and 0xFF) shl 8) or (header[1].toInt() and 0xFF)
                val msgId = ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)
                val payload = if (payloadLen in 1..4096) {
                    ByteArray(payloadLen).also { if (!readFully(input, it)) break }
                } else ByteArray(0)

                when (msgId) {
                    AapMessageCodec.WppMsg.WIFI_START_RESPONSE -> {
                        val status = AapMessageCodec.parseFirstVarint(payload, 1) ?: 0L
                        onLog("BT: Phone replied WifiStartResponse (status=$status)")
                    }
                    AapMessageCodec.WppMsg.WIFI_VERSION_REQUEST -> {
                        out.write(AapMessageCodec.buildWirelessVersionResponse(1, 1))
                        out.flush()
                        onLog("BT: Replied WifiVersionResponse (1.1)")
                    }
                    AapMessageCodec.WppMsg.WIFI_INFO_REQUEST -> {
                        val latestAp = apInfoProvider()
                        if (latestAp.active && latestAp.ssid.isNotBlank()) {
                            val resp = AapMessageCodec.buildWirelessWifiInfoResponse(
                                ssid = latestAp.ssid,
                                passphrase = latestAp.passphrase,
                                bssid = latestAp.bssid
                            )
                            out.write(resp)
                            out.flush()
                            sentWifiInfo = true
                            onLog("BT: Sent Wi-Fi Direct credentials ('${latestAp.ssid}', bssid=${latestAp.bssid.ifBlank { "omitted" }}) to $remoteName")
                        } else {
                            onLog("BT: Phone asked for Wi-Fi credentials, but Monjaro Wi-Fi Direct AP is not ready")
                        }
                    }
                    AapMessageCodec.WppMsg.WIFI_CONNECT_STATUS -> {
                        val status = AapMessageCodec.parseFirstVarint(payload, 1) ?: 0L
                        onLog("BT: Phone WifiConnectStatus=$status — awaiting TCP :$tcpPort connection!")
                        // Give phone a brief window to connect TCP before releasing RFCOMM
                        Thread.sleep(2500L)
                        break
                    }
                    else -> {
                        onLog("BT: Received WPP msgId=$msgId (${payload.size}B)")
                        // Some AA versions send an extra info/security request id; reply with Wi-Fi creds if not yet sent
                        if (!sentWifiInfo) {
                            val latestAp = apInfoProvider()
                            if (latestAp.active && latestAp.ssid.isNotBlank()) {
                                val resp = AapMessageCodec.buildWirelessWifiInfoResponse(
                                    ssid = latestAp.ssid,
                                    passphrase = latestAp.passphrase,
                                    bssid = latestAp.bssid
                                )
                                out.write(resp)
                                out.flush()
                                sentWifiInfo = true
                                onLog("BT: Proactively sent Wi-Fi Direct credentials ('${latestAp.ssid}') on msgId=$msgId")
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            onLog("BT: WPP handshake finished (${e.message ?: "closed"})")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readFully(input: InputStream, target: ByteArray): Boolean {
        var offset = 0
        while (offset < target.size) {
            val n = try {
                input.read(target, offset, target.size - offset)
            } catch (_: Exception) {
                return false
            }
            if (n < 0) return false
            offset += n
        }
        return true
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }
}
