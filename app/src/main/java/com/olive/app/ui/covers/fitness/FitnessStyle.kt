// The fitness cover's own look: colours, shapes, cards, buttons, rings, charts and motion.
package com.olive.app.ui.covers.fitness

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.OliveArrive
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.LocalizedIcon as Icon
import java.text.NumberFormat
import kotlin.math.roundToInt

/** Longest any chart, ring or number takes to reach its value. */
internal const val FIT_REVEAL_MS = 450

/** Gaps used across the fitness pages. */
internal object FitSpace {
    val xs = OliveSpace.xs
    val sm = OliveSpace.sm
    val md = OliveSpace.md
    val lg = OliveSpace.lg
    val xl = OliveSpace.xl
    val section = OliveSpace.section
}

/** Corner shapes used across the fitness pages. */
internal object FitShape {
    val hero = RoundedCornerShape(20.dp)
    val card = RoundedCornerShape(20.dp)
    val tile = RoundedCornerShape(18.dp)
    val chip = RoundedCornerShape(12.dp)
    val field = RoundedCornerShape(16.dp)
    val button = RoundedCornerShape(50)
    val bar = RoundedCornerShape(10.dp)
}

/** Neutral colours and the tab colour. Every pair used for text keeps at least 4.5:1. */
internal object FitColors {
    val page: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF0D1B13) else Color(0xFFF2F6F1)
    val card: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF17291E) else Color(0xFFFFFFFF)
    val cardAlt: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF203728) else Color(0xFFE3EBE1)
    val ink: Color @Composable get() = if (LocalOliveDark.current) Color(0xFFF1F8F2) else Color(0xFF131C16)
    val subtle: Color @Composable get() = if (LocalOliveDark.current) Color(0xFFB2C9B9) else Color(0xFF526057)
    val hairline: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF294534) else Color(0xFFDFE8DE)
    val track: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF294534) else Color(0xFFDFE8DE)
    val primary: Color @Composable get() = FitTone.Leaf.solid
    val onPrimary: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF0A1F10) else Color.White

    /** The pill behind the selected tab, with white text in both themes. */
    val pill: Color @Composable get() = if (LocalOliveDark.current) Color(0xFF2A7F43) else Color(0xFF23773B)
    val onPill = Color.White
}

/**
 * Three ring colours and one quiet slate, so a colour always means the same thing.
 *
 * Leaf: the app's green, for main actions, food and resting heart. Ember: steps, movement and heart. Water: water and walking. Slate: everything else.
 *
 * @param light Text and icons on a light card, and the solid fill of buttons and tiles.
 * @param fillDark Solid fill of buttons and tiles in the dark theme, always with white on it.
 * @param ringLight Livelier version for rings, bars and lines. Never used for text.
 */
internal enum class FitTone(
    private val light: Color,
    private val dark: Color,
    private val fillLight: Color,
    private val fillDark: Color,
    private val softLight: Color,
    private val softDark: Color,
    private val ringLight: Color,
    private val ringDark: Color,
    private val trackLight: Color,
    private val trackDark: Color,
) {
    Ember(
        Color(0xFFB73622), Color(0xFFFF9A80), Color(0xFFD2402C), Color(0xFFD24430), Color(0xFFFCE6E0), Color(0xFF452A20),
        Color(0xFFF0623F), Color(0xFFFF7A60), Color(0xFFFBE2DB), Color(0xFF4A2E24),
    ),
    Leaf(
        Color(0xFF1F6B34), Color(0xFF8FDB9B), Color(0xFF23773B), Color(0xFF2A7F43), Color(0xFFE0F1E2), Color(0xFF21452D),
        Color(0xFF2F9A4C), Color(0xFF5FCB78), Color(0xFFD5EBD8), Color(0xFF264D33),
    ),
    Water(
        Color(0xFF0B6580), Color(0xFF7FD6EE), Color(0xFF0E6F8C), Color(0xFF14748F), Color(0xFFDDEFF4), Color(0xFF1A4250),
        Color(0xFF1C9CC0), Color(0xFF55C6E6), Color(0xFFD3EAF1), Color(0xFF204A58),
    ),
    Slate(
        Color(0xFF3C4A41), Color(0xFFC6D8CB), Color(0xFF3F4F45), Color(0xFF4F6A59), Color(0xFFE6ECE6), Color(0xFF2B4435),
        Color(0xFF44564B), Color(0xFF94B3A0), Color(0xFFDCE5DD), Color(0xFF2F4A3A),
    ),
    ;

    /** Text and icons on a card or on [soft]. */
    val solid: Color @Composable get() = if (LocalOliveDark.current) dark else light

    /** Solid fill of a button, tile or icon square, always with [onFill] on it. */
    val fill: Color @Composable get() = if (LocalOliveDark.current) fillDark else fillLight

    /** Text and icons on [fill]. */
    val onFill: Color get() = Color.White

    /** Livelier version for rings, bars and lines. Never put text in or on it. */
    val vivid: Color @Composable get() = if (LocalOliveDark.current) ringDark else ringLight

    /** The unfilled part of a ring in this colour. */
    val ringTrack: Color @Composable get() = if (LocalOliveDark.current) trackDark else trackLight

    /** Pale square behind a small icon. [solid] is readable on it. */
    val soft: Color @Composable get() = if (LocalOliveDark.current) softDark else softLight
}

