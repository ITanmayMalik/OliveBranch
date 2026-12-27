// Document, upload-progress and preparing cards shown in the Documents list.
package com.olive.app.ui.users.user.documents

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.ui.graphics.graphicsLayer
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.olive.app.R
import com.olive.app.data.media.MediaKind
import com.olive.app.data.media.MediaTransferStatus
import com.olive.app.data.media.MediaUploadPresentation
import com.olive.app.data.media.OfflineMediaAvailability
import com.olive.app.data.media.pickerMediaKind
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.user.notes.ConcealedNotePreviewRow
import java.text.DateFormat
import java.util.Date

/** Raised white card used by every item in the Documents list. */
@Composable
private fun DocumentSurface(
    modifier: Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    if (onClick != null) {
        OliveActionSurface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = ElevatedPaper,
            contentColor = Ink,
            content = content,
        )
    } else {
        Surface(
            modifier.oliveLayer(OliveLevel.Card, shape),
            shape = shape,
            color = ElevatedPaper,
            contentColor = Ink,
            content = content,
        )
    }
}

/** Picks the file-type icon shown beside a document name. */
internal fun documentTypeIcon(mimeType: String) = when {
    mimeType.startsWith("image/") -> Icons.Outlined.Image
    mimeType.startsWith("video/") -> Icons.Outlined.Movie
    mimeType.startsWith("audio/") -> Icons.Outlined.Audiotrack
    mimeType == "application/pdf" -> Icons.Outlined.PictureAsPdf
    else -> Icons.Outlined.Description
}

/** A distinct accent for each document category. */
internal fun documentTypeTint(mimeType: String) = when {
    mimeType.startsWith("image/") -> OliveTileColor.Sky
    mimeType.startsWith("video/") -> OliveTileColor.Plum
    mimeType.startsWith("audio/") -> OliveTileColor.Teal
    mimeType == "application/pdf" -> OliveTileColor.Rose
    else -> OliveTileColor.Honey
}

/**
 * User safety documents screen shows this preparing upload card view so the user can view its details and use its actions.
 */
@Composable
internal fun PreparingUploadCard() {
    val title = stringResource(R.string.docs_v4_preparing)
    DocumentSurface(Modifier.fillMaxWidth().testTag("document_upload_preparing")) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = title
                    liveRegion = LiveRegionMode.Polite
                })
            ActivityBar()
        }
    }
}

/** Moving bar for work of unknown length. With reduced motion the status words say it instead. */
@Composable
private fun ActivityBar() {
    val context = LocalContext.current
    if (remember(context) { isMotionEnabled(context) }) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(OlivePill).clearAndSetSemantics {},
            trackColor = OliveProgressTrack,
        )
    }
}

/**
 * Shows upload progress, errors, and retry controls for one pending file.
 *
 * @param onRetry Called when the user retries the failed operation.
 * @param onOpen Runs when the user opens the item.
 */
