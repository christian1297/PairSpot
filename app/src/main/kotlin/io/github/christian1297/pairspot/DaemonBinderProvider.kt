package io.github.christian1297.pairspot

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import io.github.christian1297.pairspot.daemon.Protocol
import io.github.christian1297.pairspot.system.Notifier

/**
 * Receiving end for the daemon binder (SPEC ADR-06).
 *
 * The provider is exported so the daemon (shell UID) can reach it. Delivering the binder is only
 * accepted from UID 2000; the UID is supplied by the kernel and cannot be forged.
 * The PairSpot Starter (same signing key) may ask whether the service is running (SPEC 2.8.3):
 * the answer is one boolean, nothing else. Otherwise the provider offers nothing: no data, no files.
 */
class DaemonBinderProvider : ContentProvider() {

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        Protocol.METHOD_DELIVER -> deliver(extras)
        METHOD_STATUS -> status()
        else -> throw IllegalArgumentException("Unknown method")
    }

    private fun deliver(extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Protocol.SHELL_UID) throw SecurityException("Not allowed")
        val binder = extras?.getBinder(Protocol.KEY_BINDER) ?: throw IllegalArgumentException("No binder")
        DaemonConnection.update(binder)
        // Service is running (again): a message about a missing or outdated service is obsolete.
        context?.let { Notifier.clearDaemonProblem(it) }
        return null
    }

    /** Only the Starter: its package on the calling UID and the same signing key as PairSpot. */
    private fun status(): Bundle {
        val uid = Binder.getCallingUid()
        val pm = context?.packageManager ?: throw SecurityException("Not allowed")
        val isStarter = pm.getPackagesForUid(uid)?.contains(STARTER_PACKAGE) == true &&
            pm.checkSignatures(Process.myUid(), uid) == PackageManager.SIGNATURE_MATCH
        if (!isStarter) throw SecurityException("Not allowed")
        // The call starts this process if needed; the daemon then delivers its binder within a moment.
        // isBinderAlive stays true after the daemon died unless a death recipient is linked: ping it.
        val running = DaemonConnection.await(STATUS_WAIT_MS)?.pingBinder() == true
        return Bundle().apply { putBoolean(KEY_RUNNING, running) }
    }

    override fun onCreate(): Boolean = true
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

    companion object {
        // Same values in the Starter's DeviceChecks.
        const val METHOD_STATUS = "daemonStatus"
        const val KEY_RUNNING = "running"
        private const val STARTER_PACKAGE = "io.github.christian1297.pairspot.starter"
        private const val STATUS_WAIT_MS = 2_500L
    }
}
