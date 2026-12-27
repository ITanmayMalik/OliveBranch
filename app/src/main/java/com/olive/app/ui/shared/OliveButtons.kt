package com.olive.app.ui.shared

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonElevation
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R

private val OliveButtonElevation: ButtonElevation
    @Composable get() = if (LocalOliveCover.current) ButtonDefaults.buttonElevation(
        defaultElevation = 4.dp, pressedElevation = 1.dp, focusedElevation = 4.dp, hoveredElevation = 6.dp,
    ) else ButtonDefaults.buttonElevation(
        defaultElevation = 5.dp, pressedElevation = 1.dp, focusedElevation = 5.dp, hoveredElevation = 7.dp, disabledElevation = 0.dp,
    )

private val OliveTonalElevation: ButtonElevation
    @Composable get() = if (LocalOliveCover.current) ButtonDefaults.filledTonalButtonElevation(
        defaultElevation = 2.dp, pressedElevation = 0.dp, focusedElevation = 2.dp, hoveredElevation = 4.dp,
    ) else ButtonDefaults.filledTonalButtonElevation(
        defaultElevation = 3.dp, pressedElevation = 0.dp, focusedElevation = 3.dp, hoveredElevation = 5.dp, disabledElevation = 0.dp,
    )

/** Lighter buttons are raised too, so nothing tappable lies flat on the page. */
private val OliveOutlinedElevationSteps: ButtonElevation?
    @Composable get() = if (LocalOliveCover.current) null else ButtonDefaults.buttonElevation(
        defaultElevation = 3.dp, pressedElevation = 0.dp, focusedElevation = 3.dp, hoveredElevation = 5.dp, disabledElevation = 0.dp,
    )

/** Lifts an icon button off the page and lets it sink while pressed. It fills its 48dp touch target. Covers stay as they are. */
@Composable
private fun Modifier.oliveLift(shape: Shape, enabled: Boolean, source: MutableInteractionSource): Modifier {
    if (LocalOliveCover.current) return this
    val pressed by source.collectIsPressedAsState()
    // The light upper edge is only needed where shadows cannot be seen.
    return defaultMinSize(minWidth = OliveSpace.control, minHeight = OliveSpace.control)
        .oliveLayer(OliveLevel.Group, shape, pressed || !enabled, rim = enabled && LocalOliveDark.current)
}

/** Label stays in place, unseen, so the button keeps its width while the spinner turns. */
@Composable
private fun OliveBusyContent(content: @Composable RowScope.() -> Unit) {
    val label = stringResource(R.string.ui_loading)
    Box(Modifier.semantics { stateDescription = label }, contentAlignment = Alignment.Center) {
        Row(
            Modifier.graphicsLayer { alpha = .01f }, horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically, content = content,
        )
        CircularProgressIndicator(Modifier.size(OliveSpace.xl), color = LocalContentColor.current, strokeWidth = 2.5.dp)
    }
}

/** A busy button keeps its own colours, so it does not look switched off. */
private fun ButtonColors.whileBusy(busy: Boolean): ButtonColors =
    if (busy) copy(disabledContainerColor = containerColor, disabledContentColor = contentColor) else this

/** Quiet outline of a switched off button, so it reads as resting rather than missing. */
@Composable
private fun oliveOffEdge(): BorderStroke? = if (LocalOliveCover.current) null else BorderStroke(1.dp, OliveHairline)

/** Filled buttons are plain solid colour. Only a disabled one needs an edge. */
@Composable
private fun oliveFilledEdge(enabled: Boolean): BorderStroke? = if (enabled) null else oliveOffEdge()

/** Solid green outline for the lighter buttons. */
@Composable
private fun oliveGreenEdge(enabled: Boolean): BorderStroke? =
    if (!enabled) oliveOffEdge() else if (LocalOliveCover.current) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = .62f))
    else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)

@Composable
private fun oliveTonalColors(): ButtonColors =
    if (LocalOliveCover.current) ButtonDefaults.filledTonalButtonColors()
    else ButtonDefaults.filledTonalButtonColors(contentColor = MaterialTheme.colorScheme.primary)

