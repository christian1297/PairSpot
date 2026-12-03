package io.github.christian1297.pairspot.daemon;

import java.security.MessageDigest;

/** Access decisions as pure functions (unit-testable, no Android dependency). */
final class AccessPolicy {
    private AccessPolicy() {}

    /**
     * A caller is allowed if its UID matches the current UID of the PairSpot package and the
     * installed package is signed with exactly the certificate that was pinned at daemon start.
     */
    static boolean isCallerAllowed(int peerUid, PackageIdentity.Snapshot current, byte[] pinnedCertSha256) {
        return isPinnedPackage(current, pinnedCertSha256) && peerUid == current.uid;
    }

    /** The package is installed and signed with exactly the pinned certificate. */
    static boolean isPinnedPackage(PackageIdentity.Snapshot current, byte[] pinnedCertSha256) {
        return current != null
                && pinnedCertSha256 != null
                && MessageDigest.isEqual(pinnedCertSha256, current.certSha256);
    }

    /**
     * Sanity check of the start command: the class path must be an installed APK under /data/app,
     * never a location writable by others such as /sdcard or /data/local/tmp. The code is already
     * running at this point, so the actual guarantee is the start script, which takes the path
     * from {@code pm path}.
     */
    static boolean isTrustedApkPath(String classPath) {
        return classPath != null
                && classPath.startsWith("/data/app/")
                && classPath.endsWith("/base.apk")
                && !classPath.contains(":")
                && !classPath.contains("/../")
                && !classPath.contains("/./");
    }
}
