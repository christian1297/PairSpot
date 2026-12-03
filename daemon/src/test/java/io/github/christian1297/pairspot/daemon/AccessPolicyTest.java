package io.github.christian1297.pairspot.daemon;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AccessPolicyTest {
    private static final byte[] CERT_A = {1, 2, 3, 4};
    private static final byte[] CERT_B = {9, 9, 9, 9};

    @Test
    public void matchingUidAndCertIsAllowed() {
        assertTrue(AccessPolicy.isCallerAllowed(10234, new PackageIdentity.Snapshot(10234, CERT_A), CERT_A));
    }

    @Test
    public void otherUidIsRejected() {
        assertFalse(AccessPolicy.isCallerAllowed(10999, new PackageIdentity.Snapshot(10234, CERT_A), CERT_A));
        assertFalse(AccessPolicy.isCallerAllowed(2000, new PackageIdentity.Snapshot(10234, CERT_A), CERT_A));
        assertFalse(AccessPolicy.isCallerAllowed(0, new PackageIdentity.Snapshot(10234, CERT_A), CERT_A));
    }

    @Test
    public void reinstalledWithOtherCertIsRejected() {
        assertFalse(AccessPolicy.isCallerAllowed(10234, new PackageIdentity.Snapshot(10234, CERT_B), CERT_A));
    }

    @Test
    public void pinnedPackageRequiresSameCertificate() {
        assertTrue(AccessPolicy.isPinnedPackage(new PackageIdentity.Snapshot(10234, CERT_A), CERT_A));
        assertTrue(AccessPolicy.isPinnedPackage(new PackageIdentity.Snapshot(10500, CERT_A), CERT_A));
        assertFalse(AccessPolicy.isPinnedPackage(new PackageIdentity.Snapshot(10234, CERT_B), CERT_A));
        assertFalse(AccessPolicy.isPinnedPackage(null, CERT_A));
        assertFalse(AccessPolicy.isPinnedPackage(new PackageIdentity.Snapshot(10234, CERT_A), null));
    }

    @Test
    public void missingPackageIsRejected() {
        assertFalse(AccessPolicy.isCallerAllowed(10234, null, CERT_A));
        assertFalse(AccessPolicy.isCallerAllowed(10234, new PackageIdentity.Snapshot(10234, CERT_A), null));
    }

    @Test
    public void onlyInstalledApkPathsAreTrusted() {
        assertTrue(AccessPolicy.isTrustedApkPath(
                "/data/app/~~AbC_dE==/io.github.christian1297.pairspot-XyZ==/base.apk"));
        assertFalse(AccessPolicy.isTrustedApkPath(null));
        assertFalse(AccessPolicy.isTrustedApkPath(""));
        assertFalse(AccessPolicy.isTrustedApkPath("/sdcard/Download/base.apk"));
        assertFalse(AccessPolicy.isTrustedApkPath("/data/local/tmp/base.apk"));
        assertFalse(AccessPolicy.isTrustedApkPath("/data/app/x/base.apk:/sdcard/evil.dex"));
        assertFalse(AccessPolicy.isTrustedApkPath("/data/app/../local/tmp/base.apk"));
        assertFalse(AccessPolicy.isTrustedApkPath("/data/app/x/evil.dex"));
    }
}
