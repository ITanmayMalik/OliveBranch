// The numbered olive branch that shows account setup progress.
package com.olive.app.ui.users.shared.onboarding

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** How far each olive hangs above or below the branch. */
private val OliveDrop = 24.dp

/**
 * Multi-page onboarding gets a width-filling, gently waving brown branch. Numbered olives hang on
 * short curved stalks on alternating sides, and leafy little twigs fill the room they leave free.
 * TalkBack receives one progress summary instead of separate decorative drawing nodes.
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
            // Stretch only the branch and distribute fruit along it. Artwork stays at its original size.
            val availableSpan = (maxWidth.value - 72f).coerceAtLeast(0f)
            val width = maxWidth.value
            val stepOffsets =
                naturalStepOffsets.map { it / naturalStepOffsets.last() * availableSpan }
            Box(Modifier.fillMaxWidth().height(104.dp)) {
                val palette = oliveBranchPalette(LocalOliveDark.current)
                val background = MaterialTheme.colorScheme.background
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val allDone = pageComplete.lastOrNull() == true && page >= pages - 1
                Canvas(Modifier.fillMaxSize().graphicsLayer { scaleX = if (rtl) -1f else 1f }) {
                    drawOnboardingBranch(
                        layout = layout,
                        stepsDp = stepOffsets.map { it + 24f },
                        page = page,
                        pageComplete = pageComplete,
                        allDone = allDone,
                        palette = palette,
                        background = background,
                    )
                }
                repeat(pages) { index ->
                    val done =
                        index < page || (index == page && pageComplete.getOrElse(index) { false })
                    val active = index == page
                    val bow = onboardingArch((stepOffsets[index] + 24f) / width)
                    OnboardingOlive(index, done, active, stepOffsets[index], bow)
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
 * Draws the waving branch, its leaves, and the olive stalks. Unreached parts are faded
 * versions of the real colours, mixed with the page colour so nothing shows through them.
 *
 * @param stepsDp Horizontal centre of every olive, in dp from the start of the branch.
 */
