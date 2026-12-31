// All safe app roles, lets chat participants choose a photo, video, or document.
package com.olive.app.ui.users.shared.camera

import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveSheetQuickExit
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedCard as OutlinedCard
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.OliveTile
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.requestFocusSafely
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.messaging.isDurableChatAttachment
import com.olive.app.ui.users.shared.messaging.LocationRequestDialog
import com.olive.app.ui.users.shared.messaging.requestableFriend
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import com.olive.app.ui.users.user.documents.BlurredDocumentPreviewSurface
import com.olive.app.ui.users.user.documents.NoteAttachmentPreviewStrip
import com.olive.app.ui.users.user.location.ShareDurationDialog


private enum class AttachmentCategory { Notes, Incidents, Media, SafetyPlan, Location }

/** One large choice on the first step of the picker. */
private class AttachmentChoice(
    val title: Int,
    val icon: ImageVector,
    val tint: Color,
    val tag: String,
    val subtitle: Int? = null,
    val onClick: () -> Unit,
)

/**
 * Shows photo, video, document, and camera choices for a chat attachment.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onDismiss Callback invoked when the dialog or sheet is dismissed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentPicker(
    session: SessionViewModel,
    onDismiss: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf<AttachmentCategory?>(null) }
    val uid = session.coverAccountId
    val documentState = session.documents.state
    val requestLocationPermission = LocalLocationPermissionRequest.current
    var locationDuration by remember { mutableStateOf(false) }
    val askable = requestableFriend(session)
    var askingLocation by remember { mutableStateOf(false) }
    if (askingLocation && askable != null) LocationRequestDialog(session, askable) { askingLocation = false; onDismiss() }
    val titleFocus = remember { FocusRequester() }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val sheetTitle = if (selectedCategory == null) stringResource(R.string.share_attachment) else stringResource(
        R.string.select_attachment_category,
        stringResource(
            //TODO. This when branch is unreachable

            // Opens the selected photo, video, document, or camera source.
            when (selectedCategory) {
                AttachmentCategory.Notes -> R.string.private_notes
                AttachmentCategory.Incidents -> R.string.incident_reports
                AttachmentCategory.Media -> R.string.saved_media
                AttachmentCategory.SafetyPlan -> R.string.shared_safety_plan
                AttachmentCategory.Location -> R.string.share_live_location_with
                null -> R.string.share_attachment
            }
        )
    )
    // Move TalkBack focus to the heading when a new attachment section opens.
    LaunchedEffect(selectedCategory) {
        // The sheet takes focus while its opening animation creates the dialog window. Wait until
        // that transition finishes, then move focus to the heading for the newly displayed step.
        while (sheetState.currentValue != SheetValue.Expanded) withFrameNanos { }
        withFrameNanos { }
        titleFocus.requestFocusSafely()
    }
    LaunchedEffect(selectedCategory, uid) {
        if (selectedCategory !in setOf(
                AttachmentCategory.Media,
                AttachmentCategory.Notes,
                AttachmentCategory.Incidents,
            ) || uid == null || session.localMode
        ) return@LaunchedEffect
        session.documents.load(uid, session.coverUsername, false)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = true,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 24.dp).semantics { paneTitle = sheetTitle }) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                if (selectedCategory != null) {
                    IconButton(onClick = { selectedCategory = null }) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
                Text(
                    text = sheetTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.focusRequester(titleFocus).focusable()
                        .semantics { heading() }.testTag("attachment_picker_title")
                )
            }
            // The choices shrink first, so Quick Exit always keeps its place under them.
            Column(Modifier.weight(1f, fill = false)) {
            // STEP 1. Show Categories
            if (selectedCategory == null) {
                val isUser = session.accountRole == AccountRole.USER
                val choices = buildList {
                    add(AttachmentChoice(R.string.private_notes, Icons.Outlined.Edit, OliveTileColor.Honey, "attachment_category_notes") {
                        selectedCategory = AttachmentCategory.Notes
                    })
                    add(AttachmentChoice(R.string.incident_reports, Icons.Outlined.Warning, OliveTileColor.Rose, "attachment_category_incidents") {
                        selectedCategory = AttachmentCategory.Incidents
                    })
                    add(AttachmentChoice(R.string.saved_media, Icons.Outlined.PhotoCamera, OliveTileColor.Sky, "attachment_category_media") {
                        selectedCategory = AttachmentCategory.Media
                    })
                    if (isUser && session.messages.activeConversation?.type == "SUPPORT") add(
                        AttachmentChoice(
                            R.string.shared_safety_plan, Icons.Outlined.HealthAndSafety, OliveTileColor.Leaf,
                            "attachment_category_safety_plan", R.string.share_safety_plan_support_chat,
                        ) { session.messages.shareSafetyPlanInChat(); onDismiss() },
                    )
                    if (isUser) add(
                        AttachmentChoice(
                            R.string.start_sharing_location, Icons.Outlined.LocationOn, OliveTileColor.Teal,
                            "attachment_category_location",
                        ) { locationDuration = true },
                    )
                    if (askable != null) add(
                        AttachmentChoice(
                            R.string.location_request_choice, Icons.Outlined.LocationOn, OliveTileColor.Teal,
                            "attachment_ask_location",
                        ) { askingLocation = true },
                    )
                }
                // Enlarged text gets the full width for each choice.
                val columns = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(horizontal = OliveSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    choices.chunked(columns).forEach { row ->
                        Row(
                            Modifier.height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                        ) {
                            row.forEach { choice ->
                                OliveTile(
                                    title = stringResource(choice.title),
                                    icon = choice.icon,
                                    onClick = choice.onClick,
                                    modifier = Modifier.weight(1f).fillMaxHeight().testTag(choice.tag),
                                    subtitle = choice.subtitle?.let { stringResource(it) },
                                    tint = choice.tint,
                                )
                            }
                            if (row.size < columns) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else if (selectedCategory == AttachmentCategory.Media) {
                val media = (if (documentState.loading) emptyList() else documentState.files).filter {
                    isDurableChatAttachment(it, uid)
                }
                if (documentState.loading) {
                    com.olive.app.ui.shared.LoadingSkeleton(SkeletonLayout.Documents)
                } else if (documentState.error != null) {
                    Text(
                        stringResource(R.string.fb_errchat_files_load),
                        Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                } else if (media.isEmpty()) {
                    OliveEmptyState(
                        icon = Icons.Outlined.FolderOpen,
                        title = stringResource(R.string.saved_media),
                        message = stringResource(if (session.localMode) R.string.documents_account_required else R.string.documents_empty),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        contentPadding = PaddingValues(OliveSpace.lg),
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        gridItems(media, key = { it.id }) { document ->
                            LaunchedEffect(document.id, document.objectKey) {
                                session.documents.requestPreview(document)
                            }
                            OutlinedCard(
                                modifier = Modifier.fillMaxWidth().testTag("chat_picker_media_${document.id}")
                                    .clickable {
                                        session.messages.shareSafetyDocumentInChat(document)
                                        onDismiss()
                                    },
                                colors = CardDefaults.outlinedCardColors(containerColor = ElevatedPaper),
                                border = BorderStroke(0.dp, Color.Transparent),
                            ) {
                                Column(Modifier.padding(OliveSpace.sm), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                                    BlurredDocumentPreviewSurface(
                                        document = document,
                                        preview = session.documents.previewFor(document.id),
                                        loading = session.documents.isPreviewLoading(document.id),
                                        showEvidenceBadge = true,
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1.1f),
                                    )
                                    Text(
                                        text = document.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                ) {
                    // Opens the selected photo, video, document, or camera source.
                    when (selectedCategory) {
                        AttachmentCategory.Notes -> {
                            val notes = session.privateEntries.filter { it.deletedAt == null && it.kind == PrivateEntryKind.Note }
                            if (notes.isEmpty()) item {
                                OliveEmptyState(
                                    icon = Icons.Outlined.Edit,
                                    title = stringResource(R.string.private_notes),
                                    message = stringResource(R.string.no_private_notes_found),
                                )
                            }
                            items(notes, key = { it.id }) { note ->
                                OutlinedCard(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        session.messages.sharePrivateEntryInChat(note)
                                        onDismiss()
                                    },
                                    colors = CardDefaults.outlinedCardColors(containerColor = ElevatedPaper),
                                    border = BorderStroke(0.dp, Color.Transparent),
                                ) {
                                    Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                                        Text(
                                            note.title.ifBlank { stringResource(R.string.untitled_note) },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        if (note.body.isNotBlank()) {
                                            Text(
                                                note.body,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (note.attachmentIds.isNotEmpty()) {
                                            NoteAttachmentPreviewStrip(
                                                attachmentIds = note.attachmentIds,
                                                viewerUid = uid,
                                                controller = session.documents,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        AttachmentCategory.Incidents -> {
                            val incidents = session.privateEntries.filter { it.deletedAt == null && it.kind == PrivateEntryKind.Incident }
                            if (incidents.isEmpty()) item {
                                OliveEmptyState(
                                    icon = Icons.Outlined.Warning,
                                    title = stringResource(R.string.incident_reports),
                                    message = stringResource(R.string.no_incident_reports_found),
                                )
                            }
                            items(incidents, key = { it.id }) { incident ->
                                OutlinedCard(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        session.messages.sharePrivateEntryInChat(incident)
                                        onDismiss()
                                    },
                                    colors = CardDefaults.outlinedCardColors(containerColor = ElevatedPaper),
                                    border = BorderStroke(0.dp, Color.Transparent),
                                ) {
                                    Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                                        Text(
                                            incident.title.ifBlank { stringResource(R.string.incident) },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        if (incident.body.isNotBlank()) {
                                            Text(
                                                incident.body,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (incident.attachmentIds.isNotEmpty()) {
                                            NoteAttachmentPreviewStrip(
                                                attachmentIds = incident.attachmentIds,
                                                viewerUid = uid,
                                                controller = session.documents,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        AttachmentCategory.Media, AttachmentCategory.Location, AttachmentCategory.SafetyPlan, null -> Unit
                    }
                }
            }
            }
            // This sheet covers the Quick Exit in the chat header.
            LocalQuickExit.current?.let {
                OliveSheetQuickExit(it, Modifier.padding(horizontal = OliveSpace.lg).padding(top = OliveSpace.md))
            }
        }
    }
    // Show duration choices only when the user is sharing live location.
    if (locationDuration) ShareDurationDialog(onDismiss = { locationDuration = false }) { duration ->
        locationDuration = false
        session.shareLiveLocationInChat(duration, requestLocationPermission)
        onDismiss()
    }
}
