package io.github.christian1297.pairspot.daemon;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Binds the daemon to exactly the APK it was loaded from.
 *
 * <p>At startup it verifies that the class path is the installed APK of the PairSpot package and
 * remembers the SHA-256 of its signing certificate. No hash is hard-coded, so this also works with
 * throwaway keys per build.
 */
final class PackageIdentity {
    private final Context context;
    private final String packageName;
    final byte[] pinnedCertSha256;

    /** Snapshot of the installed package: UID and SHA-256 of the signing certificate. */
    static final class Snapshot {
        final int uid;
        final byte[] certSha256;

        Snapshot(int uid, byte[] certSha256) {
            this.uid = uid;
            this.certSha256 = certSha256;
        }
    }

    private PackageIdentity(Context context, String packageName, byte[] pinnedCertSha256) {
        this.context = context;
        this.packageName = packageName;
        this.pinnedCertSha256 = pinnedCertSha256;
    }

    static PackageIdentity pinFromOwnApk(Context context, String packageName) {
        String classPath = System.getProperty("java.class.path", "");
        if (!AccessPolicy.isTrustedApkPath(classPath)) {
            throw new SecurityException("Daemon not loaded from an installed APK: " + classPath);
        }
        PackageInfo info = load(context, packageName);
        if (info == null) {
            throw new SecurityException("Package " + packageName + " is not installed");
        }
        if (!classPath.equals(info.applicationInfo.sourceDir)) {
            throw new SecurityException("Class path does not belong to the installed package " + packageName);
        }
        byte[] cert = certSha256(info);
        if (cert == null) {
            throw new SecurityException("Signing certificate not unambiguously readable");
        }
        return new PackageIdentity(context, packageName, cert);
    }

    /** Current state of the package, or {@code null} if it is missing or not uniquely signed. */
    Snapshot current() {
        PackageInfo info = load(context, packageName);
        if (info == null) {
            return null;
        }
        byte[] cert = certSha256(info);
        return cert == null ? null : new Snapshot(info.applicationInfo.uid, cert);
    }

    private static PackageInfo load(Context context, String packageName) {
        try {
            return context.getPackageManager()
                    .getPackageInfo(
                            packageName,
                            PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private static byte[] certSha256(PackageInfo info) {
        SigningInfo signingInfo = info.signingInfo;
        if (signingInfo == null || signingInfo.hasMultipleSigners()) {
            return null;
        }
        Signature[] signers = signingInfo.getApkContentsSigners();
        if (signers == null || signers.length != 1) {
            return null;
        }
        try {
            return MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray());
        } catch (NoSuchAlgorithmException e) {
            return null;
        }
    }

    static String hex(byte[] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}
