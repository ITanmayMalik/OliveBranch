// Safe app users and safe contacts, theme-aware coachmark popup with red target highlight.
package com.olive.app.ui.users.shared.walkthrough

import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.ui.shared.LocalWalkthroughTargets
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveGreen
import com.olive.app.ui.shared.OlivePrivateLayout
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.OliveTextButton
import kotlin.math.roundToInt
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import com.olive.app.ui.shared.AccessibilityTraversalOrder
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.accessibilityTraversal
import com.olive.app.ui.shared.accessibilityTraversalGroup
import kotlin.math.abs
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SessionViewModel

internal val LocalWalkthroughTour = staticCompositionLocalOf<((String) -> Unit)?> { null }
internal val LocalWalkthroughSettingsTab = staticCompositionLocalOf<String?> { null }

/** Targets in the bottom corner. Their popup already sits above them, so it needs no extra room below. */
private val cornerControlTargets = setOf("support_menu_toggle")

/** Room kept free under the status bar. Quick exit is at the bottom end on tour pages, so the top needs no extra room. */
private val TopSafeClearance = 8.dp


/**
 * Computed top-left overlay coordinates (in pixels) keeping the walkthrough popup completely clear
 * of [avoidRect].
 *
 * @property leftPx Left offset relative to the overlay container.
 * @property topPx Top offset relative to the overlay container.
 */
internal data class CoachmarkPlacement(
    val leftPx: Float,
    val topPx: Float,
)

/**
 * Places a coachmark card of dimensions `[cardWidth] x [cardHeight]` either strictly below or strictly
 * above [avoidRect] so it never covers the highlighted UI feature, while staying within safe container bounds.
 *
 * @param avoidRect Bounds of the highlighted control or menu container to avoid covering.
 * @param containerWidth Overlay width in pixels.
 * @param containerHeight Overlay height in pixels.
 * @param cardWidth Measured coachmark card width in pixels.
 * @param cardHeight Measured coachmark card height in pixels.
 * @param safeTop Minimum top Y coordinate in pixels.
 * @param safeBottom Maximum bottom Y coordinate in pixels.
 * @param marginPx Minimum horizontal edge margin in pixels.
 * @param gapPx Minimum vertical separation between the card and [avoidRect] in pixels.
 * @return Non-overlapping [CoachmarkPlacement] inside the overlay container.
 */
internal fun computeCoachmarkPlacement(
    avoidRect: Rect,
    containerWidth: Float,
    containerHeight: Float,
    cardWidth: Float,
    cardHeight: Float,
    safeTop: Float,
    safeBottom: Float,
    marginPx: Float,
    gapPx: Float,
): CoachmarkPlacement {
    val minLeft = marginPx
    val maxLeft = (containerWidth - marginPx - cardWidth).coerceAtLeast(minLeft)
    val left = (avoidRect.center.x - cardWidth / 2f).coerceIn(minLeft, maxLeft)
    val maxTop = (safeBottom - cardHeight).coerceAtLeast(safeTop)
    val spaceBelow = safeBottom - avoidRect.bottom
    val spaceAbove = avoidRect.top - safeTop
    val preferBelow = spaceBelow >= cardHeight + gapPx &&
        (avoidRect.center.y < containerHeight * 0.55f || spaceBelow >= spaceAbove)
    val top = when {
        preferBelow -> (avoidRect.bottom + gapPx).coerceIn(safeTop, maxTop)
        spaceAbove >= cardHeight + gapPx -> (avoidRect.top - gapPx - cardHeight).coerceIn(safeTop, maxTop)
        spaceBelow >= spaceAbove -> (avoidRect.bottom + gapPx).coerceIn(safeTop, maxTop)
        else -> (avoidRect.top - gapPx - cardHeight).coerceIn(safeTop, maxTop)
    }
    return CoachmarkPlacement(leftPx = left, topPx = top)
}

