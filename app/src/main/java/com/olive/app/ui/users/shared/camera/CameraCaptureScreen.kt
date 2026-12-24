// All safe app roles, captures photos, video, and OCR documents.
package com.olive.app.ui.users.shared.camera

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledIconButton as FilledIconButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.Manifest
import android.content.pm.PackageManager
import android.view.ScaleGestureDetector
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.safety.DocumentOcrMetadata
import com.olive.app.data.media.MediaKind
import com.olive.app.ocr.OcrResult
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import java.io.File
import java.util.UUID

internal enum class CameraMode { Photo, Video, Document }
internal data class CapturedMedia(
    val file: File,
    val mimeType: String,
    val name: String,
    val kind: MediaKind,
    val ocrResult: OcrResult? = null,
    val previewFile: File? = null,
)

/**
 * Marks a document scan for review when OCR confidence is below 75 percent.
 *
 * @param result OCR result to check for low confidence.
 * @return True when is low OCR confidence.
 */
internal fun isLowOcrConfidence(result: OcrResult) =
    !result.success || !result.confidence.isFinite() || result.confidence !in .75f..1f

/**
 * Embedded camera whose temporary media stays inside the app cache until it reaches safe storage.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun CameraScreen(session: SessionViewModel, viewModel: CameraViewModel = viewModel()) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uid = session.coverAccountId ?: return
    val controller = session.documents
    val uploadError = stringResource(R.string.documents_upload_failed)
    var permissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val audioGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var mode by rememberSaveable { mutableStateOf(CameraMode.Photo) }
    var captured by remember { mutableStateOf<CapturedMedia?>(null) }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    val busy by viewModel.busy.collectAsState()
    val recording by viewModel.recording.collectAsState()
    val ready by viewModel.ready.collectAsState()
    val cameraError by viewModel.error.collectAsState()
    val zoomRatio by viewModel.zoomRatio.collectAsState()
    val preview =
        remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val pinchDetector = remember(viewModel) {
        ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            /**
             * Handles the scale event.
             *
             * @return True when on scale.
             */
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                viewModel.zoomBy(detector.scaleFactor)
                return true
            }
        })
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            session.endExternalFilePicker()
            permissionGranted = it
        }
    val captureFolder = remember { File(context.cacheDir, "captured-media").apply { mkdirs() } }

    /**
     * Stores the new camera result so the preview can show it.
     */
    fun newCapture(extension: String) = File(captureFolder, "${UUID.randomUUID()}.$extension")
    /**
     * Accepts the captured photo, video, or document and returns its file.
     *
     * @param file Captured photo, video, or document file to accept.
     * @param name Display name stored with the media item.
     */
    fun accept(
        file: File,
        mime: String,
        name: String,
        kind: MediaKind,
        ocrResult: OcrResult? = null,
        previewFile: File? = null,
    ) {
        pendingFile = null
        viewModel.leaveCamera()
        captured =
            CapturedMedia(file, mime, name, kind, ocrResult, previewFile)
    }

    /**
     * Deletes the temporary capture when the user retakes or cancels it.
     */
    fun discardCapture() {
        captured?.file?.delete()
        captured?.previewFile?.takeIf { it != captured?.file }?.delete()
        pendingFile?.delete()
        captured = null
        pendingFile =
            null
        viewModel.clearError()
    }

    LaunchedEffect(Unit) {
        captureFolder.listFiles()?.forEach(File::delete)
        controller.prepare(uid)
    }
    LaunchedEffect(permissionGranted, captured) {
        if (permissionGranted && captured == null) viewModel.bind(lifecycleOwner, preview)
    }
    // Clear the preview when the user discards the latest capture.
    DisposableEffect(Unit) {
        onDispose {
            session.pendingCameraUploadTags = emptySet()
            viewModel.leaveCamera()
            captured?.file?.delete()
            captured?.previewFile?.takeIf { it != captured?.file }?.delete()
            pendingFile?.delete()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).testTag("camera_screen")) {
        // Returns to the camera or closes it based on how capture was opened.
        when {
            !permissionGranted -> CameraPermissionPrompt(
                {
                    session.beginExternalFilePicker()
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                },
                session.navigation::back
            )

            captured != null -> CameraReview(
                captured!!,
                controllerLoading = controller.state.loading,
                uploadError = controller.state.error,
                onRetake = ::discardCapture,
                onSave = { media ->
                    val ocr = media.ocrResult?.let {
                        DocumentOcrMetadata(
                            it.extractedText,
                            it.confidence,
                            it.success
                        )
                    }
                    controller.uploadCaptured(
                        media.file,
                        media.name,
                        media.mimeType,
                        AccountIdentity(uid, session.coverUsername),
                        uploadError,
                        media.kind,
                        ocr,
                        session.pendingCameraUploadTags,
                        onQueued = { jobId ->
                            session.runtime.state.noteDraft = session.runtime.state.noteDraft?.copy(cameraUpload = jobId)
                        },
                    ) {
                        session.pendingCameraUploadTags = emptySet()
                        media.previewFile?.takeIf { it != media.file }?.delete()
                        captured = null
                        session.navigation.back()
                    }
                })

            else -> {
                AndroidView(
                    factory = {
                        preview.apply {
                            //TODO, add accessibility functionality to this event.
                            //currently there is no way for a user on talkback to navigate this event
                            // and no way for them to zoom in or out.
                            setOnTouchListener { _, event ->
                                pinchDetector.onTouchEvent(event)
                                true
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                CameraModeSelector(
                    mode = mode,
                    enabled = !busy && !recording,
                    onModeSelected = { mode = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = OliveSpace.lg, end = OliveSpace.lg, bottom = 148.dp),
                )
                Surface(
                    modifier = Modifier.align(Alignment.CenterEnd).padding(end = OliveSpace.md),
                    color = CameraControlScrim,
                    contentColor = Color.White,
                    shape = OlivePill,
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
                ) {
                    Column(
                        Modifier.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        IconButton(
                            onClick = viewModel::zoomIn,
                            enabled = ready && (!busy || recording),
                            modifier = Modifier.size(48.dp).testTag("camera_zoom_in"),
                        ) {
                            Icon(Icons.Outlined.Add, stringResource(R.string.a11y_zoom_in), tint = Color.White)
                        }
                        Text(
                            "%.1f×".format(zoomRatio),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                        IconButton(
                            onClick = viewModel::zoomOut,
                            enabled = ready && (!busy || recording) && zoomRatio > 1.01f,
                            modifier = Modifier.size(48.dp).testTag("camera_zoom_out"),
                        ) {
                            Icon(Icons.Outlined.Remove, stringResource(R.string.a11y_zoom_out), tint = Color.White)
                        }
                    }
                }
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .statusBarsPadding().padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        color = CameraControlScrim,
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
                    ) {
                        IconButton(
                            onClick = session.navigation::back,
                            modifier = Modifier.size(48.dp).testTag("camera_back"),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                stringResource(R.string.back),
                                tint = Color.White,
                            )
                        }
                    }
                    Surface(
                        color = CameraControlScrim,
                        shape = OlivePill,
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.14f)),
                    ) {
                        Row(
                            Modifier.padding(horizontal = OliveSpace.md, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                when (mode) {
                                    CameraMode.Photo -> Icons.Outlined.PhotoCamera
                                    CameraMode.Video -> Icons.Outlined.Videocam
                                    CameraMode.Document -> Icons.Outlined.DocumentScanner
                                },
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                stringResource(
                                    when (mode) {
                                        CameraMode.Photo -> R.string.camera_photo
                                        CameraMode.Video -> R.string.camera_video
                                        CameraMode.Document -> R.string.camera_document
                                    }
                                ),
                                color = Color.White,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    Surface(
                        color = CameraControlScrim,
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
                    ) {
                        IconButton(
                            onClick = { viewModel.flip(lifecycleOwner, preview) },
                            enabled = ready && !busy && !recording,
                            modifier = Modifier.size(48.dp).testTag("camera_flip"),
                        ) {
                            Icon(
                                Icons.Outlined.Cameraswitch,
                                stringResource(R.string.camera_flip),
                                tint = Color.White,
                            )
                        }
                    }
                }
                cameraError?.let {
                    Surface(
                        Modifier.align(Alignment.Center).padding(OliveSpace.xxl),
                        color = CameraControlScrim,
                        shape = MaterialTheme.shapes.large,
                        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
                    ) {
                        Row(
                            Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        ) {
                            Icon(Icons.Outlined.ErrorOutline, null, tint = OliveErrorContainer, modifier = Modifier.size(20.dp))
                            Text(it, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                if (ready) Spacer(
                    Modifier.size(1.dp).align(Alignment.Center).testTag("camera_ready")
                )
                else if (cameraError == null) Surface(Modifier.fillMaxSize()) {
                    LoadingSkeleton(SkeletonLayout.Image, Modifier.fillMaxWidth().padding(16.dp))
                }
                CameraShutter(
                    mode,
                    recording,
                    busy,
                    ready,
                    Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                        .padding(bottom = 52.dp)
                ) {
                    // Returns to the camera or closes it based on how capture was opened.
                    when {
                        mode == CameraMode.Photo -> {
                            val file = newCapture("jpg")
                            val savedName = builtInCameraFileName(BuiltInCameraFile.IMAGE)
                            pendingFile = file
                            viewModel.capturePhoto(file) {
                                accept(
                                    it,
                                    "image/jpeg",
                                    savedName,
                                    MediaKind.IMAGE,
                                )
                            }
                        }

                        mode == CameraMode.Document -> {
                            val file = newCapture("jpg")
                            val savedName = builtInCameraFileName(BuiltInCameraFile.DOCUMENT)
                            pendingFile = file
                            viewModel.captureDocument(file) { capturedFile, previewFile, result ->
                                accept(
                                    capturedFile,
                                    "application/pdf",
                                    savedName,
                                    MediaKind.DOCUMENT,
                                    result,
                                    previewFile,
                                )
                            }
                        }

                        recording -> viewModel.stopVideo()
                        else -> {
                            val file = newCapture("mp4")
                            val savedName = builtInCameraFileName(BuiltInCameraFile.VIDEO)
                            pendingFile = file
                            viewModel.startVideo(file, audioGranted) {
                                accept(
                                    it,
                                    "video/mp4",
                                    savedName,
                                    MediaKind.VIDEO,
                                )
                            }
                        }
                    }
                }
                if (busy && mode == CameraMode.Document) Surface(
                    Modifier.align(Alignment.Center).testTag("camera_ocr_processing"),
                    color = CameraControlScrim,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = OliveSpace.xl, vertical = OliveSpace.lg),
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(
                            Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                            color = Color.White,
                        )
                        Text(
                            stringResource(R.string.camera_scanning_document),
                            color = Color.White,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                if (recording) Surface(
                    Modifier.align(Alignment.BottomCenter)
                        .navigationBarsPadding().padding(bottom = 216.dp)
                        .testTag("camera_recording_active"),
                    color = CameraControlScrim,
                    shape = OlivePill,
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = OliveSpace.md, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(CallRed))
                        Text(
                            stringResource(R.string.camera_recording),
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Keeps the three capture modes equal in size so their labels do not collide on smaller phones.
 *
 * @param enabled Whether this feature or control is currently enabled.
 * @param onModeSelected Called when mode selected is triggered.
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
private fun CameraModeSelector(
    mode: CameraMode,
    enabled: Boolean,
    onModeSelected: (CameraMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier,
        color = CameraControlScrim,
        contentColor = Paper,
        shape = OlivePill,
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CameraModeButton(
                label = stringResource(R.string.camera_photo),
                icon = Icons.Outlined.PhotoCamera,
                selected = mode == CameraMode.Photo,
                enabled = enabled,
                tag = "camera_mode_photo",
                onClick = { onModeSelected(CameraMode.Photo) },
            )
            CameraModeButton(
                label = stringResource(R.string.camera_video),
                icon = Icons.Outlined.Videocam,
                selected = mode == CameraMode.Video,
                enabled = enabled,
                tag = "camera_mode_video",
                onClick = { onModeSelected(CameraMode.Video) },
            )
            CameraModeButton(
                label = stringResource(R.string.camera_document),
                icon = Icons.Outlined.DocumentScanner,
                selected = mode == CameraMode.Document,
                enabled = enabled,
                tag = "camera_mode_document",
                onClick = { onModeSelected(CameraMode.Document) },
            )
        }
    }
}

/**
 * Shows one camera mode as a quiet text segment, filled only when selected.
 *
 * @receiver The row layout scope that contains the control.
 * @param label Accessible label or display caption.
 * @param icon Leading icon identifying the capture mode.
 * @param enabled Whether this feature or control is currently enabled.
 * @param onClick Callback invoked when the control is activated.
 */
@Composable
private fun RowScope.CameraModeButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    // Large text needs the whole segment for the word, so the icon steps aside.
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val contentColor = if (selected) OliveLight.Ink else Color.White.copy(alpha = if (enabled) 1f else .6f)
    Box(
        Modifier.weight(1f).heightIn(min = 48.dp)
            .clip(OlivePill)
            .background(if (selected) OliveLight.PaleOlive else Color.Transparent)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = if (largeText) 4.dp else OliveSpace.sm, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            if (!largeText) Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Text(
                label,
                color = contentColor,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Explains why camera access is needed and lets the user request it.
 *
 * @param request Action or callback executed for request.
 * @param back Action or callback executed for back.
 */
@Composable
private fun CameraPermissionPrompt(request: () -> Unit, back: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.camera_permission_required),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = request) { Text(stringResource(R.string.grant_camera_permission)) }
        TextButton(onClick = back) { Text(stringResource(R.string.cancel), color = Color.White) }
    }
}

/**
 * Draws the shutter as a ringed round button and gives TalkBack its action label.
 *
 * @param modifier Compose modifier applied to the root layout.
 * @param onClick Callback invoked when the control is activated.
 */
@Composable
private fun CameraShutter(
    mode: CameraMode,
    recording: Boolean,
    busy: Boolean,
    ready: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val enabled = ready && (!busy || recording)
    val description = stringResource(
        when {
            recording -> R.string.camera_stop_recording
            mode == CameraMode.Photo -> R.string.camera_take_photo
            mode == CameraMode.Document -> R.string.camera_scan_document
            else -> R.string.camera_start_recording
        }
    )
    Box(
        modifier.size(84.dp).border(4.dp, Color.White.copy(alpha = if (enabled) 1f else .4f), CircleShape).padding(8.dp),
    ) {
        FilledIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxSize().testTag("camera_shutter")
                .semantics { contentDescription = description },
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = when {
                    recording -> Color.Transparent
                    mode == CameraMode.Video -> CallRed
                    else -> Paper
                }
            )
        ) {
            // A red square means stop, like the phone's own camera.
            if (recording) Box(Modifier.size(32.dp).background(CallRed, RoundedCornerShape(8.dp)))
            else if (mode == CameraMode.Document) Icon(
                Icons.Outlined.Description,
                contentDescription = null,
                tint = Color.Black,
                modifier = Modifier.size(32.dp),
            )
        }
    }
}

/**
 * Previews the captured file before the user saves or retakes it.
 *
 * @param onRetake Called when retake is triggered.
 * @param onSave Called when changes are saved.
 */
@Composable
internal fun CameraReview(
    media: CapturedMedia,
    controllerLoading: Boolean,
    uploadError: String?,
    onRetake: () -> Unit,
    onSave: (CapturedMedia) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        if (media.mimeType.startsWith("image/") || media.previewFile != null) AsyncImage(
            model = media.previewFile ?: media.file,
            contentDescription = stringResource(R.string.captured_photo_review),
            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
        )
        else AndroidView(factory = { context ->
            VideoView(context).apply {
                setVideoPath(media.file.absolutePath)
                setOnPreparedListener { player ->
                    player.isLooping = true
                    start()
                }
            }
        }, modifier = Modifier.fillMaxSize(), onRelease = { it.stopPlayback() })
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(Color.Transparent, CallBackground.copy(alpha = 0.86f), CallBackground),
                    ),
                )
                .navigationBarsPadding()
                .padding(start = OliveSpace.xl, end = OliveSpace.xl, top = OliveSpace.xxl, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            media.ocrResult?.let { result ->
                val lowConfidence = isLowOcrConfidence(result)
                Surface(
                    Modifier.fillMaxWidth().heightIn(max = 220.dp).testTag("camera_ocr_result"),
                    color = CameraControlScrim,
                    shape = MaterialTheme.shapes.large,
                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.18f)),
                ) {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()).padding(OliveSpace.lg),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        ) {
                            Icon(
                                if (result.success) Icons.Outlined.DocumentScanner else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = if (result.success && !lowConfidence) OliveLight.SageGreen else OliveErrorContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                stringResource(if (result.success) R.string.camera_ocr_complete else R.string.camera_ocr_failed),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                color = Color.White.copy(alpha = 0.14f),
                                shape = OlivePill,
                            ) {
                                Text(
                                    stringResource(
                                        R.string.camera_ocr_confidence,
                                        (result.confidence * 100).toInt(),
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = OliveSpace.sm, vertical = 2.dp),
                                )
                            }
                        }
                        if (lowConfidence) Surface(
                            color = CallRed.copy(alpha = 0.24f),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.camera_ocr_low_confidence),
                                style = MaterialTheme.typography.bodySmall,
                                color = OliveErrorContainer,
                                modifier = Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm)
                                    .testTag("camera_ocr_low_confidence"),
                            )
                        }
                        if (result.extractedText.isNotBlank()) {
                            HorizontalDivider(thickness = 0.5.dp, color = Color.White.copy(alpha = 0.16f))
                        }
                        Text(
                            result.extractedText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            modifier = Modifier.testTag("camera_ocr_text"),
                        )
                    }
                }
            }
            if (controllerLoading) Row(
                Modifier.align(Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Text(
                    stringResource(R.string.camera_saving),
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.testTag("camera_saving"),
                )
            }
            uploadError?.let {
                AccessibleMessage(
                    it,
                    color = OliveErrorContainer,
                    modifier = Modifier.fillMaxWidth()
                        .background(CameraControlScrim, MaterialTheme.shapes.medium)
                        .border(0.5.dp, OliveErrorContainer.copy(alpha = 0.35f), MaterialTheme.shapes.medium)
                        .padding(OliveSpace.md)
                        .testTag("camera_upload_error"),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                OutlinedButton(
                    onClick = onRetake,
                    enabled = !controllerLoading,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("camera_retake"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = CallControlBackground.copy(alpha = 0.72f),
                        contentColor = Paper,
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                ) { Text(stringResource(R.string.take_again)) }
                Button(
                    onClick = { onSave(media) },
                    enabled = !controllerLoading,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("camera_save"),
                ) {
                    if (controllerLoading) CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Paper,
                    )
                    else Text(
                        stringResource(
                            if (media.ocrResult?.let(::isLowOcrConfidence) == true)
                                R.string.camera_save_anyway else R.string.camera_save,
                        ),
                    )
                }
            }
        }
    }
}
