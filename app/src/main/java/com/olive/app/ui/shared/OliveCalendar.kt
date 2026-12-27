// Month calendar inside the date picker: sliding months, round days, and grids for the month and year.
package com.olive.app.ui.shared

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Month
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.DecimalStyle
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import kotlinx.coroutines.launch

private val EARLIEST_MONTH: YearMonth = YearMonth.of(1900, 1)
private val DayHeight = OliveSpace.control
private val WeekdayHeight = OliveSpace.section

/** Six weeks of cells for one month. Cells outside the month are null, so every month is equally tall. */
internal fun oliveMonthCells(month: YearMonth, firstDay: DayOfWeek): List<LocalDate?> {
    val lead = (month.atDay(1).dayOfWeek.value - firstDay.value + 7) % 7
    return List(42) { cell ->
        val day = cell - lead + 1
        if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
    }
}

internal enum class CalendarView { Days, Months, Years }

/** Which month is on screen, and whether the days, months or years are shown. */
@Stable
internal class CalendarState(val first: YearMonth, val last: YearMonth, val pager: PagerState) {
    var view by mutableStateOf(CalendarView.Days)

    /** Year on screen while choosing a month or a year. */
    var year by mutableIntStateOf(last.year)

    val month: YearMonth get() = first.plusMonths(pager.currentPage.toLong())

    /** Years come in blocks of twelve that end with the newest year. */
    val years: IntRange get() {
        val blockEnd = last.year - (last.year - year) / YEARS_SHOWN * YEARS_SHOWN
        return blockEnd - YEARS_SHOWN + 1..blockEnd
    }

    fun show(target: YearMonth) {
        val inside = target.coerceIn(first, last)
        pager.requestScrollToPage(ChronoUnit.MONTHS.between(first, inside).toInt())
        view = CalendarView.Days
    }
}

private const val YEARS_SHOWN = 12

@Composable
internal fun rememberCalendarState(initial: OliveDates, today: LocalDate): CalendarState {
    val shown = YearMonth.from(initial.end ?: initial.start ?: today)
    val first = remember { minOf(EARLIEST_MONTH, YearMonth.from(initial.start ?: today)) }
    val last = remember { maxOf(YearMonth.from(today), shown) }
    val pager = rememberPagerState(ChronoUnit.MONTHS.between(first, shown).toInt()) {
        ChronoUnit.MONTHS.between(first, last).toInt() + 1
    }
    return remember(pager) { CalendarState(first, last, pager) }
}

