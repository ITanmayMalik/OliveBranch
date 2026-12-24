// Shared date and time wording for the chat list and timeline.
package com.olive.app.ui.users.shared.messaging

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

/** The calendar day a timestamp falls on in the device time zone. */
private fun chatDay(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

/** Whether two timestamps fall on the same calendar day. */
internal fun isSameChatDay(first: Long, second: Long): Boolean = chatDay(first) == chatDay(second)

/** Short clock time that follows the device 12 or 24 hour setting. */
@Composable
internal fun chatClockTime(millis: Long): String =
    DateFormat.getTimeFormat(LocalContext.current).format(Date(millis))

/** Day separator wording: Today, Yesterday or a full date. */
@Composable
internal fun chatDayLabel(millis: Long): String {
    val day = chatDay(millis)
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.chat_yesterday)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)
    }
}

/** Compact list time: clock today, then Yesterday, weekday, and finally a short date. */
@Composable
internal fun chatListTime(millis: Long): String {
    if (millis <= 0L) return ""
    val day = chatDay(millis)
    val today = LocalDate.now()
    return when {
        day == today -> chatClockTime(millis)
        day == today.minusDays(1) -> stringResource(R.string.chat_yesterday)
        day.isAfter(today.minusDays(7)) && day.isBefore(today) -> DateTimeFormatter.ofPattern("EEE").format(day)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(day)
    }
}
