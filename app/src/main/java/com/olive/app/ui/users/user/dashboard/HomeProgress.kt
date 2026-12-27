// Progress rings, step lists and tiles shared by the home, hub and profile pages.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** Decorative ring. The caller always states the same count in words. */
@Composable
internal fun HomeProgressRing(done: Int, total: Int, icon: ImageVector, modifier: Modifier = Modifier, size: Dp = OliveSpace.section * 2) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val fraction by animateFloatAsState(
        if (total <= 0) 0f else done.toFloat() / total,
        if (motion) tween(600) else snap(),
        label = "Olive progress ring",
    )
    val colour = MaterialTheme.colorScheme.primary
    val track = OliveProgressTrack
    Box(modifier.size(size).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val width = this.size.minDimension * .10f
            val arc = Size(this.size.width - width, this.size.height - width)
            val corner = Offset(width / 2f, width / 2f)
            val stroke = Stroke(width, cap = StrokeCap.Round)
            drawArc(track, -90f, 360f, false, corner, arc, style = stroke)
            if (fraction > 0f) drawArc(colour, -90f, 360f * fraction, false, corner, arc, style = stroke)
        }
        Icon(icon, null, Modifier.size(size * .4f), tint = colour)
    }
}

/** Unknown means the value has not loaded here, so it is neither counted nor guessed. */
internal enum class HomeStepState { Done, Todo, Unknown }

internal class HomeStep(
    val id: String,
    val title: Int,
    val icon: ImageVector,
    val state: HomeStepState,
    val onClick: () -> Unit,
)

/** Optional milestones with a ring. Unfinished ones open the page where they can be done. */
@Composable
internal fun SafetyStepsCard(steps: List<HomeStep>, modifier: Modifier = Modifier) {
    val known = steps.count { it.state != HomeStepState.Unknown }
    val done = steps.count { it.state == HomeStepState.Done }
    val shape = oliveCorners(28.dp)
    Column(
        modifier.fillMaxWidth().testTag("home_safety_steps").oliveLayer(OliveLevel.Group, shape).clip(shape)
            .background(ElevatedPaper).padding(vertical = OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        val summary: @Composable ColumnScope.() -> Unit = {
            Text(
                stringResource(R.string.home_steps_title), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.home_steps_count, done, known),
                style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (done == steps.size) Text(
                stringResource(R.string.home_steps_all),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val header = Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.lg)
        if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
            Column(header, verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                HomeProgressRing(done, known, Icons.Outlined.Check)
                summary()
            }
        } else {
            Row(header, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                HomeProgressRing(done, known, Icons.Outlined.Check)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs), content = summary)
            }
        }
        steps.forEach { HomeStepRow(it) }
    }
}

@Composable
private fun HomeStepRow(step: HomeStep) {
    val done = step.state == HomeStepState.Done
    val scheme = MaterialTheme.colorScheme
    val badge = if (done) scheme.primary else OliveTrack
    Row(
        Modifier.fillMaxWidth().testTag("home_step_${step.id}")
            .clickable(role = Role.Button, onClick = step.onClick)
            .heightIn(min = OliveSpace.control).padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        Box(Modifier.size(OliveSpace.chapter).clip(CircleShape).background(badge), contentAlignment = Alignment.Center) {
            Icon(
                if (done) Icons.Outlined.Check else step.icon, null, Modifier.size(OliveSpace.xl),
                tint = if (done) scheme.onPrimary else scheme.onSurface,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(step.title), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
            // A step still to do needs no second line: its arrow already invites a tap.
            if (step.state != HomeStepState.Todo) Text(
                stringResource(if (done) R.string.home_step_done else R.string.home_step_unknown),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(OliveSpace.lg), tint = scheme.onSurfaceVariant)
    }
}

internal class HomeStat(
    val value: String,
    val label: String,
    val icon: ImageVector,
    val tag: String,
    val onClick: (() -> Unit)? = null,
)

/** Totals, two across, or stacked when text is enlarged. Each reads as one item. */
@Composable
internal fun HomeStatGrid(stats: List<HomeStat>, modifier: Modifier = Modifier) {
    val columns = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
        stats.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                row.forEach { HomeStatTile(it, Modifier.weight(1f).fillMaxHeight()) }
            }
        }
    }
}

@Composable
private fun HomeStatTile(stat: HomeStat, modifier: Modifier) {
    val description = "${stat.value} ${stat.label}"
    val click = stat.onClick
    val shape = oliveCorners(20.dp)
    Box(
        modifier.testTag(stat.tag).oliveLayer(OliveLevel.Group, shape).clip(shape).background(ElevatedPaper)
            .then(if (click != null) Modifier.clickable(role = Role.Button, onClick = click) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = description },
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = OliveSpace.xl * 4).padding(OliveSpace.lg).clearAndSetSemantics {},
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                OliveIconBadge(stat.icon, OliveTileColor.Sky, OliveSpace.chapter)
                Spacer(Modifier.weight(1f))
                if (click != null) Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    null,
                    Modifier.padding(top = OliveSpace.xs).size(OliveSpace.lg),
                    tint = MaterialTheme.colorScheme.outline,
                )
            }
            Text(stat.value, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(stat.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