/** Gives every Material control inside the fitness cover the fitness colours. Place it inside the shared theme. */
@Composable
internal fun FitnessTheme(content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme.copy(
        primary = FitColors.primary, onPrimary = FitColors.onPrimary,
        primaryContainer = FitTone.Ember.soft, onPrimaryContainer = FitColors.ink,
        secondary = FitTone.Leaf.solid, onSecondary = FitTone.Leaf.onFill,
        secondaryContainer = FitTone.Ember.soft, onSecondaryContainer = FitColors.ink,
        tertiary = FitTone.Slate.solid, onTertiary = FitTone.Slate.onFill,
        tertiaryContainer = FitTone.Slate.soft, onTertiaryContainer = FitColors.ink,
        background = FitColors.page, onBackground = FitColors.ink,
        surface = FitColors.page, onSurface = FitColors.ink,
        surfaceVariant = FitColors.cardAlt, onSurfaceVariant = FitColors.subtle,
        surfaceContainerLowest = FitColors.card, surfaceContainerLow = FitColors.card,
        surfaceContainer = FitColors.card, surfaceContainerHigh = FitColors.cardAlt,
        surfaceContainerHighest = FitColors.cardAlt, surfaceTint = FitColors.primary,
    )
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides FitColors.ink, content = content)
    }
}

/**
 * A white card with a fine edge. With [onClick] it is one button that sinks a little while pressed.
 *
 * @param padding Space inside the card.
 * @param spacing Gap between the card's own rows.
 */
@Composable
internal fun FitCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    padding: Dp = FitSpace.lg,
    spacing: Dp = FitSpace.sm,
    content: @Composable ColumnScope.() -> Unit,
) {
    val fill = FitColors.card
    val ink = FitColors.ink
    val edge = BorderStroke(1.dp, FitColors.hairline)
    val body: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().padding(padding),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
    }
    if (onClick == null) {
        Surface(modifier, FitShape.card, color = fill, contentColor = ink, border = edge, content = body)
    } else {
        val source = rememberOliveInteraction()
        Surface(
            onClick = onClick,
            modifier = modifier.olivePress(source, enabled, depth = .025f).alpha(if (enabled) 1f else .6f),
            enabled = enabled,
            shape = FitShape.card,
            color = fill,
            contentColor = ink,
            border = edge,
            interactionSource = source,
            content = body,
        )
    }
}

/** The larger card that leads a page. */
@Composable
internal fun FitHero(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Surface(
        modifier.fillMaxWidth(), FitShape.hero, color = FitColors.card,
        contentColor = FitColors.ink, border = BorderStroke(1.dp, FitColors.hairline),
    ) {
        Box(Modifier.fillMaxWidth().padding(FitSpace.lg), content = content)
    }
}

/** Main action: one solid colour on a soft shadow. */
@Composable
internal fun FitButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: FitTone = FitTone.Leaf,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = FitSolidButton(onClick, modifier.heightIn(min = 48.dp), enabled, tone.fill, tone.onFill, 0.dp, contentPadding, content)

/** Second action: one solid pale colour on a softer shadow. */
@Composable
internal fun FitTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: FitTone = FitTone.Leaf,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = FitSolidButton(onClick, modifier.heightIn(min = 48.dp), enabled, tone.soft, tone.solid, 0.dp, contentPadding, content)

