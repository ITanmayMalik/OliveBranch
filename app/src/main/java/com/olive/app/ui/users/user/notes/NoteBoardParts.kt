// Search bar, filter chips, selection bar, new entry buttons and quick note bar for the notes board.
package com.olive.app.ui.users.user.notes

import com.olive.app.ui.shared.OlivePill
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.PushPin as FilledPushPin
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalBottomEndReserve
import com.olive.app.ui.shared.LocalTopEndReserve
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCurve
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveIdea
import com.olive.app.ui.shared.OliveOutlinedIconButton as OutlinedIconButton
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveShapes
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveCorners
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.walkthroughTarget

/** Bold heading above a group of cards. */
@Composable
internal fun NoteGroupHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = OliveSpace.xs, top = OliveSpace.sm)
            .semantics { heading() },
    )
}

/** Selects the label resource for the note or incident filter. */
internal fun noteBoardKindLabel(kind: PrivateEntryKind?): Int = when (kind) {
    PrivateEntryKind.Note -> R.string.notes_board_notes
    PrivateEntryKind.Incident -> R.string.notes_board_incidents
    null -> R.string.notes_keep_all
}

/** Outlined search field with sort and view buttons beside it, with the kind filters below it. */
@Composable
internal fun NoteBoardControls(
    search: String,
    kind: PrivateEntryKind?,
    newestFirst: Boolean,
    gridView: Boolean,
    onSearchChange: (String) -> Unit,
    onKindChange: (PrivateEntryKind?) -> Unit,
    onOrderChange: (Boolean) -> Unit,
    onToggleGridView: () -> Unit,
) {
    // Beside two buttons, enlarged search words would have almost no room left.
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val field: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            search,
            { onSearchChange(it.take(200)) },
            modifier = modifier.testTag("private_notes_search").keepVisibleWhileTyping(),
            placeholder = { Text(stringResource(R.string.search_notes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Outlined.Search, null, tint = MaterialTheme.colorScheme.primary) },
            singleLine = true,
            colors = oliveTextFieldColors(),
            trailingIcon = if (search.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.clear_search))
                    }
                }
            } else null,
        )
    }
    val buttons: @Composable RowScope.() -> Unit = {
        NoteSortButton(newestFirst, onOrderChange)
        OutlinedIconButton(onClick = onToggleGridView, modifier = Modifier.testTag("private_view_toggle")) {
            Icon(
                if (gridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                contentDescription = stringResource(if (gridView) R.string.plan_view_list else R.string.plan_view_grid),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
    Column(
        Modifier.fillMaxWidth().walkthroughTarget("notes_board_controls"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        if (stacked) {
            field(Modifier.fillMaxWidth())
            Row(
                Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                content = buttons,
            )
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                field(Modifier.weight(1f))
                buttons()
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            listOf(null, PrivateEntryKind.Note, PrivateEntryKind.Incident).forEach { option ->
                val chosen = option == kind
                FilterChip(
                    selected = chosen,
                    onClick = { onKindChange(option) },
                    label = {
                        Text(
                            stringResource(noteBoardKindLabel(option)),
                            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    },
                    leadingIcon = if (chosen || option != null) {
                        {
                            Icon(
                                if (chosen || option == null) Icons.Outlined.Check else noteKindIcon(option),
                                null, Modifier.size(20.dp),
                            )
                        }
                    } else null,
                    colors = oliveFilterChipColors(),
                    shape = OlivePill,
                    border = oliveFilterChipBorder(chosen),
                    modifier = Modifier.heightIn(min = 48.dp)
                        .then(if (option == null) Modifier.walkthroughTarget("private_filter_all") else Modifier)
                        .testTag("private_filter_${option?.name?.lowercase() ?: "all"}"),
                )
            }
        }
    }
}

@Composable
private fun NoteSortButton(newestFirst: Boolean, onOrderChange: (Boolean) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val order = stringResource(if (newestFirst) R.string.notes_board_newest else R.string.notes_board_oldest)
    Box {
        OutlinedIconButton(
            onClick = { open = true },
            modifier = Modifier.testTag("private_sort").semantics { stateDescription = order },
        ) {
            Icon(
                Icons.AutoMirrored.Outlined.Sort,
                stringResource(R.string.notes_keep_sort),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(true, false).forEach { newest ->
                val current = newestFirst == newest
                DropdownMenuItem(
                    text = {
                        Text(stringResource(if (newest) R.string.notes_board_newest else R.string.notes_board_oldest))
                    },
                    trailingIcon = if (current) {
                        { Icon(Icons.Outlined.Check, null) }
                    } else null,
                    onClick = {
                        onOrderChange(newest)
                        open = false
                    },
                    modifier = Modifier
                        .testTag(if (newest) "private_sort_newest" else "private_sort_oldest")
                        .semantics { selected = current },
                )
            }
        }
    }
}

/**
 * Replaces the page bar while cards are selected.
 *
 * @param onShare Opens sharing, or null when it does not apply. The sharing dialog handles one entry at a time.
 */
@Composable
internal fun NoteSelectionBar(
    count: Int,
    allPinned: Boolean,
    enabled: Boolean,
    onClear: () -> Unit,
    onPin: () -> Unit,
    onShare: (() -> Unit)?,
    onTrash: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs)
            .padding(end = LocalTopEndReserve.current)
            .clip(oliveCorners(28.dp))
            .background(OliveTint.Mint.soft)
            .heightIn(min = 56.dp).padding(horizontal = OliveSpace.xs).testTag("private_selection_bar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClear, modifier = Modifier.testTag("private_selection_clear")) {
            Icon(Icons.Outlined.Close, stringResource(R.string.notes_keep_clear_selection))
        }
        Text(
            pluralStringResource(R.plurals.notes_keep_selected, count, count),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(horizontal = OliveSpace.xs)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        IconButton(onClick = onPin, enabled = enabled, modifier = Modifier.testTag("private_selection_pin")) {
            Icon(
                if (allPinned) Icons.Filled.FilledPushPin else Icons.Outlined.PushPin,
                stringResource(if (allPinned) R.string.ui_unpin_entry else R.string.ui_pin_entry),
            )
        }
        if (onShare != null) {
            IconButton(onClick = onShare, enabled = enabled, modifier = Modifier.testTag("private_selection_share")) {
                Icon(Icons.Outlined.Share, stringResource(R.string.notes_manage_sharing))
            }
        }
        IconButton(onClick = onTrash, enabled = enabled, modifier = Modifier.testTag("private_selection_trash")) {
            Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_move_to_trash))
        }
    }
}

/** Four short prompts on coloured blocks, so the quiet part of the board has useful things to write about. */
@Composable
internal fun WorthWritingDown() {
    val ideas = listOf(
        OliveIdea(stringResource(R.string.notes_expressive_when), Icons.Outlined.CalendarMonth, OliveTint.Sun, OliveShapes.Burst),
        OliveIdea(stringResource(R.string.notes_expressive_said), Icons.Outlined.Chat, OliveTint.Rose, OliveShapes.Clover),
        OliveIdea(stringResource(R.string.notes_expressive_saw), Icons.Outlined.Visibility, OliveTint.Sky, OliveShapes.Flower),
        OliveIdea(stringResource(R.string.notes_expressive_photos), Icons.Outlined.CameraAlt, OliveTint.Mint, OliveShapes.Cookie),
    )
    Column(Modifier.fillMaxWidth().padding(top = OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(
            stringResource(R.string.notes_expressive_heading),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        ideas.chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                pair.forEach { idea ->
                    OliveBlock(
                        tint = idea.tint,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        curve = OliveCurve.BottomEnd,
                    ) {
                        OliveShapeIcon(idea.icon, idea.tint, idea.shape, size = 56.dp, solid = true)
                        Text(idea.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Opens the full editor for either kind. Each button keeps the colour and icon its cards use. */
@Composable
internal fun NewEntryButtons(enabled: Boolean, onNote: () -> Unit, onIncident: () -> Unit) {
    val button: @Composable (Modifier, PrivateEntryKind, Int, () -> Unit) -> Unit = { modifier, kind, label, onClick ->
        // The orange accent is dark enough for text only, so the incident button fills with its paper instead.
        val incident = kind == PrivateEntryKind.Incident
        Button(
            onClick = onClick,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (incident) noteShade(kind) else noteAccent(kind),
                contentColor = if (incident) noteAccent(kind) else MaterialTheme.colorScheme.onPrimary,
            ),
            border = if (incident && enabled) BorderStroke(1.5.dp, noteAccent(kind)) else null,
            contentPadding = PaddingValues(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
            modifier = modifier.heightIn(min = 52.dp),
        ) {
            Icon(noteKindIcon(kind), null, Modifier.size(24.dp))
            Text(
                stringResource(label),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(start = OliveSpace.sm),
            )
        }
    }
    val note = Modifier.walkthroughTarget("new_private_entry").testTag("new_private_entry")
    val incident = Modifier.testTag("new_private_incident")
    val page = Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        Column(page, verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            button(note.fillMaxWidth(), PrivateEntryKind.Note, R.string.notes_v4_new_note, onNote)
            button(incident.fillMaxWidth(), PrivateEntryKind.Incident, R.string.notes_v4_new_incident, onIncident)
        }
    } else {
        Row(page.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            button(note.weight(1f).fillMaxHeight(), PrivateEntryKind.Note, R.string.notes_v4_new_note, onNote)
            button(incident.weight(1f).fillMaxHeight(), PrivateEntryKind.Incident, R.string.notes_v4_new_incident, onIncident)
        }
    }
}

/**
 * Bottom bar that writes and saves a plain note without leaving the board.
 *
 * @param lifted Whether to make room for the Undo message, which would otherwise cover the bar.
 */
@Composable
internal fun QuickNoteBar(
    text: String,
    enabled: Boolean,
    lifted: Boolean,
    onTextChange: (String) -> Unit,
    onSave: () -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val lift by animateDpAsState(
        targetValue = if (lifted) 72.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) else 0.dp,
        animationSpec = if (motion) tween(180) else snap(),
        label = "Quick note bar lift",
    )
    // With the keyboard open the board's strip under the bar is gone, so Quick Exit sits over this bar's end.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val endPad = if (typing) LocalBottomEndReserve.current.coerceAtLeast(OliveSpace.lg) else OliveSpace.lg
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            HorizontalDivider(color = OliveHairline)
            Row(
                Modifier.fillMaxWidth()
                    .padding(start = OliveSpace.lg, end = endPad, top = OliveSpace.sm, bottom = OliveSpace.sm + lift),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
                    placeholder = { Text(stringResource(R.string.notes_keep_take_note)) },
                    maxLines = 4,
                    colors = oliveTextFieldColors(),
                    enabled = enabled,
                    modifier = Modifier.weight(1f).testTag("quick_note_text"),
                )
                Button(
                    onClick = onSave,
                    enabled = enabled && text.isNotBlank(),
                    modifier = Modifier.heightIn(min = 52.dp).testTag("quick_note_save"),
                ) { Text(stringResource(R.string.save)) }
            }
        }
    }
}
