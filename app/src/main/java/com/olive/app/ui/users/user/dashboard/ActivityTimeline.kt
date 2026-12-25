// Draws the date grouped timeline used by account activity.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Where a row sits inside its day, so consecutive rows join into one card. */
internal data class ActivityRowPlace(val date: LocalDate, val first: Boolean, val last: Boolean)

/**
 * Works out the day grouping for one row without changing the order of the history.
 *
 * @param times Timestamps of the visible rows, in display order.
 * @param index Row being drawn.
 */
internal fun activityRowPlace(times: List<Long>, index: Int): ActivityRowPlace {
    val zone = ZoneId.systemDefault()
    fun day(i: Int) = Instant.ofEpochMilli(times[i]).atZone(zone).toLocalDate()
    val date = day(index)
    return ActivityRowPlace(
        date = date,
        first = index == 0 || day(index - 1) != date,
        last = index == times.lastIndex || day(index + 1) != date,
    )
}

/**
 * Shows one history event under its day heading.
 *
 * @param place Day grouping for this row.
 * @param timestamp Event time in epoch milliseconds.
 * @param tag Test tag for the row, or null when the row has none.
 * @param content Event title and details.
 */
@Composable
internal fun ActivityTimelineRow(
    place: ActivityRowPlace,
    timestamp: Long,
    tag: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val locale = remember { Locale.getDefault() }
    val zone = ZoneId.systemDefault()
    Column(Modifier.fillMaxWidth()) {
        if (place.first) {
            val today = LocalDate.now(zone)
            Text(
                when (place.date) {
                    today -> stringResource(R.string.today)
                    today.minusDays(1) -> stringResource(R.string.resources_yesterday)
                    else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(place.date)
                },
                style = MaterialTheme.typography.labelLarge,
                color = Muted,
                modifier = Modifier.padding(start = OliveSpace.lg, top = OliveSpace.md, bottom = OliveSpace.sm)
                    .semantics { heading() },
            )
        }
        val top = if (place.first) 16.dp else 0.dp
        val bottom = if (place.last) 16.dp else 0.dp
        Surface(
            modifier = Modifier.fillMaxWidth().then(if (tag != null) Modifier.testTag(tag) else Modifier),
            shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
            color = ElevatedPaper,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column {
                Column(
                    Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    Text(
                        DateTimeFormatter.ofPattern("HH:mm:ss z", locale).withZone(zone)
                            .format(Instant.ofEpochMilli(timestamp)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    content()
                }
                if (!place.last) HorizontalDivider(
                    Modifier.padding(start = OliveSpace.lg),
                    thickness = 0.5.dp,
                    color = OliveHairline,
                )
            }
        }
    }
}

/**
 * Heading for one history category, with a playful coloured icon so each category is easy to spot.
 *
 * @param title Category name.
 * @param icon Icon shown on the category shape.
 * @param tint Colour family of the category.
 * @param shape Playful outline behind the icon.
 */
@Composable
internal fun ActivitySectionTitle(
    title: String,
    icon: ImageVector,
    tint: OliveTint,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth().padding(top = OliveSpace.xxl),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        OliveShapeIcon(icon, tint, shape, size = 44.dp, solid = true)
        Text(
            title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/**
 * Soft sky card shown when a category has nothing to list.
 *
 * @param message Explanation that the category is empty.
 */
@Composable
internal fun ActivityEmptyRow(message: String) {
    Surface(
        Modifier.fillMaxWidth().padding(top = OliveSpace.sm),
        shape = RoundedCornerShape(28.dp),
        color = OliveTint.Sky.soft,
        contentColor = Ink,
    ) {
        Text(message, Modifier.padding(OliveSpace.lg), style = MaterialTheme.typography.bodyLarge)
    }
}
