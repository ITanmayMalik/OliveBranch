// All safe app roles, captures photos, video, and OCR documents.
package com.olive.app.ui.users.shared.camera

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.Manifest
import android.content.pm.PackageManager
import android.view.ScaleGestureDetector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.safety.DocumentOcrMetadata
import com.olive.app.data.media.MediaKind
import com.olive.app.ocr.OcrResult
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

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
    // The camera places Quick Exit inside its own controls, so nothing is pushed up to make room for it.
    val quickExit = LocalQuickExit.current
    val controller = session.documents
    val uploadError = stringResource(R.string.ft_upload_failed)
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

    // Set when the screen closes, because the camera can finish writing a file after that.
    val closed = remember { AtomicBoolean(false) }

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
        if (closed.get()) {
            file.delete()
            previewFile?.delete()
            return
        }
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
            closed.set(true)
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
                session.navigation::back,
                quickExit,
            )

            captured != null -> CameraReview(
                captured!!,
                controllerLoading = controller.state.loading,
                uploadError = controller.state.error,
                onRetake = ::discardCapture,
                onQuickExit = quickExit,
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
                val haptics = LocalHapticFeedback.current
                val motion = remember(context) { isMotionEnabled(context) }
                var shots by remember { mutableIntStateOf(0) }
                var flips by remember { mutableIntStateOf(0) }
                val turn by animateFloatAsState(
                    flips * 180f, if (motion) tween(320) else snap(), label = "camera flip",
                )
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
                if (ready) Spacer(
                    Modifier.size(1.dp).align(Alignment.Center).testTag("camera_ready")
                )
                else if (cameraError == null) Surface(Modifier.fillMaxSize()) {
                    LoadingSkeleton(SkeletonLayout.Image, Modifier.fillMaxWidth().padding(16.dp))
                }
                DocumentGuide(mode == CameraMode.Document)
                CameraFlash(shots)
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
                            Icon(Icons.Outlined.Add, stringResource(R.string.a11y_zoom_in), Modifier.size(24.dp), tint = Color.White)
                        }
                        Text(
                            "%.1f×".format(zoomRatio),
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(vertical = OliveSpace.xs),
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
                // Only Close sits up here.
                CameraRoundButton(
                    Modifier.align(Alignment.TopStart).statusBarsPadding()
                        .padding(start = OliveSpace.md, top = OliveSpace.sm),
                ) {
                    IconButton(
                        onClick = session.navigation::back,
                        modifier = Modifier.fillMaxSize().testTag("camera_back"),
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            stringResource(R.string.back),
                            Modifier.size(28.dp),
                            tint = Color.White,
                        )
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
                            Text(it, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding()
                        .padding(start = OliveSpace.lg, end = OliveSpace.lg, bottom = OliveSpace.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    if (recording) RecordingBadge()
                    CameraModeSelector(
                        mode = mode,
                        enabled = !busy && !recording,
                        onModeSelected = { mode = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        CameraRoundButton {
                            IconButton(
                                onClick = {
                                    flips++
                                    viewModel.flip(lifecycleOwner, preview)
                                },
                                enabled = ready && !busy && !recording,
                                modifier = Modifier.fillMaxSize().testTag("camera_flip"),
                            ) {
                                Icon(
                                    Icons.Outlined.Cameraswitch,
                                    stringResource(R.string.camera_flip),
                                    Modifier.size(28.dp).graphicsLayer { rotationZ = turn },
                                    tint = Color.White,
                                )
                            }
                        }
                        CameraShutter(mode, recording, busy, ready, Modifier) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (mode != CameraMode.Video) shots++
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
                        // The empty place balances the flip button, so the shutter stays in the middle.
                        if (quickExit != null) CameraQuickExit(quickExit)
                        else Spacer(Modifier.size(CameraButtonSize))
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
            }
        }
    }
}

/**
 * Explains why camera access is needed and lets the user request it.
 *
 * @param request Action or callback executed for request.
 * @param back Action or callback executed for back.
 * @param quickExit Leaves the private area at once. Null for roles without Quick Exit.
 */
@Composable
private fun CameraPermissionPrompt(request: () -> Unit, back: () -> Unit, quickExit: (() -> Unit)?) {
    Box(Modifier.fillMaxSize()) {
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
        // The same corner as in the camera controls.
        if (quickExit != null) CameraQuickExit(
            quickExit,
            Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(OliveSpace.lg),
        )
    }
}
