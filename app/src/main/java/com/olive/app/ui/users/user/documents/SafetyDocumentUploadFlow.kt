// The shared camera, media and file upload sheet used by every document entry point.
package com.olive.app.ui.users.user.documents

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveOutlinedCard as OutlinedCard
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.olive.app.data.media.MediaKind
import com.olive.app.data.media.pickerMediaKind
import com.olive.app.data.messaging.Friend

/**
 * Keeps every document entry point on the same protected camera/media/file upload workflow.
 *
 * @param session Shared session view model owning application state and actions.
 * @param visible Whether the UI component should be visible.
 * @param inWindowSheet Whether to render as an in window sheet so the walkthrough overlays on top.
 * @param onDismiss Callback invoked when the dialog or sheet is dismissed.
 * @param onSelectExisting Called when the user chooses an existing document.
 * @param onUploadQueued Receives the job id of a picked file. Nothing is reported when the picker is cancelled.
 * @param onCameraOpened Called just before leaving for the camera, so the caller can keep unsaved work.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SafetyDocumentUploadFlow(
    session: SessionViewModel,
    visible: Boolean,
    onDismiss: () -> Unit,
    tags: Set<String> = emptySet(),
    onSelectExisting: ((SafetyDocument) -> Unit)? = null,
    onUploadQueued: (String) -> Unit = {},
    inWindowSheet: Boolean = false,
    onCameraOpened: (() -> Unit)? = null,
) {
    val controller = session.documents
    var pickerTags by remember { mutableStateOf(tags) }
    var showOliveStorage by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(visible, tags) {
        if (visible) {
            pickerTags = tags
            showOliveStorage = false
        }
    }
    val sources = rememberDocumentUploadSources(
        session = session,
        tags = { pickerTags },
        onUploadQueued = onUploadQueued,
        onLeaving = onDismiss,
        onCameraOpened = { onCameraOpened?.invoke() },
    )
    if (visible) {
        val sheetContent: @Composable ColumnScope.() -> Unit = {
            Column(
                // The guided tour's sheet already scrolls, and nesting a second scroll area crashes.
                Modifier.fillMaxWidth()
                    .then(if (inWindowSheet) Modifier else Modifier.verticalScroll(rememberScrollState()))
                    .padding(horizontal = 20.dp).padding(bottom = if (inWindowSheet) 18.dp else 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(
                        if (showOliveStorage) R.string.olive_storage
                        else R.string.documents_choose_source
                    ),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() })
                Text(
                    stringResource(
                        if (showOliveStorage) R.string.olive_storage_help
                        else R.string.documents_choose_source_help
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted
                )
                if (showOliveStorage) {
                    val ownerUid = session.coverAccountId
                    LaunchedEffect(showOliveStorage, ownerUid) {
                        if (ownerUid != null && !session.localMode && controller.state.files.isEmpty()) {
                            controller.load(ownerUid, session.coverUsername, false)
                        }
                    }
                    val available = controller.state.files.filter { it.ownerUid == ownerUid }
                    if (available.isEmpty()) {
                        OliveEmptyState(
                            icon = Icons.Outlined.FolderOpen,
                            title = stringResource(R.string.olive_storage),
                            message = stringResource(R.string.attachments_empty_help),
                        )
                    } else {
                        OliveStoragePreviewGrid(
                            documents = available,
                            controller = controller,
                            onSelect = { document ->
                                onSelectExisting?.invoke(document)
                                onDismiss()
                            },
                        )
                    }
                    TextButton(
                        onClick = { showOliveStorage = false },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text(stringResource(R.string.back)) }
                    return@Column
                }
                val camera: @Composable (Modifier) -> Unit = { size ->
                    DocumentSourceTile(
                        label = stringResource(R.string.documents_camera),
                        icon = Icons.Outlined.PhotoCamera,
                        tint = OliveTileColor.Leaf,
                        onClick = sources.camera,
                        modifier = size.walkthroughTarget("documents_choose_camera").testTag("documents_choose_camera"),
                    )
                }
                val media: @Composable (Modifier) -> Unit = { size ->
                    DocumentSourceTile(
                        label = stringResource(R.string.documents_choose_media),
                        icon = Icons.Outlined.PermMedia,
                        tint = OliveTileColor.Sky,
                        onClick = sources.media,
                        modifier = size.walkthroughTarget("documents_choose_media").testTag("documents_choose_media"),
                    )
                }
                val document: @Composable (Modifier) -> Unit = { size ->
                    DocumentSourceTile(
                        label = stringResource(R.string.documents_choose_document),
                        icon = Icons.Outlined.Description,
                        tint = OliveTileColor.Honey,
                        onClick = sources.document,
                        modifier = size.walkthroughTarget("documents_choose_document").testTag("documents_choose_document"),
                    )
                }
                val storage: @Composable (Modifier) -> Unit = { size ->
                    DocumentSourceTile(
                        label = stringResource(R.string.olive_storage),
                        icon = Icons.Outlined.FolderSpecial,
                        tint = OliveTileColor.Plum,
                        onClick = { showOliveStorage = true },
                        modifier = size.testTag("documents_choose_olive_storage"),
                    )
                }
                DocumentSourceTiles(
                    if (onSelectExisting != null) listOf(camera, media, document, storage)
                    else listOf(camera, media, document),
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) { Text(stringResource(R.string.cancel)) }
            }
        }
        if (inWindowSheet) {
            WalkthroughInWindowBottomSheet(
                sheetTargetId = "documents_upload_sheet",
                onDismiss = onDismiss,
                content = sheetContent,
            )
        } else {
            ModalBottomSheet(onDismissRequest = onDismiss, sheetGesturesEnabled = true, content = sheetContent)
        }
    }
}

/** The camera, media and file actions behind every upload choice. */
internal class DocumentUploadSources(
    val camera: () -> Unit,
    val media: () -> Unit,
    val document: () -> Unit,
)

