// Pure time rules behind the staff shift card.
package com.olive.app.ui.users.staff

import com.olive.app.ui.session.CLOCK_OUT_WINDOW_MILLIS
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

/** The server refuses a shift that ends later than this. */
internal const val MAX_SHIFT_MILLIS = 16 * HOUR

internal enum class StaffShiftPhase { Loading, OffShift, OnShift, ClockOutOpen, Overtime, ClockedOut }

/**
 * Turns the saved shift times into the one state the card should show.
 *
 * @param loaded Whether the shift has been read from the server.
 * @param shiftEndsAt Planned end in epoch millis, or 0 when there is no shift.
 * @param clockedOutAt Clock-out time in epoch millis, or 0 when not clocked out.
 * @param now Current time in epoch millis.
 */
internal fun staffShiftPhase(loaded: Boolean, shiftEndsAt: Long, clockedOutAt: Long, now: Long): StaffShiftPhase = when {
    !loaded -> StaffShiftPhase.Loading
    clockedOutAt > 0L -> StaffShiftPhase.ClockedOut
    shiftEndsAt <= 0L -> StaffShiftPhase.OffShift
    now >= shiftEndsAt -> StaffShiftPhase.Overtime
    now >= shiftEndsAt - CLOCK_OUT_WINDOW_MILLIS -> StaffShiftPhase.ClockOutOpen
    else -> StaffShiftPhase.OnShift
}

/** Whole days, hours, and minutes shown to staff. */
internal data class StaffDuration(val days: Long, val hours: Long, val minutes: Long)

/**
 * Rounds time that is left up to the next minute, so a countdown never reads zero early.
 *
 * @param millis Remaining time.
 */
internal fun timeLeft(millis: Long): StaffDuration {
    val minutes = (millis.coerceAtLeast(0L) + MINUTE - 1) / MINUTE
    return StaffDuration(0, minutes / 60, minutes % 60)
}

/**
 * Rounds time that has passed down, so a wait is never overstated.
 *
 * @param millis Elapsed time. A negative value from a clock difference counts as no time.
 */
internal fun timePassed(millis: Long): StaffDuration {
    val minutes = millis.coerceAtLeast(0L) / MINUTE
    return StaffDuration(minutes / (24 * 60), minutes / 60 % 24, minutes % 60)
}

/**
 * Waits long enough to save power, but wakes on time when clock-out opens or the shift ends.
 *
 * @param now Current time in epoch millis.
 * @param shiftEndsAt Planned end in epoch millis, or 0 when there is no shift.
 */
internal fun shiftTickDelay(now: Long, shiftEndsAt: Long): Long =
    listOf(shiftEndsAt - CLOCK_OUT_WINDOW_MILLIS, shiftEndsAt)
        .map { it - now }.filter { it > 0L }.minOrNull()
        ?.coerceIn(250L, 20_000L) ?: 20_000L

/**
 * Finds the next time the clock reads the chosen hour and minute.
 *
 * @param now Current time in epoch millis.
 * @param hour Chosen hour from 0 to 23.
 * @param minute Chosen minute.
 * @param zone Time zone used on this device.
 * @return The end time, or null when it is further away than a shift may last.
 */
internal fun nextShiftEnd(now: Long, hour: Int, minute: Int, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val time = LocalTime.of(hour, minute)
    val end = sequenceOf(today, today.plusDays(1))
        .map { it.atTime(time).atZone(zone).toInstant().toEpochMilli() }
        .firstOrNull { it > now } ?: return null
    return end.takeIf { it - now <= MAX_SHIFT_MILLIS }
}

/**
 * Adds time to a shift. After the planned end, the extra time counts from now.
 *
 * @param now Current time in epoch millis.
 * @param shiftEndsAt Planned end in epoch millis.
 * @param extraMillis Time to add.
 * @return The new end time, or null when it is further away than a shift may last.
 */
internal fun extendedShiftEnd(now: Long, shiftEndsAt: Long, extraMillis: Long): Long? =
    (maxOf(now, shiftEndsAt) + extraMillis).takeIf { it - now <= MAX_SHIFT_MILLIS }