@Composable
private fun FitSolidButton(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    fill: Color,
    ink: Color,
    lift: Dp,
    contentPadding: PaddingValues,
    content: @Composable RowScope.() -> Unit,
) {
    val source = rememberOliveInteraction()
    Button(
        onClick = onClick,
        modifier = modifier.olivePress(source, enabled).fitShadow(FitShape.button, if (enabled) lift else 0.dp),
        enabled = enabled,
        shape = FitShape.button,
        colors = ButtonDefaults.buttonColors(
            containerColor = fill, contentColor = ink,
            disabledContainerColor = FitColors.cardAlt, disabledContentColor = FitColors.subtle,
        ),
        elevation = null,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** Wide, faint shadow in the ink colour. The dark theme separates surfaces by colour instead. */
@Composable
internal fun Modifier.fitShadow(shape: Shape, elevation: Dp = 6.dp): Modifier =
    if (LocalOliveDark.current || elevation == 0.dp) this
    else shadow(
        elevation, shape, clip = false,
        ambientColor = Color(0xFF14201A).copy(alpha = .20f), spotColor = Color(0xFF14201A).copy(alpha = .28f),
    )

/**
 * Icon on a small rounded square. Decorative: the text beside it carries the meaning.
 *
 * @param filled Uses the strong colour with a white icon, for workouts. Otherwise the pale one.
 */
@Composable
internal fun FitIconBadge(icon: ImageVector, tone: FitTone, modifier: Modifier = Modifier, size: Dp = 40.dp, filled: Boolean = false) {
    Box(modifier.size(size).background(if (filled) tone.fill else tone.soft, FitShape.chip), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * .55f), tint = if (filled) tone.onFill else tone.solid)
    }
}

/** Small rounded label with an optional icon. */
@Composable
internal fun FitChip(text: String, tone: FitTone, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Row(
        modifier.clip(CircleShape).background(tone.soft).padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = tone.solid)
        Text(text, color = tone.solid, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Title above a group of cards, with an optional text action at the end.
 *
 * @param action Label of the action. It only shows together with [onAction].
 */
@Composable
internal fun FitSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, Modifier.weight(1f).semantics { heading() }, color = FitColors.ink,
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
        )
        if (action != null && onAction != null) OliveTextButton(onClick = onAction) { Text(action) }
    }
}

/** Friendly card for a page or chart with nothing to show yet. */
@Composable
internal fun FitEmptyState(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    tone: FitTone = FitTone.Ember,
    title: String? = null,
    action: (@Composable () -> Unit)? = null,
) {
    FitCard(modifier.fillMaxWidth(), padding = FitSpace.xl) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FitSpace.md),
        ) {
            FitIconBadge(icon, tone, size = 64.dp)
            if (title != null) Text(
                title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
            Text(message, color = FitColors.subtle, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            action?.invoke()
        }
    }
}

/**
 * Moves from zero to [target] the first time it is shown, then from the old value to each new one.
 * It is already at [target] when animations are off or the item was only scrolled away.
 */
@Composable
internal fun rememberFitProgress(target: Float): State<Float> {
    val context = LocalContext.current
    var shown by rememberSaveable { mutableStateOf(false) }
    val value = remember { Animatable(if (shown || !isMotionEnabled(context)) target else 0f) }
    LaunchedEffect(target) {
        shown = true
        if (isMotionEnabled(context)) value.animateTo(target, tween(FIT_REVEAL_MS, easing = OliveArrive)) else value.snapTo(target)
    }
    return value.asState()
}

/** Writes whole numbers the way the phone's language does, such as 8,432. */
@Composable
internal fun rememberFitFormat(): (Int) -> String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale) { NumberFormat.getIntegerInstance(locale).let { format -> { value: Int -> format.format(value) } } }
}

/** A number that counts up to its value. TalkBack and tests always read the final value. */
@Composable
internal fun FitNumber(
    value: Int,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.headlineMedium,
    color: Color = LocalContentColor.current,
    format: (Int) -> String = rememberFitFormat(),
) {
    val shown by rememberFitProgress(value.toFloat())
    val label = format(value)
    Text(
        format(shown.roundToInt()),
        modifier.clearAndSetSemantics { text = AnnotatedString(label) },
        color = color, style = style.tabularDigits, fontWeight = FontWeight.Bold, maxLines = 1,
    )
}

