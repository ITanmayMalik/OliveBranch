package com.olive.app.ui.shared

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class OliveDatePickerTest {
    private val early = LocalDate.of(2026, 3, 4)
    private val late = LocalDate.of(2026, 3, 9)

    @Test
    fun rangeTapsWorkInEitherOrderAndAThirdTapStartsAgain() {
        assertEquals(OliveDates(early, late), OliveDates().withRangeTap(early).withRangeTap(late))
        assertEquals(OliveDates(early, late), OliveDates().withRangeTap(late).withRangeTap(early))
        assertEquals(OliveDates(late), OliveDates(early, late).withRangeTap(late))
    }

    @Test
    fun boundsCoverWholeDaysUnlessAnExactTimeIsSet() {
        val dayStart = early.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(null to null, OliveDates().minuteBounds(ZoneOffset.UTC))
        assertEquals(dayStart to dayStart + 86_340_000L, OliveDates(early).minuteBounds(ZoneOffset.UTC))
        val swapped = OliveDates(early, early, LocalTime.of(2, 0), LocalTime.of(1, 0))
        assertEquals(dayStart + 3_600_000L to dayStart + 7_200_000L, swapped.minuteBounds(ZoneOffset.UTC))
    }

    @Test
    fun timesSetTheWrongWayRoundAreShownTheWayTheyAreUsed() {
        val swapped = OliveDates(early, early, LocalTime.of(18, 0), LocalTime.of(9, 0))
        assertEquals(OliveDates(early, early, LocalTime.of(9, 0), LocalTime.of(18, 0)), swapped.inOrder())
        val twoDays = OliveDates(early, late, LocalTime.of(18, 0), LocalTime.of(9, 0))
        assertEquals(twoDays, twoDays.inOrder())
    }

    @Test
    fun anHourThatHappensTwiceIsCountedBothTimes() {
        // Clocks go back at 2:00 on this day in Toronto.
        val day = LocalDate.of(2026, 11, 1)
        val (opens, closes) = OliveDates(day, day, LocalTime.of(1, 30), LocalTime.of(1, 45)).minuteBounds(ZoneId.of("America/Toronto"))
        assertEquals(75 * 60_000L, closes!! - opens!!)
        val (start, end) = OliveDates(day).minuteBounds(ZoneId.of("America/Toronto"))
        assertEquals(25 * 3_600_000L - 60_000L, end!! - start!!)
    }

    @Test
    fun monthCellsFollowTheFirstDayOfTheWeek() {
        // 1 March 2026 is a Sunday.
        val march = YearMonth.of(2026, 3)
        assertEquals(0, oliveMonthCells(march, DayOfWeek.SUNDAY).indexOf(march.atDay(1)))
        assertEquals(6, oliveMonthCells(march, DayOfWeek.MONDAY).indexOf(march.atDay(1)))
        assertEquals(31, oliveMonthCells(march, DayOfWeek.SATURDAY).count { it != null })
    }
}
