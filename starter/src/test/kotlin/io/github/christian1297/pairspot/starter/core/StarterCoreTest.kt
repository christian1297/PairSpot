package io.github.christian1297.pairspot.starter.core

import io.github.christian1297.pairspot.starter.core.Rules.Blocker
import io.github.christian1297.pairspot.starter.core.Rules.PairSpotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StarterCoreTest {
    private val path = "/data/app/~~AbC123==/io.github.christian1297.pairspot-XyZ_9==/base.apk"
    private val hash = "0123456789abcdef".repeat(4)

    // --- path and hash validation (SPEC 2.8.4) ---

    @Test fun acceptsRealApkPath() = assertTrue(StartCommands.isValidApkPath(path))

    @Test fun rejectsDangerousPaths() {
        listOf(
            "/data/app/a/b/base.apk; rm -rf /",
            "/data/app/a'b/c/base.apk",
            "/data/app/a/b/c/base.apk",
            "/data/local/tmp/a/base.apk",
            "/data/app/a/b/base.apk\n",
            "/data/app/a/b/split.apk",
            "/data/app/a b/c/base.apk",
            "/data/app/\$(id)/c/base.apk",
            "/data/app/../x/base.apk",
            "/data/app/a/./base.apk",
            "/data/app/./../base.apk",
            "",
        ).forEach { assertFalse(it, StartCommands.isValidApkPath(it)) }
    }

    @Test fun hashMustBeLowercaseHex64() {
        assertTrue(StartCommands.isValidHash(hash))
        assertFalse(StartCommands.isValidHash(hash.uppercase()))
        assertFalse(StartCommands.isValidHash(hash.dropLast(1)))
        assertFalse(StartCommands.isValidHash(hash.dropLast(1) + "'"))
    }

    // --- command construction ---

    @Test fun startCommandQuotesAndChecksHashFirst() {
        val c2 = StartCommands.start(path, hash)
        assertTrue(c2.startsWith("[ \"\$(sha256sum '$path' | cut -d' ' -f1)\" = '$hash' ] || "))
        assertTrue(c2.contains("-Djava.class.path='$path' /system/bin --nice-name=pairspotd " +
            "io.github.christian1297.pairspot.daemon.Main </dev/null >/dev/null 2>&1 &"))
        assertTrue(c2.indexOf("sha256sum") < c2.indexOf("kill"))
        assertTrue(c2.indexOf("kill") < c2.indexOf("app_process"))
        assertTrue(c2.contains("setsid nohup app_process"))
        // Waits for the detached daemon before the stream ends (adbd kills the group otherwise).
        assertTrue(c2.indexOf("app_process") < c2.lastIndexOf("sleep 0.5"))
        assertTrue(c2.endsWith("done; echo STARTED"))
    }

    @Test fun startOnlyKillsShellOwnedDaemon() {
        assertTrue(StartCommands.LIST.contains("[ \"\$u\" = shell ] && [ \"\$n\" = pairspotd ]"))
        assertTrue(StartCommands.start(path, hash).contains(StartCommands.LIST))
    }

    @Test(expected = IllegalArgumentException::class)
    fun startRefusesBadPath() {
        StartCommands.start("/data/app/x/y/base.apk'; reboot; '", hash)
    }

    @Test(expected = IllegalArgumentException::class)
    fun startRefusesBadHash() {
        StartCommands.start(path, "abc")
    }

    @Test fun switchOffCommandIsFixed() =
        assertEquals("settings put global adb_wifi_enabled 0", StartCommands.WIRELESS_DEBUGGING_OFF)

    @Test fun parsesPidsOnly() {
        assertEquals(listOf(4970, 12), StartCommands.parsePids("4970\n  12 \nfoo\n\n99999999\n-1\n"))
        assertEquals(emptyList<Int>(), StartCommands.parsePids(""))
    }

    // --- trust binding (SPEC 2.8.4) ---

    private val own = listOf(byteArrayOf(1, 2, 3))

    @Test fun pairSpotOkWithSameSigner() = assertEquals(
        PairSpotState.OK,
        Rules.checkPairSpot(own, listOf(byteArrayOf(1, 2, 3)), false, path, hasSplits = false),
    )

    @Test fun pairSpotMissing() =
        assertEquals(PairSpotState.MISSING, Rules.checkPairSpot(own, null, false, null, false))

    @Test fun pairSpotForeignSigner() {
        assertEquals(PairSpotState.FOREIGN_SIGNER, Rules.checkPairSpot(own, listOf(byteArrayOf(9)), false, path, false))
        assertEquals(PairSpotState.FOREIGN_SIGNER, Rules.checkPairSpot(own, own + own, false, path, false))
        assertEquals(PairSpotState.FOREIGN_SIGNER, Rules.checkPairSpot(own, own, true, path, false))
        assertEquals(PairSpotState.FOREIGN_SIGNER, Rules.checkPairSpot(emptyList(), own, false, path, false))
    }

    @Test fun pairSpotBadPathOrSplits() {
        assertEquals(PairSpotState.BAD_PATH, Rules.checkPairSpot(own, own, false, "/data/local/tmp/base.apk", false))
        assertEquals(PairSpotState.BAD_PATH, Rules.checkPairSpot(own, own, false, path, hasSplits = true))
    }

    // --- mDNS GUID match (PoC-22) ---

    @Test fun guidMatching() {
        val guid = "adb-ABC123XYZ-AbCdEf"
        assertTrue(Rules.matchesGuid(guid, guid))
        assertTrue(Rules.matchesGuid("$guid (2)", guid))
        assertTrue(Rules.matchesGuid("$guid (12)", guid))
        assertFalse(Rules.matchesGuid("$guid (x)", guid))
        assertFalse(Rules.matchesGuid("$guid ()", guid))
        assertFalse(Rules.matchesGuid("$guid-other", guid))
        assertFalse(Rules.matchesGuid("other", guid))
        assertFalse(Rules.matchesGuid("", ""))
    }

    @Test fun guidPlausibility() {
        assertTrue(Rules.isPlausibleGuid("adb-ABC123XYZ-AbCdEf"))
        assertFalse(Rules.isPlausibleGuid("a b"))
        assertFalse(Rules.isPlausibleGuid("x'; rm"))
        assertFalse(Rules.isPlausibleGuid(""))
    }

    @Test fun pairingCode() {
        assertEquals("123456", Rules.normalizeCode(" 123 456 "))
        assertNull(Rules.normalizeCode("12345"))
        assertNull(Rules.normalizeCode("1234567"))
        assertNull(Rules.normalizeCode("12345a"))
    }

    // --- flow decisions (SPEC 7.3) ---

    @Test fun blockersInOrder() {
        assertEquals(Blocker.NO_USB_DEBUGGING, Rules.firstBlocker(false, true, PairSpotState.OK, true))
        assertEquals(Blocker.PAIRSPOT_MISSING, Rules.firstBlocker(true, true, PairSpotState.MISSING, true))
        assertEquals(Blocker.PAIRSPOT_FOREIGN, Rules.firstBlocker(true, true, PairSpotState.FOREIGN_SIGNER, true))
        assertEquals(Blocker.PAIRSPOT_FOREIGN, Rules.firstBlocker(true, true, PairSpotState.BAD_PATH, true))
        assertEquals(Blocker.NOT_PAIRED, Rules.firstBlocker(true, false, PairSpotState.OK, true))
        assertEquals(Blocker.WIRELESS_DEBUGGING_OFF, Rules.firstBlocker(true, true, PairSpotState.OK, false))
        assertNull(Rules.firstBlocker(true, true, PairSpotState.OK, true))
    }

    @Test fun switchOffOnlyIfWasOff() {
        assertTrue(Rules.shouldSwitchOff(wasOffAtStart = true))
        assertFalse(Rules.shouldSwitchOff(wasOffAtStart = false))
    }
}
