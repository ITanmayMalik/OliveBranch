// The Breathe and Timer pages of the Zen cover.
package com.olive.app.ui.covers.zen

import android.text.format.DateUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.getValue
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
    val drift = rememberZenDrift(motion && running)
    ZenSessionUpkeep(running, credit, pacer::pause)
    val immersive = pacer.state != BreathingState.Ready
    ZenImmersion(immersive, onImmersive)
    // A light tap marks each change so the breath can be followed with closed eyes.
    LaunchedEffect(running, pacer.phase, pacer.completedBreaths) {
        if (running) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    val lotusScale = { if (motion && pacer.running) pacer.scale.value else SMALL_BREATH_CIRCLE }
    if (immersive) {
        ZenSessionScreen("zen_breathe", scene, active, onClose = pacer::reset, running = running) {
            val complete = pacer.state == BreathingState.Complete
            Text(stringResource(pattern.title), style = MaterialTheme.typography.titleMedium, color = ZenColor.petal)
            if (!complete) {
                ZenBreathRing(pacer, motion, running) {
                    ZenLotus(lotusScale, drift, resting = !pacer.running) {
                        if (pacer.running) Text(
                            stringResource(R.string.home_breathing_count, pacer.remaining),
                            style = MaterialTheme.typography.displayMedium,
                            color = Color.White,
                        )
                    }
                }
                BreathDots(pacer, Modifier.align(Alignment.CenterHorizontally))
            }
            BreathPhaseText(
                pacer, tagPrefix = "zen_breathing", completeLabel = R.string.zen_session_complete,
                style = MaterialTheme.typography.headlineLarge,
            )
            ZenSessionControls(pacer.state, pacer::toggle, pacer::reset, active, "zen_breathing", minutesToday)
            if (complete) ZenLeave(active, "zen_breathing_close", pacer::reset)
        }
        return
    }
    ZenPage("zen_breathe") {
        Column(Modifier.zenArrive(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            ZenLotus(
                lotusScale, drift, resting = true,
                modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 220.dp),
            ) {}
            BreathPhaseText(pacer, tagPrefix = "zen_breathing", completeLabel = R.string.zen_session_complete)
            ZenSessionControls(pacer.state, pacer::toggle, pacer::reset, active, "zen_breathing", minutesToday)
        }
        Column(Modifier.zenArrive(1), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            ZenChoices(
                stringResource(R.string.zen_rounds), zenRoundChoices, rounds, active,
                label = { stringResource(R.string.home_breathing_count, it) }, tag = { "zen_rounds_$it" },
                onSelect = onRounds,
            )
            // How long the chosen number of breaths takes.
            Text(
                stringResource(R.string.zen_minutes_short, zenMinutes(rounds * pattern.breath.seconds)),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Column(Modifier.zenArrive(2), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            ZenHeading(stringResource(R.string.zen_choose_pattern))
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                ZenPattern.entries.forEach { ZenPatternRow(it, it == pattern, active) { onPattern(it) } }
            }
            if (pattern.breath.hasHold) Text(
                stringResource(R.string.zen_dizzy_note),
                Modifier.testTag("zen_dizzy_note"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Ring around the breathing flower that empties as the breaths pass, with the time left below. */
@Composable
private fun ZenBreathRing(pacer: BreathingPacer, motion: Boolean, running: Boolean, content: @Composable () -> Unit) {
    val steps = pacer.pattern.steps
    val total = pacer.rounds * pacer.pattern.seconds
    val before = steps.takeWhile { it.first != pacer.phase }.sumOf { it.second }
    val length = steps.firstOrNull { it.first == pacer.phase }?.second ?: 0
    val done = pacer.completedBreaths * pacer.pattern.seconds + before + (length - pacer.remaining)
    val left = (total - done).coerceIn(0, total)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Box(Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            ZenTimeRing(left.toFloat() / total, motion && running, Modifier.matchParentSize())
            Box(Modifier.padding(OliveSpace.lg)) { content() }
        }
        Text(
            DateUtils.formatElapsedTime(left.toLong()),
            style = MaterialTheme.typography.titleLarge,
            color = ZenColor.petal,
        )
    }
}

/** The share of a session still to come. It glides from one second to the next while counting. */
@Composable
private fun ZenTimeRing(left: Float, gliding: Boolean, modifier: Modifier) {
    val shown = animateFloatAsState(
        left,
        if (gliding) tween(1000, easing = LinearEasing) else snap(),
        label = "Zen time ring",
    )
    Canvas(modifier) {
        val stroke = 8.dp.toPx()
        val inset = Offset(stroke, stroke)
        val arc = Size(size.width - stroke * 2f, size.height - stroke * 2f)
        drawArc(Color.White.copy(alpha = .18f), 0f, 360f, false, inset, arc, style = Stroke(stroke))
        drawArc(ZenColor.marigold, -90f, 360f * shown.value, false, inset, arc, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Quiet way back to the setup page once a session is done. */
@Composable
private fun ZenLeave(enabled: Boolean, tag: String, onClick: () -> Unit) {
    OliveTextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
    ) { Text(stringResource(R.string.zen_done), color = Color.White) }
}

/** One rhythm beside a line that rises, rests and falls the way the breath does. */
@Composable
private fun ZenPatternRow(pattern: ZenPattern, chosen: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val line = if (chosen) colors.primary else colors.outline
    val source = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        if (chosen) colors.primaryContainer else colors.surfaceContainer, tween(220), label = "Zen rhythm",
    )
    Row(
        Modifier.fillMaxWidth().olivePress(source, enabled).zenLift(ZenPetalSmall, 6.dp).clip(ZenPetalSmall)
            .background(fill).border(2.dp, if (chosen) colors.primary else Color.Transparent, ZenPetalSmall)
            .selectable(chosen, source, LocalIndication.current, enabled, Role.RadioButton, onSelect)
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
    val ripples = remember { ZenRipples() }
    // The preview stays still until it is touched.
    val rippling = rememberZenRippling(ripples)
    val drift = rememberZenDrift(motion && active && rippling)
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
        ZenSessionScreen("zen_timer", scene, active, onClose = timer::reset, running = running) {
            val complete = timer.state == BreathingState.Complete
            if (!complete) ZenTimerDial(timer, motion && running)
            statusLine()
            ZenSessionControls(timer.state, timer::toggle, timer::reset, active, "zen_timer", minutesToday)
            if (complete) ZenLeave(active, "zen_timer_close", timer::reset)
        }
        return
    }
    ZenPage("zen_timer") {
        Box(
            Modifier.zenArrive().fillMaxWidth().zenLift().clip(ZenPetal).zenTouchRipples(ripples, drift, motion && active),
            contentAlignment = Alignment.Center,
        ) {
            ZenScenePicture(scene, drift, Modifier.matchParentSize())
            // Dims every scene enough for the white time.
            Box(Modifier.matchParentSize().background(ZenColor.night.copy(alpha = .34f)))
            ZenTouchLayer(ripples, drift, Modifier.matchParentSize())
            Box(Modifier.fillMaxWidth().heightIn(min = 240.dp).padding(OliveSpace.xl), contentAlignment = Alignment.Center) {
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
        Column(Modifier.zenArrive(1), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            statusLine()
            ZenSessionControls(timer.state, timer::toggle, timer::reset, active, "zen_timer", minutesToday)
        }
        Column(Modifier.zenArrive(2), verticalArrangement = Arrangement.spacedBy(OliveSpace.section)) {
            ZenChoices(
                stringResource(R.string.zen_length), zenMinuteChoices, minutes, active,
                label = { stringResource(R.string.zen_minutes_short, it) }, tag = { "zen_minutes_$it" },
                onSelect = onMinutes,
            )
            ZenScenePicker(scene, active, onScene)
        }
    }
}

/** Large time inside a ring that empties as the minutes pass. */
@Composable
private fun ZenTimerDial(timer: ZenTimer, gliding: Boolean) {
    Box(Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            drawCircle(ZenColor.night.copy(alpha = .66f), size.minDimension / 2f - 8.dp.toPx())
        }
        ZenTimeRing(timer.remaining.toFloat() / timer.totalSeconds, gliding, Modifier.matchParentSize())
        Text(
            DateUtils.formatElapsedTime(timer.remaining.toLong()),
            Modifier.testTag("zen_timer_time"),
            style = MaterialTheme.typography.displayLarge,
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
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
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
