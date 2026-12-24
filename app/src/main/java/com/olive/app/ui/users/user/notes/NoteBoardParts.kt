// Search bar, filter chips, selection bar and quick capture bar for the notes board.
package com.olive.app.ui.users.user.notes

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.PushPin as FilledPushPin
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveCorners
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.oliveGlass
import com.olive.app.ui.shared.walkthroughTarget

/** Small heading above a group of cards. */
@Composable
internal fun NoteGroupHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = Muted,
        modifier = Modifier.padding(start = OliveSpace.xs, top = OliveSpace.sm)
            .semantics { heading() },
    )
}

/** Fields without a visible box, so the paper or glass behind them shows through. */
@Composable
internal fun borderlessFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    disabledContainerColor = Color.Transparent,
    errorContainerColor = Color.Transparent,
    focusedBorderColor = Color.Transparent,
    unfocusedBorderColor = Color.Transparent,
    disabledBorderColor = Color.Transparent,
)

/** Selects the label resource for the note or incident filter. */
internal fun noteBoardKindLabel(kind: PrivateEntryKind?): Int = when (kind) {
    PrivateEntryKind.Note -> R.string.notes_board_notes
    PrivateEntryKind.Incident -> R.string.notes_board_incidents
    null -> R.string.notes_keep_all
}

/** End margin of the bottom bars. The private frame already keeps them above its corner buttons. */
internal fun noteBarEndClearance(): Dp = OliveSpace.lg

/** Search, sort and view switch in one rounded bar, with the kind filters below it. */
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
            colors = borderlessFieldColors(),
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
        IconButton(onClick = onToggleGridView, modifier = Modifier.testTag("private_view_toggle")) {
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
        val bar = Modifier.fillMaxWidth().oliveGlass(oliveCorners(28.dp), 8.dp)
        if (stacked) {
            Column(bar) {
                field(Modifier.fillMaxWidth())
                Row(Modifier.align(Alignment.End).padding(horizontal = OliveSpace.sm), content = buttons)
            }
        } else {
            Row(bar.padding(end = OliveSpace.sm), verticalAlignment = Alignment.CenterVertically) {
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
                    leadingIcon = if (chosen) {
                        { Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }
                    } else null,
                    colors = oliveFilterChipColors(),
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
        IconButton(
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
            .oliveGlass(oliveCorners(28.dp), 8.dp, MaterialTheme.colorScheme.primary)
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

/**
 * Bottom bar that starts a note, with shortcuts for the other kinds of entry.
 *
 * @param lifted Whether to make room for the Undo message, which would otherwise cover the bar.
 */
@Composable
internal fun NoteCaptureBar(
    enabled: Boolean,
    canAttach: Boolean,
    lifted: Boolean,
    onNote: () -> Unit,
    onChecklist: () -> Unit,
    onAttachment: () -> Unit,
    onIncident: () -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val fontScale = LocalDensity.current.fontScale
    val lift by animateDpAsState(
        targetValue = if (lifted) 72.dp * fontScale.coerceAtLeast(1f) else 0.dp,
        animationSpec = if (motion) tween(180) else snap(),
        label = "Notes capture bar lift",
    )
    val main: @Composable (Modifier) -> Unit = { modifier ->
        Box(
            modifier.heightIn(min = 56.dp).clip(oliveCorners(28.dp))
                .walkthroughTarget("new_private_entry").testTag("new_private_entry")
                .clickable(enabled = enabled, role = Role.Button, onClick = onNote)
                .padding(start = OliveSpace.xl, end = OliveSpace.sm, top = OliveSpace.sm, bottom = OliveSpace.sm),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                stringResource(R.string.notes_keep_take_note),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
    val shortcuts: @Composable RowScope.() -> Unit = {
        CaptureShortcut(Icons.Outlined.CheckBox, R.string.notes_keep_new_checklist, "new_private_checklist", enabled, onChecklist)
        CaptureShortcut(
            Icons.Outlined.AttachFile, R.string.notes_keep_new_attachment, "new_private_attachment",
            enabled && canAttach, onAttachment,
        )
        CaptureShortcut(Icons.Outlined.GppMaybe, R.string.notes_keep_new_incident, "new_private_incident", enabled, onIncident)
    }
    val bar = Modifier.fillMaxWidth()
        .padding(start = OliveSpace.lg, end = noteBarEndClearance(), top = OliveSpace.sm, bottom = 10.dp + lift)
        .oliveGlass(oliveCorners(28.dp), 12.dp, MaterialTheme.colorScheme.primary)
    if (fontScale >= LARGE_TEXT_SCALE) {
        Column(bar) {
            main(Modifier.fillMaxWidth())
            Row(Modifier.padding(start = OliveSpace.sm, bottom = OliveSpace.xs), content = shortcuts)
        }
    } else {
        Row(bar.padding(end = OliveSpace.xs), verticalAlignment = Alignment.CenterVertically) {
            main(Modifier.weight(1f))
            shortcuts()
        }
    }
}

@Composable
private fun CaptureShortcut(icon: ImageVector, label: Int, tag: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.testTag(tag)) {
        Icon(icon, stringResource(label), tint = MaterialTheme.colorScheme.primary)
    }
}
