// Shows the user's private notes and incidents board with concealed previews, and owns their editor state.
package com.olive.app.ui.users.user.notes

import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.olive.app.BuildConfig
import com.olive.app.R
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.location.AddressSuggestion
import com.olive.app.data.location.DestinationAutocompleteClient
import com.olive.app.data.location.DeviceLocation
import com.olive.app.data.location.GeoapifyClient
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.LocalWalkthroughDirective
import com.olive.app.ui.shared.LocalOliveUndo
import com.olive.app.ui.shared.rememberOliveBack
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import com.olive.app.ui.users.user.documents.SafetyDocumentUploadFlow
import com.olive.app.ui.users.user.documents.SafetyDocumentViewer
import com.olive.app.ui.users.user.documents.rememberDocumentUploadSources
import java.io.File
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Validates incident date. */
private fun validIncidentDate(value: String) =
    value.isBlank() || com.olive.app.data.account.parseIncidentDate(value) != null

/** Validates incident time. */
private fun validIncidentTime(value: String, saved: String?) =
    value.isBlank() || value == saved || (value.trim().matches(Regex("[0-9]{2}:[0-9]{2}")) &&
        runCatching { LocalTime.parse(value.trim()) }.isSuccess)

private enum class NoteStepAction { Pin, Unpin, Trash, Restore }

/** One change from a multi-select action. Only one can run at a time, so the rest wait in a queue. */
private data class NoteStep(val id: String, val action: NoteStepAction)

/**
 * Notes stay behind the PIN, with a searchable Keep-style board and concealed body previews by default.
 *
 * @param session Session view model that supplies the notes actions and documents.
 */
