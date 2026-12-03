package io.github.christian1297.pairspot.daemon;

/** Hotspot abstraction so that the Dispatcher can be tested without Android. */
interface TetherControl {
    /** Turn the hotspot on; idempotent (already on = OK, ownership unchanged). */
    Outcome start();

    /** Turn the hotspot off, but only if it was started by PairSpot; idempotent. */
    Outcome stop();

    /** {@code Protocol.STATE_ON} or {@code Protocol.STATE_OFF}. */
    byte state();

    /** true if the hotspot is on and was started by PairSpot. */
    boolean owned();

    /** Result of a switch operation. {@code errorCode} is only set for TETHER_ERROR. */
    final class Outcome {
        static final Outcome OK = new Outcome(Protocol.RESULT_OK, 0);
        static final Outcome NOT_OWNED = new Outcome(Protocol.RESULT_NOT_OWNED, 0);

        final byte result;
        final int errorCode;

        private Outcome(byte result, int errorCode) {
            this.result = result;
            this.errorCode = errorCode;
        }

        static Outcome tetherError(int errorCode) {
            return new Outcome(Protocol.RESULT_TETHER_ERROR, errorCode);
        }
    }
}
