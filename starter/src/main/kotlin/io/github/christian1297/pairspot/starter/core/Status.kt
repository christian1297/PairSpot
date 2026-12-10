package io.github.christian1297.pairspot.starter.core

/**
 * What the main screen shows (SPEC 2.8.10): one status card, chosen here. Pure and unit-tested on
 * the JVM; the first matching state wins. Rules.firstBlocker stays the gate for a start.
 */
object Status {

    /** The status card. Each value has its own icon and title in the UI. */
    enum class Hero {
        USB_OFF,
        PAIRSPOT_MISSING,
        PAIRSPOT_FOREIGN,
        PAIRSPOT_BAD_PATH,
        PREPARING_PAIRING,
        PAIRING,
        WAITING_FOR_WD,
        STARTING,
        CHECKING,
        FAILED,
        RUNNING,
        NEW_PAIRING,
        NOT_PAIRED,
        STOPPED,
        UNKNOWN,
    }

    /** What the Starter is doing right now. */
    enum class Work { IDLE, PREPARING_PAIRING, WAITING_FOR_WD, SEARCHING, AUTHENTICATING, STARTING, CONFIRMING }

    /** Why a pairing ended (SPEC 2.8.6): adbd refused the key, or Android invalidated it. */
    enum class PairingIssue { REJECTED, INVALIDATED }

    class Input(
        val usbDebugging: Boolean,
        val pairSpot: Rules.PairSpotState,
        val paired: Boolean,
        val pairingIssue: PairingIssue?,
        /** PairSpot's answer; null while unknown. */
        val daemonRunning: Boolean?,
        /** The status query is still running. */
        val checking: Boolean,
        val work: Work,
        /** Pairing was started here and the code notification is waiting. */
        val pairingInProgress: Boolean,
        /** The last start in this session failed (not shown again after the app was closed). */
        val failed: Boolean,
    )

    fun hero(s: Input): Hero = when {
        !s.usbDebugging -> Hero.USB_OFF
        s.pairSpot == Rules.PairSpotState.MISSING -> Hero.PAIRSPOT_MISSING
        s.pairSpot == Rules.PairSpotState.FOREIGN_SIGNER -> Hero.PAIRSPOT_FOREIGN
        s.pairSpot == Rules.PairSpotState.BAD_PATH -> Hero.PAIRSPOT_BAD_PATH
        s.work == Work.PREPARING_PAIRING -> Hero.PREPARING_PAIRING
        s.pairingInProgress && !s.paired -> Hero.PAIRING
        s.work == Work.WAITING_FOR_WD -> Hero.WAITING_FOR_WD
        s.work != Work.IDLE -> Hero.STARTING
        s.failed -> Hero.FAILED
        // A running service wins over a missing pairing: it may have been started from the PC.
        s.daemonRunning == true -> Hero.RUNNING
        s.checking -> Hero.CHECKING
        !s.paired && s.pairingIssue != null -> Hero.NEW_PAIRING
        !s.paired -> Hero.NOT_PAIRED
        s.daemonRunning == false -> Hero.STOPPED
        else -> Hero.UNKNOWN
    }

    /** "Setup, step n of 3" until the first successful start; null when not part of the setup. */
    fun setupStep(hero: Hero, everStarted: Boolean): Int? {
        if (everStarted) return null
        return when (hero) {
            Hero.USB_OFF -> 1
            Hero.PREPARING_PAIRING, Hero.PAIRING, Hero.NEW_PAIRING, Hero.NOT_PAIRED -> 2
            Hero.WAITING_FOR_WD, Hero.STARTING, Hero.FAILED, Hero.STOPPED, Hero.UNKNOWN -> 3
            else -> null
        }
    }

    /** Android ends unused pairings after 7 days (SPEC 2.8.6); only a hint, the limit can be switched off. */
    const val PAIRING_HINT_AFTER_MS = 7L * 24 * 60 * 60 * 1000

    fun pairingMayHaveExpired(paired: Boolean, lastConnectedAt: Long?, now: Long): Boolean =
        paired && lastConnectedAt != null && now - lastConnectedAt > PAIRING_HINT_AFTER_MS
}
