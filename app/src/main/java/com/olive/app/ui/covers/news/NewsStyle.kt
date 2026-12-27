// Look and motion of the Daily Digest: cobalt on clean paper, serif story headlines, sans serif controls and one colour for each section.
// The feed adds the side margin. Its story rows are flat on the page with a NewsDivider between them, not boxed cards.
package com.olive.app.ui.covers.news

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlinx.coroutines.delay

/**
 * Colours of the news app for one appearance. Text colours are readable on [page], [raised] and [quiet].
 *
 * @property page Background of every page.
 * @property raised Cards, dialogs and the bottom bar.
 * @property quiet Soft fill for fields, tags and empty picture spaces.
 * @property hairline Decorative dividers and card edges only.
 * @property outline Edge of a control. Not strong enough for small text.
 * @property accent The one brand colour: links, selected items and main buttons.
 * @property accentSoft Large quiet fill behind [accent] icons.
 * @property alert Offline and subscription notes.
 */
@Immutable
internal data class NewsPalette(
    val page: Color,
    val raised: Color,
    val quiet: Color,
    val ink: Color,
    val muted: Color,
    val hairline: Color,
    val outline: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val alert: Color,
)

private val newsLight = NewsPalette(
    page = Color(0xFFFFFFFF), raised = Color(0xFFFFFFFF), quiet = Color(0xFFF0F4EF),
    ink = Color(0xFF111813), muted = Color(0xFF4B584F),
    hairline = Color(0xFFDCE4DB), outline = Color(0xFF6D7C72),
    accent = Color(0xFF1F6B34), onAccent = Color.White, accentSoft = Color(0xFFDDEFDF),
    alert = Color(0xFF8A4B00),
)

private val newsDark = NewsPalette(
    page = Color(0xFF0B1710), raised = Color(0xFF15261B), quiet = Color(0xFF1D3325),
    ink = Color(0xFFEEF5EF), muted = Color(0xFFB4C8BA),
    hairline = Color(0xFF294233), outline = Color(0xFF8AA393),
    accent = Color(0xFF8FDB9B), onAccent = Color(0xFF0A1F10), accentSoft = Color(0xFF24502F),
    alert = Color(0xFFF5C279),
)

/** Entry point to the colours. It follows the light or dark setting and needs no provider above it. */
internal object NewsStyle {
    val colors: NewsPalette
        @Composable get() = if (LocalOliveDark.current) newsDark else newsLight
}

/** Space steps. [page] is the side margin of every page. */
internal object NewsSpace {
    val hair = 2.dp
    val xs = OliveSpace.xs
    val sm = OliveSpace.sm
    val md = OliveSpace.md
    val lg = OliveSpace.lg
    val page = OliveSpace.lg
    val xl = OliveSpace.xl
    val section = OliveSpace.section
}

/** Corners: pictures and cards are gently rounded, controls a little more. */
internal object NewsShape {
    val picture = RoundedCornerShape(10.dp)
    val card = RoundedCornerShape(14.dp)
    val control = RoundedCornerShape(14.dp)
    val tag = RoundedCornerShape(6.dp)
}

/** Type scale. Story headlines use the phone's serif. The app's own words, large or small, use its sans serif. Styles carry no colour. */
internal object NewsType {
    /** Name of the paper at the top of the app. */
    val masthead: TextStyle
        @Composable get() = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold)

    /** Lead story. */
    val lead: TextStyle
        @Composable get() = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)

    /** Title at the top of the article reader. */
    val article: TextStyle
        @Composable get() = MaterialTheme.typography.headlineLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.ExtraBold)

    /** Heading of a page section, such as Latest stories. */
    val section: TextStyle
        @Composable get() = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)

    /** Story in a list. */
    val story: TextStyle
        @Composable get() = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)

    /** Story in a narrow column. */
    val storySmall: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, lineBreak = LineBreak.Heading)

    /** Opening sentences under a headline. */
    val standfirst: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif)

    /** Running article text. */
    val body: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif)

    /** Buttons and tabs. */
    val control: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)

    /** Section name above or beside a story. */
    val topic: TextStyle
        @Composable get() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)

    /** Publisher, date and reading time. */
    val meta: TextStyle
        @Composable get() = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium)
}

/** Shared timing. Things arrive quickly and settle slowly. */
internal object NewsMotion {
    val arrive = CubicBezierEasing(.05f, .7f, .1f, 1f)
    val leave = CubicBezierEasing(.3f, 0f, .8f, .15f)
}

/**
 * Colour of a section, readable as text on the page, on cards and on quiet fills.
 *
 * @param topic Topic key such as "Business", not its translated label.
 */
