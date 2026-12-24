// Lists the user’s saved safety documents.
package com.olive.app.ui.users.user.documents

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.media.MediaTransferState
import com.olive.app.data.media.MediaTransferStatus
import com.olive.app.data.media.MediaUploadPresentation
import com.olive.app.data.media.OfflineMediaAvailability
import com.olive.app.data.safety.DocumentListSource
import com.olive.app.data.safety.SafetyDocument
import java.io.File

private enum class DocumentFilter { All, Photos, Videos, Documents }

private fun SafetyDocument.matches(filter: DocumentFilter) = when (filter) {
    DocumentFilter.All -> true
    DocumentFilter.Photos -> mimeType.startsWith("image/")
    DocumentFilter.Videos -> mimeType.startsWith("video/")
    DocumentFilter.Documents -> !mimeType.startsWith("image/") && !mimeType.startsWith("video/")
}

/**
 * Puts every child in a cell of the same width and the same height, filling rows left to right.
 *
 * @param columns Cells per row.
 * @param gap Space between cells, both across and down.
 */
@Composable
private fun EqualCellGrid(columns: Int, gap: Dp, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gapPx = gap.roundToPx()
        val cellWidth = (constraints.maxWidth - gapPx * (columns - 1)) / columns
        val cellHeight = measurables.maxOfOrNull { it.minIntrinsicHeight(cellWidth) }
            ?.coerceAtLeast(48.dp.roundToPx()) ?: 0
        val placeables = measurables.map { it.measure(Constraints.fixed(cellWidth, cellHeight)) }
        val rows = (placeables.size + columns - 1) / columns
        val height = rows * cellHeight + (rows - 1).coerceAtLeast(0) * gapPx
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative(
                    x = (index % columns) * (cellWidth + gapPx),
                    y = (index / columns) * (cellHeight + gapPx),
                )
            }
        }
    }
}

internal val SUPPORTED_UPLOAD_FILE_MIME_TYPES = arrayOf(
    "image/*",
    "video/*",
    "application/pdf",
    "text/plain",
    "application/msword",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
)

