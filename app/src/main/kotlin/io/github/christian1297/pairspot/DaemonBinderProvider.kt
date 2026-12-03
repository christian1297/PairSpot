package io.github.christian1297.pairspot

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import io.github.christian1297.pairspot.daemon.Protocol
import io.github.christian1297.pairspot.system.Notifier

/**
 * Receiving end for the daemon binder (SPEC ADR-06).
 *
 * The provider is exported so the daemon (shell UID) can reach it. Any call that does not come
 * from UID 2000 is rejected; the UID is supplied by the kernel and cannot be forged.
 * Otherwise the provider offers nothing: no data, no files.
 */
class DaemonBinderProvider : ContentProvider() {

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (Binder.getCallingUid() != Protocol.SHELL_UID) throw SecurityException("Not allowed")
        if (method != Protocol.METHOD_DELIVER) throw IllegalArgumentException("Unknown method")
        val binder = extras?.getBinder(Protocol.KEY_BINDER) ?: throw IllegalArgumentException("No binder")
        DaemonConnection.update(binder)
        // Service is running (again): a message about a missing or outdated service is obsolete.
        context?.let { Notifier.clearDaemonProblem(it) }
        return null
    }

    override fun onCreate(): Boolean = true
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

}
