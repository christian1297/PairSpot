package io.github.christian1297.pairspot.daemon;

import android.annotation.SuppressLint;
import android.net.TetheringInterface;
import android.net.TetheringManager;
import android.os.SystemClock;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Wi-Fi hotspot via the public TetheringManager API (API 36+).
 *
 * <p>Maintains the ownership flag (SPEC ADR-07): set only once the Wi-Fi interface actually appears
 * after our own start; cleared as soon as the hotspot is off. Stopping only takes effect while the
 * flag is set - a manually enabled hotspot is never turned off.
 */
final class Tether implements TetherControl {
    static final int ERROR_TIMEOUT = 254;
    static final int ERROR_EXCEPTION = 253;

    private static final long START_TIMEOUT_MS = 20_000;
    private static final long STOP_TIMEOUT_MS = 10_000;
    private static final long FIRST_STATE_TIMEOUT_MS = 3_000;
    /** How long to wait for the Wi-Fi interface after a successful start (response to the app). */
    private static final long INTERFACE_WAIT_MS = 10_000;
    /**
     * An interface that appears up to this long after our start request counts as our own start
     * (otherwise the hotspot would stay on unowned). The window stays open only while the start
     * is pending or was confirmed by Android; after a failure or a timeout it is closed.
     */
    private static final long OWN_PENDING_MS = START_TIMEOUT_MS + 30_000;
    /** After stopping, briefly wait for the interface to disappear. */
    private static final long INTERFACE_GONE_WAIT_MS = 5_000;

    private final TetheringManager tetheringManager;
    private final ExecutorService callbacks =
            Executors.newSingleThreadExecutor(
                    r -> {
                        Thread t = new Thread(r, "pairspot-callbacks");
                        t.setDaemon(true);
                        return t;
                    });
    private final CountDownLatch firstState = new CountDownLatch(1);
    private final Object lock = new Object();

    private boolean wifiOn;
    private boolean owned;
    /** elapsedRealtime until which an appearing interface counts as our own start; 0 = none. */
    private long ownPendingUntil;

