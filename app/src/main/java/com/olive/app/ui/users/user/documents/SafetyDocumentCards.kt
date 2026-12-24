// Document, upload-progress and preparing cards shown in the Documents list.
package com.olive.app.ui.users.user.documents

import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.OliveFilledTonalIconButton as FilledTonalIconButton
import android.text.format.Formatter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.text.DateFormat
import java.util.Date
import com.olive.app.ui.users.shared.navigation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.media.MediaTransferStatus
import com.olive.app.data.media.MediaUploadPresentation
import com.olive.app.data.media.OfflineMediaAvailability
import com.olive.app.data.safety.SafetyDocument
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.olive.app.data.media.MediaKind
import com.olive.app.data.media.pickerMediaKind
import com.olive.app.data.messaging.Friend
import com.olive.app.ui.users.user.notes.ConcealedNotePreviewRow

/** Raised green-edged card used by every item in the Documents list. */
@Composable
private fun DocumentSurface(modifier: Modifier, content: @Composable () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Surface(
        modifier.oliveLayer(OliveLevel.Card, shape),
        shape = shape,
        color = ElevatedPaper,
        contentColor = Ink,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .28f)),
        content = content,
    )
}

/** Size and date from the stored record, leaving out whatever is unknown. */
@Composable
private fun documentFacts(file: SafetyDocument): String {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return listOfNotNull(
        file.ciphertextSize.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) },
        file.createdAt.takeIf { it > 0 }?.let {
            DateFormat.getDateInstance(DateFormat.MEDIUM, configuration.locales[0]).format(Date(it))
        },
    ).joinToString(" • ")
}

/** Picks the file-type icon shown beside a document name. */
internal fun documentTypeIcon(mimeType: String) = when {
    mimeType.startsWith("image/") -> Icons.Outlined.Image
    mimeType.startsWith("video/") -> Icons.Outlined.Movie
    mimeType.startsWith("audio/") -> Icons.Outlined.Audiotrack
    mimeType == "application/pdf" -> Icons.Outlined.PictureAsPdf
    else -> Icons.Outlined.Description
}

/** A shade of green for each document category. */
internal fun documentTypeTint(mimeType: String) = when {
    mimeType.startsWith("image/") -> OliveTileColor.Sky
    mimeType.startsWith("video/") -> OliveTileColor.Plum
    mimeType.startsWith("audio/") -> OliveTileColor.Teal
    mimeType == "application/pdf" -> OliveTileColor.Honey
    else -> OliveTileColor.Leaf
}

/**
 * User safety documents screen shows this preparing upload card view so the user can view its details and use its actions.
 */
@Composable
internal fun PreparingUploadCard() {
    val title = stringResource(R.string.documents_preparing_upload)
    val help = stringResource(R.string.documents_preparing_upload_help)
    DocumentSurface(Modifier.fillMaxWidth().testTag("document_upload_preparing")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.clearAndSetSemantics {
                    contentDescription = "$title. $help"
                    liveRegion = LiveRegionMode.Polite
                })
            ActivityBar()
            Text(
                help,
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
                modifier = Modifier.clearAndSetSemantics {}
            )
        }
    }
}

/** Moving bar for work of unknown length. With reduced motion the status words say it instead. */
@Composable
private fun ActivityBar() {
    val context = LocalContext.current
    if (remember(context) { isMotionEnabled(context) }) {
        LinearProgressIndicator(Modifier.fillMaxWidth().clearAndSetSemantics {})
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
        Modifier.fillMaxWidth().testTag("document_upload_${upload.jobId}")
            .then(if (onOpen != null) Modifier.clickable(onClick = onOpen) else Modifier)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
            when {
                done -> LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                )
                upload.status == MediaTransferStatus.UPLOADING && progress != null -> LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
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
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.retry))
            }
        }
    }
}

