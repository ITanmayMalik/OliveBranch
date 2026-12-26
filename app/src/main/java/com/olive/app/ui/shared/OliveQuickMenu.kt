// Round menu button at the bottom start and the pop-up menu it opens, shared across all four roles.
package com.olive.app.ui.shared

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.MutableTransitionState
import com.olive.app.ui.shared.LocalizedIcon as Icon

internal data class OliveQuickMenuItem(
    val labelRes: Int,
    val icon: ImageVector,
    val testTag: String,
    val tint: Color,
    val emergency: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Size of the '+' button. */
private val ToggleSize = 56.dp

/** Delay between one menu row appearing and the next. */
private const val RowStaggerMillis = 45

/** Space the '+' button adds under itself, above the caller's offset. */
private val ToggleLift = 4.dp

/**
 * Renders the circular '+' trigger and its ultra-round pop-up menu card.
 * Item rows are composed only while [expanded] is true so closed overlays never duplicate tags.
 * Both sit at the bottom start. Quick Exit keeps the bottom end.
 *
 * @param bottomOffset Space above the navigation bar, less the 4dp the button adds itself.
 * @param topClearance Space the open menu leaves at the top for a control that floats there.
 * @param menuClearance Space the open menu leaves above [bottomOffset] for the menu button.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun BoxScope.OliveQuickMenuOverlay(
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    toggleTag: String,
    listTag: String,
    items: List<OliveQuickMenuItem>,
    bottomOffset: Dp = 8.dp,
    menuClearance: Dp = 72.dp,
    topClearance: Dp = 0.dp,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val dark = LocalOliveDark.current
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val menuTitle = stringResource(R.string.support_menu)
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        animationSpec = if (motion) tween(200, easing = FastOutSlowInEasing) else snap(),
        label = "quick menu toggle rotation",
    )
    // Registered on opening, so Back closes the menu before any page that was opened after this overlay.
    if (expanded) BackHandler { onExpanded(false) }
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val firstItemFocus = remember { FocusRequester() }
    LaunchedEffect(expanded) {
        if (expanded) {
            withFrameNanos { }
            firstItemFocus.requestFocusSafely()
        }
    }
    AnimatedVisibility(
        visible = expanded,
        enter = if (motion) fadeIn(tween(150)) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(120)) else ExitTransition.None,
    ) {
        val dismissSource = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = if (dark) .58f else .24f))
                .clickable(interactionSource = dismissSource, indication = null) { onExpanded(false) }
                .clearAndSetSemantics {},
        )
    }
    AnimatedVisibility(
        visible = expanded,
        modifier = Modifier.align(Alignment.BottomStart)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(end = OliveSpace.lg, start = OliveSpace.lg, top = topClearance, bottom = bottomOffset + menuClearance)
            .widthIn(min = 248.dp, max = 328.dp)
            .semantics { paneTitle = menuTitle }
            .walkthroughTarget(listTag)
            .testTag(listTag)
            .accessibilityTraversal(AccessibilityTraversalOrder.OverlayContent),
        // The card animates itself below, so it can grow out of the button and shrink back into it.
        enter = EnterTransition.None,
        exit = ExitTransition.None,
    ) {
        // Opening, the card stretches as its rows stack on. Closing, it shrinks back into the button.
        val closing = transition.targetState == EnterExitState.PostExit
        val grow by transition.animateFloat(
            transitionSpec = {
                if (!motion) snap()
                else tween(if (targetState == EnterExitState.Visible) 280 else 220, easing = FastOutSlowInEasing)
            },
            label = "quick menu grow",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        val cardShape = oliveCorners(32.dp)
        Surface(
            // Closing rows leave the accessibility tree at once, even while the exit animation finishes.
            modifier = Modifier
                .graphicsLayer {
                    if (size.width <= 0f || size.height <= 0f) return@graphicsLayer
                    // The pivot is the centre of the menu button, which sits below the start corner of the card.
                    val inset = ToggleSize.toPx() / 2f / size.width
                    val drop = (menuClearance - ToggleSize / 2 - ToggleLift).toPx()
                    transformOrigin = TransformOrigin(if (ltr) inset else 1f - inset, 1f + drop / size.height)
                    val scale = if (closing) .08f + .92f * grow else 1f
                    scaleX = scale
                    scaleY = scale
                    alpha = (grow * 2.5f).coerceIn(0f, 1f)
                }
                .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
            shape = cardShape,
            color = ElevatedPaper,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                items.forEachIndexed { index, item ->
                    // The row nearest the button lands first and the others stack on top of it.
                    val wait = (items.lastIndex - index) * RowStaggerMillis
                    val shown = remember { MutableTransitionState(!motion).apply { targetState = true } }
                    AnimatedVisibility(
                        visibleState = shown,
                        enter = if (!motion) EnterTransition.None else
                            expandVertically(tween(200, wait, FastOutSlowInEasing), expandFrom = Alignment.Top) +
                                fadeIn(tween(160, wait)) +
                                slideInVertically(tween(200, wait, FastOutSlowInEasing)) { it / 3 },
                        exit = ExitTransition.None,
                    ) {
                        Box(Modifier.padding(top = if (index == 0) 0.dp else 8.dp)) {
                            OliveQuickMenuRow(
                                item, if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier,
                            ) {
                                onExpanded(false)
                                item.onClick()
                            }
                        }
                    }
                }
            }
        }
    }
    val toggleLabel = stringResource(if (expanded) R.string.support_close_menu else R.string.support_open_menu)
    val toggleState = stringResource(if (expanded) R.string.support_expanded else R.string.support_collapsed)
    // The button would rise with the keyboard and sit on top of Send, so it steps aside while typing.
    if (!typing || expanded) FloatingActionButton(
        onClick = { onExpanded(!expanded) },
        shape = CircleShape,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        // Flat, like the rest of the Expressive look: no shadow on the trigger either.
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
        ),
        modifier = Modifier.align(Alignment.BottomStart)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = OliveSpace.lg, bottom = bottomOffset + ToggleLift)
            .size(ToggleSize)
            .walkthroughTarget(toggleTag)
            .testTag(toggleTag)
            .accessibilityTraversal(AccessibilityTraversalOrder.PersistentActions)
            .semantics {
                contentDescription = toggleLabel
                stateDescription = toggleState
            },
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(30.dp).rotate(rotation))
    }
}

@Composable
private fun OliveQuickMenuRow(item: OliveQuickMenuItem, modifier: Modifier = Modifier, onActivate: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // Each row is a colour block of its feature's family, with the matching playful shape behind its icon.
    val family = if (item.emergency) OliveTint.Rose else oliveTintOf(item.tint) ?: OliveTint.Lilac
    val shape = if (item.emergency) OliveShapes.Burst else oliveShapeOf(item.tint)
    val container = if (item.enabled) family.soft else ElevatedPaper
    val content = when {
        !item.enabled -> scheme.onSurfaceVariant
        else -> scheme.onSurface
    }
    Surface(
        onClick = onActivate,
        enabled = item.enabled,
        shape = oliveCorners(24.dp),
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth().walkthroughTarget(item.testTag).testTag(item.testTag),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveShapeIcon(item.icon, family, shape, size = 44.dp, solid = item.enabled)
            Text(
                stringResource(item.labelRes),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.emergency) FontWeight.SemiBold else FontWeight.Medium,
                color = content,
            )
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                null,
                Modifier.size(20.dp),
                tint = content,
            )
        }
    }
}