/** Dark label on a card-coloured fill, or the original colours inside a cover. */
@Composable
private fun oliveOutlinedColors(): ButtonColors =
    if (LocalOliveCover.current) ButtonDefaults.outlinedButtonColors()
    else ButtonDefaults.outlinedButtonColors(containerColor = ElevatedPaper, contentColor = MaterialTheme.colorScheme.onSurface)

/** Quiet outline. The label identifies the button, so the line can stay soft. */
@Composable
private fun oliveOutlinedBorder(enabled: Boolean): BorderStroke =
    if (enabled && LocalOliveCover.current) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = .8f))
    else if (enabled) BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    else ButtonDefaults.outlinedButtonBorder(false)

/** Fills the whole 48dp touch target unless the caller already chose a height. */
@Composable
private fun Modifier.oliveButtonSize(): Modifier =
    if (LocalOliveCover.current) this else defaultMinSize(minHeight = OliveSpace.control)

/**
 * Renders an elevated Olive button with themed press animations.
 *
 * @param onClick Runs when the user taps the button.
 * @param modifier Modifier that sizes and positions the button.
 * @param enabled Whether the button responds to input.
 * @param shape Corner shape of the button surface.
 * @param colors Container and content colors for each button state.
 * @param elevation Shadow depth for each button state.
 * @param border Outline drawn around the button, or null for none.
 * @param contentPadding Padding between the button edge and its content.
 * @param interactionSource Source that reports press and focus state for the press animation.
 * @param loading Shows a spinner in place of the label and ignores taps, without changing the button's size or colour.
 * @param content Content placed inside the button.
 */
@Composable
internal fun OliveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = OlivePill,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = OliveButtonElevation,
    border: BorderStroke? = oliveFilledEdge(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    loading: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    val live = enabled && !loading
    androidx.compose.material3.Button(
        onClick, modifier.olivePress(source, live).oliveButtonSize(), live, shape,
        colors.withOliveContrast(MaterialTheme.colorScheme).whileBusy(enabled && loading), elevation, border, contentPadding, source,
        if (loading) { { OliveBusyContent(content) } } else content,
    )
}

/**
 * Renders a filled tonal Olive button with themed press animations.
 *
 * @param onClick Runs when the user presses the control.
 * @param modifier Modifier that sizes and positions the control.
 * @param enabled Whether the control responds to presses.
 * @param shape Outline shape of the button surface.
 * @param colors Colors used for each interaction state.
 * @param elevation Shadow depth used for each button state.
 * @param border Stroke drawn around the button, or null for none.
 * @param contentPadding Padding between the button edge and its content slot.
 * @param interactionSource Source that reports press and focus state for the animation.
 * @param content Content drawn inside the button.
 */
@Composable
internal fun OliveFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = OlivePill,
    colors: ButtonColors = oliveTonalColors(),
    elevation: ButtonElevation? = OliveTonalElevation,
    border: BorderStroke? = oliveGreenEdge(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    loading: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    val live = enabled && !loading
    androidx.compose.material3.FilledTonalButton(
        onClick, modifier.olivePress(source, live).oliveButtonSize(), live, shape,
        colors.withOliveContrast(MaterialTheme.colorScheme).whileBusy(enabled && loading), elevation, border, contentPadding, source,
        if (loading) { { OliveBusyContent(content) } } else content,
    )
}

/**
 * Renders an outlined Olive button with themed press animations.
 *
 * @param onClick Runs when the user activates the button.
 * @param modifier Modifier that sizes and positions the button in its parent.
 * @param enabled Whether the button accepts presses.
 * @param shape Shape of the button surface.
 * @param colors Container and content colors in each state.
 * @param elevation Shadow and tonal depth in each state.
 * @param border Border drawn around the button edge, or null for none.
 * @param contentPadding Inset between the button edge and its content.
 * @param interactionSource Source of press and focus events driving the animation.
 * @param content Content shown inside the button.
 */
