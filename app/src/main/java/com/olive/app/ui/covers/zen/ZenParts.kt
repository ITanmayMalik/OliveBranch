// Small building blocks shared by the Zen pages.
package com.olive.app.ui.covers.zen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

/** Scrolling page that keeps lines readable on wide screens. */
@Composable
internal fun ZenPage(
    tag: String,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 640.dp).fillMaxSize().testTag(tag).oliveScrollbar(scroll).verticalScroll(scroll)
                .padding(horizontal = OliveSpace.lg).padding(top = OliveSpace.sm, bottom = OliveSpace.xxl),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.section),
            content = content,
        )
    }
}

/** Heading of a part of a page. */
@Composable
internal fun ZenHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
    )
}

/**
 * Lets a part of a page float up into place once, when the page opens. It is there at once when motion is off.
 *
 * @param order Position on the page. Later parts follow a moment after the ones above.
 */
@Composable
internal fun Modifier.zenArrive(order: Int = 0): Modifier {
    val context = LocalContext.current
    val progress = remember { Animatable(if (isMotionEnabled(context)) 0f else 1f) }
    LaunchedEffect(progress) {
        if (progress.value < 1f) progress.animateTo(1f, tween(450, order.coerceAtMost(6) * 50, OliveArrive))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18.dp.toPx()
    }
}

/**
 * Makes a card or tile tappable. It gives a little under the finger and springs back.
 *
 * @param shape Outline of the card. The touch highlight and everything inside are cut to it.
 */
@Composable
internal fun Modifier.zenTap(
    enabled: Boolean,
    shape: Shape = ZenPetal,
    role: Role = Role.Button,
    onClick: () -> Unit,
): Modifier {
    val source = remember { MutableInteractionSource() }
    return olivePress(source, enabled).clip(shape)
        .clickable(source, LocalIndication.current, enabled = enabled, role = role, onClick = onClick)
}

/** Wide soft shadow under a raised card. Dark pages use a lighter fill instead. */
@Composable
internal fun Modifier.zenLift(shape: Shape = ZenPetal, height: Dp = 10.dp): Modifier =
    if (LocalOliveDark.current) this
    else shadow(height, shape, clip = false, ambientColor = ZenColor.grape.copy(alpha = .30f), spotColor = ZenColor.grape.copy(alpha = .30f))

/** Large raised card with its content in a column. */
@Composable
internal fun ZenCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    padding: Dp = OliveSpace.xl,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().zenLift().clip(ZenPetal).background(color).padding(padding),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        content = content,
    )
}

/**
 * Tappable card filled with a drawn scene, with white words along its lower edge.
 *
 * @param detail Short line under the title, such as the length, or null for none.
 * @param modifier Sizes the card. Give it a width when it stands in a sideways shelf.
 * @param minHeight Height before enlarged text makes the card grow.
 */
@Composable
internal fun ZenSceneCard(
    scene: ZenScene,
    title: String,
    detail: String?,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    minHeight: Dp = 180.dp,
) {
    val still = remember { mutableFloatStateOf(8f) }
    Box(
        modifier.zenLift().zenTap(enabled, onClick = onClick).testTag(tag),
        contentAlignment = Alignment.BottomStart,
    ) {
        ZenScenePicture(scene, still, Modifier.matchParentSize())
        ZenScrim(Modifier.matchParentSize())
        Column(
            Modifier.heightIn(min = minHeight).padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White)
            if (detail != null) Text(detail, style = MaterialTheme.typography.labelLarge, color = ZenColor.petal)
        }
    }
}

/** Main raised button of a page. Use one per page. */
@Composable
internal fun ZenButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
) = OliveButton(
    onClick, modifier.heightIn(min = 56.dp), enabled, ZenPill, colors,
    contentPadding = PaddingValues(horizontal = OliveSpace.xxl, vertical = OliveSpace.md),
) { ZenButtonLabel(text, icon) }

/** Quieter button that stands beside or under the main one. */
@Composable
internal fun ZenSoftButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) = OliveFilledTonalButton(
    onClick, modifier.heightIn(min = 48.dp), enabled, ZenPill,
    contentPadding = PaddingValues(horizontal = OliveSpace.xl, vertical = OliveSpace.md),
) { ZenButtonLabel(text, icon) }

