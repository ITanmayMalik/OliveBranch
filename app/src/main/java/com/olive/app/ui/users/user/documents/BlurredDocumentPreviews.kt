// Reusable 50%-blurred live preview surfaces and grids for Documents, Notes, Chat, and Pickers.
package com.olive.app.ui.users.user.documents

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.SafeContact
import com.olive.app.data.media.MediaKind
import com.olive.app.data.media.pickerMediaKind
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Returns whether [mimeType] and [name] identify an exported emergency report PDF.
 *
 * @param mimeType Document MIME type string.
 * @param name Original filename of the document.
 * @return `true` when the file is a PDF named `emergency-report-*.pdf` (ignoring case).
 */
internal fun isEmergencyReportFile(mimeType: String, name: String): Boolean {
    val clean = mimeType.substringBefore(';').trim().lowercase()
    val isPdf = clean == "application/pdf" || clean.isEmpty() || clean == "application/octet-stream"
    val trimmed = name.trim()
    return isPdf &&
        trimmed.startsWith("emergency-report-", ignoreCase = true) &&
        trimmed.endsWith(".pdf", ignoreCase = true)
}

/** True when this document is an exported emergency report PDF. */
internal val SafetyDocument.isEmergencyReport: Boolean
    get() = isEmergencyReportFile(mimeType, name)

/**
 * Resolves the compact badge label displayed on a blurred preview tile for a file type.
 *
 * @param mimeType Document MIME type string.
 * @param name Original filename used as an extension fallback when [mimeType] is generic.
 * @return String resource for the badge label.
 */
internal fun previewBadgeLabel(mimeType: String, name: String): Int {
    if (isEmergencyReportFile(mimeType, name)) return R.string.docs_emergency_pdf
    val clean = mimeType.substringBefore(';').trim().lowercase()
    return when {
        clean.startsWith("image/") -> R.string.files_upload_badge_photo
        clean.startsWith("video/") -> R.string.files_upload_badge_video
        clean == "application/pdf" || name.endsWith(".pdf", true) -> R.string.files_upload_badge_pdf
        clean.startsWith("audio/") -> R.string.files_upload_badge_audio
        else -> R.string.files_upload_badge_doc
    }
}

/**
 * Selects the Material icon shown inside a preview tile while loading or when rendering fails.
 *
 * @param mimeType Document MIME type string.
 * @param name Original filename used as a fallback for PDF extension detection.
 * @return Material [ImageVector] representing the file category.
 */
private fun previewFallbackIcon(mimeType: String, name: String) = when {
    mimeType.startsWith("image/") -> Icons.Outlined.Image
    mimeType.startsWith("video/") -> Icons.Outlined.Videocam
    mimeType == "application/pdf" || name.endsWith(".pdf", true) -> Icons.Outlined.PictureAsPdf
    mimeType.startsWith("audio/") -> Icons.Outlined.AudioFile
    else -> Icons.Outlined.Description
}

/**
 * Renders a rounded preview container showing the 50%-blurred live content of a document, video, or photo,
 * falling back cleanly to a type icon when loading or unrendered.
 *
 * @param document Optional resolved [SafetyDocument] metadata record.
 * @param preview Cached blurred [DocumentPreview] bitmap wrapper, if loaded.
 * @param loading Whether the blurred thumbnail is currently being generated.
 * @param modifier Compose modifier applied to the preview box.
 * @param fallbackMimeType MIME type fallback used when [document] is not yet resolved.
 * @param fallbackName Filename fallback used when [document] is not yet resolved.
 * @param showTypeBadge Whether to draw the compact file-type pill in the bottom corner.
 * @param showEvidenceBadge Whether to display the evidence flag indicator badge.
 * @param offlineCached Whether the file is cached locally for offline opening.
 * @param opening Whether the attachment is currently being decrypted to open.
 * @param extraCountBadge Optional additional item count overlay (shown on truncated multi-attachment grids).
 */
