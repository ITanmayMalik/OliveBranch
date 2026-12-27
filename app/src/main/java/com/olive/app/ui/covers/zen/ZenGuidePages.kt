// Guided sessions and the evening page of the Zen cover. Both fill the screen.
package com.olive.app.ui.covers.zen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

/**
 * Shows one step at a time over a quiet scene.
 *
 * @param active Whether the cover is in front. A running session pauses when it is not.
 * @param favourite Whether this session is a favourite.
 * @param minutesToday Whole minutes practised today, shown at the end.
 */
@Composable
internal fun ZenGuidePage(
    kind: ZenGuideKind,
    active: Boolean,
    favourite: Boolean,
    credit: ZenCredit,
    minutesToday: Int,
    onFavourite: () -> Unit,
    onImmersive: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val guide = remember(kind) { ZenGuide(kind) }
    LaunchedEffect(guide, guide.state, active) {
        if (!active) guide.pause() else if (guide.running) guide.run(credit::tick)
    }
    ZenSessionUpkeep(active && guide.running, credit, guide::pause)
    ZenImmersion(true, onImmersive)
    val done = guide.state == BreathingState.Complete
    val prefix = if (kind == ZenGuideKind.GROUNDING) "zen_grounding" else "zen_guide"
    val title = stringResource(kind.title)
    ZenSessionScreen(
        prefix, kind.scene, active, onClose,
        leading = { ZenHeart(favourite, title, active, "zen_guide_favourite", onFavourite) },
        running = guide.running,
    ) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = ZenColor.petal)
        ZenSteps(guide)
        ZenStepText(stringResource(if (done) R.string.zen_session_complete else kind.steps[guide.step]), "${prefix}_step")
        if (!done) Row(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.section),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ZenSkip(Icons.Outlined.SkipPrevious, R.string.home_ground_back, "${prefix}_back", active && guide.step > 0, guide::back)
            ZenSkip(Icons.Outlined.SkipNext, R.string.home_ground_next, "${prefix}_next", active, guide::next)
        }
        ZenSessionControls(
            guide.state, guide::toggle, onClose, active, prefix, minutesToday,
        )
        if (done) ZenButton(
            text = stringResource(R.string.zen_done),
            onClick = onClose,
            modifier = Modifier.fillMaxWidth().testTag("${prefix}_close"),
            enabled = active,
        )
    }
}

/** The words of a step. They fade in when motion is on. */
@Composable
private fun ColumnScope.ZenStepText(words: String, tag: String) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val fade = remember(words) { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(fade) { if (motion) fade.animateTo(1f, tween(500)) }
    Box(Modifier.fillMaxWidth().heightIn(min = 240.dp), contentAlignment = Alignment.Center) {
        // A dark panel behind the words keeps them easy to read over any scene.
        Box(
            Modifier.fillMaxWidth().clip(ZenPetal).background(ZenColor.night.copy(alpha = .45f)).padding(OliveSpace.xl),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                words,
                Modifier.graphicsLayer { alpha = fade.value }.testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** One short line for each step. The current one fills as its time passes. */
@Composable
private fun ZenSteps(guide: ZenGuide) {
    val total = guide.kind.steps.size
    val label = stringResource(R.string.home_ground_progress, guide.step + 1, total)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        repeat(total) { index ->
            val filled = when {
                guide.state == BreathingState.Complete || index < guide.step -> 1f
                index > guide.step -> 0f
                else -> guide.kind.stepSeconds?.let { guide.elapsed.toFloat() / it } ?: 1f
            }
            Box(Modifier.weight(1f).height(5.dp).clip(CircleShape).background(Color.White.copy(alpha = .28f))) {
                Box(Modifier.fillMaxWidth(filled).fillMaxHeight().clip(CircleShape).background(ZenColor.marigold))
            }
        }
    }
}

@Composable
private fun ZenSkip(icon: ImageVector, label: Int, tag: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(60.dp).clip(CircleShape).background(Color.White.copy(alpha = if (enabled) .18f else .06f)),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick, Modifier.size(60.dp).testTag(tag), enabled) {
            Icon(
                icon, stringResource(label), Modifier.size(32.dp),
                tint = Color.White.copy(alpha = if (enabled) 1f else .4f),
            )
        }
    }
}

/** Practices offered at the end of the day. */
private val zenEveningPractices = listOf(
    ZenPractice.Guide(ZenGuideKind.SLEEP), ZenPractice.Breathe(ZenPattern.DEEP), ZenPractice.Timer(15),
)

/**
 * Evening page: a few small habits to tick, then something quiet to fall asleep with.
 *
 * @param ticked Positions of the habits already done tonight.
 */
@Composable
internal fun ZenSleepPage(
    ticked: Set<Int>,
    active: Boolean,
    onHabit: (Int, Boolean) -> Unit,
    onOpen: (ZenPractice) -> Unit,
    onImmersive: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val text = rememberResourceText()
    ZenImmersion(true, onImmersive)
    ZenSessionScreen("zen_sleep", ZenScene.DUSK, active, onClose, running = false) {
        Column(Modifier.fillMaxWidth().zenArrive(0)) {
            Text(
                stringResource(R.string.zen_wind_down),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Text(stringResource(R.string.zen_wind_down_detail), style = MaterialTheme.typography.bodyLarge)
        }
        Column(Modifier.fillMaxWidth().zenArrive(1), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            zenEveningHabits.forEachIndexed { index, habit ->
                val on = index in ticked
                Row(
                    Modifier.fillMaxWidth().clip(ZenPetalSmall).background(Color.White.copy(alpha = .12f))
                        .toggleable(on, enabled = active, role = Role.Checkbox) { onHabit(index, it) }
                        .testTag("zen_habit_$index").heightIn(min = 64.dp).padding(horizontal = OliveSpace.lg),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(32.dp).clip(CircleShape)
                            .then(
                                if (on) Modifier.background(ZenColor.marigold)
                                else Modifier.border(2.dp, Color.White.copy(alpha = .8f), CircleShape),
                            ),
                        contentAlignment = Alignment.Center,
                    ) { if (on) Icon(Icons.Outlined.Check, null, Modifier.size(22.dp), tint = ZenColor.night) }
                    Text(stringResource(habit), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().zenArrive(2).clip(ZenPetal).background(ZenColor.night.copy(alpha = .72f))
                .padding(OliveSpace.sm),
        ) {
            zenEveningPractices.forEach { practice ->
                Row(
                    Modifier.fillMaxWidth().clip(ZenPetalSmall)
                        .clickable(enabled = active, role = Role.Button) { onOpen(practice) }
                        .testTag("zen_evening_${practice.id}").heightIn(min = 64.dp).padding(horizontal = OliveSpace.lg),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(practice.icon, null, Modifier.size(26.dp), tint = practice.hue.dark)
                    Text(text.title(practice), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(24.dp))
                }
            }
        }
    }
}
