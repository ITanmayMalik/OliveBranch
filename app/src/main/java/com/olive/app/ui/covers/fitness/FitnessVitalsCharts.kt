// Charts and the latest-reading hero for the fitness vitals page.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import java.text.DateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin

/** Lowest heart rate on the gauge scale, in beats per minute. */
private const val GAUGE_MIN_BPM = 40f

/** Highest heart rate on the gauge scale, in beats per minute. */
private const val GAUGE_MAX_BPM = 200f

/** The arc starts at the lower left and sweeps clockwise, leaving a gap at the bottom. */
private const val GAUGE_START_DEGREES = 135f
private const val GAUGE_SWEEP_DEGREES = 270f

/**
 * Short clock time of a moment, in the phone's time zone, such as 12:47 PM.
 *
 * @param millis Time in milliseconds since the epoch.
 */
internal fun vitalsClock(millis: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

/**
 * Leading white card of the vitals page: the latest heart rate in a very large number, its time, and a 270 degree arc gauge.
 *
 * @param vitals Readings of the chosen day, or null when there are none.
 */
@Composable
internal fun VitalsHero(vitals: HeartRateVitals?) {
    val latest = vitals?.samples?.maxByOrNull { it.recordedAt }
    val bpm = latest?.bpm ?: vitals?.averageBpm
    val timeMillis = latest?.recordedAt ?: vitals?.lastUpdatedAt?.takeIf { it > 0L }
    val updated = timeMillis?.let { stringResource(R.string.fitness_vitals_updated, vitalsClock(it)) }
    val noData = stringResource(R.string.fitness_vitals_no_data)
    // An older day is named, so an old reading is never called the current one.
    val shortDate = rememberFitDate("MMMd")
    val label = if (vitals == null || vitals.date == LocalDate.now()) stringResource(R.string.fitheart_heart_now) else shortDate(vitals.date)
    val gauge = bpm?.let { stringResource(R.string.fitheart_gauge_description, it) }
    val spoken = listOfNotNull(label, gauge, updated ?: if (vitals == null) noData else null).joinToString(". ")
    val unit = stringResource(R.string.fitness_bpm)

    val summaryWidth = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 200.dp else 160.dp
    FitHero(Modifier.clearAndSetSemantics { contentDescription = spoken }) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitSpace.lg, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(FitSpace.lg),
        ) {
            Column(Modifier.weight(1f).widthIn(min = summaryWidth), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                Text(label, color = FitColors.subtle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                    if (bpm != null) {
                        FitNumber(
                            bpm,
                            style = MaterialTheme.typography.displayMedium,
                            color = FitColors.ink,
                        )
                    } else {
                        Text("—", color = FitColors.subtle, style = MaterialTheme.typography.displayMedium)
                    }
                    Text(unit, color = FitColors.subtle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                val subtitle = if (vitals == null) noData else updated
                if (subtitle != null) {
                    Text(subtitle, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
                }
            }
            VitalsGauge(bpm, unit, Modifier.size(150.dp))
        }
    }
}

/**
 * A 270 degree arc on the gauge scale with a knob at the end of the reading. The number sits in its middle.
 *
 * @param bpm Heart rate to show, or null for an empty gauge.
 * @param unit Unit printed under the number.
 * @param modifier Size of the gauge.
 */
@Composable
private fun VitalsGauge(bpm: Int?, unit: String, modifier: Modifier) {
    val fraction = bpm?.let { ((it - GAUGE_MIN_BPM) / (GAUGE_MAX_BPM - GAUGE_MIN_BPM)).coerceIn(0f, 1f) } ?: 0f
    val shown = rememberFitProgress(fraction)
    val track = FitTone.Leaf.ringTrack
    val fill = FitTone.Ember.vivid
    val knob = FitColors.card
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 14.dp.toPx()
            val inset = 12.dp.toPx()
            val arc = Size(size.width - inset * 2f, size.height - inset * 2f)
            val origin = Offset(inset, inset)
            val style = Stroke(stroke, cap = StrokeCap.Round)
            drawArc(track, GAUGE_START_DEGREES, GAUGE_SWEEP_DEGREES, false, origin, arc, style = style)
            if (shown.value > 0f) {
                val sweep = GAUGE_SWEEP_DEGREES * shown.value
                drawArc(fill, GAUGE_START_DEGREES, sweep, false, origin, arc, style = style)
                val radius = arc.width / 2f
                val center = Offset(origin.x + radius, origin.y + arc.height / 2f)
                val angle = Math.toRadians((GAUGE_START_DEGREES + sweep).toDouble())
                val end = Offset(
                    center.x + radius * cos(angle).toFloat(),
                    center.y + radius * sin(angle).toFloat(),
                )
                drawCircle(knob, 10.dp.toPx(), end)
                drawCircle(fill, 10.dp.toPx(), end, style = Stroke(3.dp.toPx()))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (bpm != null) {
                FitNumber(bpm, style = MaterialTheme.typography.titleLarge, color = FitColors.ink)
                Text(unit, color = FitColors.subtle, style = MaterialTheme.typography.labelMedium)
            } else {
                Text("—", color = FitColors.subtle, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

/**
 * The chosen day's heart rate as a coral line, one point per hour with a reading, with the day's peak in the title.
 *
 * @param vitals Readings of the chosen day, with at least one sample.
 */
@Composable
internal fun HeartRateDayCard(vitals: HeartRateVitals) {
    val zone = ZoneId.systemDefault()
    val hours = remember(vitals.samples, zone) {
        val byHour = vitals.samples.groupBy { Instant.ofEpochMilli(it.recordedAt).atZone(zone).hour }
        (0..23).map { hour -> byHour[hour]?.map { it.bpm }?.average()?.toFloat() }
    }
    val first = hours.indexOfFirst { it != null }
    val last = hours.indexOfLast { it != null }
    val points = if (first < 0) emptyList() else hours.subList(first, last + 1)
    val locale = LocalConfiguration.current.locales[0]
    val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    val startLabel = if (first < 0) "" else LocalTime.of(first, 0).format(timeFormat)
    val endLabel = if (last < 0) "" else LocalTime.of(last, 0).format(timeFormat)
    val shortDate = rememberFitDate("MMMd")
    val title = if (vitals.date == LocalDate.now()) stringResource(R.string.fitheart_heart_today) else shortDate(vitals.date)
    val average = stringResource(R.string.fitness_vitals_average, vitals.averageBpm)
    val peakWord = stringResource(R.string.fitheart_peak)
    FitCard(Modifier.fillMaxWidth(), spacing = FitSpace.md) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, Modifier.weight(1f).semantics { heading() },
                color = FitColors.subtle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                Text(peakWord, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
                Text(
                    "${vitals.peakBpm}",
                    color = FitColors.ink, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        key(vitals.date) {
            VitalsLineChart(
                values = points,
                description = "$title. $average",
                tone = FitTone.Ember,
                area = true,
                highlight = points.indexOfLast { it != null },
                chartHeight = 150.dp,
            )
        }
        Row(
            Modifier.fillMaxWidth().clearAndSetSemantics { },
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(startLabel, color = FitColors.subtle, style = MaterialTheme.typography.labelMedium)
            Text(endLabel, color = FitColors.subtle, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End)
        }
    }
}

/**
 * Resting heart rate for each of the last 14 days, as a green line. Days without a resting reading are left as gaps.
 *
 * @param history Heart rate history from the snapshot. Days without readings are missing from it.
 * @param selectedDate Day marked on the line and shown at the top.
 */
@Composable
internal fun RestingTrendCard(history: List<HeartRateVitals>, selectedDate: LocalDate) {
    val endDate = LocalDate.now()
    val startDate = endDate.minusDays(13)
    val locale = LocalConfiguration.current.locales[0]
    val dates = (0L..13L).map { startDate.plusDays(it) }
    val values: List<Float?> = dates.map { date ->
        history.firstOrNull { it.date == date }?.restingBpm?.toFloat()
    }
    val known = values.filterNotNull()
    val selectedValue = history.firstOrNull { it.date == selectedDate }?.restingBpm
    val highlight = ChronoUnit.DAYS.between(startDate, selectedDate).toInt().coerceIn(0, 13)
    val dateFormat = DateTimeFormatter.ofPattern("MMM d", locale)
    val title = stringResource(R.string.fitheart_resting_14)
    val gaps = stringResource(R.string.fitheart_resting_gaps)
    val dayWord = if (selectedDate == endDate) stringResource(R.string.today) else selectedDate.format(dateFormat)
    FitCard(Modifier.fillMaxWidth(), spacing = FitSpace.md) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, Modifier.weight(1f).semantics { heading() },
                color = FitColors.subtle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
            )
            if (selectedValue != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.Bottom) {
                    Text(dayWord, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
                    Text(
                        "$selectedValue",
                        color = FitTone.Leaf.solid, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold,
                    )
                }
            }
        }
        if (known.isEmpty()) {
            Text(
                stringResource(R.string.fitheart_resting_none),
                color = FitColors.subtle,
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            VitalsLineChart(
                values = values,
                description = "$title. ${known.size}. $gaps",
                tone = FitTone.Leaf,
                area = false,
                highlight = highlight,
                chartHeight = 130.dp,
            )
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics { },
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(dates.first().format(dateFormat), color = FitColors.subtle, style = MaterialTheme.typography.labelMedium)
                Text(dates.last().format(dateFormat), color = FitColors.subtle, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * Line through the values, with four grid lines and a small ring on each point. A null value leaves a gap in the line.
 * The highlighted point is solid and larger. Drawn from the reading side on right-to-left layouts.
 *
 * @param values One value per position, or null for a missing reading.
 * @param description Spoken in place of the drawing.
 * @param tone Colour of the line and points.
 * @param area Whether to fill the space under the line with the tone's pale wash.
 * @param highlight Index of the solid point, or -1 for none.
 * @param chartHeight Height of the chart.
 */
@Composable
private fun VitalsLineChart(
    values: List<Float?>,
    description: String?,
    tone: FitTone,
    area: Boolean,
    highlight: Int = -1,
    chartHeight: Dp,
) {
    val color = tone.vivid
    val areaFill = tone.soft
    val grid = FitColors.hairline
    val pointFill = FitColors.card
    val known = values.filterNotNull()
    val rawLow = known.minOrNull() ?: 0f
    val rawHigh = known.maxOrNull() ?: 1f
    val pad = ((rawHigh - rawLow) * .2f).coerceAtLeast(2f)
    val low = rawLow - pad
    val high = rawHigh + pad
    Canvas(
        Modifier.fillMaxWidth().height(chartHeight)
            .clearAndSetSemantics { if (description != null) contentDescription = description },
    ) {
        val top = 4.dp.toPx()
        val bottom = size.height - 4.dp.toPx()
        val h = bottom - top
        repeat(4) { row ->
            val y = top + h * row / 3f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        if (known.isEmpty()) return@Canvas
        val rtl = layoutDirection == LayoutDirection.Rtl
        val left = 8.dp.toPx()
        val right = size.width - 8.dp.toPx()
        fun pointX(index: Int): Float {
            val share = if (values.size == 1) .5f else index / (values.size - 1f)
            val x = left + (right - left) * share
            return if (rtl) size.width - x else x
        }
        fun pointY(value: Float) = top + h * (1f - (value - low) / (high - low))
        // Each run of neighbouring days becomes its own line, so a missing reading is never drawn as a value.
        val runs = mutableListOf<MutableList<Offset>>()
        values.forEachIndexed { index, value ->
            if (value == null) return@forEachIndexed
            if (index == 0 || values[index - 1] == null) runs.add(mutableListOf())
            runs.last().add(Offset(pointX(index), pointY(value)))
        }
        val lineStyle = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        runs.forEach { run ->
            val path = Path().apply {
                moveTo(run.first().x, run.first().y)
                run.drop(1).forEach { lineTo(it.x, it.y) }
            }
            if (area) {
                val fill = Path().apply {
                    addPath(path)
                    lineTo(run.last().x, bottom)
                    lineTo(run.first().x, bottom)
                    close()
                }
                drawPath(fill, areaFill)
            }
            drawPath(path, color, style = lineStyle)
        }
        val ring = 4.5.dp.toPx()
        values.forEachIndexed { index, value ->
            if (value == null) return@forEachIndexed
            val center = Offset(pointX(index), pointY(value))
            if (index == highlight) {
                drawCircle(color, ring * 1.4f, center)
            } else {
                drawCircle(pointFill, ring, center)
                drawCircle(color, ring, center, style = Stroke(2.dp.toPx()))
            }
        }
    }
}
