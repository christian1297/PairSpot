package io.github.christian1297.pairspot.starter.core

import java.security.MessageDigest

/** Pure decision rules of the Starter (SPEC 2.8.3, 2.8.4). Unit-tested on the JVM. */
object Rules {

    /** What the check of the installed PairSpot found (SPEC 2.8.4). */
    enum class PairSpotState { OK, MISSING, FOREIGN_SIGNER, BAD_PATH }

    /**
     * PairSpot is accepted only with exactly one signer whose certificate equals the Starter's own,
     * and a single base.apk at a path that matches the rule.
     */
    fun checkPairSpot(
        ownSigners: List<ByteArray>,
        pairSpotSigners: List<ByteArray>?,
        pairSpotHasMultipleSigners: Boolean,
        sourceDir: String?,
        hasSplits: Boolean,
    ): PairSpotState {
        if (pairSpotSigners == null || sourceDir == null) return PairSpotState.MISSING
        if (ownSigners.size != 1 || pairSpotSigners.size != 1 || pairSpotHasMultipleSigners) {
            return PairSpotState.FOREIGN_SIGNER
        }
        if (!MessageDigest.isEqual(sha256(ownSigners[0]), sha256(pairSpotSigners[0]))) {
            return PairSpotState.FOREIGN_SIGNER
        }
        if (hasSplits || !StartCommands.isValidApkPath(sourceDir)) return PairSpotState.BAD_PATH
        return PairSpotState.OK
    }

    /** mDNS instance names of adbd: exactly the GUID, or "<GUID> (n)" for a renamed one (PoC-22). */
    fun matchesGuid(serviceName: String, guid: String): Boolean {
        if (guid.isEmpty()) return false
        if (serviceName == guid) return true
        val prefix = "$guid ("
        if (!serviceName.startsWith(prefix) || !serviceName.endsWith(")")) return false
        val n = serviceName.substring(prefix.length, serviceName.length - 1)
        return n.length in 1..3 && n.all { it in '0'..'9' }
    }

    /** A GUID that adbd sent during pairing; stored only if it looks sane. */
    fun isPlausibleGuid(guid: String): Boolean =
        guid.length in 4..128 && guid.all { it.isLetterOrDigit() || it in "-_." }

    /** A pairing code as Android shows it: six digits. */
    fun normalizeCode(input: String): String? {
        val digits = input.filter { !it.isWhitespace() }
        return digits.takeIf { it.length == 6 && it.all { c -> c in '0'..'9' } }
    }

    /** What stops a start before anything is sent to adbd (first match wins). */
    enum class Blocker { NO_USB_DEBUGGING, NOT_PAIRED, PAIRSPOT_MISSING, PAIRSPOT_FOREIGN, WIRELESS_DEBUGGING_OFF }

    fun firstBlocker(
        usbDebugging: Boolean,
        paired: Boolean,
        pairSpot: PairSpotState,
        wirelessDebugging: Boolean,
    ): Blocker? =
        when {
            !usbDebugging -> Blocker.NO_USB_DEBUGGING
            pairSpot == PairSpotState.MISSING -> Blocker.PAIRSPOT_MISSING
            pairSpot != PairSpotState.OK -> Blocker.PAIRSPOT_FOREIGN
            !paired -> Blocker.NOT_PAIRED
            !wirelessDebugging -> Blocker.WIRELESS_DEBUGGING_OFF
            else -> null
        }

    /** C4 only if Wireless Debugging was off when this start began (SPEC 2.8.3 step 7). */
    fun shouldSwitchOff(wasOffAtStart: Boolean): Boolean = wasOffAtStart

    fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
