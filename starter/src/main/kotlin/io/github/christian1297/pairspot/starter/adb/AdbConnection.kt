// Derived from AOSP packages/modules/adb, Copyright (C) The Android Open Source Project,
// licensed under the Apache License 2.0 (see THIRD_PARTY_NOTICES.md). Changed for PairSpot Starter:
// rewritten in Kotlin, client side only, reduced to what the Starter needs.

package io.github.christian1297.pairspot.starter.adb

import android.util.Log
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

/**
 * Minimal ADB client over Wireless Debugging, written from AOSP adb (adb.h, adb.cpp):
 * CNXN → STLS → TLS 1.3 with the Keystore key → CNXN from adbd → "shell:" streams, one after
 * the other. Connects to 127.0.0.1 only (SPEC 2.8.3).
 */
class AdbConnection private constructor(private val socket: Socket, private val ssl: SSLSocket) : Closeable {

    /** adbd does not know our key (pairing removed or expired after 7 days). */
    class KeyRejectedException(cause: Throwable) : IOException("adbd rejected the key", cause)

    private val input: InputStream = ssl.inputStream
    private val output: OutputStream = ssl.outputStream
    private var nextLocalId = 1

    /** Runs one shell command (service "shell:", raw output) and returns its output. */
    fun shell(command: String): String {
        val localId = nextLocalId++
        write(output, A_OPEN, localId, 0, "shell:$command\u0000".toByteArray(Charsets.UTF_8))
        val result = StringBuilder()
        var remoteId = 0
        while (true) {
            val msg = read(input)
            // Late messages of an earlier stream (e.g. its CLSE) must not end this one (S1 device test).
            if (msg.arg1 != localId) {
                Log.i(TAG, "ignored message 0x%08x of another stream".format(msg.command))
                continue
            }
            when (msg.command) {
                A_OKAY -> remoteId = msg.arg0
                A_WRTE -> {
                    // The fixed commands print a few lines; a peer flooding output is cut off.
                    if (result.length + msg.payload.size > MAX_OUTPUT) throw IOException("Shell output too long")
                    result.append(String(msg.payload, Charsets.UTF_8))
                    write(output, A_OKAY, localId, msg.arg0, ByteArray(0))
                }
                A_CLSE -> {
                    if (remoteId != 0) write(output, A_CLSE, localId, remoteId, ByteArray(0))
                    return result.toString()
                }
                else -> throw IOException("Unexpected ADB message 0x%08x".format(msg.command))
            }
        }
    }

    override fun close() {
        runCatching { ssl.close() }
        runCatching { socket.close() }
    }

    private class Message(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    companion object {
        private const val MAX_OUTPUT = 64 * 1024
        private const val A_CNXN = 0x4e584e43
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val A_STLS = 0x534C5453
        private const val A_VERSION = 0x01000001
        private const val A_STLS_VERSION = 0x01000000
        private const val MAX_PAYLOAD = 1024 * 1024
        private const val TAG = "PairSpotStarter"

        /** Opens an authenticated connection. The Keystore key must be unlocked (biometric prompt). */
        fun open(port: Int, keyAlias: String): AdbConnection {
            val socket = Socket()
            try {
                socket.connect(InetSocketAddress("127.0.0.1", port), 3_000)
                socket.soTimeout = 15_000
                write(socket.getOutputStream(), A_CNXN, A_VERSION, MAX_PAYLOAD, "host::\u0000".toByteArray())
                val first = read(socket.getInputStream())
                if (first.command != A_STLS) {
                    throw IOException("adbd did not ask for TLS (0x%08x)".format(first.command))
                }
                write(socket.getOutputStream(), A_STLS, A_STLS_VERSION, 0, ByteArray(0))
                val ssl = AdbTls.wrap(socket, keyAlias)
                try {
                    ssl.startHandshake()
                    val cnxn = read(ssl.inputStream)
                    if (cnxn.command != A_CNXN) throw IOException("Expected CNXN after TLS")
                } catch (e: SSLException) {
                    // TLS 1.3: adbd checks the client certificate after the handshake and answers
                    // an unknown key with a "certificate unknown" alert on the first read.
                    if (e.message?.contains("CERTIFICATE_UNKNOWN") == true) throw KeyRejectedException(e)
                    throw e
                }
                return AdbConnection(socket, ssl)
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
        }

        private fun write(out: OutputStream, command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
            var checksum = 0
            for (b in payload) checksum += (b.toInt() and 0xff)
            val buf = ByteBuffer.allocate(24 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(command).putInt(arg0).putInt(arg1).putInt(payload.size).putInt(checksum)
            buf.putInt(command.inv()).put(payload)
            out.write(buf.array())
            out.flush()
        }

        private fun read(input: InputStream): Message {
            val head = readFully(input, 24)
            val bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val command = bb.int
            val arg0 = bb.int
            val arg1 = bb.int
            val length = bb.int
            bb.int // checksum: skipped from A_VERSION 0x01000001 on
            if (bb.int != command.inv()) throw IOException("Bad ADB message")
            if (length < 0 || length > MAX_PAYLOAD) throw IOException("Bad ADB length $length")
            return Message(command, arg0, arg1, readFully(input, length))
        }

        private fun readFully(input: InputStream, n: Int): ByteArray {
            val out = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = input.read(out, off, n - off)
                if (r < 0) throw IOException("Connection closed by adbd")
                off += r
            }
            return out
        }
    }
}
