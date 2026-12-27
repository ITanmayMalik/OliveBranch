// Full-screen note and incident editor: words on paper in the colour of their kind, with a fixed bar of tools at the bottom.
package com.olive.app.ui.users.user.notes

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.olive.app.ui.shared.OliveArrive
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.rememberOliveMotion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.PushPin as FilledPushPin
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LocalPrivateBarFooter
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.location.AddressSuggestion
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalBottomEndReserve
import com.olive.app.ui.shared.LocalTopEndReserve
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveActionSurface
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledIconButton as FilledIconButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveBackPreview
import com.olive.app.ui.shared.oliveErrorShake
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.dashboard.aboveQuickExit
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
    onAttachPhotos: () -> Unit,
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
    val context = LocalContext.current
    val motion = rememberOliveMotion()
    // The page grows out of the board, like a card being opened.
    val opening = remember { Animatable(if (isMotionEnabled(context)) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (motion) opening.animateTo(1f, tween(300, easing = OliveArrive))
    }
    val paperFill by animateColorAsState(
        noteShade(kind),
        if (motion) tween(220) else snap(),
        label = "note paper shade",
    )
    val paperAccent by animateColorAsState(
        noteAccent(kind),
        if (motion) tween(220) else snap(),
        label = "note paper accent",
    )
    val paperShape = oliveBlockShape()
    Column(
        Modifier.fillMaxSize()
            .graphicsLayer {
                alpha = opening.value
                scaleX = .94f + .06f * opening.value
                scaleY = scaleX
            }
            .oliveBackPreview(backProgress).background(MaterialTheme.colorScheme.background).aboveQuickExit(),
    ) {
        EditorTopBar(session, entry, editingId, formatter, editorTitleFocus, onBack, onTrash, onSave)
        if (scrolled) HorizontalDivider(color = OliveHairline)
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
                Column(
                    Modifier.fillMaxWidth()
                        .oliveLayer(OliveLevel.Card, paperShape, rim = false)
                        .clip(paperShape)
                        .background(paperFill)
                        .border(1.dp, paperAccent.copy(alpha = .22f), paperShape)
                        .padding(OliveSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { onTitleChange(it.take(120)) },
                        label = { Text(stringResource(R.string.title_optional)) },
                        textStyle = MaterialTheme.typography.titleLarge,
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        colors = oliveTextFieldColors(),
                        enabled = !session.busy,
                        modifier = Modifier.fillMaxWidth().testTag("private_entry_title").keepVisibleWhileTyping(),
                    )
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
                            shape = MaterialTheme.shapes.medium,
                            colors = oliveTextFieldColors(),
                            // Shorter for incidents, so the date and place cards stay in view below it.
                            modifier = Modifier.fillMaxWidth().heightIn(min = if (incident) 128.dp else 240.dp)
                                .testTag("private_entry_body").then(shake).keepVisibleWhileTyping(),
                            enabled = !session.busy,
                        )
                    }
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
            if (selectedAttachments.isNotEmpty()) item {
                OliveSection {
                    Column(
                        Modifier.fillMaxWidth().padding(OliveSpace.lg),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Text(
                            stringResource(R.string.notes_keep_files),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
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
                    modifier = Modifier.fillMaxWidth().padding(top = OliveSpace.sm).heightIn(min = 56.dp)
                        .testTag("save_private_entry"),
                ) {
                    Text(
                        stringResource(if (editingId == null) R.string.save_private_entry else R.string.update_private_entry),
                        fontWeight = FontWeight.Bold,
                    )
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
            checklist = hasChecklist(body),
            canAttach = uid != null && !session.busy,
            onPhotos = onAttachPhotos,
            onUpload = onOpenAttachments,
            onChecklist = onToggleChecklist,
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
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = OliveSpace.lg)
            .padding(end = LocalTopEndReserve.current),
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
                fontWeight = FontWeight.Bold,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (entry != null) IconButton(
            onClick = { onTrash(entry) },
            enabled = !session.busy,
            modifier = Modifier.testTag("delete_private_entry"),
        ) { Icon(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_move_to_trash)) }
        // Long notes push the Save button far down, so saving is always within reach here too.
        FilledIconButton(
            onClick = onSave,
            enabled = !session.busy,
            modifier = Modifier.testTag("save_private_entry_top"),
        ) {
            Icon(
                Icons.Outlined.Check,
                stringResource(if (editingId == null) R.string.save_private_entry else R.string.update_private_entry),
            )
        }
    }
    // The frame puts its status strip and any emergency result here, so neither is hidden while editing.
    LocalPrivateBarFooter.current?.invoke()
}

/** Fixed bar of equal buttons. Large text puts at most three in a row. */
@Composable
private fun EditorToolbar(
    session: SessionViewModel,
    entry: PrivateEntry?,
    checklist: Boolean,
    canAttach: Boolean,
    onPhotos: () -> Unit,
    onUpload: () -> Unit,
    onChecklist: () -> Unit,
    onShare: (PrivateEntry) -> Unit,
    onTrash: (PrivateEntry) -> Unit,
    onOpenLog: (String) -> Unit,
) {
    val enabled = !session.busy
    val checklistLabel = stringResource(if (checklist) R.string.notes_keep_hide_boxes else R.string.notes_keep_show_boxes)
    val tools = buildList<@Composable (Modifier) -> Unit> {
        add { size ->
            EditorTool(
                Icons.Outlined.Image, stringResource(R.string.notes_v4_photos), canAttach, onPhotos,
                size.testTag("private_editor_photos"),
            )
        }
        add { size ->
            EditorTool(
                Icons.Outlined.CheckBox, stringResource(R.string.notes_v4_checklist), enabled, onChecklist,
                size.testTag("private_checklist_toggle").semantics {
                    contentDescription = checklistLabel
                    selected = checklist
                },
                active = checklist,
            )
        }
        add { size ->
            EditorTool(
                Icons.Outlined.UploadFile, stringResource(R.string.notes_v4_upload), canAttach, onUpload,
                size.testTag("private_add_attachment"),
            )
        }
        if (entry != null) {
            add { size ->
                EditorTool(
                    if (entry.pinned) Icons.Filled.FilledPushPin else Icons.Outlined.PushPin,
                    stringResource(if (entry.pinned) R.string.notes_v4_unpin else R.string.notes_v4_pin),
                    enabled, { session.togglePrivateEntryPin(entry.id) }, size.testTag("private_pin_editor"),
                )
            }
            add { size -> EditorMoreTool(session, entry, size, onShare, onTrash, onOpenLog) }
        }
    }
    val perRow = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 3 else tools.size
    // Without the keyboard the frame's strip sits under this bar. With it open, Quick Exit sits over the bar's end.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val endPad = if (typing) LocalBottomEndReserve.current.coerceAtLeast(OliveSpace.md) else OliveSpace.md
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            HorizontalDivider(color = OliveHairline)
            Column(
                Modifier.fillMaxWidth()
                    .padding(start = OliveSpace.md, end = endPad, top = OliveSpace.sm, bottom = OliveSpace.sm)
                    .testTag("private_editor_toolbar"),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                tools.chunked(perRow).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        row.forEach { tool -> tool(Modifier.weight(1f).fillMaxHeight()) }
                        repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** Sharing, edit log and trash for a saved entry. */
@Composable
private fun EditorMoreTool(
    session: SessionViewModel,
    entry: PrivateEntry,
    modifier: Modifier,
    onShare: (PrivateEntry) -> Unit,
    onTrash: (PrivateEntry) -> Unit,
    onOpenLog: (String) -> Unit,
) {
    val enabled = !session.busy
    val moreLabel = stringResource(R.string.notes_keep_more)
    var open by remember { mutableStateOf(false) }
    Box(modifier, propagateMinConstraints = true) {
        EditorTool(
            Icons.Outlined.MoreHoriz, stringResource(R.string.notes_v4_more), enabled, { open = true },
            Modifier.testTag("private_editor_more").semantics { contentDescription = moreLabel },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (!session.localMode) ToolMenuItem(
                Icons.Outlined.Share, stringResource(R.string.notes_manage_sharing), enabled,
                Modifier.testTag("private_share_editor"),
            ) {
                open = false
                onShare(entry)
            }
            if (entry.edits.isNotEmpty()) ToolMenuItem(
                Icons.Outlined.History, "${stringResource(R.string.edit_log)} (${entry.edits.size})", enabled,
            ) {
                open = false
                onOpenLog(entry.id)
            }
            ToolMenuItem(Icons.Outlined.DeleteOutline, stringResource(R.string.ui_move_to_trash), enabled) {
                open = false
                onTrash(entry)
            }
        }
    }
}

/** One button of the fixed bar: an icon above a short label, filled while [active]. */
@Composable
private fun EditorTool(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    active: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val green = OliveTint.Olive
    val motion = rememberOliveMotion()
    val content = when {
        !enabled -> scheme.onSurfaceVariant
        active -> scheme.onPrimary
        else -> green.solid
    }
    val fill by animateColorAsState(
        when {
            !enabled -> scheme.surfaceVariant
            active -> scheme.primary
            else -> green.soft
        },
        if (motion) tween(200) else snap(),
        label = "editor tool",
    )
    OliveActionSurface(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.large,
        color = fill,
        contentColor = content,
        border = when {
            active -> null
            enabled -> BorderStroke(1.dp, green.solid.copy(alpha = .24f))
            else -> BorderStroke(1.dp, OliveHairline)
        },
    ) {
        Column(
            Modifier.heightIn(min = 56.dp).padding(horizontal = OliveSpace.xs, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            Icon(icon, null, Modifier.size(24.dp), tint = content)
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = content,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ToolMenuItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        enabled = enabled,
        onClick = onClick,
        modifier = modifier,
    )
}