/**
 * Renders the floating theme-aware walkthrough coachmark popup positioned strictly above or below
 * the active UI feature and draws a non-blocking red highlight frame directly around that feature.
 *
 * @param role Account role used to resolve role-allowed tour steps.
 * @param activeStepId Active coachmark step ID, or `null` when no tour is running.
 * @param showBottomControls Whether the private controls (`Quick exit` and `+` at the bottom) are shown. The popup keeps clear of them.
 * @param onAdvance Callback invoked with the next step ID or `null` when finishing the tour.
 * @param onOpenContents Callback returning the user to the Walkthrough Table of Contents.
 * @param onSkip Callback closing the tour and returning to Safe App Home.
 * @param modifier Modifier applied to the overlay container.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WalkthroughCoachmarkOverlay(
    role: AccountRole,
    activeStepId: String?,
    showBottomControls: Boolean,
    onAdvance: (String?) -> Unit,
    onOpenContents: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (activeStepId == null) return
    val steps = remember(role) { walkthroughTourStepsForRole(role) }
    val activeIndex = steps.indexOfFirst { it.id == activeStepId }
    if (activeIndex < 0) return
    val step = steps[activeIndex]
    val prevId = nextWalkthroughTourStepId(steps, step.id, -1)
    val nextId = nextWalkthroughTourStepId(steps, step.id, 1)
    val registry = LocalWalkthroughTargets.current
    val density = LocalDensity.current
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var containerRootTopLeft by remember { mutableStateOf(Offset.Zero) }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }

    val rawTarget = step.targetId?.let { registry?.bounds?.get(it) }
    val rawAvoid = step.avoidId?.let { registry?.bounds?.get(it) } ?: rawTarget
    val localTarget = rawTarget
        ?.translate(-containerRootTopLeft.x, -containerRootTopLeft.y)
        ?.let { rect ->
            val h = containerSize.height.toFloat()
            if (h <= 0f) rect else Rect(
                left = rect.left,
                top = rect.top.coerceIn(0f, h),
                right = rect.right,
                bottom = rect.bottom.coerceIn(0f, h),
            )
        }
        ?.takeIf { it.width > 0f && it.height > 0f }
    val localAvoid = rawAvoid
        ?.translate(-containerRootTopLeft.x, -containerRootTopLeft.y)
        ?.let { rect ->
            val h = containerSize.height.toFloat()
            if (h <= 0f) rect else Rect(
                left = rect.left,
                top = rect.top.coerceIn(0f, h),
                right = rect.right,
                bottom = rect.bottom.coerceIn(0f, h),
            )
        }
        ?.takeIf { it.width > 0f && it.height > 0f }

    val marginPx = with(density) { 16.dp.toPx() }
    val gapPx = with(density) { 12.dp.toPx() }
    val statusInsetPx = WindowInsets.safeDrawing.getTop(density)
    val safeTopPx = (statusInsetPx - containerRootTopLeft.y).coerceAtLeast(0f) +
        with(density) { TopSafeClearance.toPx() }
    val bottomClearancePx = with(density) {
        if (showBottomControls && step.targetId !in cornerControlTargets) {
            (OlivePrivateLayout.FloatingActionClearance + 8.dp).toPx()
        } else {
            16.dp.toPx()
        }
    }
    val placement = if (
        localAvoid != null &&
        containerSize.width > 0 &&
        containerSize.height > 0 &&
        cardSize.width > 0 &&
        cardSize.height > 0
    ) {
        computeCoachmarkPlacement(
            avoidRect = localAvoid,
            containerWidth = containerSize.width.toFloat(),
            containerHeight = containerSize.height.toFloat(),
            cardWidth = cardSize.width.toFloat(),
            cardHeight = cardSize.height.toFloat(),
            safeTop = safeTopPx,
            safeBottom = (containerSize.height - bottomClearancePx).coerceAtLeast(safeTopPx),
            marginPx = marginPx,
            gapPx = gapPx,
        )
    } else null

    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val highlightAlpha = if (motion) pulsingHighlightAlpha() else 1f
    val coachmarkColors = walkthroughCoachmarkColors(MaterialTheme.colorScheme, com.olive.app.ui.shared.LocalOliveDark.current)
    val titleText = stringResource(step.titleRes)
    // A plain halo keeps the red frame readable when it sits on a green control.
    val halo = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier
            .fillMaxSize()
            .accessibilityTraversal(AccessibilityTraversalOrder.OverlayContent)
            .onGloballyPositioned { coords ->
                if (coords.isAttached) {
                    if (coords.size != containerSize) {
                        containerSize = coords.size
                    }
                    runCatching { coords.positionInRoot() }.getOrNull()?.let { pos ->
                        if (
                            pos.x.isFinite() && pos.y.isFinite() &&
                            (abs(pos.x - containerRootTopLeft.x) >= 1f || abs(pos.y - containerRootTopLeft.y) >= 1f)
                        ) {
                            containerRootTopLeft = pos
                        }
                    }
                }
            },
    ) {
        if (localTarget != null) {
            val padPx = with(density) { 4.dp.toPx() }
            val strokePx = with(density) { 3.5.dp.toPx() }
            val radiusPx = with(density) { 14.dp.toPx() }
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("walkthrough_target_highlight")
                    .semantics { hideFromAccessibility() },
            ) {
                val left = (localTarget.left - padPx).coerceAtLeast(2f)
                val top = (localTarget.top - padPx).coerceAtLeast(2f)
                val right = (localTarget.right + padPx).coerceAtMost(size.width - 2f)
                val bottom = (localTarget.bottom + padPx).coerceAtMost(size.height - 2f)
                if (right > left && bottom > top) {
                    val boxOffset = Offset(left, top)
                    val boxSize = Size(right - left, bottom - top)
                    val corner = CornerRadius(radiusPx, radiusPx)
                    drawRoundRect(
                        color = coachmarkColors.highlight.copy(alpha = 0.10f * highlightAlpha),
                        topLeft = boxOffset,
                        size = boxSize,
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        color = halo,
                        topLeft = boxOffset,
                        size = boxSize,
                        cornerRadius = corner,
                        style = Stroke(width = strokePx * 2.2f),
                    )
                    drawRoundRect(
                        color = coachmarkColors.highlight,
                        topLeft = boxOffset,
                        size = boxSize,
                        cornerRadius = corner,
                        style = Stroke(width = strokePx),
                    )
                }
            }
        }

        val fallbackLeftPx = if (containerSize.width > 0 && cardSize.width > 0) {
            ((containerSize.width - cardSize.width) / 2f).coerceAtLeast(marginPx)
        } else 0f
        val fallbackTopPx = if (containerSize.height > 0 && cardSize.height > 0) {
            (containerSize.height - cardSize.height - bottomClearancePx).coerceAtLeast(safeTopPx)
        } else 0f
        val resolvedOffset = when {
            placement != null && placement.leftPx.isFinite() && placement.topPx.isFinite() ->
                IntOffset(placement.leftPx.roundToInt(), placement.topPx.roundToInt())
            containerSize.width > 0 && cardSize.height > 0 && fallbackLeftPx.isFinite() && fallbackTopPx.isFinite() ->
                IntOffset(fallbackLeftPx.roundToInt(), fallbackTopPx.roundToInt())
            else -> IntOffset.Zero
        }
        val cardVisible = containerSize.width > 0 && cardSize.height > 0 && (localAvoid == null || placement != null)

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = coachmarkColors.container,
            contentColor = coachmarkColors.content,
            shadowElevation = 12.dp,
            border = BorderStroke(0.5.dp, coachmarkColors.outline),
            modifier = Modifier
                .offset { resolvedOffset }
                .widthIn(min = 276.dp, max = 356.dp)
                .onSizeChanged { if (it != cardSize) cardSize = it }
                .alpha(if (cardVisible) 1f else 0f)
                .testTag("walkthrough_active_feature")
                .accessibilityTraversalGroup()
                .semantics { paneTitle = titleText },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.walkthrough_tour_step_counter, activeIndex + 1, steps.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = coachmarkColors.content,
                    )
                    OliveTextButton(
                        onClick = onSkip,
                        colors = ButtonDefaults.textButtonColors(contentColor = coachmarkColors.content),
                        modifier = Modifier.testTag("walkthrough_tour_skip"),
                    ) {
                        Text(stringResource(R.string.walkthrough_tour_skip))
                    }
                }
                Text(
                    titleText,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = coachmarkColors.content,
                )
                Text(
                    stringResource(step.bodyRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = coachmarkColors.content,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OliveTextButton(
                        onClick = onOpenContents,
                        colors = ButtonDefaults.textButtonColors(contentColor = coachmarkColors.content),
                        modifier = Modifier.testTag("walkthrough_tour_toc"),
                    ) {
                        Text(stringResource(R.string.walkthrough_tour_contents))
                    }
                    if (prevId != null) {
                        OliveTextButton(
                            onClick = { onAdvance(prevId) },
                            colors = ButtonDefaults.textButtonColors(contentColor = coachmarkColors.content),
                            modifier = Modifier.testTag("walkthrough_tour_prev"),
                        ) {
                            Text(stringResource(R.string.walkthrough_tour_back))
                        }
                    }
                    OliveButton(
                        onClick = { onAdvance(nextId) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = coachmarkColors.action,
                            contentColor = coachmarkColors.onAction,
                        ),
                        modifier = Modifier.testTag("walkthrough_tour_next"),
                    ) {
                        Text(
                            stringResource(
                                if (nextId == null) R.string.walkthrough_tour_done else R.string.walkthrough_tour_next,
                            ),
                        )
                        if (nextId != null) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.padding(start = 4.dp).size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Gently breathes the highlight frame; only composed when animations are allowed. */
