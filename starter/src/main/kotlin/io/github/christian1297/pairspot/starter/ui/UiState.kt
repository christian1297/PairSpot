package io.github.christian1297.pairspot.starter.ui

import io.github.christian1297.pairspot.starter.Store
import io.github.christian1297.pairspot.starter.core.Rules
import io.github.christian1297.pairspot.starter.core.Status

data class UiState(
    val usbDebugging: Boolean = false,
    val wirelessDebugging: Boolean = false,
    /** Connected to a Wi-Fi network (ACCESS_NETWORK_STATE, read only while the Starter is open). */
    val wifiConnected: Boolean = true,
    val paired: Boolean = false,
    val pairingIssue: Status.PairingIssue? = null,
    /** PairSpot service running; null while unknown. */
    val daemonRunning: Boolean? = null,
    /** The status query to PairSpot is running. */
    val checking: Boolean = true,
    val pairSpot: Rules.PairSpotState = Rules.PairSpotState.MISSING,
    val work: Status.Work = Status.Work.IDLE,
    val pairingInProgress: Boolean = false,
    /** Why the last start in this session failed; shown until the next start. */
    val failure: Failure? = null,
    /** One-off note of this session, below the status card. */
    val note: Note? = null,
    val lastStart: Store.LastStart? = null,
    val everStarted: Boolean = false,
    /** Wireless Debugging is still on from pairing; the next start switches it off. */
    val wdLeftOnFromPairing: Boolean = false,
    /** The last connection is more than 7 days ago (SPEC 2.8.6). */
    val pairingMayHaveExpired: Boolean = false,
    val version: String = "",
) {
    /** A note and whether it reports a problem (error colors) or just informs. */
    enum class Note(val warning: Boolean) {
        NOTIFICATIONS_DENIED(true),
        LOCAL_NETWORK_DENIED(true),
        KEY_FAILED(true),
        NO_SETTINGS(true),
        WD_NOT_SWITCHED_OFF(true),
        PAIRING_RUNNING(false),
        UNLOCK_CANCELED(false),
        UNLOCK_FAILED(false),
        UNLOCK_EXPIRED(false),
        WD_STILL_OFF(false),
        PAIRING_DELETED(false),
    }

    val hero: Status.Hero
        get() = Status.hero(
            Status.Input(
                usbDebugging = usbDebugging,
                pairSpot = pairSpot,
                paired = paired,
                pairingIssue = pairingIssue,
                daemonRunning = daemonRunning,
                checking = checking,
                work = work,
                pairingInProgress = pairingInProgress,
                failed = failure != null,
            ),
        )

    val setupStep: Int?
        get() = Status.setupStep(hero, everStarted)
}

/** Why the last start failed. Kept as data and put into words only when shown, so a language change applies. */
data class Failure(val kind: Kind, val reason: String? = null) {
    enum class Kind { NO_SERVICE, HASH_MISMATCH, DAEMON_NOT_UP, NOT_CONFIRMED, OTHER }
}
