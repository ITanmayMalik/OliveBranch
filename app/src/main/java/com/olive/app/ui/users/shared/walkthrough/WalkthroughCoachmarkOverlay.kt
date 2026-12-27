// Safe app users and safe contacts, theme-aware coachmark popup with red target highlight.
package com.olive.app.ui.users.shared.walkthrough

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.ui.shared.AccessibilityTraversalOrder
import com.olive.app.ui.shared.LocalWalkthroughTargets
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.OlivePrivateLayout
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.TourSheetExit
import com.olive.app.ui.shared.accessibilityTraversal
import com.olive.app.ui.shared.accessibilityTraversalGroup
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

internal val LocalWalkthroughTour = staticCompositionLocalOf<((String) -> Unit)?> { null }
internal val LocalWalkthroughSettingsTab = staticCompositionLocalOf<String?> { null }

internal data class CoachmarkPlacement(
    val leftPx: Float,
    val topPx: Float,
    val heightPx: Float,
)

/** Try the whole section first. Keep small controls clear even when the card must scroll. */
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
    target: Rect = avoidRect,
    exit: Rect? = null,
    headingPx: Float = 72f,
): CoachmarkPlacement {
    val minLeft = marginPx
    val maxLeft = (containerWidth - marginPx - cardWidth).coerceAtLeast(minLeft)
    val left = (avoidRect.center.x - cardWidth / 2f).coerceIn(minLeft, maxLeft)
    val exitAtTop = exit != null && exit.center.y < containerHeight / 2f
    val start = if (exit != null && exitAtTop) maxOf(safeTop, exit.bottom + gapPx) else safeTop
    val end = if (exit != null && !exitAtTop) minOf(safeBottom, exit.top - gapPx) else safeBottom

    fun outside(rect: Rect, shrink: Boolean): CoachmarkPlacement? {
        val above = minOf(end, rect.top - gapPx) - start
        val below = end - maxOf(start, rect.bottom + gapPx)
        if (!shrink && maxOf(above, below) < cardHeight) return null
        val height = minOf(cardHeight, maxOf(above, below).coerceAtLeast(0f))
        val useBelow = below >= height && (above < height || rect.center.y < containerHeight * .55f || below >= above)
        return CoachmarkPlacement(left, if (useBelow) end - below else start + above - height, height)
    }

    outside(avoidRect, false)?.let { return it }
    if (target != avoidRect || target.height <= headingPx * 2f) {
        return requireNotNull(outside(target, true))
    }
    // Dock low on a tall section, leaving its heading and first rows in sight.
    val first = maxOf(start, target.top + headingPx)
    val clear = requireNotNull(outside(target, true))
    if (end - first < headingPx || clear.heightPx > end - first) return clear
    val height = minOf(cardHeight, end - first)
    return CoachmarkPlacement(left, end - height, height)
}

