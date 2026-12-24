// Full-screen note and incident editor on tinted paper, with a toolbar along the bottom.
package com.olive.app.ui.users.user.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PushPin as FilledPushPin
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LocalPrivateBarFooter
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.location.AddressSuggestion
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveBackPreview
import com.olive.app.ui.shared.oliveCorners
import com.olive.app.ui.shared.oliveErrorShake
import com.olive.app.ui.shared.oliveGlass
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.Status
import com.olive.app.ui.users.user.documents.NoteEditorAttachmentsSection
import java.time.Instant
import java.time.format.DateTimeFormatter

/**
 * Editor for one note or incident: title and body on the page itself, incident cards and files below them.
 */
@Composable
internal fun NoteEditorScreen(
    session: SessionViewModel,
    entry: PrivateEntry?,
    editingId: String?,
    uid: String?,
    formatter: DateTimeFormatter,
    kind: PrivateEntryKind,
    title: String,
    body: String,
    noteShake: Int,
    incidentDate: String,
    incidentTime: String,
    incidentLocation: String,
    incidentLatitude: Double?,
    incidentLongitude: Double?,
    incidentMapOpen: Boolean,
    locationSuggestions: List<AddressSuggestion>,
    locationSearchFailed: Boolean,
    currentLocationPoint: MapLocationPoint?,
    locationLookupFailed: Boolean,
    selectedAttachments: Set<String>,
    backProgress: State<Float>,
    editorTitleFocus: FocusRequester,
    mapTitleFocus: FocusRequester,
    onBack: () -> Unit,
    onShare: (PrivateEntry) -> Unit,
    onTrash: (PrivateEntry) -> Unit,
    onKindChange: (PrivateEntryKind) -> Unit,
    onTitleChange: (String) -> Unit,
    onBodyChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onSelectSuggestion: (AddressSuggestion) -> Unit,
    onRetryLocationSearch: () -> Unit,
    onToggleMap: () -> Unit,
    onPickMapPoint: (Double, Double) -> Unit,
    onOpenAttachments: () -> Unit,
    onOpenDocument: (SafetyDocument) -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onSave: () -> Unit,
    onOpenLog: (String) -> Unit,
) {
    val editorListState = rememberLazyListState()
    val scrolled by remember {
        derivedStateOf { editorListState.firstVisibleItemIndex > 0 || editorListState.firstVisibleItemScrollOffset > 0 }
    }
    val incident = kind == PrivateEntryKind.Incident
    // Opening a saved checklist must not raise the keyboard, only making one here does.
    var checklistStarted by remember { mutableStateOf(false) }
    val onToggleChecklist = {
        val next = if (hasChecklist(body)) withoutCheckboxes(body) else toChecklist(body)
        // The added marks could push a very long note past its limit, and cutting it would lose words.
        if (next.length <= NOTE_BODY_LIMIT) {
            checklistStarted = true
            onBodyChange(next)
        }
    }
    Column(Modifier.fillMaxSize().oliveBackPreview(backProgress).background(noteShade(editingId, kind))) {
        EditorTopBar(session, entry, editingId, formatter, editorTitleFocus, onBack, onTrash, onSave)
        if (scrolled) HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = .22f))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().testTag("private_editor_list").oliveScrollbar(editorListState),
            state = editorListState,
            contentPadding = PaddingValues(
                start = OliveSpace.lg, end = OliveSpace.lg, top = OliveSpace.xs, bottom = OliveSpace.xxl,
            ),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            item { EntryKindSegmented(kind = kind, onSelect = onKindChange) }
            item {
                OutlinedTextField(
                    value = title,
                    onValueChange = { onTitleChange(it.take(120)) },
                    label = { Text(stringResource(R.string.title_optional)) },
                    textStyle = MaterialTheme.typography.titleLarge,
                    singleLine = true,
                    colors = borderlessFieldColors(),
                    enabled = !session.busy,
                    modifier = Modifier.fillMaxWidth().testTag("private_entry_title").keepVisibleWhileTyping(),
                )
            }
            item {
                val bodyMissing = noteShake > 0 && withoutBlankChecks(body).isBlank()
                val shake = Modifier.oliveErrorShake(if (bodyMissing) noteShake else 0)
                val bodyLabel = stringResource(
                    if (incident) R.string.incident_body_required else R.string.note_content_required,
                )
                if (hasChecklist(body)) {
                    Column(shake) {
                        if (bodyMissing) Text(
                            bodyLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(horizontal = OliveSpace.lg),
                        )
                        NoteChecklistEditor(body, !session.busy, checklistStarted, onBodyChange)
                    }
                } else {
                    OutlinedTextField(
                        value = body,
                        onValueChange = {
                            val next = it.take(NOTE_BODY_LIMIT)
                            if (hasChecklist(next)) checklistStarted = true
                            onBodyChange(next)
                        },
                        label = { Text(bodyLabel) },
                        isError = bodyMissing,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        colors = borderlessFieldColors(),
                        // Shorter for incidents, so the date and place cards stay in view below it.
                        modifier = Modifier.fillMaxWidth().heightIn(min = if (incident) 128.dp else 240.dp)
                            .testTag("private_entry_body").then(shake).keepVisibleWhileTyping(),
                        enabled = !session.busy,
                    )
                }
            }
            if (incident) {
                item {
                    IncidentTimeCard(incidentDate, incidentTime, !session.busy, onDateChange, onTimeChange)
                }
                item {
                    IncidentPlaceCard(
                        session = session,
                        incidentLocation = incidentLocation,
                        incidentLatitude = incidentLatitude,
                        incidentLongitude = incidentLongitude,
                        incidentMapOpen = incidentMapOpen,
                        locationSuggestions = locationSuggestions,
                        locationSearchFailed = locationSearchFailed,
                        currentLocationPoint = currentLocationPoint,
                        locationLookupFailed = locationLookupFailed,
                        mapTitleFocus = mapTitleFocus,
                        onLocationChange = onLocationChange,
                        onSelectSuggestion = onSelectSuggestion,
                        onRetryLocationSearch = onRetryLocationSearch,
                        onToggleMap = onToggleMap,
                        onPickMapPoint = onPickMapPoint,
                    )
                }
            }
            if (incident || selectedAttachments.isNotEmpty()) item {
                OliveSection {
                    Column(
                        Modifier.fillMaxWidth().padding(OliveSpace.lg),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Text(
                            stringResource(R.string.notes_keep_files),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (incident) Text(
                            stringResource(R.string.incident_attachments_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                        NoteEditorAttachmentsSection(
                            selectedAttachments = selectedAttachments,
                            documents = session.documents.state.files,
                            controller = session.documents,
                            onOpenDocument = onOpenDocument,
                            onRemoveAttachment = onRemoveAttachment,
                        )
                    }
                }
            }
            item {
                Button(
                    onClick = onSave,
                    enabled = !session.busy,
                    modifier = Modifier.fillMaxWidth().padding(top = OliveSpace.sm).heightIn(min = 52.dp)
                        .testTag("save_private_entry"),
                ) {
                    Text(stringResource(if (editingId == null) R.string.save_private_entry else R.string.update_private_entry))
                }
            }
            if (entry?.edits?.isNotEmpty() == true) item {
                TextButton(
                    onClick = { onOpenLog(entry.id) },
                    modifier = Modifier.fillMaxWidth().testTag("private_edit_log"),
                ) {
                    Text("${stringResource(R.string.edit_log)} (${entry.edits.size})")
                }
            }
            item { Status(session) }
        }
        EditorToolbar(
            session = session,
            entry = entry,
            incident = incident,
            checklist = hasChecklist(body),
            canAttach = uid != null && !session.busy,
            onAttach = onOpenAttachments,
            onChecklist = onToggleChecklist,
            onIncident = { onKindChange(PrivateEntryKind.Incident) },
            onShare = onShare,
            onTrash = onTrash,
            onOpenLog = onOpenLog,
        )
    }
}

