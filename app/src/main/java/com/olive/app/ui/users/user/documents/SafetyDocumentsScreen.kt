// Lists the user’s saved safety documents.
package com.olive.app.ui.users.user.documents

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.media.MediaTransferState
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

/** The icon colour of each type filter. */
private fun DocumentFilter.tint() = when (this) {
    DocumentFilter.All -> OliveTint.Olive
    DocumentFilter.Photos -> OliveTint.Sky
    DocumentFilter.Videos -> OliveTint.Clay
    DocumentFilter.Documents -> OliveTint.Gold
}

/** One of the four equal type filters. Each is a small card; the selected one fills with its colour. */
@Composable
private fun DocumentFilterCell(option: DocumentFilter, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val tint = option.tint()
    // Green always marks the chosen type.
    val green = OliveTint.Olive
    val color by animateColorAsState(
        if (selected) green.solid else ElevatedPaper, if (motion) tween(200) else snap(), label = "Document filter",
    )
    val content = if (selected) green.onSolid else Ink
    val pop by animateFloatAsState(
        if (selected) 1.12f else 1f,
        if (motion) spring(dampingRatio = .45f, stiffness = 500f) else snap(),
        label = "Document filter icon",
    )
    val press = rememberOliveInteraction()
    val pressed by press.collectIsPressedAsState()
    val shape = MaterialTheme.shapes.large
    Column(
        Modifier.fillMaxSize().olivePress(press).oliveLayer(OliveLevel.Card, shape, pressed = pressed).clip(shape).background(color)
            .selectable(
                selected = selected,
                interactionSource = press,
                indication = LocalIndication.current,
                role = Role.Tab,
                onClick = onClick,
            )
            .testTag("documents_filter_${option.name.lowercase()}")
            .padding(horizontal = OliveSpace.xs, vertical = OliveSpace.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.graphicsLayer { scaleX = pop; scaleY = pop }.size(38.dp)
                .background(if (selected) Color.Transparent else tint.soft, tint.shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                when (option) {
                    DocumentFilter.All -> Icons.Outlined.GridView
                    DocumentFilter.Photos -> Icons.Outlined.Image
                    DocumentFilter.Videos -> Icons.Outlined.Movie
                    DocumentFilter.Documents -> Icons.Outlined.Description
                },
                null, Modifier.size(24.dp), tint = if (selected) content else tint.solid,
            )
        }
        Text(
            stringResource(
                when (option) {
                    DocumentFilter.All -> R.string.documents_all
                    DocumentFilter.Photos -> R.string.safety_storage_photos
                    DocumentFilter.Videos -> R.string.safety_storage_videos
                    DocumentFilter.Documents -> R.string.docs_v4_filter_files
                }
            ),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = content,
            textAlign = TextAlign.Center,
        )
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
 * Lists private documents and provides upload, filter, open, and share actions.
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
    var sharePending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<DocumentMessage?>(null) }
    val sharedText = stringResource(R.string.docs_v4_shared)
    val stoppedText = stringResource(R.string.docs_v4_share_stopped)
    // Stays registered while a file is open, so a picked place is never lost.
    val saveToPhone = rememberDocumentSaver(session) { message = it }
    var listView by rememberSaveable { mutableStateOf(true) }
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
    val openShare: (SafetyDocument) -> Unit = { file ->
        controller.reportError(null)
        if (!session.localMode && session.messages.friends.isEmpty()) {
            session.messages.ensureMessagingObservation()
        }
        message = null
        sharePending = false
        sharing = file
    }
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val activeOpened = opened
    if (activeOpened != null) {
        val (openedDocument, localFile) = activeOpened
        val saved = state.files.firstOrNull { it.id == openedDocument.id }
        val document = saved ?: openedDocument
        val viewerActions = saved?.let { current ->
            val own = current.ownerUid == uid
            DocumentViewerActions(
                own = own,
                ownerName = session.messages.friends.firstOrNull { it.uid == current.ownerUid }?.username,
                sharedWithCount = current.allowedUsers.count { it != uid },
                offline = mediaController?.offlineCopies?.get(current.id)
                    ?: OfflineMediaAvailability.NOT_CACHED,
                evidenceUpdating = current.id in state.evidenceUpdates,
                onEvidenceChange = if (own) { evidence ->
                    controller.setEvidence(current, uid, evidence)
                } else null,
                onShare = if (own) { { openShare(current) } } else null,
                onSave = if (own) { { saveToPhone(current) } } else null,
                onMakeOffline = { controller.makeAvailableOffline(current) },
                onRemoveOffline = { controller.removeOfflineCopy(current) },
                onDelete = if (own) { { deleting = current } } else null,
            )
        }
        SafetyDocumentViewer(document = document, file = localFile, actions = viewerActions) {
            localFile.delete()
            opened = null
        }
    } else {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveTopBar(
                title = {
                    Text(
                        stringResource(R.string.support_documents),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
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
            // Results sit above the list, so they are seen from any scroll position.
            val pinned = Modifier.padding(horizontal = OliveSpace.lg)
            message?.let { DocumentMessageNotice(it, onDismiss = { message = null }, modifier = pinned) }
            if (sharing == null) state.error?.let {
                OliveNotice(
                    text = it,
                    modifier = pinned.semantics { liveRegion = LiveRegionMode.Polite },
                    icon = Icons.Outlined.ErrorOutline,
                    tint = MaterialTheme.colorScheme.error,
                )
            }
            val overview: @Composable () -> Unit = {
                DocumentUploadPanel(
                    enabled = !preparing && !session.localMode,
                    onAdd = { choosingUpload = true },
                )
                if (session.localMode) OliveNotice(
                    text = stringResource(R.string.documents_account_required),
                    icon = Icons.Outlined.Info,
                    tint = OliveTileColor.Sky,
                )
                if (!session.localMode && state.source in setOf(
                        DocumentListSource.LOCAL_INDEX,
                        DocumentListSource.FIRESTORE_CACHE,
                    )) OliveNotice(
                    stringResource(R.string.docs_v4_saved_list),
                    modifier = Modifier.fillMaxWidth().testTag("documents_offline_index").semantics {
                        liveRegion = LiveRegionMode.Polite
                    },
                    icon = Icons.Outlined.CloudOff,
                )
                // Four equal buttons in one row, or two rows at large text. Words wrap inside each button.
                EqualCellGrid(
                    columns = if (largeText) 2 else 4,
                    gap = OliveSpace.sm,
                    modifier = Modifier.fillMaxWidth().walkthroughTarget("documents_filter_chips"),
                ) {
                    DocumentFilter.entries.forEach { option ->
                        DocumentFilterCell(option, filter == option) { filter = option }
                    }
                }
            }
            // Files already on screen stay there while a share or a refresh is running.
            val waiting = state.loading && state.files.isEmpty()
            val shown = state.files.filter { it.matches(filter) }
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (listView || largeText) 1 else 2),
                modifier = Modifier.weight(1f).fillMaxWidth().oliveScrollbar(listState),
                state = listState,
                // Extra bottom room keeps the last card's actions clear of Quick Exit.
                contentPadding = PaddingValues(
                    start = OliveSpace.lg,
                    end = OliveSpace.lg,
                    bottom = LocalPrivateBottomClearance.current,
                ),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                // The overview always scrolls with the files, so it cannot squeeze them off the screen.
                item(key = "documents_overview", span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) { overview() }
                }
                if (waiting) item(key = "loading_documents", span = { GridItemSpan(maxLineSpan) }) {
                    LoadingSkeleton(SkeletonLayout.Documents)
                }
                // Inside the grid so large text can scroll to the whole message.
                if (!waiting && state.error == null && !preparing && uploads.isEmpty() && shown.isEmpty()) {
                    item(key = "empty_documents", span = { GridItemSpan(maxLineSpan) }) {
                        OliveEmptyState(
                            icon = Icons.Outlined.FolderOpen,
                            title = stringResource(R.string.documents_empty),
                            message = stringResource(R.string.docs_v4_empty_help),
                            modifier = Modifier.fillMaxWidth(),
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
                gridItemsIndexed(shown, key = { _, file -> file.id }) { index, file ->
                    LaunchedEffect(file.id, file.objectKey) { controller.requestPreview(file) }
                    val context = LocalContext.current
                    val motion = remember(context) { isMotionEnabled(context) }
                    val move = if (motion) Modifier.animateItem() else Modifier
                    Box(move.oliveAppear(minOf(index + 1, 4))) {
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
                        onShare = { openShare(file) },
                        onSave = { saveToPhone(file) },
                        onDelete = { deleting = file },
                        list = listView || largeText,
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
                // Short coloured tips fill the quiet space under the files. They never show document text.
                if (!waiting && shown.isNotEmpty()) item(key = "documents_ideas", span = { GridItemSpan(maxLineSpan) }) {
                    OliveIdeas(
                        ideas = listOf(
                            OliveIdea(
                                stringResource(R.string.documents_idea_share),
                                Icons.Outlined.Share, OliveTint.Sky, OliveIconShape,
                            ),
                        ),
                    )
                }
            }
        }
    }
    sharing?.let { file ->
        DocumentSharingDialog(
            file,
            uid,
            session.messages.friends,
            session.profile?.contacts.orEmpty(),
            onDismiss = { sharing = null },
            loadingContacts = session.messages.loadingIndex,
            busy = sharePending && state.loading,
            error = state.error,
            onAddContact = {
                sharing = null
                session.navigation.openSafePage(SafePage.Messages)
            },
        ) { recipients ->
            sharePending = true
            controller.share(file, uid, recipients) {
                sharing = null
                message = DocumentMessage(if (recipients.isEmpty()) stoppedText else sharedText)
            }
        }
    }
    deleting?.let { file ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            icon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(stringResource(R.string.plan_delete_document_title)) },
            text = { Text(stringResource(R.string.plan_delete_document_message, file.name)) },
            confirmButton = {
                OliveDestructiveButton(
                    onClick = {
                        deleting = null
                        if (opened?.first?.id == file.id) {
                            opened?.second?.delete()
                            opened = null
                        }
                        controller.delete(file, uid)
                    },
                    modifier = Modifier.testTag("document_delete_confirm"),
                ) { Text(stringResource(R.string.remove)) }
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