/**
 * Draws the tour card and an outline around the active feature.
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

    fun localBounds(id: String?): Rect? = id?.let { registry?.bounds?.get(it) }
        ?.translate(-containerRootTopLeft.x, -containerRootTopLeft.y)
        ?.takeUnless { it.isEmpty }
    val localTarget = localBounds(step.targetId)
    val localAvoid = localBounds(step.avoidId) ?: localTarget
    val exit = localBounds(TourSheetExit) ?: localBounds("quick_exit")
    val example = step.action?.startsWith("messages_demo_chat") == true
    val marginPx = with(density) { 16.dp.toPx() }
    val gapPx = with(density) { 12.dp.toPx() }
    val statusInsetPx = WindowInsets.safeDrawing.getTop(density)
    val safeTopPx = (statusInsetPx - containerRootTopLeft.y).coerceAtLeast(0f) +
        with(density) { 8.dp.toPx() }
    val bottomClearancePx = with(density) {
        if (showBottomControls && exit == null) (OlivePrivateLayout.FloatingActionClearance + 8.dp).toPx()
        else 16.dp.toPx()
    }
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
                        color = halo,
                        topLeft = boxOffset,
                        size = boxSize,
                        cornerRadius = corner,
                        style = Stroke(width = strokePx * 2.2f),
                    )
                    drawRoundRect(
                        color = coachmarkColors.highlight.copy(alpha = highlightAlpha),
                        topLeft = boxOffset,
                        size = boxSize,
                        cornerRadius = corner,
                        style = Stroke(width = strokePx),
                    )
                }
            }
        }

        val card: @Composable (Modifier) -> Unit = { cardModifier ->
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = coachmarkColors.container,
                contentColor = coachmarkColors.content,
                shadowElevation = 12.dp,
                border = BorderStroke(0.5.dp, coachmarkColors.outline),
                modifier = cardModifier
                    .widthIn(min = 276.dp, max = 356.dp)
                    .testTag("walkthrough_active_feature")
                    .accessibilityTraversalGroup()
                    .semantics { paneTitle = titleText },
            ) {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState())
                        .padding(OliveSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    val counter: @Composable () -> Unit = {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            itemVerticalAlignment = Alignment.CenterVertically,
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
                    }
                    if (!example) counter()
                    Text(
                        titleText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = coachmarkColors.content,
                    )
                    Text(
                        stringResource(step.bodyRes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = coachmarkColors.content,
                    )
                    if (example) counter()
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().semantics { isTraversalGroup = true },
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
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
        if (!example && containerSize.height > 0) {
            key(step.id) {
                card(Modifier.layout { measurable, constraints ->
                    val width = constraints.maxWidth
                    val height = constraints.maxHeight
                    val bottom = height - bottomClearancePx
                    val avoid = localAvoid ?: Rect(0f, bottom, width.toFloat(), bottom)
                    fun placement(cardWidth: Int, cardHeight: Int) = computeCoachmarkPlacement(
                        avoid, width.toFloat(), height.toFloat(), cardWidth.toFloat(), cardHeight.toFloat(),
                        safeTopPx, bottom, marginPx, gapPx, localTarget ?: avoid, exit, 72.dp.toPx(),
                    )
                    // Limit the scroll viewport before measuring, then place the actual card in root coordinates.
                    val room = placement(width, height).heightPx.toInt()
                    val child = measurable.measure(constraints.copy(
                        minWidth = 0, maxWidth = (width - 2 * marginPx).toInt().coerceAtLeast(0),
                        minHeight = 0, maxHeight = room,
                    ))
                    val position = placement(child.width, child.height)
                    layout(width, height) {
                        child.place(position.leftPx.roundToInt(), position.topPx.roundToInt())
                    }
                })
            }
        } else if (example && localAvoid != null && containerSize.height > 0) {
            // Constrain the card before measuring. Long translations scroll inside the free space.
            val below = step.targetId == "demo_chat_calls"
            val exitBottom = exit?.bottom ?: if (role == AccountRole.USER) {
                safeTopPx + with(density) { 72.dp.toPx() }
            } else 0f
            val call = step.targetId == "demo_call_controls"
            val headerBottom = if (call) 0f else registry?.bounds?.get("demo_chat_header")
                ?.bottom?.minus(containerRootTopLeft.y) ?: 0f
            val top = maxOf(safeTopPx, maxOf(headerBottom, exitBottom) + gapPx, if (below) localAvoid.bottom + gapPx else 0f)
            val end = if (below) containerSize.height - marginPx else localAvoid.top - gapPx
            val available = (end - top).coerceAtLeast(0f)
            // CallStage centers the name and timer when the avatar no longer fits.
            val height = if (call) with(density) {
                val stageTop = (OliveSpace.lg + 56.dp).toPx()
                val stage = localAvoid.top - stageTop
                val compact = stage < 130.dp.toPx() * fontScale + 140.dp.toPx()
                val words = (if (compact) 76.dp else 108.dp).toPx() * fontScale
                val avatar = when {
                    compact -> 0f
                    stage >= 130.dp.toPx() * fontScale + 238.dp.toPx() -> 238.dp.toPx()
                    stage >= 130.dp.toPx() * fontScale + 182.dp.toPx() -> 182.dp.toPx()
                    else -> 140.dp.toPx()
                }
                val nameTop = stageTop + (stage + avatar - words) / 2f
                (nameTop - gapPx - top).coerceAtLeast(48.dp.toPx()).coerceAtMost(available)
            } else available
            val bottom = (containerSize.height - top - height).coerceAtLeast(0f)
            key(step.id) {
                Box(
                    Modifier.fillMaxSize().padding(
                        start = OliveSpace.lg, end = OliveSpace.lg,
                        top = with(density) { top.toDp() }, bottom = with(density) { bottom.toDp() },
                    ),
                    contentAlignment = if (below || call) Alignment.TopCenter else Alignment.BottomCenter,
                ) {
                    card(Modifier)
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
                modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.chapter + OliveSpace.sm).testTag("walkthrough_start_tour"),
            ) {
                Icon(Icons.Outlined.PlayArrow, null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.walkthrough_start_tour), modifier = Modifier.padding(start = OliveSpace.sm))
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
