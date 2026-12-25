// Shared page building blocks: titles, grouped sections, rows, tiles, and feature cards.
package com.olive.app.ui.shared

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R

/** Spacing steps shared by every page (4/8/12/16/20/24dp rhythm). */
internal object OliveSpace {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val section = 32.dp
    val chapter = 40.dp
}

private val RowIconSize = 42.dp
private val RowIconGap = 14.dp

/** Text this large needs stacked layouts instead of side-by-side ones. */
internal const val LARGE_TEXT_SCALE = 1.3f

/**
 * Keeps an accent colour when it is readable, or shifts it toward white or black until it is.
 *
 * @param tint The preferred accent colour.
 * @param background The opaque colour behind the accent.
 * @return An accent with at least 4.5:1 contrast.
 */
internal fun oliveReadableTint(tint: Color, background: Color): Color {
    if (tint == Color.Unspecified || background == Color.Unspecified) return tint
    // Mixing a deep green with white looks grey on dark surfaces, so start from a bright shade of the same green.
    val vivid = if (background.luminance() < .18f) oliveFreshTint(tint, .40f, .86f) else tint
    val solid = vivid.compositeOver(background)
    if (oliveContrastRatio(solid, background) >= 4.5f) return solid
    val target = if (background.luminance() < .18f) Color.White else Color.Black
    return (1..9).map { lerp(solid, target, it / 10f) }
        .firstOrNull { oliveContrastRatio(it, background) >= 4.5f } ?: target
}

/** Calm, high-contrast jewel-muted icon colours inspired by iOS Shortcuts/Settings. Titles always carry the same meaning in words. */
internal object OliveTileColor {
    val Leaf = Color(0xFF175438)
    val Sky = Color(0xFF1F5A99)
    val Honey = Color(0xFF7A4B00)
    val Plum = Color(0xFF6B3E8F)
    val Teal = Color(0xFF0E5C63)
    val Rose = Color(0xFF93285C)
}

/** Soft opaque wash of an accent colour, used behind its icon or label. */
internal fun oliveTintWash(tint: Color, surface: Color, strength: Float = .12f): Color = when {
    tint == Color.Unspecified -> surface
    surface.luminance() > .5f -> oliveFreshTint(tint).copy(alpha = (strength * 1.8f).coerceAtMost(.4f)).compositeOver(surface)
    else -> tint.copy(alpha = (strength * 1.6f).coerceAtMost(.72f)).compositeOver(surface)
}

/** Brighter version of a deep green. Deep greens washed over white look grey; this keeps the wash green. */
internal fun oliveFreshTint(tint: Color, saturation: Float = .58f, value: Float = .78f): Color {
    val high = maxOf(tint.red, tint.green, tint.blue)
    val range = high - minOf(tint.red, tint.green, tint.blue)
    // Reds and neutrals keep their own colour.
    if (range < .02f || tint.green < high) return tint
    val hue = 120f + 60f * (tint.blue - tint.red) / range
    return Color.hsv(hue.coerceIn(82f, 134f), saturation, value)
}

/**
 * Content the private frame places directly under a page's own top bar, such as the sync or test
 * strip and emergency notices. Null outside the frame, so bars elsewhere draw nothing extra.
 */
internal val LocalPrivateBarFooter = compositionLocalOf<(@Composable () -> Unit)?> { null }

/**
 * Compact 56dp top bar shared across private pages. Transitions smoothly to a lifted surface with a
 * bottom hairline once scrolled, honoring the system reduced-motion setting. Inside the private frame
 * the bar also shows the frame's footer under its title, so the title stays the first line.
 */
@Composable
internal fun OliveTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrolled: Boolean = false,
    leading: (@Composable () -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val barColor by animateColorAsState(
        targetValue = if (scrolled) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background,
        animationSpec = if (motion) tween(180) else snap(),
        label = "Olive top bar color",
    )
    Surface(color = barColor, modifier = modifier.fillMaxWidth(), shadowElevation = if (scrolled) 3.dp else 0.dp) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = OliveSpace.lg)
                    .padding(end = LocalTopEndReserve.current),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                leading?.invoke()
                Box(Modifier.weight(1f)) { title() }
                if (actions != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        content = actions,
                    )
                }
            }
            LocalPrivateBarFooter.current?.invoke()
        }
    }
}

/**
 * Bold page title with an optional short line below and an optional trailing control.
 *
 * @param trailing Control aligned to the end of the title, such as an avatar or icon button.
 */
