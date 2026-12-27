// The Progress page of the Zen cover: today, the run of days, the week and the mood line.
package com.olive.app.ui.covers.zen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Shows practice time without judging missed days.
 *
 * @param days Last seven days, oldest first. The last one is today.
 * @param streak Days in a row.
 * @param moods Moods of the last days, oldest first. Days without one are null.
 * @param month Last thirty days, oldest first.
 */
@Composable
internal fun ZenProgressPage(days: List<ZenDay>, streak: Int, moods: List<ZenMood?>, month: List<ZenDay> = days) {
    var showMonth by rememberSaveable { mutableStateOf(false) }
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    ZenPage("zen_progress") {
        ZenTodayTotal(days.last().minutes, Modifier.zenArrive(0))
        ZenStreakPanel(streak, Modifier.zenArrive(1))
        Column(Modifier.zenArrive(2), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
            val shown = if (showMonth) month else days
            ZenHeading(stringResource(if (showMonth) R.string.zen_month else R.string.zen_week))
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                ZenChip(stringResource(R.string.zen_range_week), !showMonth, "zen_range_week", true, { showMonth = false })
                ZenChip(stringResource(R.string.zen_range_month), showMonth, "zen_range_month", true, { showMonth = true })
            }
            if (shown.none { it.seconds > 0 }) ZenEmptyWeek()
            if (showMonth) ZenMonthBars(month) else if (largeText) ZenWeekRows(days) else ZenWeekBars(days)
            ZenWeekTotals(shown, if (showMonth) R.string.zen_month else R.string.zen_week_total)
        }
        ZenMoodHistory(moods, Modifier.zenArrive(3))
    }
}

