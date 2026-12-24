// Round menu button at the bottom start and the pop-up menu it opens, shared across all four roles.
package com.olive.app.ui.shared

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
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

/**
 * Renders the circular '+' trigger and its ultra-round pop-up menu card.
 * Item rows are composed only while [expanded] is true so closed overlays never duplicate tags.
 * Both sit at the bottom start, because the bottom end belongs to Quick Exit.
 *
 * @param bottomOffset Space above the navigation bar, less the 4dp the button adds itself.
 * @param menuClearance Space the open menu leaves above [bottomOffset] for the corner buttons.
 */
@Composable
internal fun BoxScope.OliveQuickMenuOverlay(
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    toggleTag: String,
    listTag: String,
    items: List<OliveQuickMenuItem>,
    bottomOffset: Dp = 8.dp,
    menuClearance: Dp = 72.dp,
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
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(end = OliveSpace.lg, start = OliveSpace.lg, bottom = bottomOffset + menuClearance)
            .widthIn(min = 248.dp, max = 328.dp)
            .semantics { paneTitle = menuTitle }
            .walkthroughTarget(listTag)
            .testTag(listTag)
            .accessibilityTraversal(AccessibilityTraversalOrder.OverlayContent),
        enter = if (motion) fadeIn(tween(160)) + scaleIn(
            tween(210, easing = FastOutSlowInEasing),
            initialScale = .88f,
            transformOrigin = TransformOrigin(if (ltr) 0f else 1f, 1f),
        ) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(110)) + scaleOut(
            tween(120),
            targetScale = .92f,
            transformOrigin = TransformOrigin(if (ltr) 0f else 1f, 1f),
        ) else ExitTransition.None,
    ) {
        val cardShape = oliveCorners(30.dp)
        Surface(
            // Closing rows leave the accessibility tree at once, even while the exit animation finishes.
            modifier = Modifier.oliveLayer(OliveLevel.Floating, cardShape)
                .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
            shape = cardShape,
            color = RaisedPaper,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items.forEachIndexed { index, item ->
                    OliveQuickMenuRow(item, if (index == 0) Modifier.focusRequester(firstItemFocus) else Modifier) {
                        onExpanded(false)
                        item.onClick()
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
        elevation = FloatingActionButtonDefaults.elevation(
            defaultElevation = 10.dp,
            pressedElevation = 4.dp,
            focusedElevation = 10.dp,
            hoveredElevation = 12.dp,
        ),
        modifier = Modifier.align(Alignment.BottomStart)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(start = OliveSpace.lg, bottom = bottomOffset + 4.dp)
            .size(56.dp)
            .oliveGloss(CircleShape)
            .border(1.5.dp, OliveDepth.mint.copy(alpha = .6f), CircleShape)
            .walkthroughTarget(toggleTag)
            .testTag(toggleTag)
            .accessibilityTraversal(AccessibilityTraversalOrder.PersistentActions)
            .semantics {
                contentDescription = toggleLabel
                stateDescription = toggleState
            },
    ) {
        Icon(Icons.Outlined.Add, null, Modifier.size(26.dp).rotate(rotation))
    }
}

@Composable
private fun OliveQuickMenuRow(item: OliveQuickMenuItem, modifier: Modifier = Modifier, onActivate: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalOliveDark.current
    val container = when {
        item.emergency -> scheme.errorContainer
        else -> oliveTintWash(item.tint, RaisedPaper, if (dark) .15f else .07f)
    }
    val content = when {
        !item.enabled -> scheme.onSurfaceVariant
        item.emergency -> scheme.onErrorContainer
        else -> scheme.onSurface
    }
    val badgeTint = when {
        !item.enabled -> scheme.onSurfaceVariant
        item.emergency -> scheme.error
        else -> item.tint
    }
    Surface(
        onClick = onActivate,
        enabled = item.enabled,
        shape = OlivePill,
        color = container,
        contentColor = content,
        modifier = modifier.fillMaxWidth().walkthroughTarget(item.testTag).testTag(item.testTag),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 50.dp)
                .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(item.icon, badgeTint, 36.dp, filled = true)
            Text(
                stringResource(item.labelRes),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (item.emergency) FontWeight.SemiBold else FontWeight.Medium,
                color = content,
            )
            Box(
                Modifier.size(26.dp).clip(CircleShape)
                    .background(if (item.emergency) content.copy(alpha = .12f) else scheme.surfaceContainerHighest.copy(alpha = .65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                    null,
                    Modifier.size(16.dp),
                    tint = if (item.emergency) content else scheme.onSurfaceVariant,
                )
            }
        }
    }
}