/**
 * Lists encrypted documents and provides upload, filter, open, and share actions.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun SafetyDocumentsScreen(session: SessionViewModel) {
    val uid = session.coverAccountId ?: return
    val controller = session.documents
    val state = controller.state
    val mediaController = session.media
    val uploads = mediaController?.uploads.orEmpty().filterNot(MediaUploadPresentation::chatOnly)
    val preparation = mediaController?.state as? MediaTransferState.Preparing
    val preparing = preparation != null && preparation.stage != "downloading"
    var filter by rememberSaveable { mutableStateOf(DocumentFilter.All) }
    var sharing by remember { mutableStateOf<SafetyDocument?>(null) }
    var opened by remember { mutableStateOf<Pair<SafetyDocument, File>?>(null) }
    var listView by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SafetyDocument?>(null) }
    var choosingUpload by rememberSaveable { mutableStateOf(false) }
    var wtUploadOpen by remember { mutableStateOf(false) }
    val wtDirective = LocalWalkthroughDirective.current
    LaunchedEffect(wtDirective?.stepId, wtDirective?.action) {
        if (wtDirective?.action == "docs_open_upload") {
            choosingUpload = true
            wtUploadOpen = true
        } else if (wtUploadOpen) {
            choosingUpload = false
            wtUploadOpen = false
        }
    }
    val listState = rememberLazyGridState()
    var lastFilter by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) {
        if (filter != lastFilter) {
            lastFilter = filter
            listState.scrollToItem(0)
        }
    }
    LaunchedEffect(uid, session.coverUsername, session.localMode) {
        controller.load(uid, session.coverUsername, session.localMode)
    }
    opened?.let { (document, localFile) ->
        SafetyDocumentViewer(document, localFile) {
            localFile.delete()
            opened = null
        }
        return
    }
    // Hoisted here so a picked file still arrives after the upload panel scrolls off screen.
    val quickSources = rememberDocumentUploadSources(session, tags = { emptySet() })
    val largeText = LocalDensity.current.fontScale >= 1.3f
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        OliveTopBar(
            title = {
                Text(
                    stringResource(R.string.support_documents),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
            },
            scrolled = listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0,
            leading = {
                IconButton(onClick = session.navigation::back, modifier = Modifier.testTag("documents_back")) {
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        stringResource(R.string.ui_previous_safe_page),
                    )
                }
            },
            actions = {
                IconButton(onClick = { listView = !listView }, modifier = Modifier.testTag("documents_view_toggle")) {
                    Icon(
                        if (listView) Icons.Outlined.GridView else Icons.AutoMirrored.Outlined.ViewList,
                        stringResource(if (listView) R.string.plan_view_grid else R.string.plan_view_list),
                    )
                }
            },
        )
        val fileCount = { option: DocumentFilter -> state.files.count { it.matches(option) } }
        val overview: @Composable () -> Unit = {
            DocumentUploadPanel(
                enabled = !preparing && !session.localMode,
                // Local mode cannot upload, so it offers no shortcut to a picker or the camera.
                showQuickChoices = !session.localMode,
                sources = quickSources,
                onAdd = { choosingUpload = true },
            )
            if (session.localMode) Text(
                stringResource(R.string.documents_account_required),
                color = Muted
            )
            if (!session.localMode && state.source in setOf(
                    DocumentListSource.LOCAL_INDEX,
                    DocumentListSource.FIRESTORE_CACHE,
                )) OliveNotice(
                stringResource(R.string.documents_offline_index),
                modifier = Modifier.fillMaxWidth().testTag("documents_offline_index").semantics {
                    liveRegion = LiveRegionMode.Polite
                },
                icon = Icons.Outlined.CloudOff,
            )
            // Four equal buttons in a 2x2 grid; one column at large text. Words wrap inside each button.
            EqualCellGrid(
                columns = if (largeText) 1 else 2,
                gap = OliveSpace.sm,
                modifier = Modifier.fillMaxWidth().walkthroughTarget("documents_filter_chips"),
            ) {
                DocumentFilter.entries.forEach { option ->
                    val active = filter == option
                    FilterChip(
                        selected = active,
                        onClick = { filter = option },
                        border = oliveFilterChipBorder(active),
                        colors = oliveFilterChipColors(),
                        modifier = Modifier.fillMaxSize().heightIn(min = 48.dp)
                            .testTag("documents_filter_${option.name.lowercase()}"),
                        label = {
                            Text(
                                stringResource(
                                    when (option) {
                                        DocumentFilter.All -> R.string.documents_all
                                        DocumentFilter.Photos -> R.string.safety_storage_photos
                                        DocumentFilter.Videos -> R.string.safety_storage_videos
                                        DocumentFilter.Documents -> R.string.safety_storage_documents
                                    }
                                ),
                                textAlign = TextAlign.Center,
                            )
                        },
                        trailingIcon = if (state.loading) null else {
                            { Text(fileCount(option).toString(), style = MaterialTheme.typography.labelMedium) }
                        },
                    )
                }
            }
            state.error?.let { AccessibleMessage(it) }
        }
        val shown = (if (state.loading) emptyList() else state.files).filter { it.matches(filter) }
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (listView || largeText) 1 else 2),
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = OliveSpace.lg).oliveScrollbar(listState),
            state = listState,
            // Extra bottom room keeps the last card's actions clear of Quick Exit.
            contentPadding = PaddingValues(bottom = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            // The overview always scrolls with the files, so it cannot squeeze them off the screen.
            item(key = "documents_overview", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) { overview() }
            }
            if (state.loading) item(key = "loading_documents", span = { GridItemSpan(maxLineSpan) }) {
                LoadingSkeleton(SkeletonLayout.Documents)
            }
            // Inside the grid so large text can scroll to the whole message.
            if (!state.loading && state.error == null && !preparing && uploads.isEmpty() && shown.isEmpty()) {
                item(key = "empty_documents", span = { GridItemSpan(maxLineSpan) }) {
                    OliveEmptyState(
                        icon = Icons.Outlined.FolderOpen,
                        title = stringResource(R.string.documents_empty),
                        message = stringResource(R.string.documents_empty_help),
                        modifier = Modifier.fillMaxWidth(),
                        action = if (session.localMode) null else {
                            {
                                Button(
                                    onClick = { choosingUpload = true },
                                    modifier = Modifier.testTag("documents_empty_upload"),
                                ) {
                                    Icon(Icons.Outlined.UploadFile, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.files_upload_add_files))
                                }
                            }
                        },
                    )
                }
            }
            if (preparing) item(key = "preparing_upload", span = { GridItemSpan(maxLineSpan) }) {
                PreparingUploadCard()
            }
            gridItems(uploads, key = { "upload_${it.jobId}" }, span = { GridItemSpan(maxLineSpan) }) { upload ->
                PendingUploadCard(
                    upload = upload,
                    onOpen = {
                        mediaController?.openPendingUpload(upload.jobId, uid)?.let { (doc, local) ->
                            opened = doc to local
                        }
                    },
                    onRetry = { mediaController?.retryUpload(upload.jobId) }
                )
            }
            gridItems(shown, key = { it.id }) { file ->
                LaunchedEffect(file.id, file.objectKey) { controller.requestPreview(file) }
                SafetyDocumentCard(
                    file = file,
                    currentUid = uid,
                    friends = session.messages.friends,
                    onOpen = {
                        controller.download(file) { resolved, local ->
                            opened = resolved to local
                        }
                    },
                    offline = mediaController?.offlineCopies?.get(file.id)
                        ?: OfflineMediaAvailability.NOT_CACHED,
                    onShare = { sharing = file },
                    onDelete = { deleting = file },
                    list = listView,
                    onMakeOffline = { controller.makeAvailableOffline(file) },
                    onRemoveOffline = { controller.removeOfflineCopy(file) },
                    opening = file.id in state.openingDocumentIds,
                    evidenceUpdating = file.id in state.evidenceUpdates,
                    onEvidenceChange = { evidence -> controller.setEvidence(file, uid, evidence) },
                    preview = controller.previewFor(file.id),
                    previewLoading = controller.isPreviewLoading(file.id),
                )
            }
        }
    }
    sharing?.let { file ->
        DocumentSharingDialog(
            file,
            uid,
            session.messages.friends,
            session.profile?.contacts.orEmpty(),
            onDismiss = { sharing = null }) { recipients ->
            controller.share(file, uid, recipients) { sharing = null }
        }
    }
    deleting?.let { file ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            icon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.plan_delete_document_title)) },
            text = { Text(stringResource(R.string.plan_delete_document_message, file.name)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        controller.delete(file, uid)
                    },
                    modifier = Modifier.testTag("document_delete_confirm"),
                ) { Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    SafetyDocumentUploadFlow(
        session = session,
        visible = choosingUpload,
        inWindowSheet = wtUploadOpen,
        onDismiss = {
            choosingUpload = false
            wtUploadOpen = false
        },
    )
}