/**
 * Registers the protected pickers. Call this from a part of the screen that stays composed,
 * because the chosen file is delivered back to it.
 *
 * @param tags Tags applied to the file that is picked or captured.
 * @param onUploadQueued Receives the job id of a picked file.
 * @param onLeaving Called before leaving the screen, so an open sheet can close.
 * @param onCameraOpened Called just before the in app camera opens.
 */
@Composable
internal fun rememberDocumentUploadSources(
    session: SessionViewModel,
    tags: () -> Set<String>,
    onUploadQueued: (String) -> Unit = {},
    onLeaving: () -> Unit = {},
    onCameraOpened: () -> Unit = {},
): DocumentUploadSources {
    val controller = session.documents
    val unableUpload = stringResource(R.string.documents_upload_failed)

    fun finishSelection(uri: android.net.Uri?) {
        session.endExternalFilePicker()
        val uid = session.coverAccountId
        if (uri != null && uid != null) controller.upload(
            uri = uri,
            identity = AccountIdentity(uid, session.coverUsername),
            fallbackError = unableUpload,
            tags = tags(),
            onQueued = onUploadQueued,
        )
    }
    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
        ::finishSelection,
    )
    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
        ::finishSelection,
    )

    fun launchProtectedPicker(action: () -> Unit) {
        onLeaving()
        session.beginExternalFilePicker()
        runCatching(action).onFailure {
            session.endExternalFilePicker()
            controller.reportError(unableUpload)
        }
    }
    return DocumentUploadSources(
        camera = {
            session.pendingCameraUploadTags = tags()
            session.runtime.state.noteDraft = null
            onLeaving()
            onCameraOpened()
            session.navigation.openSafePage(SafePage.Camera)
        },
        media = {
            launchProtectedPicker {
                mediaPicker.launch(
                    androidx.activity.result.PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageAndVideo
                    )
                )
            }
        },
        document = {
            launchProtectedPicker { documentPicker.launch(SUPPORTED_UPLOAD_FILE_MIME_TYPES) }
        },
    )
}
