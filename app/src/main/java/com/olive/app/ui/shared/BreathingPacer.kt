// Paced breathing and 5-4-3-2-1 grounding, shared by the private calm tool and the Zen cover.
package com.olive.app.ui.shared

import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveTextButton as TextButton
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Size of the breathing circle when the lungs are empty, relative to the full circle. */
internal const val SMALL_BREATH_CIRCLE = .55f

/** Starts and ends each breath gently, the way lungs fill and empty. */
private val BreathEasing = CubicBezierEasing(.37f, 0f, .63f, 1f)

/** Where a breathing or timer session currently is. */
internal enum class BreathingState { Ready, Running, Paused, Complete }

/** One part of a breath and how large the circle is when that part ends. */
internal enum class BreathPhase(@param:StringRes val label: Int, val size: Float) {
    In(R.string.home_breathe_in, 1f),
    HoldFull(R.string.home_breathe_hold, 1f),
    Out(R.string.home_breathe_out, SMALL_BREATH_CIRCLE),
    HoldEmpty(R.string.home_breathe_hold, SMALL_BREATH_CIRCLE),
}

/** Seconds spent in each part of a breath. A part with zero seconds is skipped. */
internal data class BreathPattern(
    val inhale: Int,
    val holdFull: Int,
    val exhale: Int,
    val holdEmpty: Int = 0,
) {
    init {
        require(inhale > 0 && exhale > 0 && holdFull >= 0 && holdEmpty >= 0) { "Invalid breath pattern" }
    }

    val steps: List<Pair<BreathPhase, Int>>
        get() = listOf(
            BreathPhase.In to inhale,
            BreathPhase.HoldFull to holdFull,
            BreathPhase.Out to exhale,
            BreathPhase.HoldEmpty to holdEmpty,
        ).filter { it.second > 0 }

    val seconds: Int get() = inhale + holdFull + exhale + holdEmpty
    val hasHold: Boolean get() = holdFull > 0 || holdEmpty > 0
}

/** 4 seconds in, 4 held, 6 out. The longer exhale helps the body settle. */
internal val CalmBreathPattern = BreathPattern(4, 4, 6)

/** Keeps the pace of one breathing session. Create it with [rememberBreathingPacer]. */
@Stable
internal class BreathingPacer(val pattern: BreathPattern, val rounds: Int, autoStart: Boolean) {
    var state by mutableStateOf(if (autoStart) BreathingState.Running else BreathingState.Ready)
        private set
    var completedBreaths by mutableIntStateOf(0)
        private set
    var phase by mutableStateOf(BreathPhase.In)
        private set
    var remaining by mutableIntStateOf(pattern.inhale)
        private set
    val scale = Animatable(SMALL_BREATH_CIRCLE)
    val running: Boolean get() = state == BreathingState.Running

    /** Starts, pauses, resumes or restarts, depending on where the session is. */
    fun toggle() {
        if (running) {
            state = BreathingState.Paused
        } else {
            if (state == BreathingState.Complete) completedBreaths = 0
            phase = BreathPhase.In
            remaining = pattern.inhale
            state = BreathingState.Running
        }
    }

    /** Pauses a running session and leaves every other state alone. */
    fun pause() {
        if (running) state = BreathingState.Paused
    }

    /** Ends the session and returns to the start. */
    fun reset() {
        completedBreaths = 0
        phase = BreathPhase.In
        remaining = pattern.inhale
        state = BreathingState.Ready
    }

    /**
     * Runs the breaths that are left.
     *
     * @param motion Whether the circle may grow and shrink.
     * @param onSecond Called after every full second of practice.
     * @return True when the last breath finished, false when the session was stopped first.
     */
    suspend fun run(motion: Boolean, onSecond: () -> Unit): Boolean {
        // Resume with a fresh breath and keep credit for the breaths already finished.
        scale.snapTo(SMALL_BREATH_CIRCLE)
        repeat(rounds - completedBreaths) {
            pattern.steps.forEach { (next, seconds) ->
                phase = next
                coroutineScope {
                    val growth = if (motion) launch {
                        scale.animateTo(next.size, tween(seconds * 1000, easing = BreathEasing))
                    } else null
                    // Seconds are timed with delay so the pace holds even without animation.
                    for (second in seconds downTo 1) {
                        remaining = second
                        delay(1000)
                        // A pause can arrive while the app is stopping and no frame is drawn.
                        if (!running) {
                            growth?.cancel()
                            break
                        }
                        onSecond()
                    }
                }
                if (!running) return false
            }
            completedBreaths++
        }
        state = BreathingState.Complete
        return true
    }
}

