// All safe app roles, guides new safe app users through account setup.
package com.olive.app.ui.users.shared.onboarding

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.*
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlin.random.Random
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.olive.app.ui.shared.Muted

/**
 * Requirement bullets begin neutral, then turn green or red as the user types.
 *
 * @param text Requirement description shown in the bullet.
 */
@Composable
internal fun RequirementBullet(text: String, met: Boolean, active: Boolean) {
    val color = when {
        !active -> MaterialTheme.colorScheme.onSurface
        met -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.error
    }
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val status = stringResource(if (met) R.string.requirement_met_status else R.string.requirement_not_met_status)
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = text
            role = Role.Checkbox
            toggleableState = if (active && met) ToggleableState.On else ToggleableState.Off
            if (active) {
                stateDescription = status
                liveRegion = LiveRegionMode.Polite
            }
        },
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("•", color = color, fontSize = 14.sp, lineHeight = 14.sp)
        Text(text, color = color, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        AnimatedVisibility(
            visible = active && met,
            enter = if (motion) fadeIn(tween(150)) else fadeIn(snap()),
            exit = if (motion) fadeOut(tween(100)) else fadeOut(snap()),
        ) {
            Icon(
                Icons.Outlined.CheckCircle,
                contentDescription = null,
                tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * Every onboarding page ends with the same Back and Next arrow controls.
 *
 * @param back Action or callback executed for back.
 * @param next Action or callback executed for next.
 * @param enabled Whether this feature or control is currently enabled.
 */
@Composable
internal fun OnboardingNavigation(
    back: () -> Unit, next: () -> Unit, last: Boolean = false, nextTag: String = "onboarding_next",
    enabled: Boolean = true, nextLabel: String? = null
) {
    val uiText = rememberResourceText()
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        OutlinedButton(
            onClick = back,
            enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("onboarding_back")
        ) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null)
            Spacer(Modifier.width(8.dp))
            Text(
                stringResource(R.string.back)
            )
        }
        Button(onClick = next, enabled = enabled, modifier = Modifier.weight(1.5f).heightIn(min = 56.dp).testTag(nextTag)) {
            Text(
                nextLabel ?: if (last) uiText(R.string.ui_finish) else uiText(R.string.next)
            )
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null)
        }
    }
}

/**
 * Multi-page onboarding gets a width-filling branch with page-specific leaf layouts and fixed-size olives/leaves. TalkBack receives one progress summary instead of separate decorative drawing nodes.
 */