@Composable
internal fun BlurredDocumentPreviewSurface(
    document: SafetyDocument?,
    preview: DocumentPreview?,
    loading: Boolean,
    modifier: Modifier = Modifier,
    fallbackMimeType: String = "",
    fallbackName: String = "",
    showTypeBadge: Boolean = true,
    showEvidenceBadge: Boolean = false,
    offlineCached: Boolean = false,
    opening: Boolean = false,
    extraCountBadge: Int = 0,
) {
    val mimeType = document?.mimeType ?: fallbackMimeType
    val name = document?.name ?: fallbackName
    val isVideo = mimeType.substringBefore(';').trim().lowercase().startsWith("video/")
    val isEmergency = document?.isEmergencyReport ?: isEmergencyReportFile(mimeType, name)
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier.clip(shape),
        shape = shape,
        color = ElevatedPaper,
        border = BorderStroke(0.5.dp, OliveHairline),
    ) {
        Box(Modifier.fillMaxSize()) {
            val bitmap = preview?.bitmap
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.16f)))
            } else {
                val typeWash = oliveTintWash(documentTypeTint(mimeType), ElevatedPaper)
                Box(Modifier.fillMaxSize().background(typeWash))
                // The play button already marks a video.
                if (!isVideo) Icon(
                    imageVector = previewFallbackIcon(mimeType, name),
                    contentDescription = null,
                    tint = oliveReadableTint(documentTypeTint(mimeType), typeWash),
                    modifier = Modifier.size(40.dp).align(Alignment.Center),
                )
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (isVideo) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.76f),
                    contentColor = Color.White,
                    modifier = Modifier.size(32.dp).align(Alignment.Center),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(24.dp))
                    }
                }
            }
            val showEmergencyBadge = showEvidenceBadge && isEmergency
            val showMarkedEvidenceBadge = showEvidenceBadge && !isEmergency && document?.evidence == true
            if (showTypeBadge && !showEmergencyBadge) {
                Surface(
                    shape = OlivePill,
                    color = Color.Black.copy(alpha = 0.76f),
                    contentColor = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Text(
                        text = stringResource(previewBadgeLabel(mimeType, name)),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = OliveSpace.sm, vertical = 4.dp),
                    )
                }
            }
            if (showEmergencyBadge || showMarkedEvidenceBadge || offlineCached) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (offlineCached) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Icon(
                                Icons.Outlined.OfflinePin,
                                contentDescription = null,
                                modifier = Modifier.padding(4.dp).size(16.dp),
                            )
                        }
                    }
                    if (showEmergencyBadge) {
                        Surface(
                            shape = OlivePill,
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.docs_emergency_pdf),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = OliveSpace.sm, vertical = 4.dp),
                            )
                        }
                    } else if (showMarkedEvidenceBadge) {
                        Surface(
                            shape = OlivePill,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Text(
                                text = stringResource(R.string.evidence),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = OliveSpace.sm, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
            if (opening) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.76f)),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp,
                        color = Color.White,
                    )
                }
            }
            if (extraCountBadge > 0) {
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.76f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "+$extraCountBadge",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

/**
 * Displays saved OLIVE Storage files in a 2-column blurred preview grid for selection.
 *
 * @param documents List of saved encrypted [SafetyDocument] entries to display.
 * @param controller Documents controller supplying preview generation and cached bitmaps.
 * @param contentPadding Space around the tiles, inside the scroll bar.
 * @param onSelect Callback invoked when the user taps a document tile.
 */
@Composable
internal fun OliveStoragePreviewGrid(
    documents: List<SafetyDocument>,
    controller: SafetyDocumentsController,
    contentPadding: PaddingValues = PaddingValues(),
    onSelect: (SafetyDocument) -> Unit,
) {
    val gridState = rememberLazyGridState()
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp).oliveScrollbar(gridState),
        state = gridState,
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(documents, key = SafetyDocument::id) { document ->
            LaunchedEffect(document.id, document.objectKey) {
                controller.requestPreview(document)
            }
            OliveCard(
                onClick = { onSelect(document) },
                modifier = Modifier.fillMaxWidth().testTag("olive_storage_${document.id}"),
                shape = MaterialTheme.shapes.large,
            ) {
                Column(Modifier.padding(OliveSpace.sm), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                    BlurredDocumentPreviewSurface(
                        document = document,
                        preview = controller.previewFor(document.id),
                        loading = controller.isPreviewLoading(document.id),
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

/**
 * Renders a compact 1-to-4 tile blurred media preview strip for note cards and chat shared-note cards.
 *
 * @param attachmentIds Ordered document IDs attached to the entry.
 * @param viewerUid Firebase UID of the signed in viewer authorized to load previews.
 * @param controller Documents controller managing decryption and blurred preview caching.
 * @param modifier Compose modifier applied to the root column.
 */
@Composable
internal fun NoteAttachmentPreviewStrip(
    attachmentIds: List<String>,
    viewerUid: String?,
    controller: SafetyDocumentsController,
    modifier: Modifier = Modifier,
) {
    val distinctIds = attachmentIds.filter(String::isNotBlank).distinct()
    if (distinctIds.isEmpty()) return
    val shownIds = distinctIds.take(4)
    val overflow = (distinctIds.size - 4).coerceAtLeast(0)
    LaunchedEffect(viewerUid, shownIds) {
        val uid = viewerUid ?: return@LaunchedEffect
        shownIds.forEach { controller.requestPreviewById(uid, it) }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val rows = if (shownIds.size <= 2) listOf(shownIds) else shownIds.chunked(2)
        val tileHeight = when {
            shownIds.size == 1 -> 88.dp
            shownIds.size == 2 -> 72.dp
            else -> 64.dp
        }
        rows.forEachIndexed { rowIndex, rowIds ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                rowIds.forEachIndexed { colIndex, docId ->
                    val isLastOverflow = overflow > 0 && rowIndex == rows.lastIndex && colIndex == rowIds.lastIndex
                    val doc = controller.documentById(docId)
                    BlurredDocumentPreviewSurface(
                        document = doc,
                        preview = controller.previewFor(docId),
                        loading = controller.isPreviewLoading(docId),
                        showTypeBadge = shownIds.size <= 2,
                        extraCountBadge = if (isLastOverflow) overflow else 0,
                        modifier = Modifier.weight(1f).height(tileHeight),
                    )
                }
                if (rowIds.size == 1 && shownIds.size > 2) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Displays attached files inside the note editor as a 2-column blurred preview grid where tapping
 * opens the document in the secure viewer and tapping detach removes it from the note.
 *
 * @param selectedAttachments Set of document IDs currently attached to the note draft.
 * @param documents Owned documents list used for metadata lookup before fallback cache lookup.
 * @param controller Documents controller supplying blurred preview generation.
 * @param onOpenDocument Callback invoked when the user taps an attachment tile to view it.
 * @param onRemoveAttachment Callback invoked when the user detaches a document ID from the draft.
 */
@Composable
internal fun NoteEditorAttachmentsSection(
    selectedAttachments: Set<String>,
    documents: List<SafetyDocument>,
    controller: SafetyDocumentsController,
    onOpenDocument: (SafetyDocument) -> Unit,
    onRemoveAttachment: (String) -> Unit,
) {
    val attached = selectedAttachments.mapNotNull { id ->
        documents.firstOrNull { it.id == id } ?: controller.documentById(id)
    }
    if (attached.isEmpty()) return
    LaunchedEffect(attached.map { it.id }) {
        attached.forEach { controller.requestPreview(it) }
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        attached.chunked(2).forEach { rowDocs ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowDocs.forEach { document ->
                    OliveCard(
                        modifier = Modifier.weight(1f).testTag("note_attachment_card_${document.id}"),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Column(Modifier.padding(OliveSpace.sm), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                            BlurredDocumentPreviewSurface(
                                document = document,
                                preview = controller.previewFor(document.id),
                                loading = controller.isPreviewLoading(document.id),
                                showEvidenceBadge = true,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1.2f)
                                    .clickable { onOpenDocument(document) },
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                            ) {
                                Text(
                                    text = document.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).clickable { onOpenDocument(document) },
                                )
                                OliveIconButton(
                                    onClick = { onRemoveAttachment(document.id) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.remove),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (rowDocs.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Displays all attachments on a shared note or incident inside [SharedEntryViewer] with blurred previews
 * and secure opening on tap.
 *
 * @param attachmentIds Document IDs attached to the shared entry.
 * @param viewerUid Firebase UID of the authorized recipient viewing the shared note.
 * @param controller Documents controller handling preview requests and temporary decryption.
 * @param onOpenMedia Callback invoked with the resolved [SafetyDocument] and temporary plaintext [File].
 */
@Composable
internal fun SharedEntryAttachmentsSection(
    attachmentIds: List<String>,
    viewerUid: String?,
    controller: SafetyDocumentsController,
    onOpenMedia: (SafetyDocument, File) -> Unit,
) {
    val distinctIds = attachmentIds.filter(String::isNotBlank).distinct()
    if (distinctIds.isEmpty()) return
    LaunchedEffect(viewerUid, distinctIds) {
        val uid = viewerUid ?: return@LaunchedEffect
        distinctIds.forEach { controller.requestPreviewById(uid, it) }
    }
    Column(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "${stringResource(R.string.attachments)} (${distinctIds.size})",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        distinctIds.chunked(2).forEach { rowIds ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                rowIds.forEach { docId ->
                    val document = controller.documentById(docId)
                    val opening = docId in controller.state.openingDocumentIds
                    val error = controller.state.attachmentErrors[docId]
                    val playable = document == null || pickerMediaKind(document.mimeType) != MediaKind.AUDIO
                    val cardModifier = Modifier.weight(1f).testTag("shared_entry_attachment_$docId")
                    val cardContent: @Composable ColumnScope.() -> Unit = {
                        Column(Modifier.padding(OliveSpace.sm), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                            Box {
                                BlurredDocumentPreviewSurface(
                                    document = document,
                                    preview = controller.previewFor(docId),
                                    loading = controller.isPreviewLoading(docId),
                                    showEvidenceBadge = true,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1.1f),
                                )
                                if (opening) {
                                    Box(
                                        Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.76f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp, color = Color.White)
                                    }
                                }
                            }
                            Text(
                                text = document?.name ?: stringResource(R.string.docs_v4_private_file),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (error != null) {
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                    if (playable && viewerUid != null && !opening) {
                        OliveCard(
                            onClick = { controller.openShared(viewerUid, docId, onOpenMedia) },
                            modifier = cardModifier,
                            shape = MaterialTheme.shapes.large,
                            content = cardContent,
                        )
                    } else {
                        OliveCard(
                            modifier = cardModifier,
                            shape = MaterialTheme.shapes.large,
                            content = cardContent,
                        )
                    }
                }
                if (rowIds.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/**
 * Lets the user choose which trusted contacts may open a document.
 *
 * @param file Encrypted [SafetyDocument] whose sharing permissions are being edited.
 * @param currentUid Firebase UID of the document owner.
 * @param friends Verified friends eligible to receive encrypted access.
 * @param contacts Emergency safe contacts registered on the account.
 * @param onDismiss Callback invoked when the dialog is cancelled or dismissed.
 * @param loadingContacts Whether accepted contacts are still being loaded.
 * @param busy Whether the last choice is still being saved.
 * @param error Reason the last attempt failed. It is shown here because the dialog covers the page.
 * @param onAddContact Opens the page where a contact can be added.
 * @param onSave Callback invoked with the selected recipient UID-to-username map.
 */
@Composable
internal fun DocumentSharingDialog(
    file: SafetyDocument,
    currentUid: String,
    friends: List<Friend>,
    contacts: List<SafeContact>,
    onDismiss: () -> Unit,
    loadingContacts: Boolean = false,
    busy: Boolean = false,
    error: String? = null,
    onAddContact: () -> Unit = {},
    onSave: (Map<String, String>) -> Unit,
) {
    val current = remember(file.id) { file.allowedUsers.filterNot { it == currentUid }.toSet() }
    var selected by remember(file.id) { mutableStateOf(current) }
    val needsContact = friends.isEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.Share, null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text(stringResource(R.string.documents_share_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (needsContact) Text(
                    stringResource(
                        if (loadingContacts) R.string.docs_v4_contacts_loading else R.string.docs_v4_share_need_contact
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("document_share_no_contacts"),
                )
                else {
                    Text(stringResource(R.string.docs_v4_share_help), style = MaterialTheme.typography.bodyMedium)
                    OliveChip(stringResource(R.string.files_upload_selected, selected.size, 10))
                }
                friends.forEach { friend ->
                    val trusted = contacts.firstOrNull { it.linkedUid == friend.uid }
                    val displayName = trusted?.name ?: friend.username
                    val checked = friend.uid in selected
                    val shape = MaterialTheme.shapes.medium
                    Row(
                        Modifier.fillMaxWidth().clip(shape)
                            .background(if (checked) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                            .border(oliveFilterChipBorder(checked), shape)
                            .toggleable(
                                value = checked,
                                enabled = !busy && (checked || selected.size < 10),
                                role = Role.Checkbox,
                                onValueChange = { on ->
                                    selected = if (on) selected + friend.uid else selected - friend.uid
                                },
                            )
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        val ink = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else Color.Unspecified
                        Checkbox(checked, onCheckedChange = null)
                        OliveAvatar(displayName, size = 32.dp)
                        Column(Modifier.weight(1f)) {
                            Text(displayName, style = MaterialTheme.typography.bodyLarge, color = ink)
                            if (trusted != null) {
                                Text("@${friend.username}", style = MaterialTheme.typography.bodySmall, color = ink)
                            }
                        }
                    }
                }
                if (error != null) AccessibleMessage(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            if (needsContact) {
                if (!loadingContacts) OliveButton(
                    onClick = onAddContact,
                    modifier = Modifier.testTag("document_share_add_contact"),
                ) { Text(stringResource(R.string.docs_v4_add_contact)) }
            } else OliveButton(
                onClick = {
                    val namedRecipients = friends.filter { it.uid in selected }.associate { it.uid to it.username }
                    val existingHidden = selected.filter { it in file.allowedUsers && it !in namedRecipients }.associateWith { "" }
                    onSave(existingHidden + namedRecipients)
                },
                enabled = !busy && selected != current,
                loading = busy,
                modifier = Modifier.testTag("document_share_save"),
            ) {
                Text(stringResource(
                    if (selected.isEmpty() && current.isNotEmpty()) R.string.docs_v4_stop_sharing else R.string.share
                ))
            }
        },
        dismissButton = { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
