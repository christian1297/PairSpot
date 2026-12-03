package io.github.christian1297.pairspot.daemon;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

/**
 * Binder interface of the daemon.
 *
 * <p>A single transaction: request bytes in, response bytes out (the fixed 2/4-byte
 * {@link Protocol}). Every call is checked against the kernel-supplied caller UID plus the
 * package certificate.
 */
final class DaemonBinder extends Binder {
    static final int TRANSACTION_REQUEST = IBinder.FIRST_CALL_TRANSACTION;

    private final PackageIdentity identity;
    private final Dispatcher dispatcher;

    DaemonBinder(PackageIdentity identity, Dispatcher dispatcher) {
        this.identity = identity;
        this.dispatcher = dispatcher;
    }

    @Override
    protected boolean onTransact(int code, Parcel data, Parcel reply, int flags)
            throws RemoteException {
        // Exactly one transaction code; everything else (interface query, dump, shell command)
        // is refused instead of being passed to the Binder defaults.
        if (code != TRANSACTION_REQUEST) {
            return false;
        }
        int callingUid = Binder.getCallingUid();
        long token = Binder.clearCallingIdentity();
        try {
            PackageIdentity.Snapshot app = identity.current();
            if (!AccessPolicy.isCallerAllowed(callingUid, app, identity.pinnedCertSha256)) {
                Log.w(Main.TAG, "Call rejected");
                // Package removed or replaced with another key: nothing left to serve. A foreign
                // caller alone never ends the daemon.
                if (!AccessPolicy.isPinnedPackage(app, identity.pinnedCertSha256)) {
                    Main.exitPackageChanged();
                }
                throw new SecurityException("Caller not allowed");
            }
            data.enforceInterface(Protocol.DESCRIPTOR);
            byte[] response = dispatcher.handle(data.createByteArray());
            if (response == null) {
                throw new IllegalArgumentException("Invalid request");
            }
            reply.writeNoException();
            reply.writeByteArray(response);
            return true;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
