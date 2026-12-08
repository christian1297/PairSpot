package io.github.christian1297.pairspot.starter.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** mDNS discovery of the adbd services (PoC-22). Blocking; call from a worker thread. */
class Mdns(context: Context) {
    data class Found(val name: String, val port: Int, val hosts: List<String>)

    private val nsd = context.getSystemService(NsdManager::class.java)

    /**
     * Collects the services of [type] for up to [seconds]. With [stopOnFirst] it returns about a second
     * after the first answer, so that a stale record does not hide the current one (PoC-22).
     */
    fun discover(type: String, seconds: Long, stopOnFirst: Boolean = false, log: (String) -> Unit): List<Found> {
        val found = ConcurrentHashMap<String, Found>()
        val callbacks = mutableListOf<NsdManager.ServiceInfoCallback>()
        var stopped = false
        val done = CountDownLatch(1)
        val listener =
            object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) =
                    log("mDNS start failed: $errorCode")
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
                override fun onDiscoveryStarted(serviceType: String) = Unit
                override fun onDiscoveryStopped(serviceType: String) = Unit
                override fun onServiceLost(serviceInfo: NsdServiceInfo) = Unit
                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    val cb =
                        object : NsdManager.ServiceInfoCallback {
                            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) =
                                log("mDNS resolve failed: $errorCode")
                            override fun onServiceLost() = Unit
                            override fun onServiceInfoCallbackUnregistered() = Unit
                            override fun onServiceUpdated(info: NsdServiceInfo) {
                                found[info.serviceName] =
                                    Found(info.serviceName, info.port, info.hostAddresses.map { it.hostAddress ?: "?" })
                                if (stopOnFirst) done.countDown()
                            }
                        }
                    // After the end of the discovery nothing new is registered (it would never be unregistered).
                    synchronized(callbacks) {
                        if (stopped) return
                        callbacks += cb
                        nsd.registerServiceInfoCallback(serviceInfo, executor, cb)
                    }
                }
            }
        try {
            nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener)
            if (done.await(seconds, TimeUnit.SECONDS)) Thread.sleep(SETTLE_MS)
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
            synchronized(callbacks) {
                stopped = true
                callbacks.forEach { runCatching { nsd.unregisterServiceInfoCallback(it) } }
            }
        }
        return found.values.toList()
    }

    private companion object {
        // One thread for the whole process. Not shut down: Android still delivers the unregister
        // callbacks on it after the discovery ended (a shut down executor crashes the app).
        val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "mdns").apply { isDaemon = true } }
        const val SETTLE_MS = 1_000L
    }
}
