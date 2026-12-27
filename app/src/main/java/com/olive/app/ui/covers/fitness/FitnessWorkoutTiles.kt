// Workout pieces in the Rings look: the solid start tiles, the live stats card and the big pill buttons.
package com.olive.app.ui.covers.fitness

import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import androidx.compose.animation.animateColorAsState

/** Heart rate older than this is not shown as current. */
internal const val FITMOVE_HEART_FRESH_MS = 120_000L

/**
 * The four workout types as solid tiles in one row, or two to a row at large text.
 * Tapping a tile only selects it; the start button below starts the chosen type.
 *
 * @param selected The chosen type. Its tile gets a white ring and a tick.
 * @param onSelected Receives the type the user taps.
 */
@Composable
internal fun WorkoutTypeSelector(
    selected: OutdoorWorkoutType,
    onSelected: (OutdoorWorkoutType) -> Unit,
) {
    val perRow = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 2 else 4
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        OutdoorWorkoutType.entries.chunked(perRow).forEach { types ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                types.forEach { type -> WorkoutTypeTile(Modifier.weight(1f), type, selected == type, onSelected) }
            }
        }
    }
}

/**
 * One solid workout tile: the icon top left, the name and "GPS" under it.
 *
 * @param chosen Whether this type is selected. Selected tiles get a white ring and a tick.
 * @param onSelected Receives the type when the tile is tapped.
 */
@Composable
private fun WorkoutTypeTile(
    modifier: Modifier,
    type: OutdoorWorkoutType,
    chosen: Boolean,
    onSelected: (OutdoorWorkoutType) -> Unit,
) {
    val tone = fitnessWorkoutTone(type)
    val label = workoutTypeLabel(type)
    val source = rememberOliveInteraction()
    val fill by animateColorAsState(tone.fill, tween(200), label = "workout tile")
    val ring = if (chosen) Modifier.border(3.dp, Color.White, FitShape.tile) else Modifier
    Column(
        modifier.olivePress(source, true).clip(FitShape.tile).background(fill).then(ring)
            .selectable(chosen, source, LocalIndication.current, role = Role.RadioButton) { onSelected(type) }
            .heightIn(min = 124.dp).padding(FitSpace.md),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Icon(fitnessWorkoutIcon(type), null, Modifier.size(28.dp), tint = tone.onFill)
            Spacer(Modifier.weight(1f))
            if (chosen) Icon(Icons.Outlined.CheckCircle, null, Modifier.size(22.dp), tint = tone.onFill)
        }
        Column(Modifier.padding(top = FitSpace.sm)) {
            Text(label, color = tone.onFill, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.fitmove_gps), color = tone.onFill, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/**
 * One big solid pill button with its label, for pause, resume and finish.
 *
 * @param tone Solid colour of the pill.
 */
@Composable
internal fun WorkoutPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tone: FitTone,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FitButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 60.dp),
        enabled = enabled,
        tone = tone,
    ) {
        Icon(icon, null, Modifier.size(26.dp))
        Spacer(Modifier.width(FitSpace.sm))
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

/**
 * Pause or resume in Leaf, and finish in Ember, as two big pills. Pause swaps to Resume when paused.
 *
 * @param stacked Stacks the two pills, for large text.
 */
@Composable
internal fun WorkoutPills(
    paused: Boolean,
    enabled: Boolean,
    stacked: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pause: @Composable (Modifier) -> Unit = { size ->
        WorkoutPillButton(
            icon = if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
            label = stringResource(if (paused) R.string.fitness_resume else R.string.fitness_pause),
            tone = FitTone.Leaf,
            enabled = enabled,
            onClick = if (paused) onResume else onPause,
            modifier = size,
        )
    }
    val finish: @Composable (Modifier) -> Unit = { size ->
        WorkoutPillButton(
            icon = Icons.Outlined.Stop,
            label = stringResource(R.string.fitness_finish),
            tone = FitTone.Ember,
            enabled = enabled,
            onClick = onFinish,
            modifier = size,
        )
    }
    if (stacked) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            pause(Modifier.fillMaxWidth())
            finish(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            pause(Modifier.weight(1f))
            finish(Modifier.weight(1f))
        }
    }
}

/**
 * The live workout card: the time in a large figure, distance and pace under it, and a heart arc when a
 * current reading exists. Shows a Paused chip while the workout is paused.
 *
 * @param heartBpm Current heart rate in beats per minute, or null to leave the arc out.
 * @param stacked Stacks the figures, for large text.
 */
@Composable
internal fun WorkoutStatsCard(
    elapsed: String,
    distance: String,
    pace: String,
    paused: Boolean,
    stacked: Boolean,
    heartBpm: Int?,
    modifier: Modifier = Modifier,
    headingModifier: Modifier = Modifier,
) {
    val timeLabel = stringResource(R.string.fitmove_time)
    FitCard(modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Text(
                timeLabel, color = FitColors.subtle,
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                modifier = headingModifier,
            )
            if (paused) FitChip(stringResource(R.string.fitmove_state_paused), FitTone.Ember, icon = Icons.Outlined.Pause)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                Text(
                    elapsed, color = FitColors.ink,
                    style = MaterialTheme.typography.displayMedium.tabularDigits,
                    fontWeight = FontWeight.ExtraBold, maxLines = 1, softWrap = false,
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "$timeLabel, $elapsed" },
                )
                if (stacked) {
                    WorkoutMetric(stringResource(R.string.distance), distance, MaterialTheme.typography.headlineSmall)
                    WorkoutMetric(stringResource(R.string.fitness_pace), pace, MaterialTheme.typography.headlineSmall)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
                        WorkoutMetric(stringResource(R.string.distance), distance, MaterialTheme.typography.headlineSmall)
                        WorkoutMetric(stringResource(R.string.fitness_pace), pace, MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            if (heartBpm != null) HeartArc(heartBpm)
        }
    }
}

/**
 * A value with its label under it. Its semantics read as "label, value".
 */
@Composable
internal fun WorkoutMetric(label: String, value: String, style: TextStyle, modifier: Modifier = Modifier) {
    Column(modifier.clearAndSetSemantics { contentDescription = "$label, $value" }) {
        Text(value, color = FitColors.ink, style = style.tabularDigits, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Text(label, color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * The heart arc: a ring in Ember that fills to the reading out of 200 bpm, with the number in the middle.
 *
 * @param bpm Current heart rate.
 */
@Composable
private fun HeartArc(bpm: Int) {
    val label = stringResource(R.string.fitmove_heart_rate)
    val progress = (bpm / 200f).coerceIn(0f, 1f)
    FitRing(
        progress = progress,
        modifier = Modifier.size(104.dp).clearAndSetSemantics {
            contentDescription = "$label, $bpm bpm"
        },
        tone = FitTone.Ember,
        stroke = 10.dp,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                bpm.toString(), color = FitColors.ink, style = MaterialTheme.typography.headlineSmall.tabularDigits,
                fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
            )
            Text(stringResource(R.string.fitmove_heart_rate), color = FitColors.subtle, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
}