@Composable
internal fun PrivateNotes(session: SessionViewModel) {
    val uiText = rememberResourceText()
    val offerUndo = LocalOliveUndo.current
    val noteTrashed = stringResource(R.string.undo_note_trashed)
    // A trip to the camera disposes this page, so its draft is picked up once on the way back.
    val draft = remember { session.runtime.state.noteDraft?.takeIf { it.ownerUid == session.coverAccountId } }
    LaunchedEffect(Unit) { session.runtime.state.noteDraft = null }
    var editorOpen by remember { mutableStateOf(draft != null) }
    var editorVersion by remember { mutableIntStateOf(0) }
    var newEntryId by remember { mutableStateOf(draft?.newEntryId ?: java.util.UUID.randomUUID().toString()) }
    var editingId by remember { mutableStateOf(draft?.editingId) }
    var kind by remember { mutableStateOf(draft?.kind ?: PrivateEntryKind.Note) }
    var title by remember { mutableStateOf(draft?.title.orEmpty()) }
    var body by remember { mutableStateOf(draft?.body.orEmpty()) }
    var noteShake by remember { mutableIntStateOf(0) }
    var incidentDate by remember { mutableStateOf(draft?.incidentDate.orEmpty()) }
    var incidentTime by remember { mutableStateOf(draft?.incidentTime.orEmpty()) }
    var incidentLocation by remember { mutableStateOf(draft?.incidentLocation.orEmpty()) }
    var incidentLatitude by remember { mutableStateOf(draft?.incidentLatitude) }
    var incidentLongitude by remember { mutableStateOf(draft?.incidentLongitude) }
    var incidentMapOpen by remember { mutableStateOf(false) }
    var selectedAttachments by remember { mutableStateOf(draft?.selectedAttachments.orEmpty()) }
    var attachmentMenuOpen by rememberSaveable { mutableStateOf(false) }
    var locationSuggestions by remember { mutableStateOf(emptyList<AddressSuggestion>()) }
    var locationSearchRetry by remember { mutableIntStateOf(0) }
    var locationSearchFailed by remember { mutableStateOf(false) }
    // Upload jobs started for this note. Only their own documents are ever attached to it.
    var awaitedUploads by remember { mutableStateOf(setOfNotNull(draft?.cameraUpload)) }
    var currentLocationPoint by remember { mutableStateOf<MapLocationPoint?>(null) }
    var findingLocation by remember { mutableStateOf(false) }
    var locationLookupFailed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var search by rememberSaveable { mutableStateOf("") }
    var shownKind by rememberSaveable { mutableStateOf<PrivateEntryKind?>(null) }
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var gridView by rememberSaveable { mutableStateOf(true) }
    var logEntryId by remember { mutableStateOf<String?>(null) }
    var trashOpen by remember { mutableStateOf(false) }
    var sharingEntry by remember { mutableStateOf<PrivateEntry?>(null) }
    var openedAttachment by remember { mutableStateOf<Pair<SafetyDocument, File>?>(null) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var steps by remember { mutableStateOf(emptyList<NoteStep>()) }
    var trashedTogether by remember { mutableStateOf(emptyList<String>()) }
    val resources = LocalResources.current
    var undoVersion by remember { mutableIntStateOf(0) }
    var undoShown by remember { mutableStateOf(false) }
    val notesListState = rememberLazyStaggeredGridState()
    // Private words, so they stay in memory only and are never written to saved state.
    // The session keeps them while another page is open, and drops them on exit.
    val quickNoteDraft = session.runtime.state.quickNoteDraft?.takeIf { it.ownerUid == session.coverAccountId }
    val quickNote = quickNoteDraft?.text.orEmpty()
    var lastBoardFilter by remember { mutableStateOf(shownKind to newestFirst) }
    LaunchedEffect(shownKind, newestFirst) {
        val current = shownKind to newestFirst
        if (current != lastBoardFilter) {
            lastBoardFilter = current
            notesListState.scrollToItem(0)
        }
    }
    val editorTitleFocus = remember { FocusRequester() }
    val mapTitleFocus = remember { FocusRequester() }
    val formatter = remember {
        DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm z", Locale.getDefault()).withZone(ZoneId.systemDefault())
    }

    /** Opens a new or existing private note in the editor. */
    fun openEditor(entry: PrivateEntry?) {
        session.clearPrivateEntryStatus()
        editorVersion++
        noteShake = 0
        selectedIds = emptySet()
        newEntryId = java.util.UUID.randomUUID().toString()
        awaitedUploads = emptySet()
        editingId = entry?.id
        kind = entry?.kind ?: PrivateEntryKind.Note
        title = entry?.title.orEmpty()
        body = entry?.body.orEmpty()
        incidentDate = entry?.incidentDate.orEmpty()
        incidentTime = entry?.incidentTime.orEmpty()
        incidentLocation = entry?.incidentLocation.orEmpty()
        incidentLatitude = entry?.incidentLatitude
        incidentLongitude = entry?.incidentLongitude
        incidentMapOpen = false
        currentLocationPoint = null
        locationLookupFailed = false
        selectedAttachments = entry?.attachmentIds.orEmpty().toSet()
        editorOpen = true
    }
    /** Offers Undo and lets the quick note bar step out from under the message. */
    fun showUndo(message: String, action: () -> Unit) {
        undoVersion++
        offerUndo(message, action)
    }
    LaunchedEffect(undoVersion) {
        if (undoVersion == 0) return@LaunchedEffect
        undoShown = true
        // As long as the message itself stays up.
        delay(10_000.milliseconds)
        undoShown = false
    }
    // Each saved change marks the session busy, and a second one asked for meanwhile would be ignored.
    LaunchedEffect(steps, session.busy) {
        val step = steps.firstOrNull()
        if (step == null || session.busy) return@LaunchedEffect
        steps = steps.drop(1)
        val entry = session.privateEntries.firstOrNull { it.id == step.id } ?: return@LaunchedEffect
        when (step.action) {
            NoteStepAction.Pin -> if (!entry.pinned) session.togglePrivateEntryPin(step.id)
            NoteStepAction.Unpin -> if (entry.pinned) session.togglePrivateEntryPin(step.id)
            NoteStepAction.Trash -> session.trashPrivateEntry(step.id) {
                trashedTogether = trashedTogether + step.id
                val ids = trashedTogether
                showUndo(resources.getQuantityString(R.plurals.notes_keep_trashed, ids.size, ids.size)) {
                    // Undo also stops whatever is still waiting to be deleted.
                    steps = ids.map { NoteStep(it, NoteStepAction.Restore) }
                }
            }
            NoteStepAction.Restore -> session.restorePrivateEntry(step.id)
        }
    }
    val uid = session.coverAccountId
    val requestLocationPermission = LocalLocationPermissionRequest.current
    /** Puts the map at the last position the phone knows, before any new fix arrives. */
    fun showRecentLocation() {
        if (currentLocationPoint == null) {
            currentLocationPoint = recentMapPoint(context, uid ?: "current", uiText(R.string.current_location))
        }
    }
    /** Displays current location fix on the incident map picker. */
    fun showCurrentLocation() {
        scope.launch {
            if (findingLocation) return@launch
            findingLocation = true
            locationLookupFailed = false
            val requestVersion = editorVersion
            try {
                val granted = requestLocationPermission()
                if (!editorOpen || editorVersion != requestVersion) return@launch
                if (!granted) {
                    locationLookupFailed = true
                    return@launch
                }
                showRecentLocation()
                val fix = DeviceLocation.currentCoordinates(context)
                if (!editorOpen || editorVersion != requestVersion) return@launch
                locationLookupFailed = fix == null
                if (fix != null) currentLocationPoint = MapLocationPoint(
                    uid ?: "current", uiText(R.string.current_location), fix.latitude, fix.longitude,
                    fix.timestamp, true, fix.accuracy,
                )
            } finally {
                findingLocation = false
            }
        }
    }
    LaunchedEffect(uid, session.coverUsername, session.localMode) {
        if (uid != null) {
            session.documents.load(uid, session.coverUsername, session.localMode)
            if (!session.localMode) {
                session.messages.ensureMessagingObservation()
                session.ensureSharedEntriesObservation()
            }
        }
    }
    LaunchedEffect(incidentLocation, kind, locationSearchRetry) {
        locationSearchFailed = false
        val trimmed = incidentLocation.trim()
        if (kind != PrivateEntryKind.Incident || incidentLatitude != null ||
            trimmed.length < 2 || (!GeoapifyClient.configured && BuildConfig.MAPBOX_ACCESS_TOKEN.isBlank())
        ) {
            locationSuggestions = emptyList()
            return@LaunchedEffect
        }
        delay(50.milliseconds)
        val geoResults = if (GeoapifyClient.configured) {
            try {
                GeoapifyClient.autocomplete(trimmed, false, minLength = 2)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        } else emptyList()
        val results = if (geoResults.isNotEmpty() || BuildConfig.MAPBOX_ACCESS_TOKEN.isBlank()) {
            geoResults
        } else {
            DestinationAutocompleteClient.suggest(trimmed).map { item ->
                AddressSuggestion(
                    item.id,
                    item.title,
                    item.subtitle,
                    DeliveryAddress(line1 = item.title, latitude = item.latitude, longitude = item.longitude),
                )
            }
        }
        locationSuggestions = results
        locationSearchFailed = results.isEmpty()
    }
    val listed = session.documents.state.files.mapTo(mutableSetOf()) { it.id }
    val arrived = awaitedUploads.associateWith(session.documents::uploadedDocumentId).filterValues { it in listed }
    LaunchedEffect(arrived) {
        if (arrived.isEmpty()) return@LaunchedEffect
        selectedAttachments = selectedAttachments + arrived.values.filterNotNull()
        awaitedUploads = awaitedUploads - arrived.keys
    }
    LaunchedEffect(editorOpen, editingId) {
        if (editorOpen) {
            withFrameNanos { }
            editorTitleFocus.requestFocusSafely()
        }
    }
    val directive = LocalWalkthroughDirective.current
    var wtOpenedEditor by remember { mutableStateOf(false) }
    var wtOpenedAttach by remember { mutableStateOf(false) }
    LaunchedEffect(directive?.stepId, directive?.action) {
        when (directive?.action) {
            "notes_open_incident_editor" -> {
                if (!editorOpen) { openEditor(null); wtOpenedEditor = true }
                kind = PrivateEntryKind.Incident; attachmentMenuOpen = false; wtOpenedAttach = false
            }
            "notes_open_attachment_sheet" -> {
                if (!editorOpen) { openEditor(null); wtOpenedEditor = true }
                kind = PrivateEntryKind.Incident; attachmentMenuOpen = true; wtOpenedAttach = true
            }
            else -> {
                if (wtOpenedAttach) { attachmentMenuOpen = false; wtOpenedAttach = false }
                if (wtOpenedEditor) { editorOpen = false; wtOpenedEditor = false }
            }
        }
    }
    LaunchedEffect(incidentMapOpen, editorVersion) {
        if (incidentMapOpen) {
            withFrameNanos { }
            mapTitleFocus.requestFocusSafely()
            do {
                showCurrentLocation()
                delay(15_000.milliseconds)
            } while (editorOpen && incidentMapOpen && !locationLookupFailed)
        }
    }
    val backProgress = rememberOliveBack(
        editorOpen || logEntryId != null || trashOpen || selectedIds.isNotEmpty(), preview = editorOpen,
    ) {
        when {
            logEntryId != null -> logEntryId = null
            incidentMapOpen -> incidentMapOpen = false
            editorOpen -> editorOpen = false
            trashOpen -> trashOpen = false
            else -> selectedIds = emptySet()
        }
    }
    val logEntry = session.privateEntries.firstOrNull { it.id == logEntryId }
    if (logEntry != null) {
        PrivateEntryEditLog(logEntry, formatter) { logEntryId = null }
        return
    }
    openedAttachment?.let { (doc, localFile) ->
        SafetyDocumentViewer(doc, localFile) { localFile.delete(); openedAttachment = null }
        return
    }
    val sharingDialog: @Composable () -> Unit = {
        sharingEntry?.let { target ->
            NoteSharingDialog(
                entry = target,
                currentRecipientUids = session.sharedEntryRecipients[target.id].orEmpty(),
                friends = session.messages.friends,
                contacts = session.profile?.contacts.orEmpty(),
                onDismiss = { sharingEntry = null },
                onSave = { friends ->
                    session.sharePrivateEntryWithFriends(target, friends) { sharingEntry = null }
                },
            )
        }
    }
    if (editorOpen) {
        val entry = session.privateEntries.firstOrNull { it.id == editingId }
        val photoSources = rememberDocumentUploadSources(
            session = session,
            tags = { emptySet() },
            onUploadQueued = { awaitedUploads = awaitedUploads + it },
        )
        NoteEditorScreen(
            session = session,
            entry = entry,
            editingId = editingId,
            uid = uid,
            formatter = formatter,
            kind = kind,
            title = title,
            body = body,
            noteShake = noteShake,
            incidentDate = incidentDate,
            incidentTime = incidentTime,
            incidentLocation = incidentLocation,
            incidentLatitude = incidentLatitude,
            incidentLongitude = incidentLongitude,
            incidentMapOpen = incidentMapOpen,
            locationSuggestions = locationSuggestions,
            locationSearchFailed = locationSearchFailed,
            currentLocationPoint = currentLocationPoint,
            locationLookupFailed = locationLookupFailed,
            selectedAttachments = selectedAttachments,
            backProgress = backProgress,
            editorTitleFocus = editorTitleFocus,
            mapTitleFocus = mapTitleFocus,
            onBack = { editorOpen = false },
            onShare = { sharingEntry = it },
            onTrash = { target ->
                session.trashPrivateEntry(target.id) { showUndo(noteTrashed) { session.restorePrivateEntry(target.id) } }
                editorOpen = false
            },
            onKindChange = { kind = it },
            onTitleChange = { title = it },
            onBodyChange = { body = it },
            onDateChange = { incidentDate = it },
            onTimeChange = { incidentTime = it },
            onLocationChange = {
                incidentLatitude = null
                incidentLongitude = null
                incidentLocation = it.take(240)
                val coordinates = it.split(',').map(String::trim)
                if (coordinates.size == 2) {
                    val lat = coordinates[0].toDoubleOrNull()?.takeIf { v -> v.isFinite() && v in -90.0..90.0 }
                    val lon = coordinates[1].toDoubleOrNull()?.takeIf { v -> v.isFinite() && v in -180.0..180.0 }
                    if (lat != null && lon != null) {
                        incidentLatitude = lat
                        incidentLongitude = lon
                    }
                }
            },
            onSelectSuggestion = { suggestion ->
                incidentLocation = listOf(suggestion.primary, suggestion.secondary)
                    .filter(String::isNotBlank).joinToString(", ")
                incidentLatitude = suggestion.address.latitude
                incidentLongitude = suggestion.address.longitude
                locationSuggestions = emptyList()
            },
            onRetryLocationSearch = { locationSearchRetry++ },
            onToggleMap = {
                incidentMapOpen = !incidentMapOpen
                if (incidentMapOpen) showRecentLocation()
            },
            onPickMapPoint = { lat, lon ->
                incidentLatitude = lat
                incidentLongitude = lon
                incidentLocation = uiText(R.string.incident_dropped_pin, lat, lon)
                locationSuggestions = emptyList()
            },
            onAttachPhotos = photoSources.media,
            onOpenAttachments = { attachmentMenuOpen = true },
            onOpenDocument = { doc ->
                session.documents.download(doc) { resolved, local -> openedAttachment = resolved to local }
            },
            onRemoveAttachment = { selectedAttachments = selectedAttachments - it },
            onSave = {
                // An untouched body is stored exactly as it was written.
                val text = if (body == entry?.body) body else withoutTrailingBlankChecks(body)
                val valid = withoutBlankChecks(body).isNotBlank() && (kind == PrivateEntryKind.Note ||
                    (validIncidentDate(incidentDate) && validIncidentTime(incidentTime, entry?.incidentTime)))
                if (!valid) noteShake += 1
                if (valid && kind == PrivateEntryKind.Incident && uid != null) {
                    session.documents.state.files.filter { it.id in selectedAttachments && !it.evidence }
                        .forEach { session.documents.setEvidence(it, uid, true) }
                }
                val savedVersion = editorVersion
                if (valid) session.savePrivateEntry(
                    editingId, kind, title, text, incidentDate, incidentTime,
                    incidentLocation, incidentLatitude, incidentLongitude, selectedAttachments.toList(),
                    newEntryId = newEntryId,
                    onSaved = { if (editorVersion == savedVersion) editorOpen = false },
                )
                // An empty note still goes through, so the person is told what is missing.
                else if (withoutBlankChecks(body).isBlank()) session.savePrivateEntry(editingId, kind, title, "")
            },
            onOpenLog = { logEntryId = it },
        )
        SafetyDocumentUploadFlow(
            session = session,
            visible = attachmentMenuOpen,
            inWindowSheet = wtOpenedAttach,
            onDismiss = { attachmentMenuOpen = false; wtOpenedAttach = false },
            onSelectExisting = { document -> selectedAttachments = selectedAttachments + document.id },
            onUploadQueued = { awaitedUploads = awaitedUploads + it },
            onCameraOpened = {
                session.runtime.state.noteDraft = PrivateNoteDraft(
                    uid, editingId, newEntryId, kind, title, body, incidentDate, incidentTime,
                    incidentLocation, incidentLatitude, incidentLongitude, selectedAttachments,
                )
            },
        )
        sharingDialog()
        return
    }
    val trashed = session.privateEntries.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt }
    if (trashOpen) {
        Trash(
            trashed,
            formatter,
            { id ->
                session.restorePrivateEntry(id)
                trashOpen = false
            },
            { trashOpen = false },
            viewerUid = uid,
            documentsController = session.documents,
        )
        return
    }
    NoteBoard(
        session = session,
        gridState = notesListState,
        formatter = formatter,
        filter = NoteBoardFilter(search, shownKind, newestFirst, gridView),
        selectedIds = selectedIds,
        trashedCount = trashed.size,
        quickNote = quickNote,
        quickNoteLifted = undoShown,
        actions = NoteBoardActions(
            onFilter = {
                search = it.search
                shownKind = it.kind
                newestFirst = it.newestFirst
                gridView = it.gridView
            },
            onOpen = ::openEditor,
            onOpenLog = { logEntryId = it },
            onOpenTrash = { trashOpen = true },
            onSelect = { id -> selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id },
            onClearSelection = { selectedIds = emptySet() },
            onPinSelected = { entries ->
                val action = if (entries.all { it.pinned }) NoteStepAction.Unpin else NoteStepAction.Pin
                steps = steps + entries.map { NoteStep(it.id, action) }
                selectedIds = emptySet()
            },
            onTrashSelected = { entries ->
                trashedTogether = emptyList()
                steps = steps + entries.map { NoteStep(it.id, NoteStepAction.Trash) }
                selectedIds = emptySet()
            },
            onShare = { sharingEntry = it },
            onNewNote = { openEditor(null) },
            onNewIncident = {
                openEditor(null)
                kind = PrivateEntryKind.Incident
            },
            onQuickNote = {
                session.runtime.state.quickNoteDraft = QuickNoteDraft(
                    uid, quickNoteDraft?.entryId ?: java.util.UUID.randomUUID().toString(), it.take(NOTE_BODY_LIMIT),
                )
            },
            onSaveQuickNote = {
                val sent = quickNoteDraft ?: QuickNoteDraft(uid, java.util.UUID.randomUUID().toString(), "")
                session.savePrivateEntry(null, PrivateEntryKind.Note, "", sent.text, newEntryId = sent.entryId) {
                    val state = session.runtime.state
                    state.quickNoteDraft?.takeIf { it.entryId == sent.entryId }?.let { left ->
                        // Text typed while saving stays, under a new ID so it becomes its own note.
                        state.quickNoteDraft = if (left.text == sent.text) null
                        else left.copy(entryId = java.util.UUID.randomUUID().toString())
                    }
                }
            },
        ),
    )
    sharingDialog()
}
