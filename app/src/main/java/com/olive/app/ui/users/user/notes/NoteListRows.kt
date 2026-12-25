// Cards for the notes and incidents board, with every body hidden until its owner reveals it.
package com.olive.app.ui.users.user.notes

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PushPin as FilledPushPin
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FolderShared
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.safety.SharedPrivateEntry
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.oliveCorners
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.users.user.documents.NoteAttachmentPreviewStrip
import com.olive.app.ui.users.user.documents.SafetyDocumentsController
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Kind chip with its own icon and name, plus an optional attachment mark. Shared by board and trash cards. */
@Composable
internal fun NoteKindLine(kind: PrivateEntryKind, attachments: Int, attachmentTag: String) {
    val isIncident = kind == PrivateEntryKind.Incident
    val accent = noteAccent(kind)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Row(
            modifier = Modifier.clip(OlivePill).background(ElevatedPaper)
                .border(1.dp, accent.copy(alpha = .5f), OlivePill)
                .padding(horizontal = 10.dp, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(noteKindIcon(kind), contentDescription = null, tint = accent, modifier = Modifier.size(20.dp))
            Text(
                stringResource(if (isIncident) R.string.incident else R.string.note),
                style = MaterialTheme.typography.labelMedium,
                color = accent,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (attachments > 0) Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                Icons.Outlined.AttachFile,
                contentDescription = stringResource(R.string.note_attachment_count, attachments),
                tint = Muted,
                modifier = Modifier.size(20.dp).testTag(attachmentTag),
            )
            Text(attachments.toString(), style = MaterialTheme.typography.labelSmall, color = Muted)
        }
    }
}

/** Soft bars standing in for hidden words. Their widths are fixed, so they say nothing about the real text. */
@Composable
private fun HiddenLines(accent: Color) {
    val ink = accent.copy(alpha = .35f)
    Column(
        Modifier.fillMaxWidth().padding(vertical = OliveSpace.xs),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        listOf(.92f, .78f, .5f).forEach { width ->
            Box(Modifier.fillMaxWidth(width).height(9.dp).clip(OlivePill).background(ink))
        }
    }
}

