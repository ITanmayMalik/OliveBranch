// The Breathe and Timer pages of the Zen cover.
package com.olive.app.ui.covers.zen

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*

/**
 * Paced breathing around the glass orb.
 *
 * @param active Whether the cover is in front. A running session pauses when it is not.
 * @param minutesToday Whole minutes practised today, shown after a session.
 */
@Composable
internal fun ZenBreathePage(
    pattern: ZenPattern,
    rounds: Int,
    active: Boolean,
    credit: ZenCredit,
    minutesToday: Int,
    onPattern: (ZenPattern) -> Unit,
    onRounds: (Int) -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val haptics = LocalHapticFeedback.current
    val pacer = rememberBreathingPacer(pattern.breath, rounds, active, onSecond = credit::tick)
    val running = active && pacer.running
    val drift = rememberZenDrift(motion && running)
    ZenSessionUpkeep(running, credit, pacer::pause)
    // A light tap marks each change so the breath can be followed with closed eyes.
    LaunchedEffect(running, pacer.phase, pacer.completedBreaths) {
        if (running) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    ZenPage("zen_breathe") {
        ZenOrb(
            scale = { if (motion && pacer.running) pacer.scale.value else SMALL_BREATH_CIRCLE },
            drift = drift,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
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
        ZenChoices(
            stringResource(R.string.zen_choose_pattern), ZenPattern.entries, pattern, active,
            label = { stringResource(it.title) }, tag = { "zen_pattern_${it.name.lowercase()}" }, onSelect = onPattern,
        )
        ZenCard {
            Text(stringResource(pattern.detail), style = MaterialTheme.typography.bodyLarge)
            if (pattern.breath.hasHold) Text(
                stringResource(R.string.zen_dizzy_note),
                Modifier.testTag("zen_dizzy_note"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ZenChoices(
            stringResource(R.string.zen_rounds), zenRoundChoices, rounds, active,
            label = { stringResource(R.string.home_breathing_count, it) }, tag = { "zen_rounds_$it" }, segmented = true, onSelect = onRounds,
        )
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
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val timer = remember(minutes) { ZenTimer(minutes * 60) }
    LaunchedEffect(timer, timer.state, active) {
        if (!active) timer.pause() else if (timer.running) timer.run(credit::tick)
    }
    val running = active && timer.running
    val drift = rememberZenDrift(motion && running)
    ZenSessionUpkeep(running, credit, timer::pause)
    ZenPage("zen_timer") {
        val shape = oliveCorners(30.dp)
        Box(
            Modifier.fillMaxWidth().shadow(if (LocalOliveDark.current) 0.dp else 14.dp, shape, clip = false)
                .clip(shape).border(1.2.dp, OliveDepth.mint.copy(alpha = .5f), shape),
            contentAlignment = Alignment.Center,
        ) {
            ZenScenePicture(scene, drift, Modifier.matchParentSize())
            Column(
                Modifier.fillMaxWidth().heightIn(min = 300.dp).padding(OliveSpace.xl),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.lg, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // The dark panel keeps the time readable over every scene.
                Text(
                    DateUtils.formatElapsedTime(timer.remaining.toLong()),
                    Modifier.clip(oliveCorners(28.dp)).background(OliveDepth.pine.copy(alpha = .72f))
                        .padding(horizontal = OliveSpace.xl, vertical = OliveSpace.md).testTag("zen_timer_time"),
                    style = MaterialTheme.typography.displayMedium,
                    color = Color.White,
                    maxLines = 1,
                )
                LinearProgressIndicator(
                    progress = { 1f - timer.remaining.toFloat() / timer.totalSeconds },
                    modifier = Modifier.fillMaxWidth().clip(CircleShape).clearAndSetSemantics {},
                    color = OliveDepth.mint,
                    trackColor = OliveDepth.pine.copy(alpha = .72f),
                )
            }
        }
        Text(
            stringResource(when (timer.state) {
                BreathingState.Ready -> R.string.zen_ready
                BreathingState.Running -> R.string.zen_timer_running
                BreathingState.Paused -> R.string.home_breathing_paused
                BreathingState.Complete -> R.string.zen_session_complete
            }),
            Modifier.fillMaxWidth().testTag("zen_timer_status").semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        ZenSessionControls(timer.state, timer::toggle, timer::reset, active, "zen_timer", minutesToday)
        ZenChoices(
            stringResource(R.string.zen_length), zenMinuteChoices, minutes, active,
            label = { stringResource(R.string.zen_minutes_short, it) }, tag = { "zen_minutes_$it" }, onSelect = onMinutes,
        )
        ZenChoices(
            stringResource(R.string.zen_scene), ZenScene.entries, scene, active,
            label = { stringResource(it.title) }, tag = { "zen_scene_${it.name.lowercase()}" }, segmented = true, onSelect = onScene,
        )
    }
}

/** Start and end buttons, with a short thank-you once a session is complete. */
@Composable
private fun ColumnScope.ZenSessionControls(
    state: BreathingState,
    onToggle: () -> Unit,
    onEnd: () -> Unit,
    active: Boolean,
    tagPrefix: String,
    minutesToday: Int,
) {
    if (state == BreathingState.Complete) OliveChip(
        stringResource(
            R.string.zen_done_today,
            pluralStringResource(R.plurals.zen_minutes, minutesToday, minutesToday),
        ),
        Modifier.align(Alignment.CenterHorizontally).testTag("${tagPrefix}_done"),
    )
    BreathingToggle(state, onToggle, active, tagPrefix, R.string.zen_again)
    if (state == BreathingState.Running || state == BreathingState.Paused) OliveOutlinedButton(
        onClick = onEnd,
        enabled = active,
        modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}_end"),
    ) { Text(stringResource(R.string.zen_end_session)) }
}

/** Keeps the screen on, saves practice time when a session rests, and pauses it with the app. */
@Composable
private fun ZenSessionUpkeep(running: Boolean, credit: ZenCredit, onPause: () -> Unit) {
    ZenKeepAwake(running)
    LaunchedEffect(running) { if (!running) credit.flush() }
    ZenStopWithApp {
        onPause()
        credit.flush()
    }
    DisposableEffect(credit) { onDispose { credit.flush() } }
}
