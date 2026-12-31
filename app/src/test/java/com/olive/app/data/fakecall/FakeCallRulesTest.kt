package com.olive.app.data.fakecall

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FakeCallRulesTest {
    private val zone = ZoneId.of("America/Edmonton")

    private fun at(day: Int, hour: Int, minute: Int, month: Int = 12, year: Int = 2026): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun ordinaryNumbersAreAcceptedAndCleaned() {
        for (raw in listOf("780 555 0123", "(780) 555-0123", "780.555.0123", "+1 780 555 0123", "611", "+442079460000"))
            assertNull(raw, fakeCallNumberProblem(raw))
        assertEquals("+17805550123", cleanFakeCallNumber(" +1 (780) 555-0123 "))
        // Arabic digits typed on an Arabic keyboard.
        assertEquals("7805550123", cleanFakeCallNumber("\u0667\u0668\u0660\u0665\u0665\u0665\u0660\u0661\u0662\u0663"))
    }

    @Test
    fun eachBadNumberHasItsOwnReason() {
        assertEquals(FakeCallNumberProblem.Empty, fakeCallNumberProblem("   "))
        assertEquals(FakeCallNumberProblem.Empty, fakeCallNumberProblem("+"))
        assertEquals(FakeCallNumberProblem.BadCharacter, fakeCallNumberProblem("555-HELP"))
        assertEquals(FakeCallNumberProblem.BadCharacter, fakeCallNumberProblem("*#06#"))
        assertEquals(FakeCallNumberProblem.BadCharacter, fakeCallNumberProblem("780+5550123"))
        assertEquals(FakeCallNumberProblem.TooShort, fakeCallNumberProblem("12"))
        assertEquals(FakeCallNumberProblem.TooLong, fakeCallNumberProblem("1234567890123456"))
        assertNull(fakeCallNumberProblem("123456789012345"))
    }

    @Test
    fun emergencyNumbersAreRefusedHoweverTheyAreTyped() {
        for (raw in listOf("911", "9-1-1", "9 1 1", "+911", "1 911", "112", "999", "000", "988", "\u0669\u0661\u0661"))
            assertEquals(raw, FakeCallNumberProblem.Emergency, fakeCallNumberProblem(raw))
        // The phone may know a local number that the built-in list does not.
        assertEquals(FakeCallNumberProblem.Emergency, fakeCallNumberProblem("55555") { it == "55555" })
        assertNull(fakeCallNumberProblem("7809110000"))
    }

    @Test
    fun namesLoseControlCharactersAndExtraLength() {
        assertEquals("Mom", cleanFakeCallName("  Mo\nm "))
        assertEquals(FAKE_CALL_MAX_NAME, cleanFakeCallName("a".repeat(90)).length)
    }

    @Test
    fun delaysCountFromNow() {
        val now = at(25, 12, 0)
        val expected = mapOf(
            FakeCallDelay.Now to 0L, FakeCallDelay.HalfMinute to 30_000L, FakeCallDelay.OneMinute to 60_000L,
            FakeCallDelay.FiveMinutes to 300_000L, FakeCallDelay.FifteenMinutes to 900_000L,
        )
        expected.forEach { (delay, millis) -> assertEquals(now + millis, fakeCallRingAt(delay, now, null, zone)) }
        assertNull(fakeCallRingAt(FakeCallDelay.AtTime, now, null, zone))
    }

    @Test
    fun aClockTimeIsTodayOrTomorrowNeverInThePast() {
        val now = at(25, 12, 0)
        assertEquals(at(25, 18, 30), nextFakeCallTime(now, LocalTime.of(18, 30), zone))
        assertEquals(at(26, 9, 0), nextFakeCallTime(now, LocalTime.of(9, 0), zone))
        assertEquals(at(26, 12, 0), nextFakeCallTime(now, LocalTime.of(12, 0), zone))
        // The clock moved back on 2 November 2025, so the next day is 25 hours away. A past date is used because
        // time zone updates can change future rules, as Alberta's did for November 2026.
        val before = at(1, 12, 0, month = 11, year = 2025)
        assertEquals(before + 25 * 3_600_000L, nextFakeCallTime(before, LocalTime.of(12, 0), zone))
    }

    @Test
    fun aCallMissedWhileThePhoneWasOffNeverRingsLate() {
        assertEquals(FakeCallRecovery.SetAlarmAgain, fakeCallRecovery(ringAt = 200, now = 100, alarmWaiting = false))
        assertEquals(FakeCallRecovery.Missed, fakeCallRecovery(ringAt = 100, now = 200, alarmWaiting = false))
        assertEquals(FakeCallRecovery.KeepWaiting, fakeCallRecovery(ringAt = 100, now = 200, alarmWaiting = true))
    }
}