/**
 * One or more progress rings, first one outermost. Each fills to its share of the goal.
 *
 * @param progress Share of each goal, from 0 to 1.
 * @param colors Colour of each ring, in the same order.
 * @param tracks Colour of the unfilled part of each ring, in the same order.
 * @param content Placed in the middle.
 */
@Composable
internal fun FitRings(
    progress: List<Float>,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    stroke: Dp = 16.dp,
    gap: Dp = 4.dp,
    tracks: List<Color>? = null,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val shown = progress.map { rememberFitProgress(it.coerceIn(0f, 1f)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = stroke.toPx()
            shown.forEachIndexed { index, value ->
                val inset = width / 2f + index * (width + gap.toPx())
                val ring = Size(size.width - inset * 2f, size.height - inset * 2f)
                if (ring.minDimension <= 0f) return@forEachIndexed
                val corner = Offset(inset, inset)
                val color = colors[index % colors.size]
                drawArc(tracks?.getOrNull(index) ?: color.copy(alpha = .2f), 0f, 360f, false, corner, ring, style = Stroke(width))
                if (value.value > 0f) drawArc(
                    color, -90f, 360f * value.value, false, corner, ring, style = Stroke(width, cap = StrokeCap.Round),
                )
            }
        }
        content()
    }
}

/** A single progress ring in one accent. */
@Composable
internal fun FitRing(
    progress: Float,
    modifier: Modifier = Modifier,
    tone: FitTone = FitTone.Ember,
    stroke: Dp = 10.dp,
    content: @Composable BoxScope.() -> Unit = {},
) = FitRings(listOf(progress), listOf(tone.vivid), modifier, stroke, tracks = listOf(tone.ringTrack), content = content)

/** Rounded bar that fills to [progress], from 0 to 1. Decorative: put the value in text beside it. */
@Composable
internal fun FitProgressBar(progress: Float, modifier: Modifier = Modifier, tone: FitTone = FitTone.Ember, thickness: Dp = 10.dp) {
    val shown = rememberFitProgress(progress.coerceIn(0f, 1f))
    val fill = tone.vivid
    val track = FitColors.track
    Canvas(modifier.fillMaxWidth().height(thickness).clip(CircleShape)) {
        drawRect(track)
        val width = size.width * shown.value
        val start = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        drawRoundRect(fill, Offset(start, 0f), Size(width, size.height), CornerRadius(size.height / 2f))
    }
}

/**
 * Bars that grow from the bottom, one for each value, starting at the reading side.
 *
 * @param description Spoken in place of the drawing. Null leaves the chart silent, so say the values elsewhere.
 * @param labels Short text under each bar, or empty for none.
 * @param goal Draws a dashed line at this value.
 * @param highlight Index of the bar drawn in the stronger colour, or -1 for none.
 * @param onSelect Called with the index of a tapped bar. Offer the same choice to TalkBack elsewhere.
 */
