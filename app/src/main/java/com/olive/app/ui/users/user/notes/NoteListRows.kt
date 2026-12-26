// Cards for the notes and incidents board. Bodies always show.
package com.olive.app.ui.users.user.notes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.oliveBump
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.rememberOliveMotion
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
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
    val onAccent = if (isIncident) OliveTint.Gold.onSolid else OliveTint.Olive.onSolid
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Row(
            modifier = Modifier.clip(OlivePill).background(accent)
                .padding(horizontal = 10.dp, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(noteKindIcon(kind), contentDescription = null, tint = onAccent, modifier = Modifier.size(18.dp))
            Text(
                stringResource(if (isIncident) R.string.incident else R.string.note),
                style = MaterialTheme.typography.labelMedium,
                color = onAccent,
                fontWeight = FontWeight.Bold,
            )
        }
        if (attachments > 0) Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                Icons.Outlined.AttachFile,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(20.dp).testTag(attachmentTag),
            )
            val count = stringResource(R.string.note_attachment_count, attachments)
            // Spoken as text so it does not replace the note's title and preview.
            Text(
                attachments.toString(),
                Modifier.clearAndSetSemantics { text = AnnotatedString(count) },
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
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

/** Private text behind soft placeholder lines, with a control that shows or hides it. Documents use it. */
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
    val press = rememberOliveInteraction()
    Column(Modifier.fillMaxWidth()) {
        if (revealed) NoteBodyPreview(body, maxLines, textModifier) else HiddenLines(accent)
        // Only the pill reveals. The rest of the card still opens the entry.
        Box(
            Modifier.heightIn(min = 48.dp).clip(OlivePill)
                .testTag(toggleTag)
                .semantics { contentDescription = label }
                .clickable(
                    interactionSource = press,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = onToggle,
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                Modifier.olivePress(press, depth = .04f)
                    .oliveLayer(OliveLevel.Group, OlivePill, rim = false)
                    .clip(OlivePill).background(ElevatedPaper)
                    .border(1.dp, accent.copy(alpha = .38f), OlivePill)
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

/** Date, time and place of an incident. */
@Composable
private fun IncidentLine(entry: PrivateEntry) {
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
    val shape = oliveCorners(22.dp)
    val primary = MaterialTheme.colorScheme.primary
    val motion = rememberOliveMotion()
    // A chosen card steps back a little, so the selection is easy to see.
    val step by animateFloatAsState(
        if (chosen) .96f else 1f,
        if (motion) spring(dampingRatio = .6f, stiffness = 500f) else snap(),
        label = "note chosen",
    )
    val press = rememberOliveInteraction()
    CompositionLocalProvider(LocalContentColor provides Ink) {
        Column(
            modifier.fillMaxWidth()
                .graphicsLayer { scaleX = step; scaleY = step }
                .olivePress(press, depth = .025f)
                .oliveLayer(OliveLevel.Card, shape, rim = false)
                .clip(shape)
                .background(noteShade(entry.kind))
                .border(
                    if (chosen) 3.dp else 1.dp,
                    if (chosen) primary else noteAccent(entry.kind).copy(alpha = .18f),
                    shape,
                )
                .combinedClickable(
                    interactionSource = press,
                    indication = LocalIndication.current,
                    onClick = onClick,
                    onLongClick = onSelect,
                    onLongClickLabel = if (onSelect != null) stringResource(R.string.notes_keep_select) else null,
                )
                .padding(start = OliveSpace.lg, end = OliveSpace.xs, top = OliveSpace.xs, bottom = OliveSpace.xs),
            content = content,
        )
    }
}

/**
 * One of the user's own notes or incidents. Attachment thumbnails stay blurred.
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
                        modifier = Modifier.oliveBump(chosen),
                    )
                }
            } else {
                IconButton(onClick = pin, modifier = Modifier.size(48.dp).testTag("private_pin")) {
                    Icon(
                        if (entry.pinned) Icons.Filled.FilledPushPin else Icons.Outlined.PushPin,
                        stringResource(if (entry.pinned) R.string.ui_unpin_entry else R.string.ui_pin_entry),
                        tint = if (entry.pinned) MaterialTheme.colorScheme.primary else Muted,
                        modifier = Modifier.size(24.dp).oliveBump(entry.pinned),
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(end = OliveSpace.md, bottom = OliveSpace.md),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoteKindLine(entry.kind, entry.attachmentIds.size, "private_entry_attachment_icon")
            IncidentLine(entry)
            NoteBodyPreview(entry.body, if (compact) 8 else 12)
            if (entry.attachmentIds.isNotEmpty() && documentsController != null) {
                NoteAttachmentPreviewStrip(
                    attachmentIds = entry.attachmentIds,
                    viewerUid = viewerUid,
                    controller = documentsController,
                )
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Text(
                    (if (entry.edits.isNotEmpty()) "${stringResource(R.string.edited)} · " else "") +
                        (if (compact) shortDate else formatter).format(Instant.ofEpochMilli(entry.updatedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
                if (!compact && !selecting && entry.edits.isNotEmpty()) TextButton(
                    onClick = openLog,
                    contentPadding = PaddingValues(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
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

/** A read-only note or incident another account shared with this user. */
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
            Modifier.fillMaxWidth().padding(top = OliveSpace.md, end = OliveSpace.md, bottom = OliveSpace.md),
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
            IncidentLine(entry)
            NoteBodyPreview(entry.body, 8)
            if (entry.attachmentIds.isNotEmpty() && documentsController != null) {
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
