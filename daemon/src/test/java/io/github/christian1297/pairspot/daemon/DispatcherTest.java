package io.github.christian1297.pairspot.daemon;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Test;

public class DispatcherTest {
    private FakeTether tether;
    private long now;
    private Dispatcher dispatcher;

    @Before
    public void setUp() {
        tether = new FakeTether();
        now = 100_000;
        dispatcher = new Dispatcher(tether, 3_000, () -> now);
    }

    private byte[] send(int version, int command) {
        return dispatcher.handle(new byte[] {(byte) version, (byte) command});
    }

    @Test
    public void statusReportsStateAndOwnership() {
        tether.state = Protocol.STATE_ON;
        tether.owned = true;
        assertArrayEquals(new byte[] {1, Protocol.RESULT_OK, Protocol.STATE_ON, 1}, send(1, 1));
    }

    @Test
    public void onStartsTether() {
        byte[] r = send(1, Protocol.CMD_ON);
        assertEquals(1, tether.starts);
        assertEquals(Protocol.RESULT_OK, r[1]);
        assertEquals(Protocol.STATE_ON, r[2]);
        assertEquals(Protocol.FLAG_OWNED, r[3]);
    }

    @Test
    public void offOnForeignHotspotIsRefused() {
        tether.state = Protocol.STATE_ON;
        tether.owned = false;
        byte[] r = send(1, Protocol.CMD_OFF);
        assertEquals(Protocol.RESULT_NOT_OWNED, r[1]);
        assertEquals(Protocol.STATE_ON, r[2]);
    }

    @Test
    public void tetherErrorCarriesErrorCode() {
        tether.nextStart = TetherControl.Outcome.tetherError(11);
        byte[] r = send(1, Protocol.CMD_ON);
        assertEquals(Protocol.RESULT_TETHER_ERROR, r[1]);
        assertEquals(11, r[3]);
    }

    @Test
    public void switchCommandsAreRateLimited() {
        assertEquals(Protocol.RESULT_OK, send(1, Protocol.CMD_ON)[1]);
        now += 2_999;
        assertEquals(Protocol.RESULT_RATE_LIMITED, send(1, Protocol.CMD_OFF)[1]);
        assertEquals(1, tether.stops + tether.starts);
        now += 1;
        assertEquals(Protocol.RESULT_OK, send(1, Protocol.CMD_OFF)[1]);
    }

    @Test
    public void statusIsNotRateLimited() {
        send(1, Protocol.CMD_ON);
        assertEquals(Protocol.RESULT_OK, send(1, Protocol.CMD_STATUS)[1]);
        assertEquals(Protocol.RESULT_OK, send(1, Protocol.CMD_STATUS)[1]);
    }

    @Test
    public void wrongVersionIsAnswered() {
        assertEquals(Protocol.RESULT_BAD_VERSION, send(2, Protocol.CMD_ON)[1]);
        assertEquals(0, tether.starts);
    }

    @Test
    public void unknownCommandIsAnswered() {
        assertEquals(Protocol.RESULT_BAD_COMMAND, send(1, 0x7f)[1]);
        assertEquals(Protocol.RESULT_BAD_COMMAND, send(1, 0)[1]);
    }

    @Test
    public void wrongLengthIsClosedWithoutAnswer() {
        assertNull(dispatcher.handle(null));
        assertNull(dispatcher.handle(new byte[0]));
        assertNull(dispatcher.handle(new byte[] {1}));
        assertNull(dispatcher.handle(new byte[] {1, 2, 3}));
        assertEquals(0, tether.starts);
    }

    @Test
    public void responseAlwaysHasFixedLength() {
        for (int v = 0; v < 256; v += 17) {
            for (int c = 0; c < 256; c += 13) {
                now += 10_000;
                byte[] r = send(v, c);
                assertEquals(Protocol.RESPONSE_LENGTH, r.length);
                assertEquals(Protocol.VERSION, r[0]);
            }
        }
    }

    /** Simple hotspot stand-in with the same ownership logic as the real Tether. */
    private static final class FakeTether implements TetherControl {
        byte state = Protocol.STATE_OFF;
        boolean owned;
        int starts;
        int stops;
        Outcome nextStart;

        @Override
        public Outcome start() {
            starts++;
            if (nextStart != null) {
                return nextStart;
            }
            if (state != Protocol.STATE_ON) {
                state = Protocol.STATE_ON;
                owned = true;
            }
            return Outcome.OK;
        }

        @Override
        public Outcome stop() {
            stops++;
            if (state != Protocol.STATE_ON) {
                return Outcome.OK;
            }
            if (!owned) {
                return Outcome.NOT_OWNED;
            }
            state = Protocol.STATE_OFF;
            owned = false;
            return Outcome.OK;
        }

        @Override
        public byte state() {
            return state;
        }

        @Override
        public boolean owned() {
            return owned && state == Protocol.STATE_ON;
        }
    }
}
