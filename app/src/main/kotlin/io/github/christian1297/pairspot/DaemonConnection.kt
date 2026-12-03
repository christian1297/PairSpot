package io.github.christian1297.pairspot

import android.os.IBinder
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Holds the binder handed over by the daemon for the lifetime of the app process.
 * After a process start the daemon delivers it again automatically; until then we wait briefly.
 */
object DaemonConnection {
    private val lock = ReentrantLock()
    private val delivered = lock.newCondition()
    private var binder: IBinder? = null

    fun update(newBinder: IBinder) = lock.withLock {
        binder = newBinder
        delivered.signalAll()
    }

    /** Live binder, or null if none arrives within [timeoutMs]. */
    fun await(timeoutMs: Long): IBinder? = lock.withLock {
        var remainingNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var live = binder?.takeIf { it.isBinderAlive }
        while (live == null && remainingNanos > 0) {
            remainingNanos = delivered.awaitNanos(remainingNanos)
            live = binder?.takeIf { it.isBinderAlive }
        }
        live
    }
}
