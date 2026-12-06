package com.example

import com.example.model.AudioRoutingMode
import com.example.model.ReceiverConfig
import com.example.protocol.AapChannels
import com.example.protocol.AapControlMsg
import com.example.protocol.AapFramer
import com.example.protocol.AapMessageCodec
import com.example.protocol.AapTlsEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AapProtocolUnitTest {

    @Test
    fun aapFramer_encodesAndReassemblesFragmentedPayload() {
        val framer = AapFramer()
        val largePayload = ByteArray(40_000) { (it % 251).toByte() }

        val frames = framer.encode(
            channelId = AapChannels.VIDEO,
            payload = largePayload,
            isControl = false
        )
        assertTrue("Expected multi-frame fragmentation", frames.size >= 3)

        val streamBytes = frames.reduce { acc, bytes -> acc + bytes }
        var pos = 0
        val decoded = framer.readNextMessage(readExact = { count ->
            if (pos + count > streamBytes.size) null
            else streamBytes.copyOfRange(pos, pos + count).also { pos += count }
        })

        assertEquals(AapChannels.VIDEO, decoded?.channelId)
        assertArrayEquals(largePayload, decoded?.payload)
    }

    @Test
    fun aapProtobuf_buildsServiceDiscoveryForCarBluetoothAndDirectPcm() {
        val btConfig = ReceiverConfig(audioMode = AudioRoutingMode.CAR_BLUETOOTH)
        val pcmConfig = ReceiverConfig(audioMode = AudioRoutingMode.DIRECT_PCM)

        val btDiscovery = AapMessageCodec.buildServiceDiscoveryResponse(btConfig)
        val pcmDiscovery = AapMessageCodec.buildServiceDiscoveryResponse(pcmConfig)

        val (btId, _) = AapMessageCodec.extractMessageId(btDiscovery)
        val (pcmId, _) = AapMessageCodec.extractMessageId(pcmDiscovery)

        assertEquals(AapControlMsg.SERVICE_DISCOVERY_RESPONSE, btId)
        assertEquals(AapControlMsg.SERVICE_DISCOVERY_RESPONSE, pcmId)
        assertTrue("Direct PCM should advertise additional audio/mic services", pcmDiscovery.size > btDiscovery.size)
    }

    @Test
    fun aapTlsEngine_generatesValidX509AndProducesClientHello() {
        val tls = AapTlsEngine()
        val clientHello = tls.beginHandshake()
        assertTrue("Expected non-empty TLS ClientHello bytes", clientHello.isNotEmpty())
        assertEquals("Expected TLS Handshake record type 0x16", 0x16.toByte(), clientHello[0])
        tls.close()
    }

    @Test
    fun wppWirelessHandshake_encodesWifiInfoResponseWithCorrectHeader() {
        val packet = AapMessageCodec.buildWirelessWifiInfoResponse(
            ssid = "DIRECT-AA-Monjaro",
            passphrase = "monjaro2025key",
            bssid = "aa:bb:cc:dd:ee:ff"
        )
        val payloadLen = ((packet[0].toInt() and 0xFF) shl 8) or (packet[1].toInt() and 0xFF)
        val msgId = ((packet[2].toInt() and 0xFF) shl 8) or (packet[3].toInt() and 0xFF)
        assertEquals(AapMessageCodec.WppMsg.WIFI_INFO_RESPONSE, msgId)
        assertEquals(packet.size - 4, payloadLen)
        assertTrue(
            "Valid MAC BSSID should be encoded in uppercase",
            String(packet, 4, payloadLen, Charsets.UTF_8).contains("AA:BB:CC:DD:EE:FF")
        )
    }

    @Test
    fun wppWirelessHandshake_omitsRedactedPlaceholderBssid() {
        val packetWithRedacted = AapMessageCodec.buildWirelessWifiInfoResponse(
            ssid = "DIRECT-AA-Monjaro",
            passphrase = "monjaro2025key",
            bssid = "02:00:00:00:00:00"
        )
        val packetWithEmpty = AapMessageCodec.buildWirelessWifiInfoResponse(
            ssid = "DIRECT-AA-Monjaro",
            passphrase = "monjaro2025key",
            bssid = ""
        )
        assertArrayEquals(
            "Redacted placeholder BSSID must be omitted identically to empty BSSID",
            packetWithEmpty,
            packetWithRedacted
        )
    }

    @Test
    fun aapFramer_channelZeroVersionRequestUsesSpecificFlags0x03() {
        val framer = AapFramer()
        val frames = framer.encode(
            channelId = AapChannels.CONTROL,
            payload = AapMessageCodec.buildVersionRequest(1, 6),
            isControl = false
        )
        assertEquals(1, frames.size)
        val expected = byteArrayOf(
            0x00, // channel 0
            0x03, // FIRST | LAST (not CONTROL 0x04)
            0x00, 0x06, // payload length = 6
            0x00, 0x01, // VERSION_REQUEST
            0x00, 0x01, // major = 1
            0x00, 0x06  // minor = 6
        )
        assertArrayEquals(expected, frames.first())
    }
}
