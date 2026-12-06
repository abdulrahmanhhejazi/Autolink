package com.example.protocol

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Pure-Kotlin TLS/SSL engine for the Android Auto Protocol (AAP) encrypted channel.
 * Generates an ephemeral X.509v3 RSA client certificate in memory (zero external native libraries)
 * and drives Java's SSLEngine for AAP SSL_HANDSHAKE (0x0003) and encrypted packet wrap/unwrap.
 */
class AapTlsEngine {

    private val sslEngine: SSLEngine
    private val appBufferSize: Int
    private val netBufferSize: Int

    var isHandshakeComplete: Boolean = false
        private set

    init {
        val (privateKey, certificate) = generateSelfSignedClientIdentity()
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("monjaro_hu", privateKey, CharArray(0), arrayOf(certificate))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, CharArray(0))
        }
        val trustAllPeer = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })

        val context = SSLContext.getInstance("TLSv1.2").apply {
            init(kmf.keyManagers, trustAllPeer, SecureRandom())
        }
        sslEngine = context.createSSLEngine().apply {
            useClientMode = true
            enabledProtocols = supportedProtocols.filter {
                it == "TLSv1.2" || it == "TLSv1.3"
            }.toTypedArray().ifEmpty { enabledProtocols }
        }
        appBufferSize = sslEngine.session.applicationBufferSize.coerceAtLeast(32768)
        netBufferSize = sslEngine.session.packetBufferSize.coerceAtLeast(32768)
    }

    fun beginHandshake(): ByteArray {
        sslEngine.beginHandshake()
        return produceHandshakeOutput()
    }

    fun processHandshakeInput(incomingTlsBytes: ByteArray): ByteArray {
        val netIn = ByteBuffer.wrap(incomingTlsBytes)
        val appOut = ByteBuffer.allocate(appBufferSize)
        val outgoing = ByteArrayOutputStream()

        while (netIn.hasRemaining() || sslEngine.handshakeStatus != SSLEngineResult.HandshakeStatus.NEED_UNWRAP) {
            when (sslEngine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    if (!netIn.hasRemaining()) break
                    val res = sslEngine.unwrap(netIn, appOut)
                    if (res.status == SSLEngineResult.Status.BUFFER_UNDERFLOW) break
                    if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) {
                        isHandshakeComplete = true
                        break
                    }
                }
                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    val outBytes = produceHandshakeOutput()
                    if (outBytes.isNotEmpty()) outgoing.write(outBytes)
                    if (isHandshakeComplete) break
                }
                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    runDelegatedTasks()
                }
                SSLEngineResult.HandshakeStatus.FINISHED,
                SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING -> {
                    isHandshakeComplete = true
                    break
                }
                else -> break
            }
        }
        return outgoing.toByteArray()
    }

    private fun produceHandshakeOutput(): ByteArray {
        val emptyIn = ByteBuffer.allocate(0)
        val netOut = ByteBuffer.allocate(netBufferSize)
        val collected = ByteArrayOutputStream()

        while (true) {
            when (sslEngine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    netOut.clear()
                    val res = sslEngine.wrap(emptyIn, netOut)
                    netOut.flip()
                    if (netOut.hasRemaining()) {
                        val chunk = ByteArray(netOut.remaining())
                        netOut.get(chunk)
                        collected.write(chunk)
                    }
                    if (res.handshakeStatus == SSLEngineResult.HandshakeStatus.FINISHED) {
                        isHandshakeComplete = true
                        break
                    }
                }
                SSLEngineResult.HandshakeStatus.NEED_TASK -> runDelegatedTasks()
                SSLEngineResult.HandshakeStatus.FINISHED -> {
                    isHandshakeComplete = true
                    break
                }
                else -> break
            }
        }
        return collected.toByteArray()
    }

    fun encrypt(plainPayload: ByteArray): ByteArray {
        val src = ByteBuffer.wrap(plainPayload)
        val dst = ByteBuffer.allocate(netBufferSize + plainPayload.size)
        val out = ByteArrayOutputStream()
        while (src.hasRemaining()) {
            dst.clear()
            sslEngine.wrap(src, dst)
            dst.flip()
            if (dst.hasRemaining()) {
                val chunk = ByteArray(dst.remaining())
                dst.get(chunk)
                out.write(chunk)
            }
        }
        return out.toByteArray()
    }

    fun decrypt(encryptedPayload: ByteArray): ByteArray {
        val src = ByteBuffer.wrap(encryptedPayload)
        val dst = ByteBuffer.allocate(appBufferSize + encryptedPayload.size)
        val out = ByteArrayOutputStream()
        while (src.hasRemaining()) {
            dst.clear()
            val res = sslEngine.unwrap(src, dst)
            dst.flip()
            if (dst.hasRemaining()) {
                val chunk = ByteArray(dst.remaining())
                dst.get(chunk)
                out.write(chunk)
            }
            if (res.status == SSLEngineResult.Status.BUFFER_UNDERFLOW) break
        }
        return out.toByteArray()
    }

    fun close() {
        runCatching {
            sslEngine.closeOutbound()
            sslEngine.closeInbound()
        }
    }

    private fun runDelegatedTasks() {
        var task = sslEngine.delegatedTask
        while (task != null) {
            task.run()
            task = sslEngine.delegatedTask
        }
    }

    companion object {
        /**
         * Minimal ASN.1 DER X.509v3 self-signed RSA certificate generator.
         */
        private fun generateSelfSignedClientIdentity(): Pair<PrivateKey, X509Certificate> {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val keyPair = kpg.generateKeyPair()

            val serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)
            val now = Date(System.currentTimeMillis() - 86_400_000L)
            val expiry = Date(System.currentTimeMillis() + 3650L * 86_400_000L)

            val sha256WithRsaAlgId = derSequence(
                derOid(intArrayOf(1, 2, 840, 113549, 1, 1, 11)), // sha256WithRSAEncryption
                byteArrayOf(0x05, 0x00) // NULL
            )
            val subjectName = derSequence(
                derSet(
                    derSequence(
                        derOid(intArrayOf(2, 5, 4, 3)), // CN
                        derUtf8String("MonjaroLinkHeadUnit")
                    )
                )
            )
            val validity = derSequence(derUtcTime(now), derUtcTime(expiry))
            val versionV3 = derExplicitTag(0, derInteger(BigInteger.valueOf(2)))

            val tbsCertificate = derSequence(
                versionV3,
                derInteger(serial),
                sha256WithRsaAlgId,
                subjectName,
                validity,
                subjectName,
                keyPair.public.encoded
            )

            val signer = Signature.getInstance("SHA256withRSA")
            signer.initSign(keyPair.private)
            signer.update(tbsCertificate)
            val signatureBytes = signer.sign()

            val fullCertDer = derSequence(
                tbsCertificate,
                sha256WithRsaAlgId,
                derBitString(signatureBytes)
            )

            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(fullCertDer)) as X509Certificate
            return Pair(keyPair.private, cert)
        }

        private fun derTag(tag: Int, content: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(tag)
            val len = content.size
            if (len < 128) {
                out.write(len)
            } else {
                val lenBytes = ByteArrayOutputStream()
                var tmp = len
                while (tmp > 0) {
                    lenBytes.write(tmp and 0xFF)
                    tmp = tmp ushr 8
                }
                val raw = lenBytes.toByteArray().reversedArray()
                out.write(0x80 or raw.size)
                out.write(raw)
            }
            out.write(content)
            return out.toByteArray()
        }

        private fun derSequence(vararg elements: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            elements.forEach { out.write(it) }
            return derTag(0x30, out.toByteArray())
        }

        private fun derSet(vararg elements: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            elements.forEach { out.write(it) }
            return derTag(0x31, out.toByteArray())
        }

        private fun derExplicitTag(tagNumber: Int, inner: ByteArray): ByteArray =
            derTag(0xA0 or tagNumber, inner)

        private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

        private fun derBitString(bytes: ByteArray): ByteArray {
            val withUnused = ByteArray(bytes.size + 1)
            withUnused[0] = 0x00
            System.arraycopy(bytes, 0, withUnused, 1, bytes.size)
            return derTag(0x03, withUnused)
        }

        private fun derUtf8String(text: String): ByteArray =
            derTag(0x0C, text.toByteArray(Charsets.UTF_8))

        private fun derUtcTime(date: Date): ByteArray {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return derTag(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
        }

        private fun derOid(nodes: IntArray): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(nodes[0] * 40 + nodes[1])
            for (i in 2 until nodes.size) {
                var v = nodes[i]
                val parts = ArrayList<Int>()
                parts.add(v and 0x7F)
                v = v ushr 7
                while (v > 0) {
                    parts.add((v and 0x7F) or 0x80)
                    v = v ushr 7
                }
                for (j in parts.size - 1 downTo 0) {
                    out.write(parts[j])
                }
            }
            return derTag(0x06, out.toByteArray())
        }
    }
}