@Composable
internal fun OliveOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = OlivePill,
    colors: ButtonColors = oliveOutlinedColors(),
    elevation: ButtonElevation? = OliveOutlinedElevationSteps,
    border: BorderStroke? = oliveOutlinedBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.OutlinedButton(
        onClick, modifier.olivePress(source, enabled).oliveButtonSize(), enabled, shape, colors.withOliveContrast(MaterialTheme.colorScheme), elevation, border,
        contentPadding, source, content,
    )
}

/**
 * Renders a text-only Olive button with themed press animations.
 *
 * @param onClick Runs when the user taps the button.
 * @param modifier Modifier that sizes and positions the button.
 * @param enabled Whether the button responds to input.
 * @param shape Corner shape of the button surface.
 * @param colors Container and content colors for each button state.
 * @param elevation Shadow depth for each button state.
 * @param border Outline drawn around the button, or null for none.
 * @param contentPadding Padding between the button edge and its content.
 * @param interactionSource Source that reports press and focus state for the press animation.
 * @param content Content placed inside the button.
 */
@Composable
internal fun OliveTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = if (LocalOliveCover.current) OlivePill else MaterialTheme.shapes.medium,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.TextButton(
        onClick, modifier.olivePress(source, enabled).oliveButtonSize(), enabled, shape, colors.withOliveContrast(MaterialTheme.colorScheme), elevation, border,
        contentPadding, source, content,
    )
}

/**
 * Renders a red button for destructive actions. Callers still confirm before anything is removed.
 *
 * @param onClick Runs when the user taps the button.
 * @param modifier Modifier that sizes and positions the button.
 * @param enabled Whether the button responds to input.
 * @param content Content placed inside the button.
 */
@Composable
internal fun OliveDestructiveButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) = OliveFilledTonalButton(
    onClick, modifier, enabled,
    colors = ButtonDefaults.filledTonalButtonColors(
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ),
    border = if (enabled) BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = .6f)) else null,
    content = content,
)

/**
 * Renders a standard icon button with themed press animations.
 *
 * @param onClick Runs when the user presses the control.
 * @param modifier Modifier that sizes and positions the control.
 * @param enabled Whether the control responds to presses.
 * @param shape Outline shape of the button surface.
 * @param colors Colors used for each interaction state.
 * @param interactionSource Source that reports press and focus state for the animation.
 * @param content Content drawn inside the button.
 */
@Composable
internal fun OliveIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.standardShape,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.IconButton(
        onClick, modifier.olivePress(source, enabled, depth = .08f), enabled,
        shape = shape, colors = colors.withOliveContrast(MaterialTheme.colorScheme), interactionSource = source, content = content,
    )
}

/**
 * Renders a filled icon button with themed press animations.
 *
 * @param onClick Runs when the user activates the button.
 * @param modifier Modifier that sizes and positions the button in its parent.
 * @param enabled Whether the button accepts presses.
 * @param shape Shape of the button surface.
 * @param colors Container and content colors in each state.
 * @param interactionSource Source of press and focus events driving the animation.
 * @param content Content shown inside the button.
 */
@Composable
internal fun OliveFilledIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.filledShape,
    colors: IconButtonColors = IconButtonDefaults.filledIconButtonColors(),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.FilledIconButton(
        onClick, modifier.olivePress(source, enabled, depth = .08f).oliveLift(shape, enabled, source), enabled,
        shape = shape, colors = colors.withOliveContrast(MaterialTheme.colorScheme), interactionSource = source, content = content,
    )
}

/**
 * Renders a filled tonal icon button with themed press animations.
 *
 * @param onClick Runs when the user taps the button.
 * @param modifier Modifier that sizes and positions the button.
 * @param enabled Whether the button responds to input.
 * @param shape Corner shape of the button surface.
 * @param colors Container and content colors for each button state.
 * @param interactionSource Source that reports press and focus state for the press animation.
 * @param content Content placed inside the button.
 */