/**
 * User safety-document card used to view details and actions.
 *
 * @param file Local copy of the document used for previews.
 * @param friends List of friend records.
 * @param onOpen Called when the user opens the document.
 * @param onShare Called when the user shares the document.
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
) {
    val own = file.ownerUid == currentUid
    val owner = friends.firstOrNull { it.uid == file.ownerUid }?.username
    val isAudio = pickerMediaKind(file.mimeType) == MediaKind.AUDIO
    val cached = offline in setOf(
        OfflineMediaAvailability.AVAILABLE,
        OfflineMediaAvailability.REVALIDATION_REQUIRED,
    )
    DocumentSurface(Modifier.fillMaxWidth().testTag("document_${file.id}")) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val previewSurface: @Composable (Modifier) -> Unit = { size ->
                BlurredDocumentPreviewSurface(
                    document = file,
                    preview = preview,
                    loading = previewLoading,
                    offlineCached = cached,
                    opening = opening,
                    // The small list thumbnail has no room for both badges; the checkbox still shows it.
                    showEvidenceBadge = !list,
                    modifier = size.let { base ->
                        if (isAudio) base
                        else base.testTag("document_open_${file.id}").clickable(
                            enabled = !opening,
                            onClickLabel = stringResource(R.string.open),
                            onClick = onOpen,
                        )
                    },
                )
            }
            val details: @Composable (Modifier) -> Unit = { width ->
                Row(width, horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm), verticalAlignment = Alignment.Top) {
                    // The type icon repeats what the name and preview already say, so it is not announced.
                    OliveIconBadge(
                        icon = documentTypeIcon(file.mimeType),
                        tint = documentTypeTint(file.mimeType),
                        size = 28.dp,
                        filled = false,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            file.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (own) stringResource(R.string.documents_yours) else stringResource(
                                R.string.documents_shared_by,
                                owner ?: stringResource(R.string.safe_contact_shared_user)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = Muted,
                        )
                        documentFacts(file).takeIf { it.isNotEmpty() }?.let { facts ->
                            Text(facts, style = MaterialTheme.typography.labelSmall, color = Muted)
                        }
                        file.ocrConfidence?.let { confidence ->
                            OliveChip(
                                text = stringResource(
                                    R.string.camera_ocr_confidence,
                                    (confidence * 100).toInt(),
                                ),
                                tint = documentTypeTint(file.mimeType),
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
            if (list) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                previewSurface(Modifier.size(72.dp))
                details(Modifier.weight(1f))
            } else {
                previewSurface(Modifier.fillMaxWidth().aspectRatio(1.3f))
                details(Modifier.fillMaxWidth())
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
            // Only the owner may change evidence status. Shared viewers do not see this action.
            if (own) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("document_evidence_${file.id}")
                    .toggleable(
                        value = file.evidence,
                        enabled = !evidenceUpdating,
                        role = Role.Checkbox,
                        onValueChange = onEvidenceChange,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = file.evidence,
                    onCheckedChange = null,
                    enabled = !evidenceUpdating,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    stringResource(R.string.evidence),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (evidenceUpdating) CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            }
            // Owners can share or remove the document via compact icon actions.
            if (own) Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f).height(48.dp).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .35f), OlivePill),
                    shape = OlivePill,
                ) {
                    Icon(Icons.Outlined.Share, stringResource(R.string.share), Modifier.size(20.dp))
                }
                FilledTonalIconButton(
                    onClick = onDelete,
                    modifier = Modifier.weight(1f).height(48.dp).border(1.dp, MaterialTheme.colorScheme.error.copy(alpha = .35f), OlivePill),
                    shape = OlivePill,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ),
                ) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.remove), Modifier.size(20.dp))
                }
            }
            if (file.objectKey.isNotBlank()) {
                OutlinedButton(
                    onClick = if (cached) onRemoveOffline else onMakeOffline,
                    enabled = offline != OfflineMediaAvailability.SAVING,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        .testTag("document_offline_${file.id}"),
                ) {
                    Icon(if (cached) Icons.Outlined.CloudOff else Icons.Outlined.Download, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        stringResource(when {
                            offline == OfflineMediaAvailability.SAVING -> R.string.documents_saving_offline
                            cached -> R.string.documents_remove_offline_copy
                            else -> R.string.documents_make_available_offline
                        }),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                when (offline) {
                    OfflineMediaAvailability.REVALIDATION_REQUIRED,
                    OfflineMediaAvailability.RECENT_REVALIDATION_REQUIRED -> Text(
                        stringResource(R.string.documents_offline_revalidation_required),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    OfflineMediaAvailability.AVAILABLE -> OliveChip(
                        text = stringResource(R.string.documents_available_offline),
                        icon = Icons.Outlined.OfflinePin,
                    )
                    OfflineMediaAvailability.RECENT_AVAILABLE -> OliveChip(
                        text = stringResource(R.string.documents_recently_cached),
                        icon = Icons.Outlined.OfflinePin,
                        tint = OliveTileColor.Teal,
                    )
                    else -> Unit
                }
            }
        }
    }
}
