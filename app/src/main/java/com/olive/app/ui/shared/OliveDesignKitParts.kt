// Shared small parts: avatars, chips, notices, segmented choices, empty states, and secure sheets.
package com.olive.app.ui.shared

import com.olive.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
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

/** Decorative gradient circle. Show the person's name as text beside it. */
@Composable
internal fun OliveAvatar(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    paletteIndex: Int? = null,
    symbol: ImageVector? = null,
) {
    val (start, end) = oliveAvatarPalette[(paletteIndex ?: oliveAvatarIndex(name)).mod(oliveAvatarPalette.size)]
    val initials = oliveInitials(name)
    Box(
        modifier.size(size).clip(CircleShape).background(Brush.linearGradient(listOf(start, end)))
            .clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (symbol != null || initials.isEmpty()) {
            Icon(symbol ?: Icons.Outlined.Person, null, Modifier.size(size * .54f), tint = Color.White)
        } else {
            // Sized from the circle so enlarged system text cannot spill out of it.
            val fontSize = with(LocalDensity.current) { (size * .38f).toSp() }
            Text(
                initials,
                color = Color.White,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = fontSize, lineHeight = fontSize),
            )
        }
    }
}

/** Colours that make the selected filter chip stand out in both themes. */
@Composable
internal fun oliveFilterChipColors(): androidx.compose.material3.SelectableChipColors {
    val scheme = MaterialTheme.colorScheme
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
    val wash = oliveTintWash(tint, ElevatedPaper, if (onTintedCard) .26f else .14f)
    val content = oliveReadableTint(tint, wash)
    Row(
        modifier.clip(OlivePill).background(wash).padding(horizontal = 10.dp, vertical = OliveSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(16.dp), tint = content)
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
    val wash = oliveTintWash(tint, ElevatedPaper)
    val accent = oliveReadableTint(tint, wash)
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(wash).padding(OliveSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            if (!title.isNullOrBlank()) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = Ink)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink)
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
) {
    if (options.isEmpty()) return
    val dark = LocalOliveDark.current
    val cover = LocalOliveCover.current
    val trackColor = when {
        cover -> OliveTrack
        dark -> OliveDepth.segmentTrackDark
        else -> OliveDepth.segmentTrackLight
    }
    val thumbColor = MaterialTheme.colorScheme.primary
    val thumbShape = OlivePill
    val trackBorder = if (!cover && dark) Modifier.border(1.dp, OliveHairline, OlivePill) else Modifier
    val group = modifier.fillMaxWidth().clip(OlivePill).then(trackBorder).background(trackColor)
        .padding(4.dp).selectableGroup()
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE && options.size > 2) {
        Column(group, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEachIndexed { index, option ->
                val active = index == selectedIndex
                val thumb = if (active) {
                    Modifier.background(thumbColor, thumbShape)
                } else Modifier
                Segment(option, active, { onSelect(index) }, Modifier.fillMaxWidth().then(thumb))
            }
        }
        return
    }
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val position by animateFloatAsState(
        selectedIndex.coerceIn(options.indices).toFloat(),
        if (motion) spring(dampingRatio = .82f, stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "Olive segment",
    )
    Row(
        group.height(IntrinsicSize.Min).drawBehind {
            val width = size.width / options.size
            val x = if (layoutDirection == LayoutDirection.Ltr) position * width else size.width - (position + 1f) * width
            val outline = thumbShape.createOutline(Size(width, size.height), layoutDirection, this)
            translate(left = x) { drawOutline(outline, thumbColor) }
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
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val labelColor by androidx.compose.animation.animateColorAsState(
        if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        if (motion) androidx.compose.animation.core.tween(180) else snap(),
        label = "Olive segment label",
    )
    Box(
        modifier.clip(OlivePill)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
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
        modifier.fillMaxWidth().padding(horizontal = OliveSpace.xl, vertical = OliveSpace.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        if (!LocalOliveCover.current) OliveShapeIcon(icon, OliveTint.Mint, OliveShapes.Flower, size = 104.dp)
        else Box(Modifier.size(80.dp).oliveLayer(OliveLevel.Card, CircleShape).clip(CircleShape).background(wash), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(32.dp), tint = oliveReadableTint(tint, wash))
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
            style = MaterialTheme.typography.bodyMedium,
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
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = RaisedPaper,
        contentColor = Ink,
        properties = ModalBottomSheetProperties(SecureFlagPolicy.SecureOn, true, true),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.xl)
                .semantics { if (!title.isNullOrBlank()) paneTitle = title },
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            if (!title.isNullOrBlank()) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            }
            if (quickExit == null) content() else {
                val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                if (typing) OliveSheetQuickExit(quickExit)
                // The content shrinks first, so Quick Exit always keeps its place.
                Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg), content = content)
                if (!typing) OliveSheetQuickExit(quickExit)
            }
        }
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
            Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(20.dp))
            Spacer(Modifier.width(OliveSpace.sm))
            Text(stringResource(R.string.quick_exit))
        }
    }
}