@Composable
internal fun OliveFilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.filledShape,
    colors: IconButtonColors = if (LocalOliveCover.current) IconButtonDefaults.filledTonalIconButtonColors()
    else IconButtonDefaults.filledTonalIconButtonColors(containerColor = ElevatedPaper, contentColor = MaterialTheme.colorScheme.onSurface),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.FilledTonalIconButton(
        onClick, modifier.olivePress(source, enabled, depth = .08f).oliveLift(shape, enabled, source), enabled,
        shape = shape, colors = colors.withOliveContrast(MaterialTheme.colorScheme), interactionSource = source, content = content,
    )
}

/**
 * Renders an outlined icon button with themed press animations.
 *
 * @param onClick Runs when the user presses the control.
 * @param modifier Modifier that sizes and positions the control.
 * @param enabled Whether the control responds to presses.
 * @param shape Outline shape of the button surface.
 * @param colors Colors used for each interaction state.
 * @param border Stroke drawn around the button, or null for none.
 * @param interactionSource Source that reports press and focus state for the animation.
 * @param content Content drawn inside the button.
 */
@Composable
internal fun OliveOutlinedIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = IconButtonDefaults.outlinedShape,
    colors: IconButtonColors = IconButtonDefaults.outlinedIconButtonColors(),
    border: BorderStroke? = IconButtonDefaults.outlinedIconButtonBorder(enabled),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.OutlinedIconButton(
        onClick, modifier.olivePress(source, enabled, depth = .08f).oliveLift(shape, enabled, source), enabled,
        shape = shape, colors = colors.withOliveContrast(MaterialTheme.colorScheme), border = border, interactionSource = source, content = content,
    )
}

/**
 * Renders a floating action button with themed press animations.
 *
 * @param onClick Runs when the user activates the button.
 * @param modifier Modifier that sizes and positions the button in its parent.
 * @param shape Shape of the button surface.
 * @param containerColor The background color of the component.
 * @param contentColor Color for text and icons in the button content.
 * @param elevation Shadow and tonal depth in each state.
 * @param interactionSource Source of press and focus events driving the animation.
 * @param content Content shown inside the button.
 */
@Composable
internal fun OliveFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = if (LocalOliveCover.current) OlivePill else MaterialTheme.shapes.medium,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = contentColorFor(containerColor),
    elevation: FloatingActionButtonElevation =
        FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.FloatingActionButton(
        onClick, modifier.olivePress(source, depth = .06f), shape, containerColor, readableOliveContent(containerColor, contentColor),
        elevation, source, content,
    )
}

/**
 * Renders a small floating action button with themed press animations.
 *
 * @param onClick Runs when the user taps the button.
 * @param modifier Modifier that sizes and positions the button.
 * @param shape Corner shape of the button surface.
 * @param containerColor The background color of the component.
 * @param contentColor Color applied to text and icons inside the button.
 * @param elevation Shadow depth for each button state.
 * @param interactionSource Source that reports press and focus state for the press animation.
 * @param content Content placed inside the button.
 */
@Composable
internal fun OliveSmallFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = if (LocalOliveCover.current) OlivePill else MaterialTheme.shapes.medium,
    containerColor: Color = FloatingActionButtonDefaults.containerColor,
    contentColor: Color = contentColorFor(containerColor),
    elevation: FloatingActionButtonElevation =
        FloatingActionButtonDefaults.elevation(defaultElevation = 3.dp, pressedElevation = 1.dp),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    androidx.compose.material3.SmallFloatingActionButton(
        onClick, modifier.olivePress(source, depth = .06f), shape, containerColor, readableOliveContent(containerColor, contentColor),
        elevation, source, content,
    )
}

internal enum class SkeletonLayout {
    Conversation, ChatList, TicketList, Contacts, Documents, Notes, Checklist, SharedPlans,
    History, Accounts, StaffWorkload, DashboardCounts, EmergencyAlerts, HotlineDirectory,
    SupportAssignment, NearbySupport, Directions, NewsFeed, NewsArticle, FitnessSummary,
    FitnessActivity, FitnessVitals, FitnessNutrition, FoodResults, Form, Action, Image, Video,
    DocumentPage, TextDocument,
}

