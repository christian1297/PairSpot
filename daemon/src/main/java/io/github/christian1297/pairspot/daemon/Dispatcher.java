package io.github.christian1297.pairspot.daemon;

import java.util.function.LongSupplier;

/**
 * Translates exactly one request into exactly one response. Pure logic without Android
 * dependencies. A return value of {@code null} means: malformed request, no response.
 * At most one switch command is accepted per minimum interval.
 */
final class Dispatcher {
    private final TetherControl tether;
    private final long minSwitchIntervalMillis;
    private final LongSupplier clockMillis;
    /** Serializes switch operations; status queries do not wait for a running switch. */
    private final Object switchLock = new Object();
    private boolean switched;
    private long lastSwitch;

    Dispatcher(TetherControl tether, long minSwitchIntervalMillis, LongSupplier clockMillis) {
        this.tether = tether;
        this.minSwitchIntervalMillis = minSwitchIntervalMillis;
        this.clockMillis = clockMillis;
    }

    /**
     * Binder calls arrive concurrently on multiple threads. Switch commands run one at a time;
     * a status query is answered immediately (the tether state is thread-safe).
     */
    byte[] handle(byte[] request) {
        if (request == null || request.length != Protocol.REQUEST_LENGTH) {
            return null;
        }
        if (request[0] != Protocol.VERSION) {
            return Protocol.response(Protocol.RESULT_BAD_VERSION, tether.state(), (byte) 0);
        }
        byte command = request[1];
        switch (command) {
            case Protocol.CMD_STATUS:
                return status(Protocol.RESULT_OK);
            case Protocol.CMD_ON:
            case Protocol.CMD_OFF:
                synchronized (switchLock) {
                    if (!acquireSwitch()) {
                        return status(Protocol.RESULT_RATE_LIMITED);
                    }
                    TetherControl.Outcome outcome = command == Protocol.CMD_ON ? tether.start() : tether.stop();
                    if (outcome.result == Protocol.RESULT_TETHER_ERROR) {
                        return Protocol.response(
                                Protocol.RESULT_TETHER_ERROR, tether.state(), (byte) outcome.errorCode);
                    }
                    return status(outcome.result);
                }
            default:
                return status(Protocol.RESULT_BAD_COMMAND);
        }
    }

    /** Only called under {@link #switchLock}. */
    private boolean acquireSwitch() {
        long now = clockMillis.getAsLong();
        if (switched && now - lastSwitch < minSwitchIntervalMillis) {
            return false;
        }
        switched = true;
        lastSwitch = now;
        return true;
    }

    private byte[] status(byte result) {
        byte flags = tether.owned() ? Protocol.FLAG_OWNED : 0;
        return Protocol.response(result, tether.state(), flags);
    }
}
