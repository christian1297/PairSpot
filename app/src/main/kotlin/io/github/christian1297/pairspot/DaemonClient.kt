package io.github.christian1297.pairspot

import android.os.IBinder
import android.os.Parcel
import android.os.RemoteException
import io.github.christian1297.pairspot.daemon.Protocol
import java.io.IOException

/**
 * Client for the PairSpot daemon: the fixed 2/4-byte [Protocol], transported via binder.
 *
 * Peer authenticity: [DaemonBinderProvider] only accepts the binder from the shell user.
 */
object DaemonClient {
    private const val TRANSACTION_REQUEST = IBinder.FIRST_CALL_TRANSACTION

    /** Engine events may wait a moment for the binder (the daemon re-delivers it after app start). */
    private const val BINDER_WAIT_MS = 5_000L

    class Response(val result: Byte, val state: Byte, private val flags: Int) {
        val owned: Boolean get() = result != Protocol.RESULT_TETHER_ERROR && (flags and Protocol.FLAG_OWNED.toInt()) != 0
        val isOn: Boolean get() = result == Protocol.RESULT_OK && state == Protocol.STATE_ON
        val errorCode: Int get() = if (result == Protocol.RESULT_TETHER_ERROR) flags else 0
    }

    /**
     * Blocking, do not call on the UI thread. Returns null if the daemon is not reachable.
     * [waitMs] = 0 for status queries of the UI, which must not block the event queue.
     */
    fun send(command: Byte, waitMs: Long = BINDER_WAIT_MS): Response? = try {
        transact(command, DaemonConnection.await(waitMs) ?: throw IOException("No daemon binder received"))
    } catch (e: IOException) {
        null
    }

    private fun transact(command: Byte, binder: IBinder): Response {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(Protocol.DESCRIPTOR)
            data.writeByteArray(byteArrayOf(Protocol.VERSION, command))
            try {
                binder.transact(TRANSACTION_REQUEST, data, reply, 0)
                reply.readException()
            } catch (e: RemoteException) {
                throw IOException("Daemon not reachable", e)
            } catch (e: SecurityException) {
                // The daemon refuses: certificate or UID no longer match (reinstall without
                // restarting the service). Same remedy as an outdated version: restart via ADB.
                return Response(Protocol.RESULT_BAD_VERSION, Protocol.STATE_OFF, 0)
            }
            val bytes = reply.createByteArray()
            if (bytes == null || bytes.size != Protocol.RESPONSE_LENGTH) throw IOException("Invalid response")
            // On a version mismatch byte 0 carries the daemon's version; "outdated" must still get through.
            if (bytes[0] != Protocol.VERSION && bytes[1] != Protocol.RESULT_BAD_VERSION) {
                throw IOException("Protocol version ${bytes[0]} instead of ${Protocol.VERSION}")
            }
            return Response(bytes[1], bytes[2], bytes[3].toInt() and 0xff)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}