/**
 * Draws the shape of the incoming content without showing sample data or controls.
 *
 * @param modifier Modifier applied to the placeholder shape.
 */
@Composable
internal fun LoadingSkeleton(
    layout: SkeletonLayout,
    modifier: Modifier = Modifier.fillMaxWidth(),
    rows: Int = 2,
) {
    val label = stringResource(R.string.ui_loading)
    Column(
        modifier.testTag("loading_skeleton").semantics { contentDescription = label }.skeletonPulse(),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        when (layout) {
            SkeletonLayout.Conversation -> repeat(rows) { index ->
                Box(Modifier.fillMaxWidth()) {
                    val bubble = Modifier.fillMaxWidth(if (index % 2 == 0) .64f else .46f)
                        .align(if (index % 2 == 0) Alignment.CenterStart else Alignment.CenterEnd)
                    SkeletonCard(bubble) { SkeletonLines(.84f, .57f) }
                }
            }
            SkeletonLayout.ChatList, SkeletonLayout.TicketList, SkeletonLayout.Contacts -> repeat(rows) {
                SkeletonCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                        val contact = layout == SkeletonLayout.Contacts
                        SkeletonBlock(Modifier.size(if (contact) 24.dp else 40.dp),
                            if (layout == SkeletonLayout.ChatList) CircleShape else MaterialTheme.shapes.small)
                        SkeletonLines(.58f, .78f, modifier = Modifier.weight(1f))
                        if (!contact) SkeletonBlock(Modifier.width(28.dp).height(10.dp))
                    }
                }
            }
            SkeletonLayout.Documents -> repeat(rows) {
                SkeletonCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                        SkeletonBlock(Modifier.width(34.dp).height(44.dp))
                        SkeletonLines(.68f, .42f, modifier = Modifier.weight(1f))
                        SkeletonBlock(Modifier.size(24.dp), CircleShape)
                    }
                }
            }
            SkeletonLayout.Notes -> repeat(rows) {
                SkeletonCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        SkeletonBlock(Modifier.width(46.dp).height(10.dp))
                        SkeletonBlock(Modifier.size(16.dp))
                    }
                    SkeletonLines(.52f, .91f, .70f)
                }
            }
            SkeletonLayout.Checklist -> SkeletonCard {
                SkeletonLines(.40f, height = 14.dp)
                SkeletonBlock(Modifier.fillMaxWidth().height(8.dp), CircleShape)
                repeat(3) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                        SkeletonBlock(Modifier.size(19.dp))
                        SkeletonLines(.75f, height = 10.dp)
                    }
                }
            }
            SkeletonLayout.SharedPlans -> repeat(rows) {
                SkeletonCard {
                    SkeletonLines(.52f, .76f)
                    SkeletonBlock(Modifier.width(100.dp).height(27.dp), CircleShape)
                }
            }
            SkeletonLayout.History -> repeat(rows) { index ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    ) {
                        SkeletonBlock(Modifier.size(12.dp), CircleShape)
                        if (index < rows - 1) SkeletonBlock(Modifier.width(2.dp).height(37.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                        SkeletonLines(.29f, height = 9.dp)
                        SkeletonLines(.66f, .84f)
                    }
                }
            }
            SkeletonLayout.Accounts, SkeletonLayout.StaffWorkload -> repeat(rows) {
                SkeletonCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                        SkeletonBlock(Modifier.size(32.dp), CircleShape)
                        SkeletonLines(.55f, .73f, modifier = Modifier.weight(1f))
                        SkeletonBlock(Modifier.width(47.dp).height(19.dp), CircleShape)
                    }
                    if (layout == SkeletonLayout.StaffWorkload) MetricRow(2)
                }
            }
            SkeletonLayout.DashboardCounts -> {
                repeat(2) { MetricRow(2, compact = true) }
                MetricRow(2)
            }
            SkeletonLayout.EmergencyAlerts -> repeat(rows) {
                SkeletonCard {
                    SkeletonLines(.52f, .45f)
                    SkeletonActions(2)
                    SkeletonBlock(Modifier.align(Alignment.End).width(88.dp).height(28.dp), CircleShape)
                }
            }
            SkeletonLayout.HotlineDirectory -> repeat(rows) {
                SkeletonCard {
                    SkeletonLines(.66f, .94f)
                    SkeletonBlock(Modifier.width(92.dp).height(22.dp), CircleShape)
                    SkeletonActions(2)
                }
            }
            SkeletonLayout.SupportAssignment -> SkeletonCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                    SkeletonBlock(Modifier.size(46.dp), CircleShape)
                    SkeletonLines(.75f, .53f, modifier = Modifier.weight(1f))
                }
            }
            SkeletonLayout.NearbySupport -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                SkeletonBlock(Modifier.size(14.dp), CircleShape)
                SkeletonBlock(Modifier.width(112.dp).height(24.dp), CircleShape)
            }
            SkeletonLayout.Directions -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                val foreground = LocalContentColor.current.copy(alpha = .32f)
                SkeletonBlock(Modifier.size(28.dp), CircleShape, foreground)
                SkeletonBlock(Modifier.fillMaxWidth(.62f).height(14.dp), color = foreground)
            }
            SkeletonLayout.NewsFeed, SkeletonLayout.NewsArticle -> repeat(rows) {
                SkeletonCard {
                    val article = layout == SkeletonLayout.NewsArticle
                    if (!article) SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(2.1f))
                    SkeletonLines(.24f, height = 9.dp)
                    SkeletonLines(.89f, .70f, height = 17.dp)
                    if (article) {
                        SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(2.1f))
                        SkeletonLines(.96f, .85f, .68f)
                    } else SkeletonLines(.92f, .65f)
                }
            }
            SkeletonLayout.FitnessSummary -> {
                SkeletonCard {
                    SkeletonLines(.42f, height = 14.dp)
                    MetricRow(3)
                }
                SkeletonCard {
                    SkeletonLines(.30f, height = 20.dp)
                    SkeletonBlock(Modifier.fillMaxWidth().height(8.dp), CircleShape)
                    MetricRow(3)
                }
            }
            SkeletonLayout.FitnessActivity -> {
                MetricRow(2)
                FitnessChartPlaceholder()
            }
            SkeletonLayout.FitnessVitals -> {
                SkeletonCard {
                    SkeletonLines(.48f, height = 15.dp)
                    Box(Modifier.fillMaxWidth().height(94.dp)) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly) {
                            repeat(4) { SkeletonBlock(Modifier.fillMaxWidth().height(1.dp)) }
                        }
                    }
                    SkeletonLines(.35f, height = 8.dp)
                }
                MetricRow(2)
            }
            SkeletonLayout.FitnessNutrition -> {
                SkeletonCard {
                    SkeletonBlock(Modifier.fillMaxWidth().height(8.dp), CircleShape)
                    MetricRow(3)
                }
                SkeletonCard {
                    SkeletonLines(.26f, height = 14.dp)
                    FoodResultPlaceholder()
                }
            }
            SkeletonLayout.FoodResults -> repeat(rows) { SkeletonCard { FoodResultPlaceholder() } }
            SkeletonLayout.Form -> repeat(rows) {
                SkeletonLines(.28f, height = 10.dp)
                SkeletonBlock(Modifier.fillMaxWidth().height(44.dp))
            }
            SkeletonLayout.Action -> LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                trackColor = OliveProgressTrack,
            )
            SkeletonLayout.Image, SkeletonLayout.Video -> {
                val image = layout == SkeletonLayout.Image
                SkeletonBlock(Modifier.fillMaxWidth().aspectRatio(if (image) 1.25f else 16f / 9f))
                if (!image) SkeletonBlock(Modifier.fillMaxWidth().height(6.dp), CircleShape)
            }
            SkeletonLayout.DocumentPage -> SkeletonCard(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 270.dp)
                    .heightIn(max = 360.dp).fillMaxWidth().aspectRatio(.72f),
            ) {
                SkeletonLines(.70f, height = 15.dp)
                Spacer(Modifier.height(OliveSpace.sm))
                repeat(3) { SkeletonLines(.94f, .87f, .61f) }
            }
            SkeletonLayout.TextDocument -> SkeletonCard {
                repeat(rows) { SkeletonLines(.97f, .86f, .78f, .59f) }
            }
        }
    }
}

