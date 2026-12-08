package io.github.christian1297.pairspot.starter.ui

import io.github.christian1297.pairspot.starter.core.Rules

data class UiState(
    val usbDebugging: Boolean = false,
    val wirelessDebugging: Boolean = false,
    val paired: Boolean = false,
    val pairingExpired: Boolean = false,
    /** PairSpot service running; null while unknown (being checked or PairSpot gave no answer). */
    val daemonRunning: Boolean? = null,
    val pairSpot: Rules.PairSpotState = Rules.PairSpotState.MISSING,
    val phase: Phase = Phase.IDLE,
    val message: String? = null,
    val started: Boolean = false,
    val lastResult: String? = null,
    val version: String = "",
) {
    enum class Phase { IDLE, WAITING_FOR_WD, SEARCHING, AUTHENTICATING, STARTING, PREPARING_PAIRING }

    val blocker: Rules.Blocker?
        get() = Rules.firstBlocker(usbDebugging, paired, pairSpot, wirelessDebugging)
}