@Composable
private fun EditorTopBar(
    session: SessionViewModel,
    entry: PrivateEntry?,
    editingId: String?,
    formatter: DateTimeFormatter,
    titleFocus: FocusRequester,
    onBack: () -> Unit,
    onTrash: (PrivateEntry) -> Unit,
    onSave: () -> Unit,
) {
    val pageTitle = stringResource(if (editingId == null) R.string.new_private_entry else R.string.edit_private_entry)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = OliveSpace.lg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("private_notes_back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.all_notes))
        }
        Column(Modifier.weight(1f)) {
            Text(
                pageTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("private_editor_title")
                    .focusRequester(titleFocus).focusable()
                    .semantics {
                        heading()
                        paneTitle = pageTitle
                    },
            )
            if (entry != null) Text(
                stringResource(R.string.notes_keep_edited_at, formatter.format(Instant.ofEpochMilli(entry.updatedAt))),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
        if (entry != null) IconButton(
            onClick = { onTrash(entry) },
            enabled = !session.busy,
            modifier = Modifier.testTag("delete_private_entry"),
        ) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_move_to_trash)) }
        // Long notes push the Save button far down, so saving is always within reach here too.
        IconButton(
            onClick = onSave,
            enabled = !session.busy,
            modifier = Modifier.testTag("save_private_entry_top"),
        ) {
            Icon(
                Icons.Outlined.Check,
                stringResource(if (editingId == null) R.string.save_private_entry else R.string.update_private_entry),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
    // The frame puts its status strip and any emergency result here, so neither is hidden while editing.
    LocalPrivateBarFooter.current?.invoke()
}

/** Bottom tools. The row wraps when a narrow screen or the round menu button leaves too little width. */
@Composable
private fun EditorToolbar(
    session: SessionViewModel,
    entry: PrivateEntry?,
    incident: Boolean,
    checklist: Boolean,
    canAttach: Boolean,
    onAttach: () -> Unit,
    onChecklist: () -> Unit,
    onIncident: () -> Unit,
    onShare: (PrivateEntry) -> Unit,
    onTrash: (PrivateEntry) -> Unit,
    onOpenLog: (String) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val enabled = !session.busy
    val checklistLabel = stringResource(if (checklist) R.string.notes_keep_hide_boxes else R.string.notes_keep_show_boxes)
    var addOpen by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    FlowRow(
        Modifier.fillMaxWidth()
            .padding(start = OliveSpace.md, end = noteBarEndClearance(), top = OliveSpace.xs, bottom = 10.dp)
            .oliveGlass(oliveCorners(28.dp), 12.dp, primary)
            .padding(OliveSpace.xs).testTag("private_editor_toolbar"),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            IconButton(onClick = { addOpen = true }, enabled = enabled, modifier = Modifier.testTag("private_editor_add")) {
                Icon(Icons.Outlined.AddBox, stringResource(R.string.notes_keep_add), tint = primary)
            }
            DropdownMenu(expanded = addOpen, onDismissRequest = { addOpen = false }) {
                ToolMenuItem(Icons.Outlined.AttachFile, stringResource(R.string.notes_keep_add_file), canAttach) {
                    addOpen = false
                    onAttach()
                }
                ToolMenuItem(Icons.Outlined.CheckBox, checklistLabel, enabled) {
                    addOpen = false
                    onChecklist()
                }
                if (!incident) ToolMenuItem(
                    Icons.Outlined.GppMaybe, stringResource(R.string.notes_keep_add_incident), enabled,
                ) {
                    addOpen = false
                    onIncident()
                }
            }
        }
        IconButton(onClick = onAttach, enabled = canAttach, modifier = Modifier.testTag("private_add_attachment")) {
            Icon(Icons.Outlined.AttachFile, stringResource(R.string.add_attachment), tint = primary)
        }
        IconButton(onClick = onChecklist, enabled = enabled, modifier = Modifier.testTag("private_checklist_toggle")) {
            Icon(Icons.Outlined.CheckBox, checklistLabel, tint = primary)
        }
        if (entry != null) {
            IconButton(
                onClick = { session.togglePrivateEntryPin(entry.id) },
                enabled = enabled,
                modifier = Modifier.testTag("private_pin_editor"),
            ) {
                Icon(
                    if (entry.pinned) Icons.Filled.FilledPushPin else Icons.Outlined.PushPin,
                    stringResource(if (entry.pinned) R.string.ui_unpin_entry else R.string.ui_pin_entry),
                    tint = primary,
                )
            }
            if (!session.localMode) IconButton(
                onClick = { onShare(entry) },
                enabled = enabled,
                modifier = Modifier.testTag("private_share_editor"),
            ) {
                Icon(Icons.Outlined.Share, stringResource(R.string.notes_manage_sharing), tint = primary)
            }
            Box {
                IconButton(
                    onClick = { moreOpen = true },
                    enabled = enabled,
                    modifier = Modifier.testTag("private_editor_more"),
                ) {
                    Icon(Icons.Outlined.MoreVert, stringResource(R.string.notes_keep_more), tint = primary)
                }
                DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                    if (entry.edits.isNotEmpty()) ToolMenuItem(
                        Icons.Outlined.History, "${stringResource(R.string.edit_log)} (${entry.edits.size})", enabled,
                    ) {
                        moreOpen = false
                        onOpenLog(entry.id)
                    }
                    ToolMenuItem(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_move_to_trash), enabled) {
                        moreOpen = false
                        onTrash(entry)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolMenuItem(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        enabled = enabled,
        onClick = onClick,
    )
}
