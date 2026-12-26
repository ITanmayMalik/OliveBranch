// Plain rules of the check-in timer: its states, its times and what each refusal means.
package com.olive.app.data.checkin

import androidx.annotation.StringRes
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.errors.errorReasonRes
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

internal const val CHECK_IN_MIN_MINUTES = 15
internal const val CHECK_IN_MAX_MINUTES = 24 * 60
internal const val CHECK_IN_MAX_PEOPLE = 10
internal const val CHECK_IN_MAX_NOTE = 300
internal const val CHECK_IN_EXTRA_MINUTES = 15
internal val CHECK_IN_DURATIONS = listOf(30, 60, 120, 240, 480)
private const val MINUTE = 60_000L

// The same times as REMINDERS_BEFORE in functions/src/checkIns.js.
private val REMINDERS_BEFORE = listOf(10 * MINUTE, 3 * MINUTE)

internal enum class CheckInState { ACTIVE, OK, CANCELLED, SENT }

/** What the server says about a timer. Times are epoch milliseconds. */
internal data class CheckIn(
    val id: String,
    val state: CheckInState,
    val dueAt: Long,
    val recipients: List<String> = emptyList(),
    val sentTo: List<String> = emptyList(),
    val missed: List<String> = emptyList(),
)

/** Reads a server answer or record. Returns null when it is not a timer this app version understands. */
internal fun checkInFrom(values: Map<*, *>?): CheckIn? {
    val id = values?.get("id") as? String ?: return null
    val state = CheckInState.entries.firstOrNull { it.name == values["state"] } ?: return null
    fun uids(key: String) = (values[key] as? List<*>).orEmpty().filterIsInstance<String>()
    return CheckIn(
        id, state, (values["dueAt"] as? Number)?.toLong() ?: 0L, uids("recipientUids"), uids("sentTo"), uids("missed"),
    )
}

/** Whole minutes until the clock next shows [time], or null when that is closer than the shortest timer. */
internal fun minutesUntil(time: LocalTime, now: Long, zone: ZoneId): Int? {
    val start = Instant.ofEpochMilli(now).atZone(zone)
    val today = start.with(time)
    val end = if (today.isAfter(start)) today else start.toLocalDate().plusDays(1).atTime(time).atZone(zone)
    val minutes = (end.toInstant().toEpochMilli() - now + MINUTE - 1) / MINUTE
    return minutes.toInt().takeIf { it in CHECK_IN_MIN_MINUTES..CHECK_IN_MAX_MINUTES }
}

/** The next reminder still ahead, or null when only the end is left. */
internal fun nextCheckInReminder(dueAt: Long, now: Long): Long? =
    REMINDERS_BEFORE.map { dueAt - it }.firstOrNull { it > now }

/** True when the server gave a clear refusal, so the request certainly changed nothing. */
internal fun isCheckInRefusal(error: Throwable?): Boolean = when ((error as? FirebaseFunctionsException)?.code) {
    FirebaseFunctionsException.Code.FAILED_PRECONDITION, FirebaseFunctionsException.Code.INVALID_ARGUMENT,
    FirebaseFunctionsException.Code.PERMISSION_DENIED, FirebaseFunctionsException.Code.UNAUTHENTICATED,
    FirebaseFunctionsException.Code.NOT_FOUND -> true
    else -> false
}

/** The exact sentence for a failed request. */
@StringRes
internal fun checkInReason(error: Throwable?): Int {
    val refusal = error as? FirebaseFunctionsException
    return checkInReasonText((refusal?.details as? Map<*, *>)?.get("reason") as? String)
        // The callable itself is missing, so the server has not been updated yet.
        ?: if (refusal?.code == FirebaseFunctionsException.Code.NOT_FOUND) R.string.fb_checkin_reason_service
        else errorReasonRes(error)
}

@StringRes
internal fun checkInReasonText(reason: String?): Int? = when (reason) {
    "running" -> R.string.fb_checkin_reason_running
    "other_timer" -> R.string.fb_checkin_reason_other
    "not_connected" -> R.string.fb_checkin_reason_not_connected
    "no_chat" -> R.string.fb_checkin_reason_no_chat
    "too_long" -> R.string.fb_checkin_reason_too_long
    "time" -> R.string.fb_checkin_reason_time
    "people" -> R.string.fb_checkin_reason_people
    "message", "request" -> R.string.fb_checkin_reason_request
    "role" -> R.string.fb_checkin_reason_role
    else -> null
}
