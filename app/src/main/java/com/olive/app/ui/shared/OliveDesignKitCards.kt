// Shared cards and tappable card surfaces.
package com.olive.app.ui.shared

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val OliveCardElevation: CardElevation
    @Composable get() = if (LocalOliveCover.current) CardDefaults.cardElevation(
        defaultElevation = 2.dp, pressedElevation = 0.dp, focusedElevation = 2.dp, hoveredElevation = 3.dp,
    ) else CardDefaults.cardElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp)

private val OliveOutlinedElevation: CardElevation
    @Composable get() = if (LocalOliveCover.current) CardDefaults.outlinedCardElevation(
        defaultElevation = 1.dp, pressedElevation = 0.dp, focusedElevation = 1.dp, hoveredElevation = 2.dp,
    ) else CardDefaults.outlinedCardElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp)

/** White cards on the grouped page, or the original tinted cards inside a cover. */
@Composable
private fun oliveCardColors(): CardColors =
    if (LocalOliveCover.current) CardDefaults.cardColors()
    else CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = MaterialTheme.colorScheme.onSurface)

/** Gives cards that use the page colour the card colour, so they stay visible on the grouped page. */
@Composable
private fun CardColors.onGroupedPage(): CardColors {
    val scheme = MaterialTheme.colorScheme
    val lifted = if (!LocalOliveCover.current && containerColor == scheme.surface) copy(containerColor = ElevatedPaper) else this
    return lifted.withOliveContrast(scheme)
}

/** Covers keep their faint dark-mode card outline. Private cards use elevation. */
@Composable
private fun oliveCardBorder(): BorderStroke? = when {
    LocalOliveCover.current && LocalOliveDark.current ->
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))
    !LocalOliveCover.current -> null
    else -> null
}

/** Hairline used by outlined cards unless the caller asks for a stronger selection outline. */
@Composable
private fun oliveOutlinedCardBorder(enabled: Boolean = true): BorderStroke =
    if (LocalOliveCover.current) CardDefaults.outlinedCardBorder(enabled) else BorderStroke(1.dp, OliveHairline)

/**
 * Renders a static elevated card.
 *
 * @param modifier The Compose modifier applied to the component.
 * @param shape The shape used to draw the component.
 * @param colors The colors for the control's visual states.
 * @param elevation The elevation used for the component's shadow or surface treatment.
 * @param border The optional stroke drawn around the component.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    colors: CardColors = oliveCardColors(),
    elevation: CardElevation = OliveCardElevation,
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.material3.Card(modifier.oliveLayer(OliveLevel.Card, shape), shape, colors.onGroupedPage(), elevation, border ?: oliveCardBorder(), content)
}

/**
 * Renders a clickable elevated card with themed press animations.
 *
 * @param onClick Runs when the user activates the control.
 * @param modifier The Compose modifier applied to the component.
 * @param enabled Whether the control or feature is enabled.
 * @param shape The shape used to draw the component.
 * @param colors The colors for the control's visual states.
 * @param elevation The elevation used for the component's shadow or surface treatment.
 * @param border The optional stroke drawn around the component.
 * @param interactionSource The source that reports press and focus interactions.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.large,
    colors: CardColors = oliveCardColors(),
    elevation: CardElevation = OliveCardElevation,
    border: BorderStroke? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    val pressed by source.collectIsPressedAsState()
    androidx.compose.material3.Card(
        onClick,
        modifier.olivePress(source, enabled, depth = .018f)
            .oliveLayer(OliveLevel.Card, shape, pressed || !enabled, rim = border == null),
        enabled, shape,
        colors.onGroupedPage(), elevation, border ?: oliveCardBorder(), source, content,
    )
}

/**
 * Renders a static outlined card.
 *
 * @param modifier The Compose modifier applied to the component.
 * @param shape The shape used to draw the component.
 * @param colors The colors for the control's visual states.
 * @param elevation The elevation used for the component's shadow or surface treatment.
 * @param border The optional stroke drawn around the component.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveOutlinedCard(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    colors: CardColors = CardDefaults.outlinedCardColors(),
    elevation: CardElevation = OliveOutlinedElevation,
    border: BorderStroke = oliveOutlinedCardBorder(),
    content: @Composable ColumnScope.() -> Unit,
) {
    androidx.compose.material3.OutlinedCard(modifier, shape, colors.onGroupedPage(), elevation, border, content)
}

/**
 * Renders a clickable outlined card with themed press animations.
 *
 * @param onClick Runs when the user activates the control.
 * @param modifier The Compose modifier applied to the component.
 * @param enabled Whether the control or feature is enabled.
 * @param shape The shape used to draw the component.
 * @param colors The colors for the control's visual states.
 * @param elevation The elevation used for the component's shadow or surface treatment.
 * @param border The optional stroke drawn around the component.
 * @param interactionSource The source that reports press and focus interactions.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveOutlinedCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.large,
    colors: CardColors = CardDefaults.outlinedCardColors(),
    elevation: CardElevation = OliveOutlinedElevation,
    border: BorderStroke = oliveOutlinedCardBorder(enabled),
    interactionSource: MutableInteractionSource? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = rememberOliveInteraction(interactionSource)
    val pressed by source.collectIsPressedAsState()
    androidx.compose.material3.OutlinedCard(
        onClick,
        // The card has its own outline, so only the shadow is added.
        modifier.olivePress(source, enabled, depth = .018f)
            .oliveLayer(OliveLevel.Group, shape, pressed || !enabled, rim = false),
        enabled, shape,
        colors.onGroupedPage(), elevation, border, source, content,
    )
}

/**
 * Adds the same press feedback to custom dashboard tiles.
 *
 * @param onClick Runs when the user activates the control.
 * @param modifier The Compose modifier applied to the component.
 * @param enabled Whether the control or feature is enabled.
 * @param shape The shape used to draw the component.
 * @param color The base color to draw.
 * @param contentColor The color inherited by text and icons in the content.
 * @param border The optional stroke drawn around the component.
 * @param tonalElevation The tonal elevation applied to the Material surface.
 * @param content The composable content to render inside the component.
 */
@Composable
internal fun OliveActionSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = MaterialTheme.shapes.extraLarge,
    color: Color = if (LocalOliveCover.current) MaterialTheme.colorScheme.surface else ElevatedPaper,
    contentColor: Color = contentColorFor(color),
    border: BorderStroke? = null,
    tonalElevation: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val source = rememberOliveInteraction()
    val pressed by source.collectIsPressedAsState()
    val shadow by animateDpAsState(
        if (LocalOliveCover.current && enabled && !pressed) 3.dp else 0.dp,
        label = "Olive tile elevation",
    )
    Surface(
        onClick = onClick,
        modifier = modifier.olivePress(source, enabled, depth = .018f).oliveLayer(OliveLevel.Card, shape, pressed),
        enabled = enabled,
        shape = shape,
        color = color,
        contentColor = readableOliveContent(color, contentColor),
        tonalElevation = tonalElevation,
        shadowElevation = shadow,
        border = border,
        interactionSource = source,
        content = content,
    )
}