/** Private text behind soft placeholder lines, with an explicit control that shows or hides it. */
@Composable
internal fun ConcealedNotePreviewRow(
    body: String,
    revealed: Boolean,
    toggleTag: String,
    onToggle: () -> Unit,
    maxLines: Int = 2,
    textModifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val label = stringResource(if (revealed) R.string.profile_private_hide else R.string.profile_private_show)
    Column(Modifier.fillMaxWidth()) {
        if (revealed) NoteBodyPreview(body, maxLines, textModifier) else HiddenLines(accent)
        // Only the pill reveals. The rest of the card still opens the entry.
        Box(
            Modifier.heightIn(min = 48.dp).clip(OlivePill)
                .testTag(toggleTag)
                .semantics { contentDescription = label }
                .clickable(role = Role.Button, onClick = onToggle),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier.clip(OlivePill).background(ElevatedPaper)
                    .border(1.2.dp, accent.copy(alpha = .62f), OlivePill)
                    .padding(horizontal = OliveSpace.md, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    if (revealed) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    stringResource(if (revealed) R.string.notes_keep_hide else R.string.notes_keep_show),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    // The pill already carries the longer spoken label.
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

/** Date, time and place of an incident. Callers show it only after the card is revealed. */
@Composable
private fun RevealedIncidentLine(entry: PrivateEntry) {
    val details = listOf(entry.incidentDate, entry.incidentTime, entry.incidentLocation).filter(String::isNotBlank)
    if (entry.kind != PrivateEntryKind.Incident || details.isEmpty()) return
    Text(
        details.joinToString(" · "),
        style = MaterialTheme.typography.labelMedium,
        color = Muted,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Raised paper in the colour of its kind. It opens on tap and, when [onSelect] is given, selects on a long press. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotePaper(
    entry: PrivateEntry,
    chosen: Boolean,
    onClick: () -> Unit,
    onSelect: (() -> Unit)?,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = oliveCorners(20.dp)
    val primary = MaterialTheme.colorScheme.primary
    CompositionLocalProvider(LocalContentColor provides Ink) {
        Column(
            modifier.fillMaxWidth()
                .oliveLayer(OliveLevel.Card, shape)
                .clip(shape)
                .background(noteShade(entry.kind))
                .then(if (chosen) Modifier.border(3.dp, primary, shape) else Modifier)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onSelect,
                    onLongClickLabel = if (onSelect != null) stringResource(R.string.notes_keep_select) else null,
                )
                .padding(start = 14.dp, end = OliveSpace.xs, top = OliveSpace.xs, bottom = OliveSpace.xs),
            content = content,
        )
    }
}

/**
 * One of the user's own notes or incidents. The body, attachments and incident details stay hidden until revealed.
 *
 * @param compact Whether the card shares its row with others, so it uses shorter dates and leaves out the edit log.
 * @param selecting Whether other cards are being selected, so a tap selects instead of opening.
 * @param onSelect Adds or removes this card from the selection.
 */
@Composable
internal fun PrivateNoteCard(
    entry: PrivateEntry,
    formatter: DateTimeFormatter,
    open: () -> Unit,
    pin: () -> Unit,
    openLog: () -> Unit,
    modifier: Modifier = Modifier,
    viewerUid: String? = null,
    documentsController: SafetyDocumentsController? = null,
    compact: Boolean = false,
    selecting: Boolean = false,
    chosen: Boolean = false,
    onSelect: (() -> Unit)? = null,
) {
    // Kept only while the card is on screen, so leaving the board hides the text again.
    var revealed by remember(entry.id) { mutableStateOf(false) }
    val shortDate = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()) }
    val entryDetails = listOfNotNull(
        stringResource(R.string.pinned).takeIf { entry.pinned },
        formatter.format(Instant.ofEpochMilli(entry.timestamp)),
        stringResource(R.string.note_attachment_count, entry.attachmentIds.size),
    ).joinToString(", ")
    NotePaper(
        entry = entry,
        chosen = chosen,
        onClick = { if (selecting && onSelect != null) onSelect() else open() },
        onSelect = onSelect,
        modifier = modifier.testTag("private_entry_row").semantics {
            stateDescription = entryDetails
            if (selecting) selected = chosen
        },
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(
                entry.title.ifBlank { stringResource(R.string.untitled_entry) },
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(top = OliveSpace.md, bottom = OliveSpace.xs),
            )
            if (selecting) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        if (chosen) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = pin, modifier = Modifier.size(48.dp).testTag("private_pin")) {
                    Icon(
                        if (entry.pinned) Icons.Filled.FilledPushPin else Icons.Outlined.PushPin,
                        stringResource(if (entry.pinned) R.string.ui_unpin_entry else R.string.ui_pin_entry),
                        tint = if (entry.pinned) MaterialTheme.colorScheme.primary else Muted,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(end = 10.dp, bottom = OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoteKindLine(entry.kind, entry.attachmentIds.size, "private_entry_attachment_icon")
            if (revealed) RevealedIncidentLine(entry)
            ConcealedNotePreviewRow(
                body = entry.body,
                revealed = revealed,
                toggleTag = "private_preview_toggle",
                onToggle = { revealed = !revealed },
                maxLines = if (compact) 8 else 12,
                accent = noteAccent(entry.kind),
            )
            if (revealed && entry.attachmentIds.isNotEmpty() && documentsController != null) {
                NoteAttachmentPreviewStrip(
                    attachmentIds = entry.attachmentIds,
                    viewerUid = viewerUid,
                    controller = documentsController,
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (entry.edits.isNotEmpty()) "${stringResource(R.string.edited)} · " else "") +
                        (if (compact) shortDate else formatter).format(Instant.ofEpochMilli(entry.updatedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.weight(1f),
                )
                if (!compact && !selecting && entry.edits.isNotEmpty()) TextButton(
                    onClick = openLog,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier.testTag("private_edit_log"),
                ) {
                    Text(
                        "${stringResource(R.string.edit_log)} (${entry.edits.size})",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

/** A read-only note or incident another account shared with this user, hidden in the same way. */
@Composable
internal fun SharedPrivateNoteCard(
    item: SharedPrivateEntry,
    ownerDisplayName: String,
    formatter: DateTimeFormatter,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    viewerUid: String? = null,
    documentsController: SafetyDocumentsController? = null,
) {
    val entry = item.entry
    var revealed by remember(entry.id) { mutableStateOf(false) }
    val sharedByLabel = stringResource(R.string.notes_shared_by, ownerDisplayName)
    val timestampLabel = formatter.format(Instant.ofEpochMilli(entry.updatedAt))
    NotePaper(
        entry = entry,
        chosen = false,
        onClick = onOpen,
        onSelect = null,
        modifier = modifier.testTag("shared_private_entry_${entry.id}")
            .semantics { stateDescription = "$sharedByLabel, $timestampLabel" },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = OliveSpace.md, end = 10.dp, bottom = OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                entry.title.ifBlank { stringResource(R.string.untitled_entry) },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            NoteKindLine(entry.kind, entry.attachmentIds.size, "shared_private_entry_attachment_icon")
            if (revealed) RevealedIncidentLine(entry)
            ConcealedNotePreviewRow(
                body = entry.body,
                revealed = revealed,
                toggleTag = "shared_private_preview_toggle",
                onToggle = { revealed = !revealed },
                maxLines = 8,
                accent = noteAccent(entry.kind),
            )
            if (revealed && entry.attachmentIds.isNotEmpty() && documentsController != null) {
                NoteAttachmentPreviewStrip(
                    attachmentIds = entry.attachmentIds,
                    viewerUid = viewerUid,
                    controller = documentsController,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Outlined.FolderShared,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    sharedByLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(timestampLabel, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}
