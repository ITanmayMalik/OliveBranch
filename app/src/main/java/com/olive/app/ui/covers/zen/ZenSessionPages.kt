// The Breathe and Timer pages of the Zen cover.
package com.olive.app.ui.covers.zen

import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*

/**
 * Paced breathing with a lotus that opens and folds.
 *
 * @param active Whether the cover is in front. A running session pauses when it is not.
 * @param minutesToday Whole minutes practised today, shown after a session.
 */
@Composable
internal fun ZenBreathePage(
    pattern: ZenPattern,
    scene: ZenScene,
    rounds: Int,
    active: Boolean,
    credit: ZenCredit,
    minutesToday: Int,
    onPattern: (ZenPattern) -> Unit,
    onRounds: (Int) -> Unit,
    onImmersive: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val haptics = LocalHapticFeedback.current
    val pacer = rememberBreathingPacer(pattern.breath, rounds, active, onSecond = credit::tick)
    val running = active && pacer.running
    val drift = rememberZenDrift(motion && active)
    ZenSessionUpkeep(running, credit, pacer::pause)
    val immersive = pacer.state != BreathingState.Ready
    ZenImmersion(immersive, onImmersive)
    // A light tap marks each change so the breath can be followed with closed eyes.
    LaunchedEffect(running, pacer.phase, pacer.completedBreaths) {
        if (running) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    val lotusScale = { if (motion && pacer.running) pacer.scale.value else SMALL_BREATH_CIRCLE }
    val breathing: @Composable ColumnScope.() -> Unit = {
        ZenLotus(lotusScale, drift, resting = !pacer.running, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            if (pacer.running) Text(
                stringResource(R.string.home_breathing_count, pacer.remaining),
                style = MaterialTheme.typography.displayMedium,
                color = Color.White,
            )
        }
        BreathDots(pacer, Modifier.align(Alignment.CenterHorizontally))
        BreathPhaseText(pacer, tagPrefix = "zen_breathing", completeLabel = R.string.zen_session_complete)
        ZenSessionControls(
            pacer.state, pacer::toggle, pacer::reset, active, "zen_breathing", minutesToday,
        )
    }
    if (immersive) {
        ZenSessionScreen("zen_breathe", scene, active, onClose = pacer::reset) {
            Text(stringResource(pattern.title), style = MaterialTheme.typography.titleMedium)
            breathing()
        }
        return
    }
    ZenPage("zen_breathe") {
        breathing()
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            ZenHeading(stringResource(R.string.zen_choose_pattern))
            Column(Modifier.selectableGroup()) {
                ZenPattern.entries.forEach { ZenPatternRow(it, it == pattern, active) { onPattern(it) } }
            }
            if (pattern.breath.hasHold) Text(
                stringResource(R.string.zen_dizzy_note),
                Modifier.testTag("zen_dizzy_note"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ZenChoices(
            stringResource(R.string.zen_rounds), zenRoundChoices, rounds, active,
            label = { stringResource(R.string.home_breathing_count, it) }, tag = { "zen_rounds_$it" }, onSelect = onRounds,
        )
    }
}

/** One rhythm beside a line that rises, rests and falls the way the breath does. */
@Composable
private fun ZenPatternRow(pattern: ZenPattern, chosen: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val line = if (chosen) colors.primary else colors.outline
    Row(
        Modifier.fillMaxWidth().clip(ZenPetalSmall).background(if (chosen) colors.primaryContainer else Color.Transparent)
            .selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .testTag("zen_pattern_${pattern.name.lowercase()}").heightIn(min = 72.dp)
            .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(Modifier.size(84.dp, 34.dp)) {
            val stroke = 3.5f.dp.toPx()
            val low = size.height - stroke
            val second = (size.width - stroke * 2f) / pattern.breath.seconds
            var at = Offset(stroke, low)
            pattern.breath.steps.forEach { (phase, seconds) ->
                val high = phase == BreathPhase.In || phase == BreathPhase.HoldFull
                val next = Offset(at.x + second * seconds, if (high) stroke else low)
                // The line follows the reading direction.
                fun place(point: Offset) =
                    if (layoutDirection == LayoutDirection.Rtl) Offset(size.width - point.x, point.y) else point
                drawLine(line, place(at), place(next), stroke, StrokeCap.Round)
                at = next
            }
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(pattern.title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(pattern.detail),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * Quiet countdown over a calm scene.
 *
 * @param active Whether the cover is in front. A running timer pauses when it is not.
 * @param minutesToday Whole minutes practised today, shown after a session.
 */
@Composable
internal fun ZenTimerPage(
    minutes: Int,
    scene: ZenScene,
    active: Boolean,
    credit: ZenCredit,
    minutesToday: Int,
    onMinutes: (Int) -> Unit,
    onScene: (ZenScene) -> Unit,
    onImmersive: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val timer = remember(minutes) { ZenTimer(minutes * 60) }
    LaunchedEffect(timer, timer.state, active) {
        if (!active) timer.pause() else if (timer.running) timer.run(credit::tick)
    }
    val running = active && timer.running
    val drift = rememberZenDrift(motion && active)
    ZenSessionUpkeep(running, credit, timer::pause)
    val immersive = timer.state != BreathingState.Ready
    ZenImmersion(immersive, onImmersive)
    val status = stringResource(when (timer.state) {
        BreathingState.Ready -> R.string.zen_ready
        BreathingState.Running -> R.string.zen_timer_running
        BreathingState.Paused -> R.string.home_breathing_paused
        BreathingState.Complete -> R.string.zen_session_complete
    })
    val statusLine: @Composable () -> Unit = {
        Text(
            status,
            Modifier.fillMaxWidth().testTag("zen_timer_status").semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
    }
    if (immersive) {
        ZenSessionScreen("zen_timer", scene, active, onClose = timer::reset) {
            ZenTimerDial(timer)
            statusLine()
            ZenSessionControls(timer.state, timer::toggle, timer::reset, active, "zen_timer", minutesToday)
        }
        return
    }
    ZenPage("zen_timer") {
        val ripples = remember { ZenRipples() }
        Box(
            Modifier.fillMaxWidth().clip(ZenPetal).zenTouchRipples(ripples, drift, motion && active),
            contentAlignment = Alignment.Center,
        ) {
            ZenScenePicture(scene, drift, Modifier.matchParentSize())
            // Dims every scene enough for the white time.
            Box(Modifier.matchParentSize().background(ZenColor.night.copy(alpha = .34f)))
            ZenTouchLayer(ripples, drift, Modifier.matchParentSize())
            Box(Modifier.fillMaxWidth().heightIn(min = 300.dp).padding(OliveSpace.xl), contentAlignment = Alignment.Center) {
                Text(
                    DateUtils.formatElapsedTime(timer.remaining.toLong()),
                    Modifier.testTag("zen_timer_time"),
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
            }
        }
        statusLine()
        ZenSessionControls(timer.state, timer::toggle, timer::reset, active, "zen_timer", minutesToday)
        ZenChoices(
            stringResource(R.string.zen_length), zenMinuteChoices, minutes, active,
            label = { stringResource(R.string.zen_minutes_short, it) }, tag = { "zen_minutes_$it" }, onSelect = onMinutes,
        )
        ZenScenePicker(scene, active, onScene)
    }
}

/** Large time inside a ring that empties as the minutes pass. */
@Composable
private fun ZenTimerDial(timer: ZenTimer) {
    Box(Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val stroke = 8.dp.toPx()
            val inset = Offset(stroke, stroke)
            val arc = Size(size.width - stroke * 2f, size.height - stroke * 2f)
            val left = timer.remaining.toFloat() / timer.totalSeconds
            drawCircle(ZenColor.night.copy(alpha = .66f), size.minDimension / 2f - stroke)
            drawArc(Color.White.copy(alpha = .16f), 0f, 360f, false, inset, arc, style = Stroke(stroke))
            drawArc(ZenColor.marigold, -90f, 360f * left, false, inset, arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Text(
            DateUtils.formatElapsedTime(timer.remaining.toLong()),
            Modifier.testTag("zen_timer_time"),
            style = MaterialTheme.typography.displayMedium,
            color = Color.White,
            maxLines = 1,
        )
    }
}

/** Scene choices shown as small round windows. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZenScenePicker(selected: ZenScene, enabled: Boolean, onSelect: (ZenScene) -> Unit) {
    val still = remember { mutableFloatStateOf(5f) }
    val colors = MaterialTheme.colorScheme
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(stringResource(R.string.zen_scene))
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            maxItemsInEachRow = if (largeText) 2 else 4,
        ) {
            ZenScene.entries.forEach { scene ->
                val chosen = scene == selected
                Column(
                    Modifier.weight(1f).clip(ZenPetalSmall)
                        .selectable(chosen, enabled = enabled, role = Role.RadioButton, onClick = { onSelect(scene) })
                        .testTag("zen_scene_${scene.name.lowercase()}").padding(vertical = OliveSpace.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier.size(72.dp).border(3.dp, if (chosen) colors.primary else Color.Transparent, CircleShape)
                            .padding(6.dp).clip(CircleShape),
                    ) { ZenScenePicture(scene, still, Modifier.matchParentSize()) }
                    Text(
                        stringResource(scene.title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}
