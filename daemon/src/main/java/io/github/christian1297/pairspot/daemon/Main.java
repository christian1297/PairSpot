package io.github.christian1297.pairspot.daemon;

import android.app.ActivityManager;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Entry point for app_process.
 *
 * <pre>
 * app_process -Djava.class.path=&lt;base.apk&gt; /system/bin --nice-name=pairspotd \
 *     io.github.christian1297.pairspot.daemon.Main
 * </pre>
 *
 * <p>Daemon with binder interface and access control. Logs under the tag {@value #TAG}: only
 * start, stop, rejections and error codes, no device data.
 */
public final class Main {
    static final String TAG = "PairSpotD";
    static final String PACKAGE = "io.github.christian1297.pairspot";
    private static final long MIN_SWITCH_INTERVAL_MS = 3_000;
    private static final long DELIVERY_RETRY_MS = 2_000;

    private Main() {}

    public static void main(String[] args) {
        try {
            int uid = Process.myUid();
            if (uid != Protocol.SHELL_UID) {
                // Run only as the shell user, not even as root (least privilege).
                Log.e(TAG, "Must run as shell user (UID 2000), not as UID " + uid, null);
                System.exit(3);
            }
            serve(FakeContext.create());
        } catch (Throwable t) {
            Log.e(TAG, "Aborted", t);
            System.exit(1);
        }
    }

    private static void serve(FakeContext context) throws Exception {
        PackageIdentity identity = PackageIdentity.pinFromOwnApk(context, PACKAGE);
        PackageIdentity.Snapshot app = identity.current();
        if (app == null) {
            throw new SecurityException("App package not readable");
        }
        final int appUid = app.uid;
        Log.i(TAG, "Started, certificate pinned: " + PackageIdentity.hex(identity.pinnedCertSha256));

        Tether tether = new Tether(context.tetheringManager());
        Dispatcher dispatcher =
                new Dispatcher(tether, MIN_SWITCH_INTERVAL_MS, SystemClock::elapsedRealtime);
        DaemonBinder binder = new DaemonBinder(identity, dispatcher);
        BinderDelivery delivery = new BinderDelivery();

        ExecutorService worker =
                Executors.newSingleThreadExecutor(
                        r -> {
                            Thread t = new Thread(r, "pairspot-delivery");
                            t.setDaemon(true);
                            return t;
                        });
        // true while the current app process holds the binder (or a delivery is under way).
        AtomicBoolean delivered = new AtomicBoolean(true);
        Runnable deliver =
                () -> {
                    // One retry in case the app process is still starting up.
                    for (int attempt = 0; attempt < 2; attempt++) {
                        if (attempt > 0) {
                            SystemClock.sleep(DELIVERY_RETRY_MS);
                        }
                        if (delivery.deliver(binder)) {
                            Log.i(TAG, "Binder delivered to app");
                            return;
                        }
                    }
                    delivered.set(false);
                };

        // The binder only lives within an app process: deliver it again once per new process,
        // i.e. after the process was reported GONE. Not on every activation: the provider call of a
        // delivery itself activates the app, which would cause an endless delivery loop.
        UidWatcher.register(
                context,
                new Handler(Looper.getMainLooper()),
                ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED,
                (uid, importance) -> {
                    if (uid != appUid) {
                        return;
                    }
                    if (importance >= ActivityManager.RunningAppProcessInfo.IMPORTANCE_GONE) {
                        delivered.set(false);
                        // App uninstalled or reinstalled (new UID or key): this daemon can no
                        // longer serve it, so it ends instead of idling.
                        if (!AccessPolicy.isCallerAllowed(appUid, identity.current(), identity.pinnedCertSha256)) {
                            exitPackageChanged();
                        }
                    } else if (importance < ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
                            && delivered.compareAndSet(false, true)) {
                        worker.execute(deliver);
                    }
                });
        worker.execute(deliver);

        Log.i(TAG, "Ready (protocol v" + Protocol.VERSION + ", binder)");
        Looper.loop(); // blocks; binder calls run on the binder thread pool
    }

    /** The PairSpot package is gone or no longer the one the daemon was pinned to. */
    static void exitPackageChanged() {
        Log.i(TAG, "App package changed, exiting");
        System.exit(0);
    }
}