@Composable
private fun pulsingHighlightAlpha(): Float {
    val pulse = rememberInfiniteTransition(label = "walkthrough highlight pulse")
    val alpha by pulse.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "highlight alpha",
    )
    return alpha
}

/**
 * Renders the Walkthrough Table of Contents screen. Selecting a feature or tapping Start full
 * walkthrough opens that live feature screen with its multi step floating [WalkthroughCoachmarkOverlay].
 *
 * @param session Shared session view model owning application state and navigation.
 * @param initialTopicId Unused legacy parameter retained for signature compatibility.
 */
@Composable
internal fun SafeWalkthroughScreen(
    session: SessionViewModel,
    @Suppress("UNUSED_PARAMETER") initialTopicId: String? = null,
) {
    val topics = remember(session.accountRole) { walkthroughTopicsForRole(session.accountRole) }
    val steps = remember(session.accountRole) { walkthroughTourStepsForRole(session.accountRole) }
    val groups = remember(topics) { walkthroughTopicGroups(topics) }
    val startTour = LocalWalkthroughTour.current

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.sm).testTag("walkthrough_screen"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OliveIconButton(
                onClick = session.navigation::back,
                modifier = Modifier.testTag("walkthrough_back"),
            ) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
            }
            OliveLargeTitle(stringResource(R.string.support_walkthrough), Modifier.weight(1f))
        }
        com.olive.app.ui.shared.LocalPrivateBarFooter.current?.invoke()
        FormColumn(scrollResetKey = "walkthrough_toc", topPadding = OliveSpace.sm) {
        OliveBlock(OliveTint.Plum) {
            Text(
                stringResource(R.string.v4_wt_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = Muted,
            )

            OliveButton(
                onClick = { steps.firstOrNull()?.let { startTour?.invoke(it.id) } },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("walkthrough_start_tour"),
            ) {
                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.walkthrough_start_tour), modifier = Modifier.padding(start = 6.dp))
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().testTag("walkthrough_toc"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xxl),
        ) {
            // Numbered up front so recomposing one section cannot shift the numbering.
            val ordered = groups.flatMap { it.topics }
            // Each section is its own card, with its rows in a quieter card.
            val blockTints = listOf(OliveTint.Olive, OliveTint.Gold, OliveTint.Clay, OliveTint.Sky, OliveTint.Plum)
            groups.forEachIndexed { groupIndex, group ->
                OliveBlock(blockTints[groupIndex % blockTints.size], title = stringResource(group.category.labelRes)) {
                    OliveSection {
                        group.topics.forEachIndexed { position, topic ->
                            WalkthroughTocRow(
                                index = ordered.indexOf(topic) + 1,
                                topic = topic,
                                stepCount = walkthroughStepCountForTopic(session.accountRole, topic.id),
                                last = position == group.topics.lastIndex,
                                onSelect = { startTour?.invoke(topic.id) },
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

/**
 * Renders an individual clickable feature row in the Walkthrough Table of Contents.
 *
 * @param index One-based display order index.
 * @param topic Feature metadata.
 * @param stepCount Number of live coachmark popups in [topic].
 * @param last Whether this is the final row of its section, which drops the divider.
 * @param onSelect Callback launching the live guided walkthrough at [topic].
 */
@Composable
private fun WalkthroughTocRow(
    index: Int,
    topic: WalkthroughTopic,
    stepCount: Int,
    last: Boolean,
    onSelect: () -> Unit,
) {
    val summary = stringResource(topic.summaryRes)
    val steps = if (stepCount > 0) pluralStringResource(R.plurals.walkthrough_toc_step_count, stepCount, stepCount) else null
    OliveRow(
        title = "$index. ${stringResource(topic.titleRes)}",
        subtitle = listOfNotNull(summary, steps).joinToString("\n"),
        icon = topic.icon,
        divider = !last,
        modifier = Modifier.testTag("walkthrough_toc_${topic.id}"),
        onClick = onSelect,
    )
}