    // Runs as the shell user, which holds ACCESS_NETWORK_STATE and TETHER_PRIVILEGED.
    @SuppressLint("MissingPermission")
    Tether(TetheringManager tetheringManager) {
        this.tetheringManager = tetheringManager;
        tetheringManager.registerTetheringEventCallback(
                callbacks,
                new TetheringManager.TetheringEventCallback() {
                    @Override
                    public void onTetheredInterfacesChanged(Set<TetheringInterface> interfaces) {
                        onInterfaces(interfaces);
                    }
                });
        try {
            if (!firstState.await(FIRST_STATE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                Log.w(Main.TAG, "No initial state received from tethering service");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void onInterfaces(Set<TetheringInterface> interfaces) {
        boolean on = false;
        for (TetheringInterface i : interfaces) {
            if (i.getType() == TetheringManager.TETHERING_WIFI) {
                on = true;
                break;
            }
        }
        synchronized (lock) {
            if (on && !wifiOn && ownPendingUntil != 0) {
                owned = SystemClock.elapsedRealtime() <= ownPendingUntil;
                ownPendingUntil = 0;
            }
            if (wifiOn && !on) {
                owned = false;
            }
            wifiOn = on;
            lock.notifyAll();
        }
        firstState.countDown();
    }

    @Override
    public Outcome start() {
        synchronized (lock) {
            if (wifiOn) {
                return Outcome.OK;
            }
            ownPendingUntil = SystemClock.elapsedRealtime() + OWN_PENDING_MS;
        }
        try {
            CountDownLatch done = new CountDownLatch(1);
            AtomicInteger result = new AtomicInteger(ERROR_TIMEOUT);
            tetheringManager.startTethering(
                    wifiRequest(),
                    callbacks,
                    new TetheringManager.StartTetheringCallback() {
                        @Override
                        public void onTetheringStarted() {
                            result.set(0);
                            done.countDown();
                        }

                        @Override
                        public void onTetheringFailed(int error) {
                            result.set(error);
                            done.countDown();
                        }
                    });
            if (!done.await(START_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                // No callback, but the interface may still have appeared (then it is ours via
                // ownPendingUntil): report what actually happened instead of a false error.
                // Otherwise close the window: a hotspot the user switches on by hand afterwards
                // must never count as PairSpot's (the rule "never touch the user's hotspot" wins
                // over a start that might still complete late).
                synchronized (lock) {
                    if (wifiOn && owned) {
                        return Outcome.OK;
                    }
                    ownPendingUntil = 0;
                    return Outcome.tetherError(ERROR_TIMEOUT);
                }
            }
            int error = result.get();
            if (error != 0) {
                synchronized (lock) {
                    ownPendingUntil = 0;
                }
                return Outcome.tetherError(error);
            }
            synchronized (lock) {
                if (wifiOn) {
                    owned = true;
                    ownPendingUntil = 0;
                    return Outcome.OK;
                }
                if (awaitWifi(true, INTERFACE_WAIT_MS)) {
                    return Outcome.OK;
                }
            }
            Log.w(Main.TAG, "Hotspot started, but no Wi-Fi interface yet");
            return Outcome.tetherError(ERROR_TIMEOUT);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Outcome.tetherError(ERROR_TIMEOUT);
        } catch (RuntimeException e) {
            Log.e(Main.TAG, "startTethering failed", e);
            synchronized (lock) {
                ownPendingUntil = 0;
            }
            return Outcome.tetherError(ERROR_EXCEPTION);
        }
    }

    @Override
    public Outcome stop() {
        synchronized (lock) {
            if (!wifiOn) {
                owned = false;
                return Outcome.OK;
            }
            if (!owned) {
                return Outcome.NOT_OWNED;
            }
        }
        int error = stopWithRequest();
        if (error == TetheringManager.TETHER_ERROR_UNKNOWN_REQUEST) {
            // Request matching failed: fall back to the older type-based variant.
            error = stopByType();
        }
        synchronized (lock) {
            try {
                // So that the response already reports "off" and an immediately following start
                // does not wrongly see "already on". After a timeout without callback this also
                // tells whether the hotspot went off anyway.
                boolean gone = awaitWifi(false, error == 0 || error == ERROR_TIMEOUT ? INTERFACE_GONE_WAIT_MS : 0);
                if (error != 0 && !gone) {
                    return Outcome.tetherError(error);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (error != 0) {
                    return Outcome.tetherError(error);
                }
            }
            owned = false;
        }
        return Outcome.OK;
    }

    /** Waits under {@link #lock} until {@code wifiOn == wanted}; true on success. */
    private boolean awaitWifi(boolean wanted, long timeoutMs) throws InterruptedException {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (wifiOn != wanted) {
            long left = deadline - SystemClock.elapsedRealtime();
            if (left <= 0) {
                return false;
            }
            lock.wait(left);
        }
        return true;
    }

    private int stopWithRequest() {
        try {
            CountDownLatch done = new CountDownLatch(1);
            AtomicInteger result = new AtomicInteger(ERROR_TIMEOUT);
            tetheringManager.stopTethering(
                    wifiRequest(),
                    callbacks,
                    new TetheringManager.StopTetheringCallback() {
                        @Override
                        public void onStopTetheringSucceeded() {
                            result.set(0);
                            done.countDown();
                        }

                        @Override
                        public void onStopTetheringFailed(int error) {
                            result.set(error);
                            done.countDown();
                        }
                    });
            done.await(STOP_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            return result.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ERROR_TIMEOUT;
        } catch (RuntimeException e) {
            Log.e(Main.TAG, "stopTethering failed", e);
            return ERROR_EXCEPTION;
        }
    }

    private int stopByType() {
        try {
            Method stop = TetheringManager.class.getMethod("stopTethering", int.class);
            stop.invoke(tetheringManager, TetheringManager.TETHERING_WIFI);
            return 0;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(Main.TAG, "stopTethering(int) failed", e);
            return ERROR_EXCEPTION;
        }
    }

    private static TetheringManager.TetheringRequest wifiRequest() {
        return new TetheringManager.TetheringRequest.Builder(TetheringManager.TETHERING_WIFI).build();
    }

    @Override
    public byte state() {
        synchronized (lock) {
            return wifiOn ? Protocol.STATE_ON : Protocol.STATE_OFF;
        }
    }

    @Override
    public boolean owned() {
        synchronized (lock) {
            return owned && wifiOn;
        }
    }
}