@Composable
internal fun OliveLargeTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(top = OliveSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            Text(
                title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        trailing?.invoke()
    }
}

/**
 * Grouped card without any outer page margin. Rows supply their own padding, so other content needs to add its own.
 *
 * @param title Small heading above the card.
 * @param footer Short explanation below the card.
 */
@Composable
internal fun OliveSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (!title.isNullOrBlank()) {
            Text(
                title,
                Modifier.padding(horizontal = OliveSpace.xs).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Surface(
            Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, MaterialTheme.shapes.large),
            shape = MaterialTheme.shapes.large,
            color = if (LocalOliveDark.current) ElevatedPaper else OliveDepth.pearl,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = null,
        ) { Column(Modifier.fillMaxWidth(), content = content) }
        if (!footer.isNullOrBlank()) {
            Text(
                footer,
                Modifier.padding(horizontal = OliveSpace.lg),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Rounded-square icon tile: a clear coloured icon on a soft wash of the same colour. */
@Composable
internal fun OliveIconBadge(
    icon: ImageVector,
    tint: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
) {
    val dark = LocalOliveDark.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(30)
    val background: Color
    val iconColor: Color
    val iconRatio: Float
    when {
        filled && !dark -> {
            background = oliveTintWash(tint, ElevatedPaper, .10f)
            iconColor = oliveReadableTint(tint, background)
            iconRatio = .60f
        }
        filled && dark -> {
            background = oliveTintWash(tint, ElevatedPaper, .72f)
            iconColor = oliveReadableTint(tint, background)
            iconRatio = .58f
        }
        else -> {
            background = oliveTintWash(tint, ElevatedPaper, if (dark) .18f else .12f)
            iconColor = oliveReadableTint(tint, background)
            iconRatio = .58f
        }
    }
    Box(modifier.size(size).clip(shape).background(background), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, Modifier.size(size * iconRatio), tint = iconColor)
    }
}

/**
 * One line of a grouped section. [modifier] lands on the clickable root, and clickable rows merge their text.
 *
 * @param value Current value shown at the end, or below the title when text is enlarged.
 * @param divider Whether to draw a hairline below the row. Pass false on the last row.
 * @param showChevron Overrides the default, which shows a chevron on clickable rows without trailing content.
 */
@Composable
internal fun OliveRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = OliveTileColor.Leaf,
    value: String? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
    divider: Boolean = true,
    showChevron: Boolean? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val hairline = OliveHairline
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val inset = OliveSpace.lg + if (icon != null) RowIconSize + RowIconGap else 0.dp
    val interaction = when {
        onClick != null -> Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        // Keep controls inside the row separately focusable.
        trailing == null -> Modifier.semantics(mergeDescendants = true) {}
        else -> Modifier
    }
    Row(
        modifier.fillMaxWidth().then(interaction)
            .drawBehind {
                if (divider) {
                    val stroke = (1.dp.toPx() / 2f).coerceAtLeast(1f)
                    val y = size.height - stroke / 2f
                    val ltr = layoutDirection == LayoutDirection.Ltr
                    drawLine(
                        hairline,
                        Offset(if (ltr) inset.toPx() else 0f, y),
                        Offset(if (ltr) size.width else size.width - inset.toPx(), y),
                        stroke,
                    )
                }
            }
            .heightIn(min = 62.dp)
            .padding(horizontal = OliveSpace.lg, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            val tint = when {
                !enabled -> scheme.onSurfaceVariant
                destructive -> scheme.error
                else -> iconTint
            }
            OliveIconBadge(icon, tint, RowIconSize)
            Spacer(Modifier.size(RowIconGap))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    !enabled -> scheme.onSurfaceVariant
                    destructive -> scheme.error
                    else -> scheme.onSurface
                },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (stacked && !value.isNullOrBlank()) {
                Text(value, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
        }
        if (!stacked && !value.isNullOrBlank()) {
            Text(
                value,
                Modifier.padding(start = OliveSpace.md).widthIn(max = 160.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                textAlign = TextAlign.End,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.size(OliveSpace.md))
            trailing()
        }
        if (showChevron ?: (onClick != null && trailing == null)) {
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                Modifier.padding(start = OliveSpace.xs).size(20.dp),
                tint = scheme.outline,
            )
        }
    }
}

/**
 * iOS-widget-style bento shortcut card with a tinted surface, solid icon tile, and circular chevron pill.
 * [modifier] lands on the clickable root.
 *
 * @param badge Number of new items. Zero shows a quiet circular chevron pill instead.
 * @param minHeight Minimum card height in dp.
 * @param tintedSurface Whether to wash the card surface and border with a soft tint of [tint].
 */
@Composable
internal fun OliveTile(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tint: Color = OliveTileColor.Leaf,
    badge: Int = 0,
    enabled: Boolean = true,
    minHeight: Dp = 118.dp,
    tintedSurface: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = LocalOliveDark.current
    val surfaceColor = if (tintedSurface && enabled) {
        oliveTintWash(tint, ElevatedPaper, if (dark) .16f else .045f)
    } else ElevatedPaper
    OliveActionSurface(
        onClick = onClick,
        modifier = modifier.semantics { role = Role.Button },
        enabled = enabled,
        shape = oliveCorners(26.dp),
        color = surfaceColor,
        contentColor = scheme.onSurface,
        border = null,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = minHeight).padding(OliveSpace.lg),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                OliveIconBadge(icon, if (enabled) tint else scheme.onSurfaceVariant, 46.dp, filled = enabled)
                Spacer(Modifier.weight(1f))
                if (badge > 0) {
                    OliveCountBadge(badge)
                } else {
                    Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        contentDescription = null,
                        modifier = Modifier.padding(top = OliveSpace.xs).size(18.dp),
                        tint = scheme.outline,
                    )
                }
            }
            Column(Modifier.padding(top = OliveSpace.md), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Small count that TalkBack reads as a number of new items. */
@Composable
internal fun OliveCountBadge(count: Int, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.kit_new_count, count)
    Box(
        modifier.clip(OlivePill).background(MaterialTheme.colorScheme.error)
            .heightIn(min = 24.dp).widthIn(min = 24.dp).padding(horizontal = 7.dp, vertical = 2.dp)
            .clearAndSetSemantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (count > 99) "99+" else count.toString(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onError,
        )
    }
}

/** Restrained tonal feature card for the single most important thing on a page. */
@Composable
internal fun OliveHero(
    modifier: Modifier = Modifier,
    accent: Color = OliveTileColor.Sky,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (LocalPrivateFrame.current) {
        val shape = oliveCorners(30.dp)
        val mid = androidx.compose.ui.graphics.lerp(OliveDepth.pine, accent, .55f)
        Column(
            modifier.fillMaxWidth().oliveLayer(OliveLevel.Hero, shape).clip(shape)
                .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(OliveDepth.pine, mid, accent)))
                .drawBehind {
                    val ltr = layoutDirection == LayoutDirection.Ltr
                    val cx = if (ltr) size.width * .92f else size.width * .08f
                    drawCircle(
                        Color.White.copy(alpha = .11f),
                        radius = size.minDimension * .85f,
                        center = Offset(cx, size.height * .08f),
                    )
                    drawCircle(
                        Color(0xFFDCEBA8).copy(alpha = .11f),
                        radius = size.minDimension * .48f,
                        center = Offset(if (ltr) size.width * .78f else size.width * .22f, size.height * .95f),
                    )
                }
                .padding(OliveSpace.xl),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                val scheme = MaterialTheme.colorScheme
                MaterialTheme(colorScheme = scheme.copy(primary = Color.White, onPrimary = accent)) {
                    content()
                }
            }
        }
        return
    }
    CompositionLocalProvider(LocalContentColor provides Ink) {
        Surface(
            modifier = modifier.fillMaxWidth().oliveLayer(OliveLevel.Hero, MaterialTheme.shapes.extraLarge),
            shape = MaterialTheme.shapes.extraLarge,
            color = OliveHeroStart,
            contentColor = Ink,
            border = null,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(OliveSpace.lg),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                content = content,
            )
        }
    }
}

/** Large number with a short label. */
@Composable
internal fun OliveStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = OliveTileColor.Leaf,
    onClick: (() -> Unit)? = null,
) {
    val content: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            if (icon != null) OliveIconBadge(icon, tint, 32.dp, Modifier.padding(bottom = OliveSpace.xs))
            Text(value, style = MaterialTheme.typography.headlineMedium)
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    val shape = MaterialTheme.shapes.large
    val ink = MaterialTheme.colorScheme.onSurface
    if (onClick != null) {
        OliveActionSurface(
            onClick, modifier.semantics { role = Role.Button },
            shape = shape, color = ElevatedPaper, contentColor = ink, content = content,
        )
    } else {
        Surface(
            modifier.semantics(mergeDescendants = true) {},
            shape = shape, color = ElevatedPaper, contentColor = ink, content = content,
        )
    }
}
