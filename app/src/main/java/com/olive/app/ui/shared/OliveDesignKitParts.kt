// Shared small parts: avatars, chips, notices, segmented choices, empty states, and secure sheets.
package com.olive.app.ui.shared

import com.olive.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.remember
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.SecureFlagPolicy
import kotlin.math.floor

// Natural colours for people in the private area. White initials stay at or above 4.5:1 on both ends of every pair.
internal val olivePrivateAvatarPalette: List<Pair<Color, Color>> = listOf(
    Color(0xFF5C7338) to Color(0xFF435629),
    Color(0xFF3B7082) to Color(0xFF285362),
    Color(0xFF82601B) to Color(0xFF654609),
    Color(0xFF785580) to Color(0xFF573A5B),
    Color(0xFF9A5233) to Color(0xFF7A3A1D),
    Color(0xFF3F7263) to Color(0xFF2B5448),
    Color(0xFF7D5B3A) to Color(0xFF5E4127),
    Color(0xFF6A6B55) to Color(0xFF4C4E3B),
)

// White initials stay at or above 4.5:1 on both ends of every pair.
internal val oliveAvatarPalette: List<Pair<Color, Color>> = listOf(
    Color(0xFF1F7A50) to Color(0xFF175438),
    Color(0xFF2A6BB0) to Color(0xFF1B4A80),
    Color(0xFF9A5B0A) to Color(0xFF6E3F04),
    Color(0xFF7A4CA8) to Color(0xFF553078),
    Color(0xFFA83A6E) to Color(0xFF7A234D),
    Color(0xFF14737C) to Color(0xFF0C4E55),
    Color(0xFFB0472E) to Color(0xFF7E2D1A),
    Color(0xFF56646F) to Color(0xFF38434B),
)

/** Returns up to two initials, or an empty string when the name has no letters or digits. */
internal fun oliveInitials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { word -> word.any(Char::isLetterOrDigit) }
    val picked = if (words.size > 1) listOf(words.first(), words.last()) else words
    return picked.joinToString("") { word ->
        val start = word.indexOfFirst(Char::isLetterOrDigit)
        word.substring(start, start + 1).uppercase()
    }
}

/** Same name, same colour, on every screen and after every restart. */
internal fun oliveAvatarIndex(name: String): Int =
    name.trim().lowercase(java.util.Locale.ROOT).hashCode().mod(oliveAvatarPalette.size)

/** Decorative circle. Show the person's name as text beside it. */
@Composable
internal fun OliveAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = OliveSpace.control,
    paletteIndex: Int? = null,
    symbol: ImageVector? = null,
) {
    val palette = if (LocalOliveCover.current) oliveAvatarPalette else olivePrivateAvatarPalette
    val (start, _) = palette[(paletteIndex ?: oliveAvatarIndex(name)).mod(oliveAvatarPalette.size)]
    val initials = oliveInitials(name)
    Box(
        modifier.size(size).clip(CircleShape).background(start)
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (symbol != null || initials.isEmpty()) {
            Icon(symbol ?: Icons.Outlined.Person, null, Modifier.size(size * .54f), tint = Color.White)
        } else {
            // Fit the complete initials as one decorative mark, including wide glyphs.
            val diameter = size
            Text(
                initials,
                modifier = Modifier.wrapContentSize(unbounded = true).graphicsLayer {
                    val fit = diameter.toPx() * .84f / maxOf(this.size.width, this.size.height, 1f)
                    scaleX = minOf(1f, fit)
                    scaleY = scaleX
                },
                color = Color.White,
                maxLines = 1,
                style = if (size < OliveSpace.control) MaterialTheme.typography.labelMedium
                    else MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** Colours that make the selected filter chip stand out in both themes. */
@Composable
internal fun oliveFilterChipColors(selected: Boolean? = null): androidx.compose.material3.SelectableChipColors {
    val scheme = MaterialTheme.colorScheme
    // Knowing the state lets the fill and label fade instead of snapping.
    if (selected != null) {
        val spec: AnimationSpec<Color> = if (rememberOliveMotion()) tween(200) else snap()
        val fill by animateColorAsState(if (selected) scheme.primary else RaisedPaper, spec, label = "Olive chip fill")
        val ink by animateColorAsState(if (selected) scheme.onPrimary else scheme.onSurfaceVariant, spec, label = "Olive chip label")
        return androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = fill, labelColor = ink, iconColor = ink,
            selectedContainerColor = fill, selectedLabelColor = ink,
            selectedLeadingIconColor = ink, selectedTrailingIconColor = ink,
        )
    }
    return androidx.compose.material3.FilterChipDefaults.filterChipColors(
        containerColor = RaisedPaper,
        selectedContainerColor = scheme.primary,
        selectedLabelColor = scheme.onPrimary,
        selectedLeadingIconColor = scheme.onPrimary,
        selectedTrailingIconColor = scheme.onPrimary,
    )
}

/** Strong olive edge for the selected filter chip and a quiet one for the rest. */
@Composable
internal fun oliveFilterChipBorder(selected: Boolean): androidx.compose.foundation.BorderStroke =
    if (selected) androidx.compose.foundation.BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline)

/** Short status label on a soft wash of its accent colour. */
@Composable
internal fun OliveChip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = OliveTileColor.Leaf,
    onTintedCard: Boolean = false,
) {
    val family = oliveTintOf(tint).takeUnless { LocalOliveCover.current }
    val wash = family?.soft ?: oliveTintWash(tint, ElevatedPaper, if (onTintedCard) .26f else .14f)
    val content = family?.solid ?: oliveReadableTint(tint, wash)
    Row(
        modifier.clip(OlivePill).background(wash)
            .then(if (family != null) Modifier.border(1.dp, family.solid.copy(alpha = .20f), OlivePill) else Modifier)
            .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(OliveSpace.lg), tint = content)
        Text(text, style = MaterialTheme.typography.labelMedium, color = content)
    }
}