/** Fades placeholders slowly while loading, and keeps them still when the system turns animation off. */
@Composable
private fun Modifier.skeletonPulse(): Modifier {
    val context = LocalContext.current
    if (!remember(context) { isMotionEnabled(context) }) return this
    val pulse = rememberInfiniteTransition(label = "Olive skeleton").animateFloat(
        initialValue = 1f, targetValue = .6f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "Olive skeleton alpha",
    )
    return graphicsLayer { alpha = pulse.value }
}

/**
 * Renders the skeleton card composable.
 *
 * @param modifier Modifier applied to the card.
 * @param content Content drawn inside the card.
 */
@Composable
private fun SkeletonCard(
    modifier: Modifier = Modifier.fillMaxWidth(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm), content = content)
    }
}

/**
 * Draws stacked loading placeholders with the requested relative widths.
 *
 * @param widths Relative widths of the placeholder lines.
 * @param modifier Modifier applied to the placeholder column.
 * @param height Height of each placeholder line, in layout units.
 */
@Composable
private fun SkeletonLines(
    vararg widths: Float,
    modifier: Modifier = Modifier,
    height: Dp = 11.dp,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        widths.forEach { width -> SkeletonBlock(Modifier.fillMaxWidth(width).height(height)) }
    }
}

/**
 * Renders the metric row composable.
 *
 * @param compact Whether the row uses the compact phone layout.
 */