/** Month title with arrows above the days. Tapping the title shows the months, and once more the years. */
@Composable
internal fun MonthCalendar(state: CalendarState, dates: OliveDates, today: LocalDate, tag: String, onDay: (LocalDate) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val motion = rememberOliveMotion()
    Column(Modifier.fillMaxWidth().testTag("${tag}_calendar")) {
        CalendarHeader(state, locale, motion, tag)
        AnimatedContent(
            state.view,
            Modifier.fillMaxWidth().heightIn(min = WeekdayHeight + DayHeight * 6),
            transitionSpec = {
                if (motion) fadeIn(tween(200)) togetherWith fadeOut(tween(120)) else OliveNoMove
            },
            label = "Olive calendar view",
        ) { view ->
            when (view) {
                CalendarView.Days -> MonthPages(state, dates, today, locale, tag, onDay)
                CalendarView.Months -> ChoiceGrid(Month.entries, { it == state.month.month && state.year == state.month.year }) { month, chosen ->
                    val target = YearMonth.of(state.year, month)
                    GridChoice(
                        text = month.getDisplayName(TextStyle.SHORT_STANDALONE, locale),
                        spoken = "${month.getDisplayName(TextStyle.FULL_STANDALONE, locale)} ${localNumber(locale, state.year)}",
                        selected = chosen,
                        enabled = target >= state.first && target <= state.last,
                        tag = "${tag}_month_${month.value}",
                    ) { state.show(target) }
                }
                CalendarView.Years -> ChoiceGrid(state.years.toList(), { it == state.month.year }) { year, chosen ->
                    val name = localNumber(locale, year)
                    GridChoice(
                        text = name, spoken = name, selected = chosen,
                        enabled = year in state.first.year..state.last.year,
                        tag = "${tag}_year_$year",
                    ) {
                        state.year = year
                        state.view = CalendarView.Months
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarHeader(state: CalendarState, locale: Locale, motion: Boolean, tag: String) {
    val scope = rememberCoroutineScope()
    val monthFormat = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale)
            .withDecimalStyle(DecimalStyle.of(locale))
    }
    val view = state.view
    val title = when (view) {
        CalendarView.Days -> monthFormat.format(state.month)
        CalendarView.Months -> localNumber(locale, state.year)
        CalendarView.Years -> stringResource(
            R.string.datepicker_range, localNumber(locale, state.years.first), localNumber(locale, state.years.last),
        )
    }

    fun step(direction: Int) {
        when (view) {
            CalendarView.Days -> {
                val page = (state.pager.targetPage + direction).coerceIn(0, state.pager.pageCount - 1)
                if (motion) scope.launch { state.pager.animateScrollToPage(page) } else state.pager.requestScrollToPage(page)
            }
            CalendarView.Months -> state.year += direction
            CalendarView.Years -> state.year = (state.year + direction * YEARS_SHOWN).coerceIn(state.first.year, state.last.year)
        }
    }

    val earlier = when (view) {
        CalendarView.Days -> state.pager.currentPage > 0
        CalendarView.Months -> state.year > state.first.year
        CalendarView.Years -> state.years.first > state.first.year
    }
    val later = when (view) {
        CalendarView.Days -> state.pager.currentPage < state.pager.pageCount - 1
        CalendarView.Months -> state.year < state.last.year
        CalendarView.Years -> state.years.last < state.last.year
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            Row(
                Modifier.clip(OlivePill)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(
                            when (view) {
                                CalendarView.Days -> R.string.datepicker_choose_month
                                CalendarView.Months -> R.string.datepicker_choose_year
                                CalendarView.Years -> R.string.datepicker_show_days
                            },
                        ),
                    ) {
                        state.view = when (view) {
                            CalendarView.Days -> {
                                state.year = state.month.year
                                CalendarView.Months
                            }
                            CalendarView.Months -> CalendarView.Years
                            CalendarView.Years -> CalendarView.Days
                        }
                    }
                    .heightIn(min = OliveSpace.control)
                    .testTag("${tag}_calendar_title")
                    .padding(horizontal = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title,
                    Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleLarge,
                    color = Ink,
                )
                Icon(Icons.Outlined.ArrowDropDown, null, tint = Muted)
            }
        }
        HeaderArrow(
            Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
            if (view == CalendarView.Days) R.string.datepicker_previous_month else R.string.datepicker_previous_years,
            earlier, "${tag}_calendar_previous",
        ) { step(-1) }
        HeaderArrow(
            Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            if (view == CalendarView.Days) R.string.datepicker_next_month else R.string.datepicker_next_years,
            later, "${tag}_calendar_next",
        ) { step(1) }
    }
}

@Composable
private fun HeaderArrow(icon: ImageVector, @StringRes label: Int, enabled: Boolean, tag: String, onClick: () -> Unit) {
    OliveIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        Icon(icon, stringResource(label))
    }
}

/** One page for each month. A swipe or an arrow slides to the next one. */
@Composable
private fun MonthPages(
    state: CalendarState,
    dates: OliveDates,
    today: LocalDate,
    locale: Locale,
    tag: String,
    onDay: (LocalDate) -> Unit,
) {
    val firstDay = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val spoken = rememberOliveDateFormat(FormatStyle.FULL)
    Column(Modifier.fillMaxWidth()) {
        // Every day already says its weekday, so TalkBack skips these letters.
        Row(Modifier.fillMaxWidth().heightIn(min = WeekdayHeight).clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            repeat(7) { column ->
                Text(
                    firstDay.plus(column.toLong()).getDisplayName(TextStyle.NARROW, locale),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = Muted,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
        }
        HorizontalPager(state.pager, Modifier.fillMaxWidth()) { page ->
            val month = state.first.plusMonths(page.toLong())
            val weeks = remember(month, firstDay) { oliveMonthCells(month, firstDay).chunked(7) }
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                weeks.forEach { week ->
                    Row(Modifier.fillMaxWidth().height(DayHeight)) {
                        week.forEachIndexed { column, day ->
                            if (day == null) Spacer(Modifier.weight(1f))
                            else key(day) { DayCell(day, column, dates, today, locale, spoken, tag, onDay) }
                        }
                    }
                }
            }
        }
    }
}

/** One round day. The first and last day are filled, and the days between them share one soft band. */
@Composable
private fun RowScope.DayCell(
    day: LocalDate,
    column: Int,
    dates: OliveDates,
    today: LocalDate,
    locale: Locale,
    spoken: DateTimeFormatter,
    tag: String,
    onDay: (LocalDate) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val motion = rememberOliveMotion()
    val start = dates.start
    val end = dates.end
    val opens = day == start
    val closes = day == end
    val chosen = opens || closes
    val between = start != null && end != null && day > start && day < end
    val enabled = day <= today
    val fill by animateFloatAsState(if (chosen) 1f else 0f, if (motion) tween(180) else snap(), label = "Olive day")
    val fillColor = scheme.primary
    val bandColor = OliveTint.Olive.soft
    val lastColumn = column == 6 || day.dayOfMonth == day.lengthOfMonth()
    val firstColumn = column == 0 || day.dayOfMonth == 1
    val band = between || (start != end && end != null && (opens && !lastColumn || closes && !firstColumn))
    val name = spoken.format(day)
    val fullName = if (day == today) "$name, ${stringResource(R.string.datepicker_today)}" else name
    val place = when {
        end == null || start == end -> null
        opens -> stringResource(R.string.datepicker_start_day)
        closes -> stringResource(R.string.datepicker_end_day)
        between -> stringResource(R.string.datepicker_in_range)
        else -> null
    }
    Box(
        Modifier.weight(1f).height(DayHeight)
            .testTag("${tag}_day_$day")
            .drawBehind {
                val radius = size.minDimension / 2f - 2.dp.toPx()
                if (band) drawBand(bandColor, radius, opens, closes, firstColumn, lastColumn)
                if (day == today) drawCircle(fillColor, radius - .75.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                if (fill > 0f) drawCircle(fillColor, radius * (.7f + .3f * fill), alpha = fill)
            }
            .clip(OlivePill)
            .selectable(selected = chosen || between, enabled = enabled, role = Role.Button) { onDay(day) }
            .semantics {
                contentDescription = fullName
                if (place != null) stateDescription = place
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            localNumber(locale, day.dayOfMonth),
            Modifier.clearAndSetSemantics { },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (chosen || day == today) FontWeight.Bold else FontWeight.Normal,
            color = when {
                chosen -> scheme.onPrimary
                !enabled -> scheme.onSurface.copy(alpha = .38f)
                else -> Ink
            },
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Draws this day's part of the band. It starts or stops behind a filled day and is round where a week ends. */
private fun DrawScope.drawBand(color: Color, radius: Float, opens: Boolean, closes: Boolean, roundStart: Boolean, roundEnd: Boolean) {
    val rtl = layoutDirection == LayoutDirection.Rtl
    val from = if (opens) size.width / 2f else 0f
    val to = if (closes) size.width / 2f else size.width
    val round = CornerRadius(radius)
    val left = if (if (rtl) roundEnd else roundStart) round else CornerRadius.Zero
    val right = if (if (rtl) roundStart else roundEnd) round else CornerRadius.Zero
    val area = Rect(
        left = if (rtl) size.width - to else from,
        top = size.height / 2f - radius,
        right = if (rtl) size.width - from else to,
        bottom = size.height / 2f + radius,
    )
    drawPath(
        Path().apply {
            addRoundRect(RoundRect(area, topLeft = left, topRight = right, bottomRight = right, bottomLeft = left))
        },
        color,
    )
}

/** Twelve choices in three columns, for the months and the years. */
@Composable
private fun <T> ChoiceGrid(items: List<T>, isChosen: (T) -> Boolean, choice: @Composable RowScope.(T, Boolean) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = OliveSpace.sm).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        items.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                row.forEach { item -> choice(item, isChosen(item)) }
            }
        }
    }
}

@Composable
private fun RowScope.GridChoice(
    text: String,
    spoken: String,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.weight(1f).heightIn(min = 64.dp)
            .testTag(tag)
            .clip(OlivePill)
            .background(if (selected) scheme.primary else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            Modifier.clearAndSetSemantics { },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = when {
                selected -> scheme.onPrimary
                !enabled -> scheme.onSurface.copy(alpha = .38f)
                else -> Ink
            },
            textAlign = TextAlign.Center,
        )
    }
}

/** Whole number in the language's own digits, without group separators. */
private fun localNumber(locale: Locale, number: Int): String = String.format(locale, "%d", number)