@Composable
internal fun PendingUploadCard(
    upload: MediaUploadPresentation,
    onOpen: (() -> Unit)? = null,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val failed = upload.status == MediaTransferStatus.FAILED
    val done = upload.status == MediaTransferStatus.COMPLETE
    val waitingToRetry = upload.status == MediaTransferStatus.QUEUED && upload.error != null
    val retryable = failed || waitingToRetry
    val progress = upload.progress
    val status = when (upload.status) {
        MediaTransferStatus.QUEUED -> stringResource(
            if (upload.error == null) R.string.documents_upload_queued
            else R.string.documents_upload_waiting_retry
        )
        MediaTransferStatus.CREATING_SESSION -> stringResource(R.string.documents_upload_starting)
        // Without a known size there is no honest percentage to show.
        MediaTransferStatus.UPLOADING -> if (progress == null) stringResource(R.string.files_upload_sending)
        else stringResource(R.string.documents_upload_progress, (progress * 100).toInt())
        MediaTransferStatus.FINALIZING -> stringResource(R.string.documents_upload_finalizing)
        MediaTransferStatus.COMPLETE -> stringResource(R.string.documents_upload_complete)
        MediaTransferStatus.FAILED -> stringResource(R.string.documents_upload_failed)
        MediaTransferStatus.CANCELLED -> stringResource(R.string.documents_upload_cancelled)
    }
    val summary = listOfNotNull(upload.name, status, upload.error?.takeIf { retryable }).joinToString(". ")
    val tapToPreview = stringResource(R.string.plan_tap_to_preview)
    DocumentSurface(
        modifier = Modifier.fillMaxWidth().testTag("document_upload_${upload.jobId}"),
        onClick = onOpen,
    ) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Row(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                    contentDescription = summary
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveIconBadge(
                    icon = when {
                        retryable -> Icons.Outlined.ErrorOutline
                        done -> Icons.Outlined.CheckCircle
                        else -> documentTypeIcon(upload.mimeType)
                    },
                    tint = if (retryable) MaterialTheme.colorScheme.error else documentTypeTint(upload.mimeType),
                    size = 40.dp,
                )
                Column(Modifier.weight(1f)) {
                    Text(upload.name, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    Text(
                        status + if (onOpen != null && !retryable) " • $tapToPreview" else "",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = if (retryable) MaterialTheme.colorScheme.error else Muted
                    )
                }
            }
            if (upload.totalBytes > 0) Text(
                Formatter.formatShortFileSize(context, upload.totalBytes),
                style = MaterialTheme.typography.labelSmall,
                color = Muted,
            )
            val barTint = if (done) OliveTint.Olive else oliveTintOf(documentTypeTint(upload.mimeType)) ?: OliveTint.Olive
            when {
                done -> OliveProgressBar(
                    progress = 1f,
                    tint = barTint,
                    height = 8.dp,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                upload.status == MediaTransferStatus.UPLOADING && progress != null -> OliveProgressBar(
                    progress = progress,
                    tint = barTint,
                    height = 8.dp,
                    modifier = Modifier.clearAndSetSemantics {},
                )
                upload.status == MediaTransferStatus.CREATING_SESSION ||
                    upload.status == MediaTransferStatus.UPLOADING ||
                    upload.status == MediaTransferStatus.FINALIZING -> ActivityBar()
                // Queued, failed and cancelled files are not moving, so they show no bar.
                else -> Unit
            }
            upload.error?.takeIf { retryable }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.clearAndSetSemantics {})
            }
            if (retryable) OutlinedButton(onClick = onRetry, modifier = Modifier.align(Alignment.End)) {
                Icon(Icons.Outlined.Refresh, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.retry))
            }
        }
    }
}

/** Optional actions shown inside [SafetyDocumentViewer] when opened from Documents. */
internal data class DocumentViewerActions(
    val own: Boolean,
    val ownerName: String? = null,
    val sharedWithCount: Int = 0,
    val offline: OfflineMediaAvailability = OfflineMediaAvailability.NOT_CACHED,
    val evidenceUpdating: Boolean = false,
    val onEvidenceChange: ((Boolean) -> Unit)? = null,
    val onShare: (() -> Unit)? = null,
    val onSave: (() -> Unit)? = null,
    val onMakeOffline: (() -> Unit)? = null,
    val onRemoveOffline: (() -> Unit)? = null,
    val onDelete: (() -> Unit)? = null,
)

/** Compact pill toggle for marking a file as Evidence inside [SafetyDocumentViewer]. */
@Composable
internal fun ViewerEvidencePill(
    checked: Boolean,
    updating: Boolean,
    onDarkPhoto: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val pop = rememberTickPop(checked, motion)
    val target = when {
        onDarkPhoto && checked -> OliveTint.Olive.solid
        onDarkPhoto -> Color.Black.copy(alpha = .76f)
        checked -> OliveTint.Olive.soft
        else -> ElevatedPaper
    }
    val container by animateColorAsState(target, if (motion) tween(200) else snap(), label = "evidence pill")
    val content = when {
        onDarkPhoto && checked -> OliveTint.Olive.onSolid
        onDarkPhoto -> Color.White
        checked -> OliveTint.Olive.solid
        else -> Ink
    }
    val lift = if (!onDarkPhoto && !checked) Modifier.oliveLayer(OliveLevel.Group, OlivePill, rim = true) else Modifier
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .then(lift)
            .clip(OlivePill)
            .toggleable(
                value = checked,
                enabled = !updating,
                role = Role.Checkbox,
                onValueChange = onCheckedChange,
            ),
        shape = OlivePill,
        color = container,
        contentColor = content,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                contentDescription = null,
                modifier = Modifier.size(24.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value },
            )
            Text(
                stringResource(R.string.evidence),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (updating) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = content)
            }
        }
    }
}