/**
 * Remembers a breathing session and drives it while it is running.
 *
 * @param pattern Seconds for each part of a breath. A new pattern starts a new session.
 * @param rounds Number of full breaths. A new number starts a new session.
 * @param active Whether the page is in front. Losing it pauses the session until the person resumes.
 * @param autoStart Whether the session starts without a tap.
 * @param onSecond Called after every full second of practice.
 * @param onComplete Called once each time the last breath ends.
 */
@Composable
internal fun rememberBreathingPacer(
    pattern: BreathPattern,
    rounds: Int,
    active: Boolean = true,
    autoStart: Boolean = false,
    onSecond: () -> Unit = {},
    onComplete: () -> Unit = {},
): BreathingPacer {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val second by rememberUpdatedState(onSecond)
    val complete by rememberUpdatedState(onComplete)
    val pacer = remember(pattern, rounds) { BreathingPacer(pattern, rounds, autoStart) }
    LaunchedEffect(pacer, pacer.state, active) {
        if (!active) pacer.pause()
        else if (pacer.running && pacer.run(motion) { second() }) complete()
    }
    return pacer
}

/**
 * Paces breathing with a growing circle, or a still countdown when motion is disabled.
 *
 * @param pattern Seconds for each part of a breath.
 * @param rounds Number of full breaths in one session.
 * @param active Whether the page is in front.
 * @param autoStart Whether the session starts without a tap.
 * @param onComplete Called once each time the last breath ends.
 * @param paceText Line that spells out the pace.
 */
@Composable
internal fun ColumnScope.PacedBreathing(
    pattern: BreathPattern,
    rounds: Int,
    paceText: String,
    active: Boolean = true,
    autoStart: Boolean = true,
    onComplete: () -> Unit = {},
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val pacer = rememberBreathingPacer(pattern, rounds, active, autoStart, onComplete = onComplete)
    BreathingCircle(pacer, motion, Modifier.align(Alignment.CenterHorizontally))
    BreathDots(pacer, Modifier.align(Alignment.CenterHorizontally))
    BreathPhaseText(pacer)
    Text(
        paceText,
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    BreathingToggle(pacer.state, pacer::toggle)
}

/** Plain layered circle that grows with the breath and shows the seconds left in this part. */
@Composable
private fun BreathingCircle(pacer: BreathingPacer, motion: Boolean, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.widthIn(max = 240.dp).fillMaxWidth().aspectRatio(1f),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(colors.primaryContainer.copy(alpha = .32f), CircleShape)
                .border(BorderStroke(0.5.dp, OliveHairline), CircleShape),
        )
        Box(
            Modifier.fillMaxSize(0.8f)
                .background(colors.primaryContainer.copy(alpha = .42f), CircleShape),
        )
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    val size = if (motion && pacer.running) pacer.scale.value else SMALL_BREATH_CIRCLE
                    scaleX = size
                    scaleY = size
                }
                .background(colors.primaryContainer, CircleShape)
                .border(BorderStroke(1.dp, colors.primary.copy(alpha = .24f)), CircleShape),
        )
        if (pacer.running) Text(
            stringResource(R.string.home_breathing_count, pacer.remaining),
            style = MaterialTheme.typography.displaySmall,
            color = colors.onPrimaryContainer,
        )
    }
}

/** One dot per breath, filled as each breath ends. */
@Composable
internal fun BreathDots(pacer: BreathingPacer, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.clearAndSetSemantics {},
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(pacer.rounds) { index ->
            val filled = index < pacer.completedBreaths
            val current = index == pacer.completedBreaths && pacer.running
            Box(
                Modifier.size(if (current) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            filled -> colors.primary
                            current -> colors.primary.copy(alpha = 0.55f)
                            else -> colors.outlineVariant.copy(alpha = 0.5f)
                        },
                    ),
            )
        }
    }
}

/**
 * Names the current part of the breath and announces each change.
 *
 * @param tagPrefix Start of the test tag, so two tools never share one.
 * @param completeLabel Text shown after the last breath.
 * @param style Type of the words, or null for the usual heading.
 */
