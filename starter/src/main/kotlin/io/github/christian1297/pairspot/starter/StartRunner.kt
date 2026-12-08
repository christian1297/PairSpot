package io.github.christian1297.pairspot.starter

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.UserNotAuthenticatedException
import android.util.Log
import io.github.christian1297.pairspot.starter.adb.AdbConnection
import io.github.christian1297.pairspot.starter.adb.AdbKeys
import io.github.christian1297.pairspot.starter.adb.Mdns
import io.github.christian1297.pairspot.starter.core.Rules
import io.github.christian1297.pairspot.starter.core.StartCommands
import java.io.IOException

/**
 * The start flow after the checks (SPEC 2.8.3 steps 4–7). Blocking; runs on a worker thread.
 * logcat gets step names only: no key, GUID, port or hash (SPEC 2.8.9).
 */
object StartRunner {
    private const val TAG = "PairSpotStarter"
    private const val CONNECT_TYPE = "_adb-tls-connect._tcp"

    sealed interface Result {
        /** The daemon is running after C3. */
        data class Started(val replaced: Boolean) : Result
        data object NoService : Result
        data object KeyRejected : Result

        /** The Keystore key became unusable (new fingerprint or screen lock): pair again. */
        data object KeyInvalidated : Result
        data object NotAuthenticated : Result
        data object HashMismatch : Result
        data object DaemonNotUp : Result
        data class Failed(val reason: String) : Result
    }

    /** mDNS before the biometric prompt, so the 15 s key window is used only for the connection. */
    fun discoverPorts(context: Context, guid: String): List<Int> {
        val found = Mdns(context).discover(CONNECT_TYPE, 3) { Log.i(TAG, "mDNS: $it") }
        val ports = found.filter { Rules.matchesGuid(it.name, guid) }
            .sortedWith(compareByDescending<Mdns.Found> { it.name.length }.thenByDescending { it.name })
            .map { it.port }.filter { it in 1..65535 }.distinct()
        Log.i(TAG, "mDNS: ${found.size} services, ${ports.size} matching")
        return ports
    }

    fun run(ports: List<Int>, apkPath: String, apkHash: String, wasOffAtStart: Boolean): Result {
        if (ports.isEmpty()) return Result.NoService
        val connection = try {
            connect(ports)
        } catch (e: AdbConnection.KeyRejectedException) {
            Log.i(TAG, "key rejected")
            return Result.KeyRejected
        } catch (e: Exception) {
            if (e.hasCause<KeyPermanentlyInvalidatedException>()) {
                // A new fingerprint or screen lock invalidates the key (setInvalidatedByBiometricEnrollment).
                Log.i(TAG, "key invalidated")
                return Result.KeyInvalidated
            }
            if (e.isNotAuthenticated()) {
                Log.i(TAG, "key not unlocked")
                return Result.NotAuthenticated
            }
            Log.w(TAG, "connect failed: ${e.javaClass.simpleName}")
            return Result.NoService
        }
        connection.use { adb ->
            val result = try {
                startDaemon(adb, apkPath, apkHash)
            } catch (e: IOException) {
                Log.w(TAG, "shell failed: ${e.javaClass.simpleName}")
                Result.Failed(e.javaClass.simpleName)
            }
            // C4 also after an error: Wireless Debugging the Starter switched on must not stay on (SPEC 2.8.3 step 7).
            if (Rules.shouldSwitchOff(wasOffAtStart)) {
                // adbd may drop the connection while switching off; the setting is written first.
                runCatching { adb.shell(StartCommands.WIRELESS_DEBUGGING_OFF) }
                Log.i(TAG, "C4: wireless debugging off")
            }
            return result
        }
    }

    /** C1–C3; C4 is sent by the caller, also after an error. */
    private fun startDaemon(adb: AdbConnection, apkPath: String, apkHash: String): Result {
        val before = StartCommands.parsePids(adb.shell(StartCommands.LIST))
        Log.i(TAG, "C1: ${before.size} running")
        val out = adb.shell(StartCommands.start(apkPath, apkHash))
        if (out.contains("HASH_MISMATCH")) {
            Log.w(TAG, "C2: hash mismatch")
            return Result.HashMismatch
        }
        Log.i(TAG, "C2: ${if (out.contains("STARTED")) "started" else "no confirmation"}")
        Thread.sleep(3_000)
        val after = StartCommands.parsePids(adb.shell(StartCommands.LIST))
        Log.i(TAG, "C3: ${after.size} running")
        if (after.isEmpty()) return Result.DaemonNotUp
        return Result.Started(
            replaced = before.isNotEmpty(),
        )
    }

    /** Stale mDNS records may point to dead ports (PoC-22): try each one; "<GUID> (n)" (the newer name) comes first. */
    private fun connect(ports: List<Int>): AdbConnection {
        var last: Exception? = null
        for (port in ports) {
            try {
                return AdbConnection.open(port, AdbKeys.ADB_KEY)
            } catch (e: AdbConnection.KeyRejectedException) {
                throw e
            } catch (e: Exception) {
                // Key problems are the same on every port: stop instead of reporting a stale port's error.
                if (e.isNotAuthenticated() || e.hasCause<KeyPermanentlyInvalidatedException>()) throw e
                last = e
            }
        }
        throw last ?: IOException("no port")
    }

    private fun Throwable.isNotAuthenticated(): Boolean {
        if (hasCause<UserNotAuthenticatedException>()) return true
        var t: Throwable? = this
        while (t != null) {
            if (t.message?.contains("KEY_USER_NOT_AUTHENTICATED") == true) return true
            t = t.cause
        }
        return false
    }

    private inline fun <reified T : Throwable> Throwable.hasCause(): Boolean {
        var t: Throwable? = this
        while (t != null) {
            if (t is T) return true
            t = t.cause
        }
        return false
    }
}