/** A short jump for a tick that has just changed. It stays still when first shown. */
@Composable
private fun rememberTickPop(checked: Boolean, motion: Boolean): Animatable<Float, AnimationVector1D> {
    val pop = remember { Animatable(1f) }
    var last by remember { mutableStateOf(checked) }
    LaunchedEffect(checked) {
        if (checked == last) return@LaunchedEffect
        last = checked
        if (!motion) return@LaunchedEffect
        pop.snapTo(if (checked) 1.35f else .85f)
        pop.animateTo(1f, spring(dampingRatio = .4f, stiffness = 500f))
    }
    return pop
}

/** Three-dot overflow menu holding Details, Share, Save to phone, Offline copy, and Remove. */
@Composable
internal fun DocumentOverflowMenu(
    file: SafetyDocument,
    own: Boolean,
    offline: OfflineMediaAvailability,
    onDetails: () -> Unit,
    onShare: (() -> Unit)? = null,
    onSave: (() -> Unit)? = null,
    onMakeOffline: (() -> Unit)? = null,
    onRemoveOffline: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    buttonTag: String = "document_menu_${file.id}",
    buttonColors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    modifier: Modifier = Modifier,
    menuState: MutableState<Boolean> = remember(file.id) { mutableStateOf(false) },
) {
    var expanded by menuState
    val cached = offline in setOf(
        OfflineMediaAvailability.AVAILABLE,
        OfflineMediaAvailability.REVALIDATION_REQUIRED,
    )
    Box(modifier) {
        OliveIconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(48.dp).testTag(buttonTag),
            colors = buttonColors,
        ) {
            Icon(
                Icons.Outlined.MoreVert,
                contentDescription = stringResource(R.string.list_documents_more_options),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            properties = PopupProperties(focusable = true, securePolicy = SecureFlagPolicy.SecureOn),
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.list_documents_details)) },
                leadingIcon = { Icon(Icons.Outlined.Info, null) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("document_details_${file.id}"),
                onClick = {
                    expanded = false
                    onDetails()
                },
            )
            if (own && onShare != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.share)) },
                    leadingIcon = { Icon(Icons.Outlined.Share, null) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("document_share_${file.id}"),
                    onClick = {
                        expanded = false
                        onShare()
                    },
                )
            }
            if (own && onSave != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.docs_v4_save_phone)) },
                    leadingIcon = { Icon(Icons.Outlined.SaveAlt, null) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("document_save_${file.id}"),
                    onClick = {
                        expanded = false
                        onSave()
                    },
                )
            }
            if (file.objectKey.isNotBlank() && onMakeOffline != null && onRemoveOffline != null) {
                val saving = offline == OfflineMediaAvailability.SAVING
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(
                                when {
                                    saving -> R.string.documents_saving_offline
                                    cached -> R.string.documents_remove_offline_copy
                                    else -> R.string.docs_v4_keep_offline
                                },
                            ),
                        )
                    },
                    leadingIcon = {
                        Icon(if (cached) Icons.Outlined.CloudOff else Icons.Outlined.Download, null)
                    },
                    enabled = !saving,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("document_offline_${file.id}"),
                    onClick = {
                        expanded = false
                        if (cached) onRemoveOffline() else onMakeOffline()
                    },
                )
            }
            if (own && onDelete != null) {
                HorizontalDivider(color = OliveHairline)
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.remove),
                            color = MaterialTheme.colorScheme.error,
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("document_delete_${file.id}"),
                    onClick = {
                        expanded = false
                        onDelete()
                    },
                )
            }
        }
    }
}

private data class DocumentDetailEntry(
    val label: String,
    val value: String,
    val isError: Boolean = false,
)