@Composable
internal fun BreathPhaseText(
    pacer: BreathingPacer,
    modifier: Modifier = Modifier,
    tagPrefix: String = "breathing",
    @StringRes completeLabel: Int = R.string.home_breathing_complete,
    style: TextStyle? = null,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val words = stringResource(when (pacer.state) {
        BreathingState.Ready -> R.string.zen_ready
        BreathingState.Running -> pacer.phase.label
        BreathingState.Paused -> R.string.home_breathing_paused
        BreathingState.Complete -> completeLabel
    })
    // Each new word fades up softly.
    val fade = remember(words) { Animatable(if (motion) .2f else 1f) }
    LaunchedEffect(fade) { fade.animateTo(1f, tween(350)) }
    Text(
        words,
        modifier = modifier.fillMaxWidth().graphicsLayer { alpha = fade.value }.testTag("${tagPrefix}_phase")
            .semantics { liveRegion = LiveRegionMode.Polite },
        style = style ?: MaterialTheme.typography.headlineMedium,
        textAlign = TextAlign.Center,
    )
}

/**
 * Large button that starts, pauses, resumes or restarts a session.
 *
 * @param enabled Whether the button responds to taps.
 * @param tagPrefix Start of the test tag, so two tools never share one.
 * @param restartLabel Text shown once the session is complete.
 */
@Composable
internal fun BreathingToggle(
    state: BreathingState,
    onToggle: () -> Unit,
    enabled: Boolean = true,
    tagPrefix: String = "breathing",
    @StringRes restartLabel: Int = R.string.home_breathing_restart,
) {
    Button(
        onClick = onToggle,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control).testTag("${tagPrefix}_toggle"),
    ) {
        Icon(
            when (state) {
                BreathingState.Running -> Icons.Outlined.Pause
                BreathingState.Ready, BreathingState.Paused -> Icons.Outlined.PlayArrow
                BreathingState.Complete -> Icons.Outlined.Refresh
            },
            contentDescription = null,
            modifier = Modifier.padding(end = OliveSpace.sm).size(OliveSpace.xl),
        )
        Text(stringResource(when (state) {
            BreathingState.Ready -> R.string.zen_begin
            BreathingState.Running -> R.string.home_breathing_pause
            BreathingState.Paused -> R.string.home_breathing_resume
            BreathingState.Complete -> restartLabel
        }))
    }
}

/** The 5-4-3-2-1 grounding prompts, in order. */
private val groundingSteps = listOf(
    R.string.home_ground_see,
    R.string.home_ground_touch,
    R.string.home_ground_hear,
    R.string.home_ground_smell,
    R.string.home_ground_taste,
)

/**
 * Walks through the senses one prompt at a time so there is only one thing to think about.
 *
 * @param active Whether the buttons respond to taps.
 * @param tagPrefix Start of the test tags, so two tools never share them.
 * @param onComplete Called each time the last prompt is finished.
 */
@Composable
internal fun GroundingSteps(active: Boolean = true, tagPrefix: String = "grounding", onComplete: () -> Unit = {}) {
    var step by remember { mutableIntStateOf(0) }
    val done = step >= groundingSteps.size
    OliveSection(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.xl),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveIconBadge(Icons.Outlined.Spa, OliveTileColor.Teal, OliveSpace.chapter)
                if (!done) Text(
                    stringResource(R.string.home_ground_progress, step + 1, groundingSteps.size),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!done) LinearProgressIndicator(
                progress = { (step + 1).toFloat() / groundingSteps.size },
                modifier = Modifier.fillMaxWidth().clip(CircleShape).clearAndSetSemantics {},
            )
            Text(
                stringResource(if (done) R.string.home_ground_done else groundingSteps[step]),
                modifier = Modifier.testTag("${tagPrefix}_step").semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
    }
    Button(
        onClick = {
            if (done) {
                step = 0
            } else {
                step++
                if (step == groundingSteps.size) onComplete()
            }
        },
        enabled = active,
        modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control).testTag("${tagPrefix}_next"),
    ) { Text(stringResource(if (done) R.string.home_ground_again else R.string.home_ground_next)) }
    if (step > 0 && !done) TextButton(
        onClick = { step-- },
        enabled = active,
        modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control),
    ) { Text(stringResource(R.string.home_ground_back)) }
}
