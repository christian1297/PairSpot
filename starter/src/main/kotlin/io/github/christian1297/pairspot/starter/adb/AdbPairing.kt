// Derived from AOSP packages/modules/adb, Copyright (C) The Android Open Source Project,
// licensed under the Apache License 2.0 (see THIRD_PARTY_NOTICES.md). Changed for PairSpot Starter:
// rewritten in Kotlin, client side only, reduced to what the Starter needs.

package io.github.christian1297.pairspot.starter.adb

import android.net.ssl.SSLSockets
import android.os.SystemClock
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer

/**
 * ADB wireless pairing, client side (AOSP pairing_connection.cpp):
 * TLS 1.3 → password = code + exported keying material (64 bytes, label "adb-label\0")
 * → SPAKE2 messages → encrypted PeerInfo exchange. Returns the device GUID.
 */
object AdbPairing {
    private const val HEADER_VERSION: Byte = 1
    private const val TYPE_SPAKE2_MSG: Byte = 0
    private const val TYPE_PEER_INFO: Byte = 1
    private const val PEER_INFO_SIZE = 8192
    private const val PEER_RSA_PUB_KEY: Byte = 0
    private const val PEER_DEVICE_GUID: Byte = 1
    private const val MAX_PAYLOAD = PEER_INFO_SIZE * 2
    private const val EXPORTED_KEY_LABEL = "adb-label\u0000"
    private const val EXPORTED_KEY_SIZE = 64

    /**
     * Pairs over [port]. [deadline] (SystemClock.elapsedRealtime) ends the attempt in any case: a watchdog
     * closes the socket, so a slow peer cannot keep the caller's broadcast past its time limit.
     */
    fun pair(port: Int, code: String, publicKey: String, deadline: Long, log: (String) -> Unit): String {
        AdbKeys.generate(AdbKeys.PAIR_TLS_KEY, authBound = false, strongBox = false)
        try {
            Socket().use { plain ->
                val watchdog = Thread {
                    try {
                        Thread.sleep((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                        plain.close()
                    } catch (_: InterruptedException) {
                        // Attempt finished in time.
                    }
                }.apply { isDaemon = true; start() }
                try {
                    return pairOver(plain, port, code, publicKey, log)
                } finally {
                    watchdog.interrupt()
                }
            }
        } finally {
            AdbKeys.delete(AdbKeys.PAIR_TLS_KEY)
        }
    }

    private fun pairOver(plain: Socket, port: Int, code: String, publicKey: String, log: (String) -> Unit): String {
        plain.connect(InetSocketAddress("127.0.0.1", port), 5_000)
        plain.soTimeout = 15_000
        val ssl = AdbTls.wrap(plain, AdbKeys.PAIR_TLS_KEY)
        ssl.startHandshake()
        log("Pairing-TLS ok (${ssl.session.protocol}, ${ssl.session.cipherSuite})")
        val ekm = SSLSockets.exportKeyingMaterial(ssl, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE)
            ?: throw IOException("exportKeyingMaterial returned null")
        val password = code.toByteArray(Charsets.UTF_8) + ekm
        val handle = PairingNative.create(password)
        password.fill(0)
        if (handle == 0L) throw IOException("SPAKE2 init failed")
        try {
            val input = DataInputStream(ssl.inputStream)
            val output = ssl.outputStream
            output.write(header(TYPE_SPAKE2_MSG, PairingNative.ourMessage(handle)))
            output.flush()
            val theirMsg = readPacket(input, TYPE_SPAKE2_MSG)
            if (!PairingNative.initCipher(handle, theirMsg)) {
                throw IOException("SPAKE2 failed – wrong pairing code?")
            }
            val info = ByteArray(PEER_INFO_SIZE)
            info[0] = PEER_RSA_PUB_KEY
            val keyBytes = publicKey.toByteArray(Charsets.UTF_8)
            System.arraycopy(keyBytes, 0, info, 1, keyBytes.size)
            val sealed = PairingNative.encrypt(handle, info) ?: throw IOException("encrypt failed")
            output.write(header(TYPE_PEER_INFO, sealed))
            output.flush()
            val theirSealed = readPacket(input, TYPE_PEER_INFO)
            val theirInfo = PairingNative.decrypt(handle, theirSealed)
                ?: throw IOException("Decryption failed – wrong pairing code?")
            if (theirInfo.size != PEER_INFO_SIZE || theirInfo[0] != PEER_DEVICE_GUID) {
                throw IOException("Unexpected PeerInfo (size ${theirInfo.size}, type ${theirInfo[0]})")
            }
            val end = (1 until theirInfo.size).firstOrNull { theirInfo[it] == 0.toByte() } ?: theirInfo.size
            return String(theirInfo, 1, end - 1, Charsets.UTF_8)
        } finally {
            PairingNative.destroy(handle)
        }
    }

    private fun header(type: Byte, payload: ByteArray): ByteArray =
        ByteBuffer.allocate(6 + payload.size) // big-endian, as htonl()
            .put(HEADER_VERSION)
            .put(type)
            .putInt(payload.size)
            .put(payload)
            .array()

    private fun readPacket(input: DataInputStream, expectedType: Byte): ByteArray {
        val version = input.readByte()
        val type = input.readByte()
        val size = input.readInt()
        if (version != HEADER_VERSION) throw IOException("Header version $version")
        if (type != expectedType) throw IOException("Packet type $type, expected $expectedType")
        if (size <= 0 || size > MAX_PAYLOAD) throw IOException("Payload size $size")
        return ByteArray(size).also { input.readFully(it) }
    }
}