@Composable
private fun MetricRow(columns: Int, compact: Boolean = false) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        repeat(columns) {
            SkeletonCard(Modifier.weight(1f)) {
                if (compact) Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    SkeletonBlock(Modifier.size(width = 30.dp, height = 20.dp))
                    SkeletonLines(.85f, modifier = Modifier.weight(1f), height = 9.dp)
                } else {
                    SkeletonLines(.52f, height = 20.dp)
                    SkeletonLines(.87f, height = 9.dp)
                }
            }
        }
    }
}

/**
 * Draws a row of placeholders for actions while their content loads.
 */
@Composable
private fun SkeletonActions(count: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        repeat(count) { SkeletonBlock(Modifier.weight(1f).height(32.dp), CircleShape) }
    }
}

/**
 * Reserves space for a food search result while it loads.
 */
@Composable
private fun FoodResultPlaceholder() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        SkeletonLines(.72f, .46f, modifier = Modifier.weight(1f))
        SkeletonBlock(Modifier.width(37.dp).height(16.dp))
        SkeletonBlock(Modifier.size(27.dp), CircleShape)
    }
}

/**
 * Reserves space for a chart and its labels while fitness data loads.
 */
@Composable
private fun FitnessChartPlaceholder() {
    SkeletonCard {
        SkeletonLines(.40f, height = 15.dp)
        Row(
            Modifier.fillMaxWidth().height(88.dp),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalAlignment = Alignment.Bottom,
        ) {
            repeat(7) { SkeletonBlock(Modifier.weight(1f).fillMaxHeight(.54f)) }
        }
    }
}

/**
 * Draws a loading placeholder with the supplied size, shape, and color.
 *
 * @param modifier Modifier applied to the placeholder.
 */
@Composable
internal fun SkeletonBlock(
    modifier: Modifier,
    shape: Shape = MaterialTheme.shapes.small,
    color: Color = OliveProgressTrack,
) {
    Spacer(modifier.background(color, shape))
}

/**
 * Uses the app's existing polite live-region pattern for an in progress secure file open.
 *
 * @param modifier Modifier applied to the live region.
 */
@Composable
internal fun SecureFileOpeningIndicator(modifier: Modifier = Modifier) {
    Row(
        modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(OliveSpace.xl), strokeWidth = 2.dp)
        Text(stringResource(R.string.documents_opening_securely), style = MaterialTheme.typography.labelLarge)
    }
}