/** Calm inline message with optional actions that wrap when text is enlarged. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OliveNotice(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tint: Color = OliveTileColor.Leaf,
    title: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val family = oliveTintOf(tint).takeUnless { LocalOliveCover.current }
    val wash = family?.soft ?: oliveTintWash(tint, ElevatedPaper)
    val accent = family?.solid ?: oliveReadableTint(tint, wash)
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(wash)
            .then(if (family != null) Modifier.border(1.dp, accent.copy(alpha = .22f), MaterialTheme.shapes.large) else Modifier)
            .padding(OliveSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        if (icon != null && family != null) OliveShapeIcon(icon, family, size = OliveSpace.chapter, solid = true)
        else if (icon != null) Icon(icon, null, Modifier.size(OliveSpace.xl), tint = accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            if (!title.isNullOrBlank()) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = Ink)
            if (actions != null) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = OliveSpace.xs),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) { actions() }
            }
        }
    }
}

/** One choice out of a few. Stacks vertically when enlarged text would not fit side by side. */
@Composable
internal fun OliveSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    track: Color? = null,
) {
    if (options.isEmpty()) return
    val dark = LocalOliveDark.current
    val cover = LocalOliveCover.current
    val trackColor = when {
        track != null -> track
        cover -> OliveTrack
        dark -> OliveDepth.segmentTrackDark
        else -> OliveDepth.segmentTrackLight
    }
    val thumbColor = MaterialTheme.colorScheme.primary
    val thumbShape = OlivePill
    val trackBorder = if (!cover && dark) Modifier.border(1.dp, OliveHairline, OlivePill) else Modifier
    val group = modifier.fillMaxWidth().clip(OlivePill).then(trackBorder).background(trackColor)
        .padding(OliveSpace.xs).selectableGroup()
    val motion = rememberOliveMotion()
    val position by animateFloatAsState(
        selectedIndex.coerceIn(options.indices).toFloat(),
        if (motion) spring(dampingRatio = .82f, stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "Olive segment",
    )
    val raisedThumb = !cover
    fun DrawScope.drawThumb(x: Float, y: Float, width: Float, height: Float) {
        val outline = thumbShape.createOutline(Size(width, height), layoutDirection, this)
        if (raisedThumb && !dark) translate(x, y + 1.5.dp.toPx()) { drawOutline(outline, CardShadow.copy(alpha = .22f)) }
        translate(x, y) {
            drawOutline(outline, thumbColor)
        }
    }
    if (options.size > 2 && (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE || LocalConfiguration.current.screenWidthDp < 360)) {
        // Wrapped labels make some options taller, so the pill glides between their measured places.
        val places = remember(options.size) { mutableStateMapOf<Int, Pair<Float, Float>>() }
        Column(
            group.drawBehind {
                val low = floor(position).toInt().coerceIn(options.indices)
                val share = (position - low).coerceIn(0f, 1f)
                val from = places[low] ?: return@drawBehind
                val to = places[low + 1] ?: from
                drawThumb(0f, from.first + (to.first - from.first) * share, size.width, from.second + (to.second - from.second) * share)
            },
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            options.forEachIndexed { index, option ->
                Segment(
                    option, index == selectedIndex, { onSelect(index) },
                    Modifier.fillMaxWidth().onPlaced { places[index] = it.positionInParent().y to it.size.height.toFloat() },
                )
            }
        }
        return
    }
    Row(
        group.height(IntrinsicSize.Min).drawBehind {
            val width = size.width / options.size
            val x = if (layoutDirection == LayoutDirection.Ltr) position * width else size.width - (position + 1f) * width
            drawThumb(x, 0f, width, size.height)
        },
    ) {
        options.forEachIndexed { index, option ->
            Segment(option, index == selectedIndex, { onSelect(index) }, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** One tappable option inside [OliveSegmented]. */
@Composable
private fun Segment(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val motion = rememberOliveMotion()
    val labelColor by animateColorAsState(
        if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        if (motion) tween(180) else snap(),
        label = "Olive segment label",
    )
    Box(
        modifier.clip(OlivePill)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = OliveSpace.control).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
            textAlign = TextAlign.Center,
        )
    }
}

/** Friendly placeholder for a page or list with nothing in it yet. */
@Composable
internal fun OliveEmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val tint = MaterialTheme.colorScheme.primary
    val wash = oliveTintWash(tint, ElevatedPaper)
    Column(
        modifier.fillMaxWidth().padding(OliveSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        if (!LocalOliveCover.current) OliveShapeIcon(icon, OliveTint.Olive, modifier = Modifier.olivePopIn(), size = 64.dp)
        else Box(Modifier.size(64.dp).oliveLayer(OliveLevel.Card, CircleShape).clip(CircleShape).background(wash), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(OliveSpace.section), tint = oliveReadableTint(tint, wash))
        }
        Text(
            title,
            Modifier.padding(top = OliveSpace.sm).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) Box(Modifier.padding(top = OliveSpace.sm)) { action() }
    }
}

/**
 * Bottom sheet whose separate window always blocks screenshots and recents previews.
 *
 * The content does not scroll by itself, so callers can use either a lazy list or their own scroll state.
 * Pass [quickExit] on private User pages, because the sheet covers the page's own Quick Exit.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OliveSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    quickExit: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        // The bottom edge meets the screen, so only the top corners are round.
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        containerColor = RaisedPaper,
        contentColor = Ink,
        dragHandle = {
            BottomSheetDefaults.DragHandle(width = 40.dp, height = 5.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = .55f))
        },
        properties = ModalBottomSheetProperties(SecureFlagPolicy.SecureOn, true, true),
    ) {
        // The content settles just after the sheet. Quick Exit is left out, because it never moves.
        val settle = Modifier.sheetSettle()
        Column(
            Modifier.fillMaxWidth().then(if (quickExit == null) settle else Modifier)
                .padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.xl)
                .semantics { if (!title.isNullOrBlank()) paneTitle = title },
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            if (!title.isNullOrBlank()) {
                Text(
                    title, (if (quickExit == null) Modifier else settle).semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            if (quickExit == null) content() else {
                val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                if (typing) OliveSheetQuickExit(quickExit)
                // The content shrinks first, so Quick Exit always keeps its place.
                Column(Modifier.weight(1f, fill = false).then(settle), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg), content = content)
                if (!typing) OliveSheetQuickExit(quickExit)
            }
        }
    }
}

/** Lets a sheet's content rise the last few steps while the sheet itself slides up. */
@Composable
private fun Modifier.sheetSettle(): Modifier {
    val progress = remember { Animatable(0f) }
    val motion = rememberOliveMotion()
    LaunchedEffect(Unit) {
        if (motion) progress.animateTo(1f, tween(380, easing = OliveArrive)) else progress.snapTo(1f)
    }
    return graphicsLayer {
        val share = if (motion) progress.value else 1f
        alpha = .3f + .7f * share
        translationY = 22.dp.toPx() * (1f - share)
    }
}

/** Quick Exit for a sheet that covers the page's own button: at the bottom end, or at the top while typing. */
@Composable
internal fun OliveSheetQuickExit(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        OliveButton(
            onClick = onClick,
            modifier = Modifier.heightIn(min = 56.dp).testTag("sheet_quick_exit"),
            colors = ButtonDefaults.buttonColors(containerColor = QuickExitRed, contentColor = Color.White),
        ) {
            Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(OliveSpace.xl))
            Spacer(Modifier.width(OliveSpace.sm))
            Text(stringResource(R.string.quick_exit))
        }
    }
}
