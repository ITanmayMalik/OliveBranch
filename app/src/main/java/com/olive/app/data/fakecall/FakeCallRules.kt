// Plain rules for a fake call: which numbers are allowed and when it should ring. No Android calls here.
package com.olive.app.data.fakecall

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal const val FAKE_CALL_MIN_DIGITS = 3
internal const val FAKE_CALL_MAX_DIGITS = 15
internal const val FAKE_CALL_MAX_NAME = 40

/** A call that is waiting to ring. */
internal data class FakeCall(val number: String, val name: String, val ringAt: Long)

/** Why a typed number cannot be used. */
internal enum class FakeCallNumberProblem { Empty, BadCharacter, TooShort, TooLong, Emergency }

/** Why a call did not ring. */
internal enum class FakeCallFailure { NoTelecom, NoPhoneApp, NotEnabled, OnAnotherCall, Refused, PhoneWasOff }

/** When the call should ring. [AtTime] uses a clock time picked by the user. */
internal enum class FakeCallDelay(val seconds: Long) {
    Now(0), HalfMinute(30), OneMinute(60), FiveMinutes(300), FifteenMinutes(900), AtTime(-1)
}

/** Emergency and crisis numbers refused everywhere, even when the phone itself knows no emergency list. */
private val EMERGENCY_NUMBERS = setOf(
    "911", "1911", "112", "999", "000", "988", "100", "101", "102", "103", "104", "108", "110", "111", "113", "114",
    "115", "117", "118", "119", "120", "122", "123", "190", "191", "192", "193", "194", "195", "197", "198", "199",
    "995", "997", "998",
)

private const val SEPARATORS = " -().\u00A0\u202F"

/** Keeps digits and a leading plus. Digits from other scripts, such as Arabic, become 0 to 9. */
internal fun cleanFakeCallNumber(raw: String): String = buildString {
    raw.trim().forEach { char ->
        val digit = Character.digit(char, 10)
        if (digit >= 0) append(digit) else if (char == '+' && isEmpty()) append(char)
    }
}

/**
 * Checks a typed number.
 *
 * @param raw Text exactly as typed.
 * @param phoneSaysEmergency Asks the phone about its own local emergency list.
 * @return The first problem found, or null when the number can be used.
 */
internal fun fakeCallNumberProblem(
    raw: String,
    phoneSaysEmergency: (String) -> Boolean = { false },
): FakeCallNumberProblem? {
    val text = raw.trim()
    if (text.isEmpty()) return FakeCallNumberProblem.Empty
    val allowed = text.withIndex().all { (index, char) ->
        Character.digit(char, 10) >= 0 || char in SEPARATORS || (char == '+' && index == 0)
    }
    if (!allowed) return FakeCallNumberProblem.BadCharacter
    val number = cleanFakeCallNumber(text)
    val digits = number.removePrefix("+")
    return when {
        digits.isEmpty() -> FakeCallNumberProblem.Empty
        digits in EMERGENCY_NUMBERS -> FakeCallNumberProblem.Emergency
        digits.length < FAKE_CALL_MIN_DIGITS -> FakeCallNumberProblem.TooShort
        digits.length > FAKE_CALL_MAX_DIGITS -> FakeCallNumberProblem.TooLong
        phoneSaysEmergency(number) -> FakeCallNumberProblem.Emergency
        else -> null
    }
}

/** Trims the name, drops line breaks and other control characters, and caps its length. */
internal fun cleanFakeCallName(raw: String): String =
    raw.filterNot(Char::isISOControl).trim().take(FAKE_CALL_MAX_NAME).trim()

/** The next moment the clock shows [time]: later today, or tomorrow when that has passed. */
internal fun nextFakeCallTime(now: Long, time: LocalTime, zone: ZoneId): Long {
    val today: LocalDate = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val sameDay = today.atTime(time).atZone(zone).toInstant().toEpochMilli()
    return if (sameDay > now) sameDay
    else today.plusDays(1).atTime(time).atZone(zone).toInstant().toEpochMilli()
}

/**
 * Works out the ring time.
 *
 * @return Epoch milliseconds, or null when [FakeCallDelay.AtTime] is chosen and no time was picked.
 */
internal fun fakeCallRingAt(delay: FakeCallDelay, now: Long, time: LocalTime?, zone: ZoneId): Long? =
    if (delay == FakeCallDelay.AtTime) time?.let { nextFakeCallTime(now, it, zone) } else now + delay.seconds * 1_000

/** What to do with a waiting call after a restart or when the page opens. */
internal enum class FakeCallRecovery { SetAlarmAgain, KeepWaiting, Missed }

/**
 * A call whose time passed while the phone was off must never ring as a surprise.
 *
 * @param alarmWaiting True when Android still holds the alarm and is only late delivering it.
 */
internal fun fakeCallRecovery(ringAt: Long, now: Long, alarmWaiting: Boolean): FakeCallRecovery = when {
    ringAt > now -> FakeCallRecovery.SetAlarmAgain
    alarmWaiting -> FakeCallRecovery.KeepWaiting
    else -> FakeCallRecovery.Missed
}
