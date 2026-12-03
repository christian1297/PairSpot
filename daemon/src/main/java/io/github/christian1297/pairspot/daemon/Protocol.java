package io.github.christian1297.pairspot.daemon;

/**
 * Fixed binary protocol between app and daemon (SPEC 2.5).
 *
 * <p>Request: 2 bytes {@code [version][command]}. Response: 4 bytes
 * {@code [version][result][hotspot state][flags]}. No strings, no paths, no variable length.
 */
public final class Protocol {
    /** Binder interface token of the daemon binder. */
    public static final String DESCRIPTOR = "io.github.christian1297.pairspot.IDaemon";
    /** The app's provider that receives the binder, its method and the bundle key. */
    public static final String AUTHORITY = "io.github.christian1297.pairspot.daemon";
    public static final String METHOD_DELIVER = "deliverDaemonBinder";
    public static final String KEY_BINDER = "daemon";
    /** The daemon runs as, and the app only trusts, the shell user. */
    public static final int SHELL_UID = 2000;

    public static final byte VERSION = 1;

    public static final int REQUEST_LENGTH = 2;
    public static final int RESPONSE_LENGTH = 4;

    public static final byte CMD_STATUS = 0x01;
    public static final byte CMD_ON = 0x02;
    public static final byte CMD_OFF = 0x03;

    public static final byte RESULT_OK = 0x00;
    public static final byte RESULT_NOT_OWNED = 0x01;
    public static final byte RESULT_RATE_LIMITED = 0x02;
    public static final byte RESULT_TETHER_ERROR = 0x03;
    public static final byte RESULT_BAD_VERSION = 0x04;
    public static final byte RESULT_BAD_COMMAND = 0x05;

    public static final byte STATE_OFF = 0;
    public static final byte STATE_ON = 2;

    /** Flags bit 0: hotspot was started by PairSpot (only when result != TETHER_ERROR). */
    public static final byte FLAG_OWNED = 0x01;

    private Protocol() {}

    static byte[] response(byte result, byte state, byte flags) {
        return new byte[] {VERSION, result, state, flags};
    }
}