/** Minutes of today, set large straight on the page. */
@Composable
private fun ZenTodayTotal(minutes: Int, modifier: Modifier) {
    Column(modifier.testTag("zen_minutes_today").semantics(mergeDescendants = true) {}) {
        Text(
            pluralStringResource(R.plurals.zen_minutes, minutes, minutes),
            style = MaterialTheme.typography.displayMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(if (minutes == 0) R.string.zen_progress_start else R.string.zen_progress_kind),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Streak in a soft green panel. */
@Composable
private fun ZenStreakPanel(streak: Int, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalOliveDark.current
    Row(
        modifier.fillMaxWidth().clip(ZenPetal).background(ZenHue.SEA.soft(dark)).testTag("zen_streak")
            .padding(OliveSpace.xl),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZenMark(Modifier.height(44.dp))
        Column(Modifier.weight(1f)) {
            Text(
                if (streak > 0) pluralStringResource(R.plurals.zen_streak, streak, streak)
                else stringResource(R.string.zen_streak_none),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
            )
            Text(
                stringResource(R.string.zen_streak_note),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** Shown when nothing was practised this week. It is kind and does not count misses. */
@Composable
private fun ZenEmptyWeek() {
    Row(
        Modifier.fillMaxWidth().clip(ZenPetalSmall).background(MaterialTheme.colorScheme.surfaceContainer)
            .testTag("zen_week_empty").padding(OliveSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ZenBadge(Icons.Outlined.Spa, ZenHue.SEA)
        Text(
            stringResource(R.string.zen_progress_start),
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

/** Minutes and days practised over the week, in two soft tiles. */
@Composable
private fun ZenWeekTotals(days: List<ZenDay>, label: Int) {
    val total = zenMinutes(days.sumOf { it.seconds })
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
        ZenStat(pluralStringResource(R.plurals.zen_minutes, total, total), label, Modifier.weight(1f))
        ZenStat(
            stringResource(R.string.zen_days_of_week, days.count { it.practised }, days.size),
            R.string.zen_days_practised, Modifier.weight(1f),
        )
    }
}

@Composable
private fun ZenStat(value: String, label: Int, modifier: Modifier) {
    Column(
        modifier.clip(ZenPetalSmall).background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(OliveSpace.lg).semantics(mergeDescendants = true) {},
    ) {
        Text(value, style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Grows a bar once from its bottom edge, or from its left edge when [horizontal] is set.
 * Bars are full at once when motion is off.
 *
 * @param delay Wait before the bar starts to grow, so the week builds up from left to right.
 */
@Composable
private fun Modifier.zenGrow(delay: Int, horizontal: Boolean = false): Modifier {
    val context = LocalContext.current
    val grow = remember { Animatable(if (isMotionEnabled(context)) 0f else 1f) }
    LaunchedEffect(grow) {
        if (grow.value < 1f) grow.animateTo(1f, tween(550, delay, OliveArrive))
    }
    return graphicsLayer {
        if (horizontal) {
            scaleX = grow.value
            transformOrigin = TransformOrigin(0f, .5f)
        } else {
            scaleY = grow.value
            transformOrigin = TransformOrigin(.5f, 1f)
        }
    }
}

/** Seven growing stems. A lotus opens on top of each day that was practised. */
@Composable
private fun ZenWeekBars(days: List<ZenDay>) {
    val locale = LocalConfiguration.current.locales[0]
    Row(
        Modifier.fillMaxWidth().testTag("zen_week"),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        days.forEachIndexed { index, day ->
            val label = zenDayLabel(day, locale)
            Column(
                Modifier.weight(1f).clearAndSetSemantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                Column(
                    Modifier.height(150.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom),
                ) {
                    if (day.practised) ZenMark(Modifier.height(24.dp))
                    Box(
                        Modifier.widthIn(max = 14.dp).fillMaxWidth().height((8 + 108 * zenShare(day, days)).dp)
                            .zenGrow(index * 70)
                            .clip(OlivePill).background(zenBarColor(day)),
                    )
                }
                Text(
                    day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale),
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Thirty thin stems, with the first and last date below. The totals under it carry the numbers for TalkBack. */
@Composable
private fun ZenMonthBars(days: List<ZenDay>) {
    val dates = DateTimeFormatter.ofPattern(
        android.text.format.DateFormat.getBestDateTimePattern(LocalConfiguration.current.locales[0], "dMMM"),
        LocalConfiguration.current.locales[0],
    )
    Column(
        Modifier.fillMaxWidth().testTag("zen_month").clearAndSetSemantics {},
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Row(
            Modifier.fillMaxWidth().height(130.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            days.forEachIndexed { index, day ->
                Box(
                    Modifier.weight(1f).height((8 + 118 * zenShare(day, days)).dp).zenGrow(index * 12)
                        .clip(OlivePill).background(zenBarColor(day)),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(days.first(), days.last()).forEach {
                Text(
                    dates.format(it.date),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The same week as full-width lines, so enlarged text never has to be cut. */
@Composable
private fun ZenWeekRows(days: List<ZenDay>) {
    val locale = LocalConfiguration.current.locales[0]
    Column(Modifier.fillMaxWidth().testTag("zen_week"), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        days.forEachIndexed { index, day ->
            Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(zenDayLabel(day, locale), style = MaterialTheme.typography.bodyMedium)
                Box(
                    Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                ) {
                    Box(
                        Modifier.fillMaxWidth(zenShare(day, days).coerceAtLeast(.03f)).fillMaxHeight()
                            .zenGrow(index * 70, horizontal = true)
                            .clip(CircleShape).background(zenBarColor(day)),
                    )
                }
            }
        }
    }
}

/** Moods of the last days as one rising and falling line, with the count of each mood below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZenMoodHistory(moods: List<ZenMood?>, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalOliveDark.current
    Column(modifier.testTag("zen_mood_history"), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(stringResource(R.string.zen_mood_history))
        if (moods.all { it == null }) {
            Text(stringResource(R.string.zen_mood_empty), color = colors.onSurfaceVariant)
            return@Column
        }
        Canvas(Modifier.fillMaxWidth().height(132.dp).clearAndSetSemantics {}) {
            val inset = 12.dp.toPx()
            val step = (size.width - inset * 2f) / (moods.size - 1).coerceAtLeast(1)
            fun place(index: Int, mood: ZenMood): Offset {
                val x = inset + step * index
                val rise = mood.ordinal / (ZenMood.entries.size - 1f)
                return Offset(
                    if (layoutDirection == LayoutDirection.Rtl) size.width - x else x,
                    size.height - inset - rise * (size.height - inset * 2f),
                )
            }
            val points = moods.mapIndexedNotNull { index, mood -> mood?.let { place(index, it) to it } }
            drawLine(colors.outlineVariant, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            points.zipWithNext { from, to ->
                drawLine(colors.outlineVariant, from.first, to.first, 3.dp.toPx(), StrokeCap.Round)
            }
            points.forEach { (at, mood) -> drawCircle(mood.hue.accent(dark), 8.dp.toPx(), at) }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            ZenMood.entries.reversed().forEach { mood ->
                val count = moods.count { it == mood }
                if (count > 0) Row(
                    Modifier.semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(mood.icon, null, Modifier.size(22.dp), tint = mood.hue.accent(dark))
                    Text(
                        stringResource(R.string.zen_day_minutes, stringResource(mood.title), stringResource(R.string.home_breathing_count, count)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

/** Reads a day as its name and minutes, for TalkBack and large text. */
@Composable
private fun zenDayLabel(day: ZenDay, locale: Locale): String = stringResource(
    R.string.zen_day_minutes,
    day.date.dayOfWeek.getDisplayName(TextStyle.FULL_STANDALONE, locale),
    pluralStringResource(R.plurals.zen_minutes, day.minutes, day.minutes),
)

/** Height of a bar next to the longest day. Five minutes already fills it, so short days still show. */
private fun zenShare(day: ZenDay, days: List<ZenDay>): Float =
    day.seconds.toFloat() / maxOf(300, days.maxOf { it.seconds })

@Composable
private fun zenBarColor(day: ZenDay): Color =
    if (day.seconds == 0) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primary