@Composable
internal fun newsTopicColor(topic: String): Color {
    val dark = LocalOliveDark.current
    fun tone(light: Long, night: Long) = Color(if (dark) night else light)
    return when (topic) {
        "World" -> tone(0xFF00677A, 0xFF7FD3E6)
        "Politics" -> tone(0xFF6A3BA8, 0xFFCDB2FA)
        "Business" -> tone(0xFF8A5200, 0xFFF2C27A)
        "Technology" -> tone(0xFF4A4FC4, 0xFFB9BCFF)
        "Science" -> tone(0xFF0B6E63, 0xFF7FD8C9)
        "Health" -> tone(0xFFB3264F, 0xFFFFABC0)
        "Sports" -> tone(0xFF2A6F2B, 0xFF9BD699)
        "Environment" -> tone(0xFF4A6512, 0xFFC2D585)
        "Culture" -> tone(0xFF99318A, 0xFFF2AEE6)
        "Local" -> tone(0xFF9A4212, 0xFFFFB793)
        else -> NewsStyle.colors.accent
    }
}

/** Gives shared Material controls inside the news app its colours. Wrap a whole page once. */
@Composable
internal fun NewsTheme(content: @Composable () -> Unit) {
    val news = NewsStyle.colors
    val colors = MaterialTheme.colorScheme.copy(
        primary = news.accent, onPrimary = news.onAccent,
        primaryContainer = news.accentSoft, onPrimaryContainer = news.ink,
        secondary = news.accent, onSecondary = news.onAccent,
        secondaryContainer = news.accentSoft, onSecondaryContainer = news.ink,
        background = news.page, onBackground = news.ink,
        surface = news.page, onSurface = news.ink,
        surfaceVariant = news.quiet, onSurfaceVariant = news.muted,
        surfaceContainerLowest = news.raised, surfaceContainerLow = news.raised, surfaceContainer = news.raised,
        surfaceContainerHigh = news.quiet, surfaceContainerHighest = news.quiet,
        surfaceTint = news.accent, outline = news.outline, outlineVariant = news.hairline,
    )
    MaterialTheme(colorScheme = colors, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalContentColor provides news.ink, content = content)
    }
}

/** Text field colours: a quiet fill with a clear edge. */
@Composable
internal fun newsFieldColors() = NewsStyle.colors.let { news ->
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = news.quiet, unfocusedContainerColor = news.quiet, errorContainerColor = news.quiet,
        focusedBorderColor = news.accent, unfocusedBorderColor = news.outline, cursorColor = news.accent,
        focusedTextColor = news.ink, unfocusedTextColor = news.ink,
        focusedPlaceholderColor = news.muted, unfocusedPlaceholderColor = news.muted,
        focusedLeadingIconColor = news.muted, unfocusedLeadingIconColor = news.muted,
        focusedTrailingIconColor = news.muted, unfocusedTrailingIconColor = news.muted,
        focusedLabelColor = news.accent, unfocusedLabelColor = news.muted,
    )
}

/** Main button: one solid colour, no shine and no shadow. */
@Composable
internal fun NewsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick, modifier = modifier.newsPress(source, enabled).heightIn(min = 48.dp), enabled = enabled,
        shape = NewsShape.control,
        colors = ButtonDefaults.buttonColors(
            containerColor = NewsStyle.colors.accent, contentColor = NewsStyle.colors.onAccent,
        ),
        elevation = null, interactionSource = source, content = content,
    )
}

/** Second choice beside a [NewsButton]: a plain outline on the page. */
@Composable
internal fun NewsOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick, modifier = modifier.newsPress(source, enabled).heightIn(min = 48.dp), enabled = enabled,
        shape = NewsShape.control,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = NewsStyle.colors.accent),
        border = BorderStroke(1.dp, NewsStyle.colors.outline), interactionSource = source, content = content,
    )
}

/** Thin line between stories. */
@Composable
internal fun NewsDivider(modifier: Modifier = Modifier) =
    HorizontalDivider(modifier, thickness = 1.dp, color = NewsStyle.colors.hairline)

/**
 * Heading of a page section. TalkBack reads it as a heading.
 *
 * @param trailing Optional control or count at the end of the line.
 */
@Composable
internal fun NewsSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 36.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NewsSpace.sm),
    ) {
        Text(text, Modifier.weight(1f).semantics { heading() }, color = NewsStyle.colors.ink, style = NewsType.section)
        trailing?.invoke(this)
    }
}

/**
 * Section name of a story in the section's own colour, with a small square before it.
 *
 * @param label Translated text, from [newsTopicLabel].
 * @param topic Topic key that decides the colour.
 */
@Composable
internal fun NewsTopicTag(label: String, topic: String, modifier: Modifier = Modifier) {
    val color = newsTopicColor(topic)
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NewsSpace.xs),
    ) {
        Box(Modifier.size(NewsSpace.sm).background(color, RoundedCornerShape(2.dp)))
        Text(label, color = color, style = NewsType.topic)
    }
}

/**
 * Small filled note, such as Offline or Paywall.
 *
 * @param icon Drawn before the text, so colour is never the only sign.
 */
@Composable
internal fun NewsNoteTag(
    text: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    color: Color = NewsStyle.colors.alert,
) {
    Row(
        modifier.background(NewsStyle.colors.quiet, NewsShape.tag).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NewsSpace.xs),
    ) {
        Icon(icon, null, Modifier.size(16.dp), tint = color)
        Text(text, color = color, style = NewsType.topic)
    }
}

