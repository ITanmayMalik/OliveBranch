// The activity page's "Steps this week" card: a big daily average, the goal, and solid bars with a goal line.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle

/**
 * Steps for the last seven days. Today comes from the snapshot; earlier days come from the saved history.
 *
 * @param snapshot Today's live snapshot, whose steps and goal are used.
 * @param history Saved daily totals, used for the days before today.
 */
@Composable
internal fun FitnessActivityWeekCard(snapshot: FitnessSnapshot, history: List<FitnessHistoryDay>) {
    val today = LocalDate.now()
    val goal = snapshot.profile.stepGoal.coerceAtLeast(1)
    val saved = history.associate { it.date to it.steps }
    val week = (6L downTo 0L).map { ago ->
        val date = today.minusDays(ago)
        date to if (ago == 0L) snapshot.stepsToday else saved[date] ?: 0
    }
    val average = week.sumOf { it.second } / week.size
    val locale = LocalConfiguration.current.locales[0]
    val format = rememberFitFormat()
    val labels = week.map { (date, _) -> date.dayOfWeek.getDisplayName(DateTextStyle.NARROW_STANDALONE, locale) }
    val description = stringResource(R.string.fitmove_week_description, format(goal))
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        Text(
            stringResource(R.string.fitmove_week_title), color = FitColors.subtle,
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                format(average), color = FitColors.ink, style = MaterialTheme.typography.headlineLarge.tabularDigits,
                fontWeight = FontWeight.ExtraBold, maxLines = 1,
            )
            Spacer(Modifier.width(FitSpace.sm))
            Text(
                stringResource(R.string.fitmove_avg_per_day), color = FitColors.subtle,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.fitmove_goal, format(goal)), color = FitColors.subtle,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            )
        }
        FitBarChart(
            values = week.map { it.second.toFloat() },
            description = description,
            tone = FitTone.Ember,
            labels = labels,
            goal = goal.toFloat(),
            highlight = week.lastIndex,
            chartHeight = 140.dp,
        )
    }
}