@Composable
internal fun FitBarChart(
    values: List<Float>,
    description: String?,
    modifier: Modifier = Modifier,
    tone: FitTone = FitTone.Ember,
    labels: List<String> = emptyList(),
    goal: Float? = null,
    highlight: Int = -1,
    chartHeight: Dp = 120.dp,
    onSelect: ((Int) -> Unit)? = null,
) {
    val reveal = rememberFitProgress(1f)
    val bar = tone.vivid
    val strong = tone.fill
    val line = FitColors.subtle
    val top = maxOf(values.maxOrNull() ?: 0f, goal ?: 0f).takeIf { it > 0f } ?: 1f
    val select by rememberUpdatedState(onSelect)
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val touch = if (onSelect == null || values.isEmpty()) Modifier else Modifier.pointerInput(values.size, mirrored) {
        detectTapGestures { tap ->
            val index = (tap.x / size.width * values.size).toInt().coerceIn(0, values.lastIndex)
            select?.invoke(if (mirrored) values.lastIndex - index else index)
        }
    }
    Column(
        modifier.fillMaxWidth().clearAndSetSemantics { if (description != null) contentDescription = description },
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Canvas(Modifier.fillMaxWidth().height(chartHeight).then(touch)) {
            if (values.isEmpty()) return@Canvas
            val slot = size.width / values.size
            val width = (slot * .78f).coerceAtMost(40.dp.toPx())
            val corner = CornerRadius(minOf(6.dp.toPx(), width / 2f))
            values.forEachIndexed { index, value ->
                val place = if (layoutDirection == LayoutDirection.Rtl) values.lastIndex - index else index
                val left = slot * place + (slot - width) / 2f
                val tall = size.height * (value / top).coerceIn(0f, 1f) * reveal.value
                if (value > 0f) {
                    val shown = tall.coerceAtLeast(minOf(width, size.height) * reveal.value)
                    drawRoundRect(
                        if (highlight == index) strong else bar,
                        Offset(left, size.height - shown), Size(width, shown), corner,
                    )
                }
            }
            if (goal != null && goal > 0f) {
                val y = size.height * (1f - goal / top)
                drawLine(
                    line, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                )
            }
        }
        if (labels.isNotEmpty()) Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Text(
                    label, Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1,
                    color = if (index == highlight) FitColors.ink else FitColors.subtle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (index == highlight) FontWeight.Bold else FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * A line that draws itself from the reading side, over a soft fill. Missing values leave a gap.
 *
 * @param description Spoken in place of the drawing, or null to stay silent.
 * @param highlight Index of the point drawn larger, or -1 for none.
 */
@Composable
internal fun FitLineChart(
    values: List<Float?>,
    description: String?,
    modifier: Modifier = Modifier,
    tone: FitTone = FitTone.Ember,
    highlight: Int = -1,
    chartHeight: Dp = 120.dp,
) {
    val reveal = rememberFitProgress(1f)
    val color = tone.vivid
    val grid = FitColors.hairline
    val dot = FitColors.card
    val known = values.filterNotNull()
    val low = known.minOrNull() ?: 0f
    val high = (known.maxOrNull() ?: 1f).let { if (it - low < 1f) low + 1f else it }
    Canvas(
        modifier.fillMaxWidth().height(chartHeight)
            .clearAndSetSemantics { if (description != null) contentDescription = description },
    ) {
        val inset = 8.dp.toPx()
        val area = Size(size.width - inset * 2f, size.height - inset * 2f)
        repeat(3) { row ->
            val y = inset + area.height * row / 2f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        if (known.isEmpty()) return@Canvas
        val rtl = layoutDirection == LayoutDirection.Rtl
        fun point(index: Int, value: Float): Offset {
            val share = if (values.size == 1) .5f else index / (values.size - 1f)
            return Offset(inset + area.width * (if (rtl) 1f - share else share), inset + area.height * (1f - (value - low) / (high - low)))
        }
        // Each run of neighbouring days becomes its own line, so a missing day is never drawn as a real value.
        val runs = mutableListOf<MutableList<Offset>>()
        values.forEachIndexed { index, value ->
            if (value == null) return@forEachIndexed
            if (index == 0 || values[index - 1] == null) runs.add(mutableListOf())
            runs.last().add(point(index, value))
        }
        val edge = size.width * reveal.value
        clipRect(left = if (rtl) size.width - edge else 0f, right = if (rtl) size.width else edge) {
            runs.forEach { run ->
                val path = Path().apply {
                    moveTo(run.first().x, run.first().y)
                    run.drop(1).forEach { lineTo(it.x, it.y) }
                }
                val fill = Path().apply {
                    addPath(path)
                    lineTo(run.last().x, size.height)
                    lineTo(run.first().x, size.height)
                    close()
                }
                drawPath(fill, color.copy(alpha = .14f))
                drawPath(path, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                if (run.size == 1) drawCircle(color, 4.dp.toPx(), run.first())
            }
            values.getOrNull(highlight)?.let {
                val center = point(highlight, it)
                drawCircle(color, 7.dp.toPx(), center)
                drawCircle(dot, 3.5.dp.toPx(), center)
            }
        }
    }
}

/**
 * Slides and fades a page in whenever [page] changes. Only the new page is composed, so controls never appear twice.
 *
 * @param direction 1 when the page lies further along the tabs, -1 when it lies before the current one.
 */
@Composable
internal fun Modifier.fitPageEnter(page: Any, direction: Int = 1): Modifier {
    val context = LocalContext.current
    val progress = remember(page) { Animatable(if (isMotionEnabled(context)) 0f else 1f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(320, easing = OliveArrive)) }
    val side = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -direction else direction
    return graphicsLayer {
        alpha = progress.value
        translationX = 40.dp.toPx() * side * (1f - progress.value)
    }
}

/** Lets a card rise into place the first time it shows. Later cards follow a moment after earlier ones. */
@Composable
internal fun Modifier.fitAppear(order: Int): Modifier = oliveAppear(order.coerceIn(0, 5))