/**
 * Card surface: flat, with a thin edge, and a gentle press when it can be tapped.
 *
 * @param onClick Runs on tap, or null for a card that is not a button.
 */
@Composable
internal fun NewsSurface(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    shape: Shape = NewsShape.card,
    color: Color = NewsStyle.colors.raised,
    content: @Composable () -> Unit,
) {
    val news = NewsStyle.colors
    val edge = BorderStroke(1.dp, news.hairline)
    if (onClick == null) {
        Surface(modifier, shape = shape, color = color, contentColor = news.ink, border = edge, content = content)
    } else {
        val source = remember { MutableInteractionSource() }
        Surface(
            onClick = onClick, modifier = modifier.newsPress(source), shape = shape, color = color,
            contentColor = news.ink, border = edge, interactionSource = source, content = content,
        )
    }
}

/**
 * Press feedback for anything tappable: it sinks a little and springs back. Off when the phone has animations off.
 *
 * @param source The same source the clickable uses.
 */
@Composable
internal fun Modifier.newsPress(source: MutableInteractionSource, enabled: Boolean = true): Modifier =
    olivePress(source, enabled, depth = .02f)

/**
 * Save button. The icon fills and gives one small bounce when the story is saved.
 *
 * @param saved Whether the story is saved now.
 */
@Composable
internal fun NewsBookmarkButton(saved: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val bounce = remember { Animatable(1f) }
    var drawn by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) {
        if (saved == drawn) return@LaunchedEffect
        drawn = saved
        if (saved && isMotionEnabled(context)) {
            bounce.snapTo(.7f)
            bounce.animateTo(1f, spring(dampingRatio = .45f, stiffness = 500f))
        }
    }
    OliveIconButton(onClick = onClick, modifier = modifier.size(48.dp)) {
        Icon(
            if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            if (saved) uiText(R.string.a11y_remove_bookmark) else uiText(R.string.a11y_save_article),
            Modifier.size(24.dp).graphicsLayer {
                scaleX = bounce.value
                scaleY = bounce.value
            },
            tint = if (saved) NewsStyle.colors.accent else NewsStyle.colors.muted,
        )
    }
}

/** Passes of light over a loading picture before it rests. A slow connection then shows a plain fill. */
private const val SHIMMER_PASSES = 5

/**
 * Quiet fill with a band of light passing over it while something loads. It stops as soon as [active] is false,
 * and by itself after a few passes.
 *
 * @param active True only while the picture or text is still loading.
 * @param shape Shape of the filled area.
 */
@Composable
internal fun Modifier.newsShimmer(active: Boolean, shape: Shape = RectangleShape): Modifier {
    val context = LocalContext.current
    val dark = LocalOliveDark.current
    val fill = NewsStyle.colors.quiet
    val pass = remember { Animatable(1f) }
    LaunchedEffect(active) {
        if (active && isMotionEnabled(context)) repeat(SHIMMER_PASSES) {
            pass.snapTo(0f)
            pass.animateTo(1f, tween(1_100, easing = LinearEasing))
        }
        pass.snapTo(1f)
    }
    val light = Color.White.copy(alpha = if (dark) .07f else .75f)
    return clip(shape).drawBehind {
        drawRect(fill)
        val place = pass.value
        if (place < 1f) {
            val band = size.width * .6f
            val start = -band + (size.width + band) * place
            drawRect(
                Brush.linearGradient(
                    listOf(Color.Transparent, light, Color.Transparent),
                    start = Offset(start, 0f),
                    end = Offset(start + band, band * .3f),
                ),
            )
        }
    }
}

/**
 * Lets a story or block rise into place the first time it is shown. Scrolling back to it does not repeat it.
 *
 * @param order Place on the page. Later blocks follow a moment after the ones above, up to a short limit.
 */
@Composable
internal fun Modifier.newsAppear(order: Int = 0): Modifier {
    val context = LocalContext.current
    var shown by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (shown || !isMotionEnabled(context)) 1f else 0f) }
    LaunchedEffect(Unit) {
        shown = true
        if (progress.value == 1f) return@LaunchedEffect
        delay(order.coerceIn(0, 5) * 40L)
        progress.animateTo(1f, tween(360, easing = NewsMotion.arrive))
    }
    return graphicsLayer {
        alpha = progress.value
        translationY = 18.dp.toPx() * (1f - progress.value)
    }
}

/**
 * Page change for the article reader: it rises over the feed and drops away again.
 *
 * @param opening An article is about to be shown.
 * @param closing An article is on screen now.
 * @param motion False when the phone has animations off, which makes the change instant.
 */
internal fun newsReaderMove(opening: Boolean, closing: Boolean, motion: Boolean): ContentTransform {
    val enter = if (opening && motion) slideInVertically(tween(380, easing = NewsMotion.arrive)) { it }
    else EnterTransition.None
    val exit = if (closing && motion) slideOutVertically(tween(260, easing = NewsMotion.leave)) { it }
    else ExitTransition.None
    return enter togetherWith exit
}