@Composable
internal fun OnboardingProgress(
    completed: Int,
    total: Int,
    page: Int,
    pages: Int,
    pageComplete: List<Boolean>
) {
    val uiText = rememberResourceText()
    if (pages <= 1) return
    val layout = remember(pages) { OnboardingBranchLayout(pages) }
    val naturalStepOffsets = layout.naturalStepOffsets
    val sprigs = layout.sprigs
    val stepLabel = uiText(R.string.a11y_step)
    val completedLabel = uiText(R.string.a11y_completed_requirements)
    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().testTag("onboarding_progress").clearAndSetSemantics {
            contentDescription = "$stepLabel ${page + 1} / $pages"
            stateDescription = "$completedLabel: $completed / $total"
            progressBarRangeInfo =
                ProgressBarRangeInfo(completed.toFloat(), 0f..total.coerceAtLeast(1).toFloat())
        }) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Stretch only the stem and distribute fruit along it. Artwork stays at its original size.
            val availableSpan = (maxWidth.value - 72f).coerceAtLeast(0f)
            val stepOffsets =
                naturalStepOffsets.map { it / naturalStepOffsets.last() * availableSpan }
            Box(Modifier.fillMaxWidth().height(88.dp)) {
                // Botanical palette: green-to-brown branch, brown-to-green stems, light green leaves, dark green olives.
                // Unreached parts use a faded, partly transparent version of their real colour, never grey.
                val dark = LocalOliveDark.current
                val palette = oliveBranchPalette(dark)
                val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
                val allDone = pageComplete.lastOrNull() == true && page >= pages - 1
                Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = if (rtl) -1f else 1f }) {
                    val inset = 24.dp.toPx()
                    val middle = size.height / 2
                    val branchReachedBrush = Brush.linearGradient(
                        colors = listOf(palette.branchStart, palette.branchMid, palette.branchEnd),
                        start = Offset(0f, middle),
                        end = Offset(size.width, middle),
                    )
                    val branchUnreachedBrush = Brush.linearGradient(
                        colors = listOf(
                            palette.branchStart.copy(alpha = palette.unreachedAlpha),
                            palette.branchMid.copy(alpha = palette.unreachedAlpha),
                            palette.branchEnd.copy(alpha = palette.unreachedAlpha),
                        ),
                        start = Offset(0f, middle),
                        end = Offset(size.width, middle),
                    )
                    drawLine(
                        brush = branchReachedBrush,
                        start = Offset(5.dp.toPx(), middle),
                        end = Offset(inset, middle),
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    repeat(pages - 1) { index ->
                        val start = inset + stepOffsets[index].dp.toPx()
                        val spacing = (stepOffsets[index + 1] - stepOffsets[index]).dp.toPx()
                        val end = start + spacing
                        val grown = index < page
                        val alpha = if (grown) 1f else palette.unreachedAlpha
                        val stem = Path().apply {
                            moveTo(start, middle)
                            cubicTo(
                                start + spacing * .3f, middle - 7.dp.toPx(),
                                start + spacing * .7f, middle + 7.dp.toPx(), end, middle
                            )
                        }
                        drawPath(
                            stem,
                            brush = if (grown) branchReachedBrush else branchUnreachedBrush,
                            style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round),
                        )
                        sprigs[index].forEach { sprig ->
                            val fraction = sprig.start
                            val bend =
                                3 * fraction * (1 - fraction) * (1 - 2 * fraction) * (-7.dp.toPx())
                            drawOnboardingSprig(
                                Offset(start + spacing * fraction, middle + bend),
                                (naturalStepOffsets[index + 1] - naturalStepOffsets[index]).dp.toPx(),
                                sprig,
                                palette,
                                alpha,
                            )
                        }
                    }
                    val tipStart = inset + stepOffsets.last().dp.toPx()
                    val tipAlpha = if (allDone) 1f else palette.unreachedAlpha
                    val tip = Path().apply {
                        moveTo(tipStart, middle)
                        cubicTo(
                            tipStart + 12.dp.toPx(),
                            middle + 2.dp.toPx(),
                            size.width - 12.dp.toPx(),
                            middle - 6.dp.toPx(),
                            size.width - 3.dp.toPx(),
                            middle - 12.dp.toPx()
                        )
                    }
                    drawPath(
                        tip,
                        brush = if (allDone) branchReachedBrush else branchUnreachedBrush,
                        style = Stroke(1.4.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawOnboardingLeaf(
                        Offset(size.width - 20.dp.toPx(), middle - 4.dp.toPx()),
                        Offset(size.width - 5.dp.toPx(), middle - 26.dp.toPx()),
                        palette,
                        tipAlpha,
                    )
                    // Short curved stems shading from brown to green attach each numbered olive to the main branch.
                    repeat(pages) { index ->
                        val center = inset + stepOffsets[index].dp.toPx()
                        val side = if (index % 2 == 0) 1f else -1f
                        val stalkStart = Offset(center + 10.dp.toPx(), middle)
                        val stalkEnd = Offset(center - 6.dp.toPx(), middle + side * 16.dp.toPx())
                        val reached = index <= page || pageComplete.getOrElse(index) { false }
                        val stalkAlpha = if (reached) 1f else palette.unreachedAlpha
                        val stalk = Path().apply {
                            moveTo(stalkStart.x, stalkStart.y)
                            cubicTo(
                                center + 4.dp.toPx(), middle + side * 5.dp.toPx(),
                                center - 6.dp.toPx(), middle + side * 10.dp.toPx(),
                                stalkEnd.x, stalkEnd.y
                            )
                        }
                        val stalkBrush = Brush.linearGradient(
                            colors = listOf(
                                palette.stemStart.copy(alpha = stalkAlpha),
                                palette.stemEnd.copy(alpha = stalkAlpha),
                            ),
                            start = stalkStart,
                            end = stalkEnd,
                        )
                        drawPath(
                            stalk,
                            brush = stalkBrush,
                            style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                repeat(pages) { index ->
                    val done =
                        index < page || (index == page && pageComplete.getOrElse(index) { false })
                    val active = index == page
                    OnboardingOlive(index, done, active, stepOffsets[index], palette, dark)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                uiText(R.string.ui_step_value_of_value, page + 1, pages),
                style = MaterialTheme.typography.labelLarge
            )
            Text(
                uiText(R.string.ui_value_of_value_required, completed, total),
                style = MaterialTheme.typography.labelMedium,
                color = Muted
            )
        }
    }
}

/**
 * Offshoots and leaf tips lean right, giving the branch a clear direction of growth.
 *
 * @receiver The Compose drawing scope and its coordinate system.
 * @param palette Botanical colour palette shared with the olive branch artwork.
 * @param alpha Opacity applied to reached (`1f`) or unreached (`unreachedAlpha`) offshoots.
 */
private fun DrawScope.drawOnboardingSprig(
    base: Offset,
    spacing: Float,
    sprig: OnboardingSprig,
    palette: OliveBranchPalette,
    alpha: Float,
) {
    val reach = spacing * sprig.reach
    val rise = sprig.rise.dp.toPx()
    fun point(x: Float, y: Float) = base + Offset(reach * x, rise * y)
    val tip = point(1f, 1f)
    val sprigPath = Path().apply {
        moveTo(base.x, base.y)
        val first = point(.38f, .08f)
        val second = point(.55f, 1.05f)
        cubicTo(first.x, first.y, second.x, second.y, tip.x, tip.y)
    }
    val stemBrush = Brush.linearGradient(
        colors = listOf(
            palette.stemStart.copy(alpha = alpha),
            palette.stemEnd.copy(alpha = alpha),
        ),
        start = base,
        end = tip,
    )
    drawPath(sprigPath, brush = stemBrush, style = Stroke(1.1.dp.toPx(), cap = StrokeCap.Round))
    drawOnboardingLeaf(point(.3f, .42f), point(.55f + sprig.lean, 1.3f), palette, alpha)
    drawOnboardingLeaf(point(.58f, .83f), point(1.03f, .96f + sprig.lean), palette, alpha)
    if (sprig.leafCount == 3) drawOnboardingLeaf(
        point(.74f, .95f),
        point(.94f + sprig.lean, .35f),
        palette,
        alpha,
    )
}

/**
 * Two curved edges form a narrow light-green olive leaf. Its vein points back to the stem.
 *
 * @receiver The Compose drawing scope and its coordinate system.
 */
private fun DrawScope.drawOnboardingLeaf(
    base: Offset,
    tip: Offset,
    palette: OliveBranchPalette,
    alpha: Float,
) {
    val direction = tip - base
    val distance = direction.getDistance()
    if (distance < 0.5f) return
    val side = Offset(-direction.y, direction.x) / distance * 4.dp.toPx()
    val leaf = Path().apply {
        moveTo(base.x, base.y)
        val first = base + direction * .35f + side
        val second = base + direction * .75f + side
        cubicTo(first.x, first.y, second.x, second.y, tip.x, tip.y)
        val third = base + direction * .75f - side
        val fourth = base + direction * .35f - side
        cubicTo(third.x, third.y, fourth.x, fourth.y, base.x, base.y)
        close()
    }
    val leafBrush = Brush.linearGradient(
        colors = listOf(
            palette.leafBase.copy(alpha = alpha),
            palette.leafMid.copy(alpha = alpha),
            palette.leafTip.copy(alpha = alpha),
        ),
        start = base,
        end = tip,
    )
    drawPath(leaf, brush = leafBrush)
    drawLine(
        palette.leafVein.copy(alpha = alpha * .7f),
        base,
        base + direction * .8f,
        .6.dp.toPx(),
        StrokeCap.Round
    )
}

internal data class OnboardingSprig(
    val start: Float,
    val reach: Float,
    val rise: Float,
    val leafCount: Int,
    val lean: Float
)

// Seeded geometry stays stable while text fields and progress state recompose.
internal class OnboardingBranchLayout(pages: Int) {
    val naturalStepOffsets =
        // Draws each onboarding leaf on alternating sides of the branch.
        when (pages) {
            2 -> listOf(0f, 90f)
            3 -> listOf(0f, 92f, 178f)
            4 -> listOf(0f, 78f, 154f, 232f)
            else -> List(pages) { it * 78f }
        }
    val sprigs =
        List(pages - 1) { gap ->
            val random = Random(pages * 104729 + gap * 7919)
            val firstSide = if (random.nextBoolean()) -1f else 1f
            List(2) { index ->
                OnboardingSprig(
                    start = (if (index == 0) .18f else .48f) + random.nextFloat() * .08f,
                    reach = (if (index == 0) .42f else .3f) + random.nextFloat() * .1f,
                    rise = (18f + random.nextFloat() * 6f) * firstSide * (if (index == 0) 1f else -1f),
                    leafCount = random.nextInt(2, 4),
                    lean = random.nextFloat() * .2f - .1f,
                )
            }
        }
}

/**
 * One numbered olive owns its animation, orientation and test identity.
 *
 * @param index Zero based item index.
 */
@Composable
private fun OnboardingOlive(
    index: Int,
    done: Boolean,
    active: Boolean,
    stepOffset: Float,
    palette: OliveBranchPalette,
    dark: Boolean,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val colorSpec = if (motion) tween<Color>(300) else snap()
    val dpSpec = if (motion) tween<androidx.compose.ui.unit.Dp>(250) else snap()
    // Dark green olives when reached; unreached olives are a faded, partly transparent version of that same dark green.
    val oliveColor by animateColorAsState(
        when {
            done -> palette.oliveMid
            active -> palette.oliveMid.copy(alpha = if (dark) 0.52f else 0.44f)
            else -> palette.oliveMid.copy(alpha = palette.unreachedAlpha)
        },
        colorSpec,
        label = "step_fill_$index"
    )
    val borderColor by animateColorAsState(
        when {
            done && active -> if (dark) palette.leafTip else palette.oliveShadow
            done -> palette.oliveShadow
            active -> if (dark) palette.oliveHighlight else palette.oliveMid
            else -> palette.oliveMid.copy(alpha = (palette.unreachedAlpha + 0.16f).coerceAtMost(0.6f))
        },
        colorSpec,
        label = "step_border_$index"
    )
    val numberColor by animateColorAsState(
        when {
            done -> Color.White
            active -> if (dark) Color.White else palette.oliveShadow
            else -> if (dark) palette.leafTip.copy(alpha = 0.72f) else palette.oliveShadow.copy(alpha = 0.78f)
        },
        colorSpec,
        label = "step_number_$index"
    )
    val oliveWidth by animateDpAsState(
        if (active) 34.dp else 30.dp,
        dpSpec,
        label = "step_width_$index"
    )
    val oliveHeight by animateDpAsState(
        if (active) 44.dp else 40.dp,
        dpSpec,
        label = "step_height_$index"
    )
    val borderWidth by animateDpAsState(
        when {
            active -> 2.5.dp
            done -> 1.5.dp
            else -> 1.dp
        },
        dpSpec,
        label = "step_border_width_$index"
    )
    val oliveOffset = if (index % 2 == 0) 24.dp else (-24).dp
    val oliveAngle = if (index % 2 == 0) -18f else 18f
    Box(
        Modifier.offset(x = stepOffset.dp, y = oliveOffset).width(48.dp).fillMaxHeight(),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(50), color = oliveColor,
            border = BorderStroke(borderWidth, borderColor),
            modifier = Modifier.size(oliveWidth, oliveHeight).rotate(oliveAngle)
                .testTag("onboarding_step_${index + 1}")
        ) {
            Box(Modifier.rotate(-oliveAngle), contentAlignment = Alignment.Center) {
                Text(
                    "${index + 1}",
                    fontWeight = if (done || active) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium,
                    color = numberColor
                )
            }
        }
    }
}
