package com.olive.app.data.checkin

import com.olive.app.R
import java.net.UnknownHostException
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(application = android.app.Application::class, sdk = [35])
class CheckInRulesTest {
    private val zone = ZoneId.of("America/Toronto")
    private fun at(day: Int, hour: Int, minute: Int, month: Int = 6) =
        ZonedDateTime.of(2026, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun pickedTimeIsTheNextOneOnTheClock() {
        assertEquals(90, minutesUntil(LocalTime.of(21, 30), at(1, 20, 0), zone))
        assertEquals(120, minutesUntil(LocalTime.of(1, 0), at(1, 23, 0), zone))
        assertEquals(24 * 60, minutesUntil(LocalTime.of(20, 0), at(1, 20, 0), zone))
    }

    @Test
    fun timesTooCloseAreRefusedInsteadOfMovedToTomorrow() {
        assertNull(minutesUntil(LocalTime.of(20, 14), at(1, 20, 0), zone))
        assertEquals(15, minutesUntil(LocalTime.of(20, 15), at(1, 20, 0), zone))
    }

    @Test
    fun clockChangeKeepsTheChosenHour() {
        // Clocks go back at 2:00 on 1 November 2026, so the night is an hour longer.
        assertEquals(6 * 60, minutesUntil(LocalTime.of(4, 0), at(31, 23, 0, month = 10), zone))
    }

    @Test
    fun remindersAreTenAndThreeMinutesBefore() {
        val due = 100 * 60_000L
        assertEquals(90 * 60_000L, nextCheckInReminder(due, 0L))
        assertEquals(97 * 60_000L, nextCheckInReminder(due, 90 * 60_000L))
        assertNull(nextCheckInReminder(due, 97 * 60_000L))
    }

    @Test
    fun serverAnswerIsReadAndUnknownStatesAreNotGuessed() {
        val answer = mapOf(
            "id" to "a", "state" to "SENT", "dueAt" to 5.0, "recipientUids" to listOf("x", "y"),
            "sentTo" to listOf("x"), "missed" to listOf("y"),
        )
        assertEquals(CheckIn("a", CheckInState.SENT, 5L, listOf("x", "y"), listOf("x"), listOf("y")), checkInFrom(answer))
        val ended = checkNotNull(checkInFrom(answer + mapOf("state" to "CANCELLED", "removedUids" to listOf("y"), "nobodyLeft" to true)))
        assertEquals(listOf("y"), ended.removed)
        assertTrue(ended.nobodyLeft)
        assertNull(checkInFrom(answer + ("state" to "PAUSED")))
        assertNull(checkInFrom(null))
    }

    @Test
    fun eachPersonKeepsTheirOwnResultAndOldAlertsAreNeverCalledReached() {
        val old = checkNotNull(checkInFrom(mapOf(
            "id" to "a", "state" to "SENT", "recipientUids" to listOf("x", "y"), "sentTo" to listOf("x"), "missed" to listOf("y"),
        )))
        assertEquals(mapOf("x" to CheckInResult.UNKNOWN, "y" to CheckInResult.NOT_CONNECTED), old.outcomes)
        assertEquals(listOf("x"), old.inChat)

        val new = checkNotNull(checkInFrom(mapOf(
            "id" to "a", "state" to "SENT", "recipientUids" to listOf("x", "y", "z", "w"), "sentTo" to listOf("x"),
            "missed" to listOf("y", "z", "w"),
            "results" to mapOf("x" to "push", "y" to "none", "z" to "not_connected", "w" to "something_new"),
        )))
        assertEquals(
            mapOf("x" to CheckInResult.PUSH, "y" to CheckInResult.NONE, "z" to CheckInResult.NOT_CONNECTED, "w" to CheckInResult.UNKNOWN),
            new.outcomes,
        )
        assertEquals(listOf("x", "y", "w"), new.inChat)
    }

    @Test
    fun everyServerReasonHasItsOwnSentence() {
        val reasons = listOf("running", "other_timer", "not_connected", "no_chat", "too_long", "time", "people", "request", "role")
        val texts = reasons.map { checkNotNull(checkInReasonText(it)) }
        assertEquals(reasons.size, texts.toSet().size)
        assertNull(checkInReasonText("something new"))
        assertEquals(R.string.error_reason_offline, checkInReason(UnknownHostException()))
    }

    @Test
    fun lostConnectionIsNeverTreatedAsARefusal() {
        assertFalse(isCheckInRefusal(UnknownHostException()))
        assertFalse(isCheckInRefusal(null))
    }
}
