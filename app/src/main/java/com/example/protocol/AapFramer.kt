package com.example.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Android Auto Protocol (AAP) binary frame multiplexer/demultiplexer.
 * Supports FIRST/LAST fragmentation, ENCRYPTED flag, CONTROL/SPECIFIC flags,
 * and per-channel reassembly buffers.
 */
object AapFrameFlags {
    const val FIRST = 0x01
    const val LAST = 0x02
    const val BULK = FIRST or LAST // 0x03
    const val CONTROL = 0x04
    const val ENCRYPTED = 0x08
}

data class AapMessage(
    val channelId: Int,
    val isControl: Boolean,
    val isEncrypted: Boolean,
    val payload: ByteArray
)

class AapFramer {
    companion object {
        private const val MAX_FRAME_PAYLOAD = 16384
    }

    private val reassemblyMap = mutableMapOf<Int, ByteArrayOutputStream>()

    fun encode(
        channelId: Int,
        payload: ByteArray,
        isControl: Boolean = false,
        encryptFn: ((ByteArray) -> ByteArray)? = null
    ): List<ByteArray> {
        val wirePayload = if (encryptFn != null) encryptFn(payload) else payload
        val baseFlags = (if (isControl) AapFrameFlags.CONTROL else 0) or
            (if (encryptFn != null) AapFrameFlags.ENCRYPTED else 0)

        if (wirePayload.size <= MAX_FRAME_PAYLOAD) {
            val frame = ByteBuffer.allocate(4 + wirePayload.size).order(ByteOrder.BIG_ENDIAN)
            frame.put(channelId.toByte())
            frame.put((baseFlags or AapFrameFlags.BULK).toByte())
            frame.putShort(wirePayload.size.toShort())
            frame.put(wirePayload)
            return listOf(frame.array())
        }

        val frames = mutableListOf<ByteArray>()
        var offset = 0
        val totalLen = wirePayload.size
        while (offset < totalLen) {
            val chunkLen = (totalLen - offset).coerceAtMost(MAX_FRAME_PAYLOAD)
            val isFirst = offset == 0
            val isLast = offset + chunkLen >= totalLen
            val flags = baseFlags or
                (if (isFirst) AapFrameFlags.FIRST else 0) or
                (if (isLast) AapFrameFlags.LAST else 0)

            val headerSize = if (isFirst && !isLast) 8 else 4
            val frame = ByteBuffer.allocate(headerSize + chunkLen).order(ByteOrder.BIG_ENDIAN)
            frame.put(channelId.toByte())
            frame.put(flags.toByte())
            frame.putShort(chunkLen.toShort())
            if (isFirst && !isLast) {
                frame.putInt(totalLen)
            }
            frame.put(wirePayload, offset, chunkLen)
            frames.add(frame.array())
            offset += chunkLen
        }
        return frames
    }

    /**
     * Reads one complete AAP frame from [readExact], reassembling fragmented packets
     * until a complete channel message is ready.
     */
    fun readNextMessage(
        readExact: (Int) -> ByteArray?,
        decryptFn: ((ByteArray) -> ByteArray)? = null
    ): AapMessage? {
        while (true) {
            val header = readExact(4) ?: return null
            val channelId = header[0].toInt() and 0xFF
            val flags = header[1].toInt() and 0xFF
            val chunkLen = ((header[2].toInt() and 0xFF) shl 8) or (header[3].toInt() and 0xFF)

            val isFirst = (flags and AapFrameFlags.FIRST) != 0
            val isLast = (flags and AapFrameFlags.LAST) != 0
            val isControl = (flags and AapFrameFlags.CONTROL) != 0
            val isEncrypted = (flags and AapFrameFlags.ENCRYPTED) != 0

            if (isFirst && !isLast) {
                // Skip 4-byte total message length header on multi-fragment start
                readExact(4) ?: return null
            }

            val chunk = if (chunkLen > 0) (readExact(chunkLen) ?: return null) else ByteArray(0)

            val assembled: ByteArray = if (isFirst && isLast) {
                chunk
            } else {
                val stream = if (isFirst) {
                    ByteArrayOutputStream().also { reassemblyMap[channelId] = it }
                } else {
                    reassemblyMap.getOrPut(channelId) { ByteArrayOutputStream() }
                }
                stream.write(chunk)
                if (!isLast) continue
                reassemblyMap.remove(channelId)
                stream.toByteArray()
            }

            val finalPayload = if (isEncrypted && decryptFn != null) {
                decryptFn(assembled)
            } else {
                assembled
            }

            return AapMessage(
                channelId = channelId,
                isControl = isControl,
                isEncrypted = isEncrypted,
                payload = finalPayload
            )
        }
    }
}