/** Clean Expressive sheet displaying file name, type, size, date, sharing, and offline status. */
@Composable
internal fun DocumentDetailsSheet(
    file: SafetyDocument,
    own: Boolean,
    ownerName: String?,
    sharedWithCount: Int,
    offline: OfflineMediaAvailability,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val sizeText = file.ciphertextSize.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }
    val dateText = file.createdAt.takeIf { it > 0 }?.let {
        DateFormat.getDateInstance(DateFormat.MEDIUM, configuration.locales[0]).format(Date(it))
    }
    val sharingText = if (!own || sharedWithCount > 0) {
        if (own) stringResource(R.string.docs_v4_shared_with, sharedWithCount)
        else stringResource(
            R.string.documents_shared_by,
            ownerName ?: stringResource(R.string.safe_contact_shared_user),
        )
    } else null
    val offlineEntry = if (file.objectKey.isNotBlank()) when (offline) {
        OfflineMediaAvailability.AVAILABLE ->
            stringResource(R.string.documents_available_offline) to false
        OfflineMediaAvailability.RECENT_AVAILABLE ->
            stringResource(R.string.documents_recently_cached) to false
        OfflineMediaAvailability.SAVING ->
            stringResource(R.string.documents_saving_offline) to false
        OfflineMediaAvailability.REVALIDATION_REQUIRED,
        OfflineMediaAvailability.RECENT_REVALIDATION_REQUIRED ->
            stringResource(R.string.documents_offline_revalidation_required) to true
        OfflineMediaAvailability.NOT_CACHED -> null
    } else null
    val details = buildList {
        add(DocumentDetailEntry(stringResource(R.string.list_documents_detail_name), file.name))
        add(
            DocumentDetailEntry(
                stringResource(R.string.list_documents_detail_type),
                stringResource(previewBadgeLabel(file.mimeType, file.name)),
            ),
        )
        sizeText?.let { add(DocumentDetailEntry(stringResource(R.string.list_documents_detail_size), it)) }
        dateText?.let { add(DocumentDetailEntry(stringResource(R.string.list_documents_detail_date), it)) }
        sharingText?.let { add(DocumentDetailEntry(stringResource(R.string.list_documents_detail_sharing), it)) }
        offlineEntry?.let { (text, isError) ->
            add(DocumentDetailEntry(stringResource(R.string.list_documents_detail_offline), text, isError))
        }
    }
    OliveSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.list_documents_details),
        quickExit = LocalQuickExit.current,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("document_details_sheet"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveSection {
                details.forEachIndexed { index, entry ->
                    Row(
                        Modifier.fillMaxWidth()
                            .semantics(mergeDescendants = true) {}
                            .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    ) {
                        if (index == 0) {
                            OliveIconBadge(
                                icon = documentTypeIcon(file.mimeType),
                                tint = documentTypeTint(file.mimeType),
                                size = 40.dp,
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                entry.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                entry.value,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (entry.isError) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    if (index < details.lastIndex) {
                        HorizontalDivider(color = OliveHairline)
                    }
                }
            }
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().testTag("document_details_close"),
            ) {
                Text(stringResource(R.string.close))
            }
        }
    }
}

/**
 * User safety-document card showing the blurred preview, Evidence toggle, and overflow menu.
 *
 * @param file Local copy of the document used for previews.
 * @param friends List of friend records.
 * @param onOpen Called when the user opens the document.
 * @param onShare Called when the user shares the document.
 * @param onSave Called when the user wants a copy outside the private area.
 * @param onDelete Called when deletion is requested.
 * @param onMakeOffline Called when the user keeps the document available offline.
 * @param onRemoveOffline Called when the user removes the offline copy.
 * @param onEvidenceChange Called when the document's evidence marking changes.
 */
