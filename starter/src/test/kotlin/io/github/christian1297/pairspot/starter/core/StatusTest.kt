package io.github.christian1297.pairspot.starter.core

import io.github.christian1297.pairspot.starter.core.Rules.PairSpotState
import io.github.christian1297.pairspot.starter.core.Status.Hero
import io.github.christian1297.pairspot.starter.core.Status.PairingIssue
import io.github.christian1297.pairspot.starter.core.Status.Work
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Choice of the status card (SPEC 2.8.10). */
class StatusTest {
    private fun input(
        usb: Boolean = true,
        pairSpot: PairSpotState = PairSpotState.OK,
        paired: Boolean = true,
        issue: PairingIssue? = null,
        running: Boolean? = false,
        checking: Boolean = false,
        work: Work = Work.IDLE,
        pairing: Boolean = false,
        failed: Boolean = false,
    ) = Status.Input(usb, pairSpot, paired, issue, running, checking, work, pairing, failed)

    @Test fun normalCases() {
        assertEquals(Hero.STOPPED, Status.hero(input()))
        assertEquals(Hero.RUNNING, Status.hero(input(running = true)))
        assertEquals(Hero.UNKNOWN, Status.hero(input(running = null)))
        assertEquals(Hero.NOT_PAIRED, Status.hero(input(paired = false)))
        assertEquals(Hero.NEW_PAIRING, Status.hero(input(paired = false, issue = PairingIssue.INVALIDATED)))
    }

    @Test fun blockersComeFirst() {
        assertEquals(Hero.USB_OFF, Status.hero(input(usb = false, pairSpot = PairSpotState.MISSING, running = true)))
        assertEquals(Hero.PAIRSPOT_MISSING, Status.hero(input(pairSpot = PairSpotState.MISSING)))
        assertEquals(Hero.PAIRSPOT_FOREIGN, Status.hero(input(pairSpot = PairSpotState.FOREIGN_SIGNER)))
        assertEquals(Hero.PAIRSPOT_BAD_PATH, Status.hero(input(pairSpot = PairSpotState.BAD_PATH)))
    }

    @Test fun runningServiceWinsOverMissingPairing() {
        // Started from the PC: the service runs although the Starter is not paired.
        assertEquals(Hero.RUNNING, Status.hero(input(paired = false, running = true)))
        assertEquals(Hero.RUNNING, Status.hero(input(paired = false, issue = PairingIssue.REJECTED, running = true)))
    }

    @Test fun checkingOnlyAfterBlockersAndNotOverRunning() {
        assertEquals(Hero.CHECKING, Status.hero(input(running = null, checking = true)))
        assertEquals(Hero.CHECKING, Status.hero(input(paired = false, running = null, checking = true)))
        assertEquals(Hero.USB_OFF, Status.hero(input(usb = false, checking = true)))
    }

    @Test fun workInProgress() {
        assertEquals(Hero.WAITING_FOR_WD, Status.hero(input(work = Work.WAITING_FOR_WD)))
        listOf(Work.SEARCHING, Work.AUTHENTICATING, Work.STARTING, Work.CONFIRMING).forEach {
            assertEquals(it.name, Hero.STARTING, Status.hero(input(work = it, running = true)))
        }
        assertEquals(Hero.PREPARING_PAIRING, Status.hero(input(paired = false, work = Work.PREPARING_PAIRING)))
        assertEquals(Hero.PAIRING, Status.hero(input(paired = false, pairing = true)))
        // Paired in the meantime: the pairing card is gone.
        assertEquals(Hero.STOPPED, Status.hero(input(paired = true, pairing = true)))
    }

    @Test fun failureIsShownUntilTheNextStart() {
        assertEquals(Hero.FAILED, Status.hero(input(failed = true, running = true)))
        assertEquals(Hero.STARTING, Status.hero(input(failed = true, work = Work.SEARCHING)))
    }

    @Test fun setupStepsUntilFirstStart() {
        assertEquals(1, Status.setupStep(Hero.USB_OFF, everStarted = false))
        assertEquals(2, Status.setupStep(Hero.NOT_PAIRED, everStarted = false))
        assertEquals(2, Status.setupStep(Hero.PAIRING, everStarted = false))
        assertEquals(3, Status.setupStep(Hero.STOPPED, everStarted = false))
        assertNull(Status.setupStep(Hero.PAIRSPOT_MISSING, everStarted = false))
        assertNull(Status.setupStep(Hero.RUNNING, everStarted = false))
        assertNull(Status.setupStep(Hero.NOT_PAIRED, everStarted = true))
    }

    @Test fun pairingHintAfterSevenDays() {
        val day = 24L * 60 * 60 * 1000
        assertFalse(Status.pairingMayHaveExpired(paired = true, lastConnectedAt = 0, now = 7 * day))
        assertTrue(Status.pairingMayHaveExpired(paired = true, lastConnectedAt = 0, now = 7 * day + 1))
        assertFalse(Status.pairingMayHaveExpired(paired = false, lastConnectedAt = 0, now = 30 * day))
        assertFalse(Status.pairingMayHaveExpired(paired = true, lastConnectedAt = null, now = 30 * day))
    }
}