@Composable
private fun ZenButtonLabel(text: String, icon: ImageVector?) {
    if (icon != null) {
        Icon(icon, null, Modifier.size(24.dp))
        Spacer(Modifier.width(OliveSpace.sm))
    }
    Text(text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
}

/**
 * Pill that is one choice of a group. Put the group in a row with `selectableGroup()`.
 * The colour glides over when the choice changes.
 *
 * @param role Use [Role.Tab] when the choice changes the page.
 */
@Composable
internal fun ZenChip(
    text: String,
    selected: Boolean,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    role: Role = Role.RadioButton,
) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) colors.primary else colors.surfaceContainer, tween(220), label = "Zen chip")
    val ink = if (selected) colors.onPrimary else colors.onSurface
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.olivePress(source, enabled).clip(ZenPill).background(fill)
            .border(1.dp, if (selected) Color.Transparent else colors.outlineVariant, ZenPill)
            .selectable(selected, source, LocalIndication.current, enabled, role, onClick)
            .testTag(tag).heightIn(min = 48.dp).widthIn(min = 64.dp)
            .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), tint = ink)
        Text(text, style = MaterialTheme.typography.titleMedium, color = ink)
    }
}

/** Round badge with an icon in the colour of [hue]. */
@Composable
internal fun ZenBadge(icon: ImageVector, hue: ZenHue, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val dark = LocalOliveDark.current
    Box(modifier.size(size).clip(CircleShape).background(hue.soft(dark)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * .54f), tint = hue.accent(dark))
    }
}

/** Lets the person pick one short option. The options wrap when text is enlarged. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> ZenChoices(
    title: String,
    options: List<T>,
    selected: T,
    enabled: Boolean,
    label: @Composable (T) -> String,
    tag: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        ZenHeading(title)
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            options.forEach { option ->
                ZenChip(label(option), option == selected, tag(option), enabled, { onSelect(option) })
            }
        }
    }
}

/** Icon and colour that stand for a practice everywhere in the app. */
internal val ZenPractice.icon: ImageVector
    get() = when (this) {
        is ZenPractice.Breathe -> Icons.Outlined.Air
        is ZenPractice.Timer -> Icons.Outlined.Timer
        is ZenPractice.Guide -> Icons.Outlined.SelfImprovement
        ZenPractice.Grounding -> Icons.Outlined.Spa
        ZenPractice.WindDown -> Icons.Outlined.Bedtime
    }

internal val ZenPractice.hue: ZenHue
    get() = when (this) {
        is ZenPractice.Breathe -> ZenHue.BLUE
        is ZenPractice.Timer -> ZenHue.CORAL
        is ZenPractice.Guide -> ZenHue.VIOLET
        ZenPractice.Grounding -> ZenHue.ROSE
        ZenPractice.WindDown -> ZenHue.GOLD
    }

/** Open row, without a card, for one practice. The heart keeps it at the top of the home page. */
@Composable
internal fun ZenPracticeRow(
    practice: ZenPractice,
    title: String,
    detail: String,
    favourite: Boolean,
    enabled: Boolean,
    onFavourite: () -> Unit,
    onClick: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).zenTap(enabled, ZenPetalSmall, onClick = onClick)
                .testTag("zen_practice_${practice.id}").heightIn(min = 64.dp).padding(vertical = OliveSpace.sm),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ZenBadge(practice.icon, practice.hue)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        ZenHeart(favourite, title, enabled, "zen_favourite_${practice.id}", onFavourite)
    }
}

/** Heart that marks or unmarks a favourite. */
@Composable
internal fun ZenHeart(on: Boolean, name: String, enabled: Boolean, tag: String, onToggle: () -> Unit) {
    IconButton(onToggle, Modifier.size(48.dp).testTag(tag), enabled) {
        Icon(
            if (on) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
            stringResource(if (on) R.string.zen_favourite_remove else R.string.zen_favourite_add, name),
            Modifier.size(24.dp),
            tint = if (on) ZenHue.ROSE.accent(LocalOliveDark.current) else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Keeps the screen on only while a session is running. */
@Composable
internal fun ZenKeepAwake(running: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, running) {
        val previous = view.keepScreenOn
        if (running) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
}

/**
 * Runs [onStop] as soon as the app leaves the screen. Compose stops drawing then, so waiting for a
 * recomposition would let time keep counting in the background.
 */
@Composable
internal fun ZenStopWithApp(onStop: () -> Unit) {
    val stop by rememberUpdatedState(onStop)
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) stop() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}