@Composable
internal fun SafetyDocumentCard(
    file: SafetyDocument, currentUid: String, friends: List<Friend>, onOpen: () -> Unit,
    offline: OfflineMediaAvailability, onShare: () -> Unit, onDelete: () -> Unit,
    onMakeOffline: () -> Unit, onRemoveOffline: () -> Unit,
    opening: Boolean,
    evidenceUpdating: Boolean,
    onEvidenceChange: (Boolean) -> Unit,
    preview: DocumentPreview? = null,
    previewLoading: Boolean = false,
    list: Boolean = false,
    onSave: (() -> Unit)? = null,
) {
    val own = file.ownerUid == currentUid
    val owner = friends.firstOrNull { it.uid == file.ownerUid }?.username
    val sharedWith = file.allowedUsers.count { it != currentUid }
    val isAudio = pickerMediaKind(file.mimeType) == MediaKind.AUDIO
    val cached = offline in setOf(
        OfflineMediaAvailability.AVAILABLE,
        OfflineMediaAvailability.REVALIDATION_REQUIRED,
    )
    var showDetails by remember(file.id) { mutableStateOf(false) }
    // Shared with the three dots, so holding the file opens the very same menu.
    val menuState = remember(file.id) { mutableStateOf(false) }
    val moreLabel = stringResource(R.string.list_documents_more_options)

    DocumentSurface(Modifier.fillMaxWidth().testTag("document_${file.id}")) {
        Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            val previewRatio = if (list) 1.75f else 1.25f
            Box(contentAlignment = Alignment.Center) {
            BlurredDocumentPreviewSurface(
                document = file,
                preview = preview,
                loading = previewLoading,
                offlineCached = cached,
                opening = opening,
                showEvidenceBadge = true,
                modifier = Modifier.fillMaxWidth().aspectRatio(previewRatio).let { base ->
                    // Audio has nothing to open here, so it only answers to a hold.
                    if (isAudio) base
                        .pointerInput(file.id) { detectTapGestures(onLongPress = { menuState.value = true }) }
                        .semantics { onLongClick(moreLabel) { menuState.value = true; true } }
                    else base.testTag("document_open_${file.id}").combinedClickable(
                        enabled = !opening,
                        onClickLabel = stringResource(R.string.open),
                        onLongClickLabel = moreLabel,
                        onLongClick = { menuState.value = true },
                        onClick = onOpen,
                    )
                },
            )
            // Only a type picture, drawn while there is no preview. Taps pass through to the surface below.
            if (preview?.bitmap == null && !opening) DocumentPlaceholder(file.mimeType, file.name)
            }
            file.ocrText?.takeIf { it.isNotBlank() }?.let { text ->
                // Recognised text is as private as the blurred page, so it stays out of view and semantics.
                var textRevealed by remember(file.id) { mutableStateOf(false) }
                ConcealedNotePreviewRow(
                    body = text,
                    revealed = textRevealed,
                    toggleTag = "document_ocr_toggle_${file.id}",
                    onToggle = { textRevealed = !textRevealed },
                    textModifier = Modifier.testTag("document_ocr_${file.id}"),
                )
            }
            if (file.objectKey.isNotBlank() && offline in setOf(
                    OfflineMediaAvailability.REVALIDATION_REQUIRED,
                    OfflineMediaAvailability.RECENT_REVALIDATION_REQUIRED,
                )
            ) {
                Text(
                    stringResource(R.string.documents_offline_revalidation_required),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            val overflowMenu: @Composable () -> Unit = {
                DocumentOverflowMenu(
                    file = file,
                    own = own,
                    offline = offline,
                    onDetails = { showDetails = true },
                    onShare = onShare,
                    onSave = onSave,
                    onMakeOffline = onMakeOffline,
                    onRemoveOffline = onRemoveOffline,
                    onDelete = onDelete,
                    menuState = menuState,
                )
            }
            val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
            if (file.isEmergencyReport) {
                // Give the emergency label full card width in the narrow 2-column grid or at large text.
                if (list && !largeText) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    ) {
                        EmergencyReportCardLabel(file = file, modifier = Modifier.weight(1f))
                        overflowMenu()
                    }
                } else {
                    EmergencyReportCardLabel(file = file, modifier = Modifier.fillMaxWidth())
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        overflowMenu()
                    }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    if (own) {
                        val evidenceTint = OliveTint.Olive
                        val context = LocalContext.current
                        val motion = remember(context) { isMotionEnabled(context) }
                        val pop = rememberTickPop(file.evidence, motion)
                        val fill by animateColorAsState(
                            if (file.evidence) evidenceTint.soft else Color.Transparent,
                            if (motion) tween(200) else snap(),
                            label = "evidence row",
                        )
                        Row(
                            Modifier.weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(OlivePill)
                                .background(fill)
                                .testTag("document_evidence_${file.id}")
                                .toggleable(
                                    value = file.evidence,
                                    enabled = !evidenceUpdating,
                                    role = Role.Checkbox,
                                    onValueChange = onEvidenceChange,
                                )
                                // The two-column grid is narrow, so it gives the word as much room as it can.
                                .padding(horizontal = if (list) 8.dp else 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (list) 8.dp else 4.dp),
                        ) {
                            Checkbox(
                                checked = file.evidence,
                                onCheckedChange = null,
                                enabled = !evidenceUpdating,
                                modifier = Modifier.size(24.dp)
                                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value },
                            )
                            Text(
                                stringResource(R.string.evidence),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (file.evidence) evidenceTint.solid else Ink,
                                // One word, so it shrinks to fit instead of breaking between letters.
                                maxLines = 1,
                                softWrap = false,
                                autoSize = TextAutoSize.StepBased(
                                    minFontSize = 9.sp,
                                    maxFontSize = MaterialTheme.typography.labelLarge.fontSize,
                                    stepSize = .5.sp,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            if (evidenceUpdating) {
                                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    overflowMenu()
                }
            }
        }
    }
    if (showDetails) {
        DocumentDetailsSheet(
            file = file,
            own = own,
            ownerName = owner,
            sharedWithCount = sharedWith,
            offline = offline,
            onDismiss = { showDetails = false },
        )
    }
}