private fun DrawScope.drawOnboardingBranch(
    layout: OnboardingBranchLayout,
    stepsDp: List<Float>,
    page: Int,
    pageComplete: List<Boolean>,
    allDone: Boolean,
    palette: OliveBranchPalette,
    background: Color,
) {
    val middle = size.height / 2
    val steps = stepsDp.map { it.dp.toPx() }
    val last = steps.lastIndex
    val faded = palette.unreachedAlpha
    val unreachedWood = palette.branch.copy(alpha = .55f).compositeOver(background)
    fun wood(reached: Boolean) = if (reached) palette.branch else unreachedWood
    fun leaf(base: Offset, tip: Offset, reached: Boolean, halfWidthDp: Float = 4.5f, belly: Float = .5f) =
        drawOnboardingLeaf(base, tip, palette, if (reached) 1f else faded, background, halfWidthDp, belly)
    fun olive(index: Int) = index <= page || pageComplete.getOrElse(index) { false }
    // The whole branch bows gently; everything that grows on it moves with the bow.
    fun rise(x: Float) = onboardingArch(x / size.width).dp.toPx()
    fun at(x: Float, dx: Float, dy: Float) = Offset(x + dx.dp.toPx(), middle + rise(x) + dy.dp.toPx())

    // Leading end of the branch with one leaf above the first olive's free side.
    val lead = Path().apply {
        moveTo(4.dp.toPx(), middle + rise(4.dp.toPx()) + 4.dp.toPx())
        quadraticTo(
            steps[0] - 9.dp.toPx(), middle + rise(steps[0]) + 3.dp.toPx(), steps[0], middle + rise(steps[0])
        )
    }
    drawPath(lead, palette.branch, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
    leaf(at(steps[0], -9f, 0f), at(steps[0], -22f, -15f), true)

    repeat(last) { index ->
        val spacingDp = stepsDp[index + 1] - stepsDp[index]
        val bend = Path().apply {
            for (part in 0..24) {
                val t = part / 24f
                val x = steps[index] + spacingDp.dp.toPx() * onboardingBranchAlong(t)
                val y = middle + rise(x) + onboardingBranchBend(index, t, spacingDp).dp.toPx()
                if (part == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(bend, wood(index < page || allDone), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
    }

    // Twigs with one or two leaves of different shapes and sizes, spread along the whole branch.
    layout.placeLeaves(stepsDp).forEach {
        val reached = allDone || it.gap < page
        val bow = middle + rise(it.jointXDp.dp.toPx())
        val joint = Offset(it.jointXDp.dp.toPx(), bow + it.jointYDp.dp.toPx())
        val base = Offset(it.baseXDp.dp.toPx(), bow + it.baseYDp.dp.toPx())
        val fork = Offset(it.forkXDp.dp.toPx(), bow + it.forkYDp.dp.toPx())
        drawLine(wood(reached), joint, fork, 1.2.dp.toPx(), StrokeCap.Round)
        drawLine(wood(reached), fork, base, 1.1.dp.toPx(), StrokeCap.Round)
        leaf(base, Offset(it.tipXDp.dp.toPx(), bow + it.tipYDp.dp.toPx()), reached, it.halfWidthDp, it.belly)
    }

    // The growing tip lifts past the last olive.
    val tipStart = middle + rise(steps[last])
    val tip = Path().apply {
        moveTo(steps[last], tipStart)
        cubicTo(
            steps[last] + 9.dp.toPx(), tipStart - 2.dp.toPx(),
            size.width - 14.dp.toPx(), tipStart - 4.dp.toPx(),
            size.width - 3.dp.toPx(), middle - 11.dp.toPx()
        )
    }
    drawPath(tip, wood(allDone), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    val end = size.width
    leaf(Offset(end - 6.dp.toPx(), middle - 9.dp.toPx()), Offset(end - 2.dp.toPx(), middle - 26.dp.toPx()), allDone, 3.6f, .4f)
    leaf(Offset(end - 13.dp.toPx(), middle - 5.dp.toPx()), Offset(end - 1.dp.toPx(), middle + 5.dp.toPx()), allDone, 5f, .62f)

    // Short curved stalks attach each numbered olive to the main branch.
    steps.forEachIndexed { index, center ->
        val side = if (index % 2 == 0) 1f else -1f
        val node = middle + rise(center)
        val stalk = Path().apply {
            moveTo(center, node)
            cubicTo(
                center - 1.dp.toPx(), node + side * 6.dp.toPx(),
                center - 6.dp.toPx(), node + side * 10.dp.toPx(),
                center - 6.dp.toPx(), node + side * 16.dp.toPx()
            )
        }
        drawPath(stalk, wood(olive(index)), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    }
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
    background: Color,
    halfWidthDp: Float,
    belly: Float,
) {
    val direction = tip - base
    val distance = direction.getDistance()
    if (distance < 0.5f) return
    val side = Offset(-direction.y, direction.x) / distance * halfWidthDp.dp.toPx()
    val leaf = Path().apply {
        moveTo(base.x, base.y)
        // The widest part sits at [belly] of the way to the tip, so the outlines differ.
        val first = base + direction * (belly - .2f) + side
        val second = base + direction * (belly + .22f) + side
        cubicTo(first.x, first.y, second.x, second.y, tip.x, tip.y)
        val third = base + direction * (belly + .22f) - side
        val fourth = base + direction * (belly - .2f) - side
        cubicTo(third.x, third.y, fourth.x, fourth.y, base.x, base.y)
        close()
    }
    fun solid(color: Color) = color.copy(alpha = alpha).compositeOver(background)
    val leafBrush = Brush.linearGradient(
        colors = listOf(solid(palette.leafBase), solid(palette.leafMid), solid(palette.leafTip)),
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

/** One leaf before it is fitted. [angle] is measured from the branch: under 90 leans forward, over 90 back. */
internal data class OnboardingLeafSeed(
    val angle: Float,
    val length: Float,
    val halfWidth: Float,
    val belly: Float
)

/** One try at a twig: where in its share of the gap it grows, and its leaves. */
internal data class OnboardingTwigSeed(
    val along: Float,
    val front: OnboardingLeafSeed,
    val back: OnboardingLeafSeed
)

/**
 * A fitted leaf in dp. Vertical values are measured from the middle of the branch, negative up.
 * Leaves with the same [gap] and [twig] share the stem from the joint to the fork.
 */
internal data class PlacedLeaf(
    val gap: Int,
    val twig: Int,
    val side: Float,
    val jointXDp: Float,
    val jointYDp: Float,
    val forkXDp: Float,
    val forkYDp: Float,
    val baseXDp: Float,
    val baseYDp: Float,
    val tipXDp: Float,
    val tipYDp: Float,
    val halfWidthDp: Float,
    val belly: Float
) {
    val left get() = minOf(jointXDp, baseXDp - halfWidthDp, tipXDp - halfWidthDp)
    val right get() = maxOf(jointXDp, baseXDp + halfWidthDp, tipXDp + halfWidthDp)
    val lengthDp get() = hypot(tipXDp - baseXDp, tipYDp - baseYDp)

    /** Points around the drawn edge, from the base along one side to the tip and back. */
    fun outline(): List<Pair<Float, Float>> {
        val dx = tipXDp - baseXDp
        val dy = tipYDp - baseYDp
        fun edge(t: Float, side: Float): Pair<Float, Float> {
            val u = 1 - t
            val forward = 3 * u * u * t * (belly - .2f) + 3 * u * t * t * (belly + .22f) + t * t * t
            val out = 3 * u * t * halfWidthDp / lengthDp * side
            return baseXDp + dx * forward - dy * out to baseYDp + dy * forward + dx * out
        }
        return (0..10).map { edge(it / 10f, 1f) } + (9 downTo 1).map { edge(it / 10f, -1f) }
    }

    /** Smallest distance between the edges of two leaves that do not cross. */
    fun gapTo(other: PlacedLeaf): Float {
        val theirs = other.outline()
        return outline().minOf { (x, y) -> theirs.minOf { hypot(it.first - x, it.second - y) } }
    }
}

/** No leaf is shorter than this, so none looks tiny beside the olives. */
internal const val OnboardingLeafMinLength = 13f

/** Clear space kept between leaves of different twigs. */
private const val TwigSpace = 2f

/** Clear space kept between the two leaves of one twig. */
private const val TwinSpace = 1.2f

/** Half the width of a tilted, selected olive. Leaves on its side stay outside it. */
internal const val OnboardingOliveHalfWidth = 19f

/** How far the whole branch sits below the middle, in dp, [fraction] of the way along. */
internal fun onboardingArch(fraction: Float) = 3f - 7f * sin(PI.toFloat() * fraction)

// Uneven slopes at the olives, so no two bends look alike.
private val BranchSlopes = floatArrayOf(7f, 4f, 9f, 5f, 8f, 6f)

/** Height of the bend above or below the arch, [t] of the way through gap [gap]. */
internal fun onboardingBranchBend(gap: Int, t: Float, spacingDp: Float): Float {
    val stretch = (spacingDp / 70f).coerceIn(.9f, 1.8f)
    val from = BranchSlopes[gap % BranchSlopes.size] * stretch
    val to = BranchSlopes[(gap + 1) % BranchSlopes.size] * stretch
    return 3 * t * (1 - t) * (t * to - (1 - t) * from)
}

/** Horizontal position of the same point, as a share of the gap. */
internal fun onboardingBranchAlong(t: Float) = .9f * t * (1 - t) * (1 - t) + 2.1f * t * t * (1 - t) + t * t * t

// Seeded, so the leaves look random but stay put while text fields and progress state recompose.
internal class OnboardingBranchLayout(pages: Int) {
    val naturalStepOffsets = when (pages) {
        2 -> listOf(0f, 90f)
        3 -> listOf(0f, 92f, 178f)
        4 -> listOf(0f, 78f, 154f, 232f)
        else -> List(pages) { it * 78f }
    }
    /** Tries for every twig of each gap. The first one with room is drawn. */
    val leafSeeds: List<List<List<OnboardingTwigSeed>>>

    /** How many leaves each twig of each gap should carry. */
    val wanted: List<List<Int>>

    init {
        val random = Random(pages * 31 + 7)
        fun between(from: Float, to: Float) = from + random.nextFloat() * (to - from)
        fun leaf(fromAngle: Float, toAngle: Float) = OnboardingLeafSeed(
            angle = between(fromAngle, toAngle),
            length = between(OnboardingLeafMinLength + .2f, 19f),
            halfWidth = between(3.2f, 5.6f),
            belly = between(.38f, .62f)
        )
        // Pairs and single leaves take turns with a random start, so no gap looks bare beside another.
        wanted = List(pages - 1) {
            val first = random.nextInt(2)
            List(MaxTwigs) { twig -> 1 + (first + twig) % 2 }
        }
        leafSeeds = List(pages - 1) {
            List(MaxTwigs) {
                List(TwigTries) { OnboardingTwigSeed(between(0f, 1f), leaf(42f, 66f), leaf(104f, 132f)) }
            }
        }
    }

    /** Fits twigs between the olives whose centres are [stepsDp], so nothing collides. */
    fun placeLeaves(stepsDp: List<Float>): List<PlacedLeaf> {
        val placed = mutableListOf<PlacedLeaf>()
        leafSeeds.forEachIndexed { gap, twigs ->
            val spacing = stepsDp[gap + 1] - stepsDp[gap]
            val count = (spacing / 36f).roundToInt().coerceIn(2, MaxTwigs)
            // The first twig grows opposite the olive before it, the last opposite the olive after it.
            val firstSide = -oliveSide(gap)
            repeat(count) { twig ->
                val side = if (twig == count - 1) -oliveSide(gap + 1) else if (twig % 2 == 0) firstSide else -firstSide
                fun fitted(leaves: Int) = twigs[twig].firstNotNullOfOrNull { seed ->
                    grow(gap, twig, count, side, leaves, seed, stepsDp)
                        .takeIf { new -> hasRoom(new, placed, stepsDp) }
                }
                placed += (if (wanted[gap][twig] == 2) fitted(2) else null) ?: fitted(1).orEmpty()
            }
        }
        return placed
    }

    /** The leaves of one twig, before checking for room. */
    private fun grow(
        gap: Int, twig: Int, count: Int, side: Float, leaves: Int, seed: OnboardingTwigSeed, stepsDp: List<Float>
    ): List<PlacedLeaf> {
        val spacing = stepsDp[gap + 1] - stepsDp[gap]
        val t = (twig + .1f + .8f * seed.along) / count
        val jointX = stepsDp[gap] + spacing * onboardingBranchAlong(t)
        val jointY = onboardingBranchBend(gap, t, spacing)
        val chosen = when {
            leaves == 2 -> listOf(seed.front, seed.back)
            // Most single leaves point the way the branch grows; a few lean back.
            seed.along > .75f -> listOf(seed.back)
            else -> listOf(seed.front)
        }
        // A pair forks above the branch; a single leaf simply continues its stem.
        val stem = if (leaves == 2) 80f else chosen[0].angle
        val forkX = jointX + cos(radians(stem)) * 2.5f
        val forkY = jointY + sin(radians(stem)) * 2.5f * side
        return chosen.map {
            val dx = cos(radians(it.angle))
            val dy = sin(radians(it.angle)) * side
            val baseX = forkX + dx * 2.5f
            val baseY = forkY + dy * 2.5f
            PlacedLeaf(
                gap, twig, side, jointX, jointY, forkX, forkY, baseX, baseY,
                baseX + dx * it.length, baseY + dy * it.length, it.halfWidth, it.belly
            )
        }
    }

    private fun hasRoom(new: List<PlacedLeaf>, placed: List<PlacedLeaf>, stepsDp: List<Float>): Boolean {
        val clear = new.all { leaf ->
            // The leading end has its own leaf before the first olive, and the tip has two after the last.
            leaf.left > stepsDp.first() - 6f && leaf.right < stepsDp.last() &&
                stepsDp.withIndex().none { (index, step) ->
                    oliveSide(index) == leaf.side && leaf.right > step - OnboardingOliveHalfWidth &&
                        leaf.left < step + OnboardingOliveHalfWidth
                } &&
                placed.none {
                    it.side == leaf.side && leaf.right + TwigSpace > it.left && leaf.left - TwigSpace < it.right
                }
        }
        return clear && (new.size < 2 || new[0].gapTo(new[1]) >= TwinSpace)
    }

    /** Olives hang below the branch (1) and stand above it (-1) in turn. */
    private fun oliveSide(index: Int) = if (index % 2 == 0) 1f else -1f

    private fun radians(degrees: Float) = degrees * PI.toFloat() / 180f

    private companion object {
        const val MaxTwigs = 12
        const val TwigTries = 60
    }
}

/**
 * One numbered olive owns its animation, orientation and test identity.
 *
 * @param index Zero based item index.
 */
@Composable
private fun OnboardingOlive(index: Int, done: Boolean, active: Boolean, stepOffset: Float, bow: Float) {
    val dark = LocalOliveDark.current
    val palette = oliveBranchPalette(dark)
    val background = MaterialTheme.colorScheme.background
    // Faded olives are mixed with the page colour first, so the stalk never shows through them.
    fun solid(color: Color, alpha: Float) = color.copy(alpha = alpha).compositeOver(background)
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val colorSpec = if (motion) tween<Color>(300) else snap()
    val dpSpec = if (motion) tween<Dp>(250) else snap()
    // Dark green olives when reached; unreached olives are a faded, partly transparent version of that same dark green.
    val oliveColor by animateColorAsState(
        when {
            done -> palette.oliveMid
            active -> solid(palette.oliveMid, if (dark) 0.52f else 0.44f)
            else -> solid(palette.oliveMid, palette.unreachedAlpha)
        },
        colorSpec,
        label = "step_fill_$index"
    )
    val borderColor by animateColorAsState(
        when {
            done && active -> if (dark) palette.leafTip else palette.oliveShadow
            done -> palette.oliveShadow
            active -> if (dark) palette.oliveHighlight else palette.oliveMid
            else -> solid(palette.oliveMid, (palette.unreachedAlpha + 0.16f).coerceAtMost(0.6f))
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
    val oliveOffset = (if (index % 2 == 0) OliveDrop else -OliveDrop) + bow.dp
    val mirror = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val oliveAngle = (if (index % 2 == 0) -18f else 18f) * mirror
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
                    fontWeight = if (done || active) FontWeight.Bold else FontWeight.Medium,
                    color = numberColor
                )
            }
        }
    }
}
