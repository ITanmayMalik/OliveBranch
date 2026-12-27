// Private camera modal for taking a profile picture without saving to documents, notes, or the phone gallery.
package com.olive.app.ui.users.shared.onboarding

import com.olive.app.ui.shared.failureText
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Rational
import android.view.Surface as AndroidSurface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import com.olive.app.R
import com.olive.app.ui.shared.CallControlBackground
import com.olive.app.ui.shared.CameraControlScrim
import com.olive.app.ui.shared.FloatingQuickExit
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveErrorContainer
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.Paper
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Bottom space that keeps profile camera controls above the floating Quick Exit button. */
private val ProfileCameraBottomGap = 88.dp

/** Size of the round Close and camera-flip buttons. */
private val ProfileCameraButtonSize = 56.dp

/**
 * Full-screen secure modal that captures one profile photo framed by the circle that is saved.
 * Temporary captures stay inside app cache and are deleted on cancel, retake, error, or dispose;
 * the caller owns deleting the file handed to [onCaptured].
 *
 * @param session Keeps the private session open while the system camera permission dialog is shown.
 * @param onCaptured Receives the temporary JPEG capture file to save into [com.olive.app.data.account.ProfilePhotoStore].
 * @param onDismiss Closes the camera modal without changing the profile photo.
 */
@Composable
internal fun ProfilePhotoCameraDialog(
    session: SessionViewModel,
    onCaptured: (File) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val quickExit = LocalQuickExit.current
    val camera = remember(appContext) { ProfilePhotoCapture(appContext) }
    val captureFolder = remember(appContext) {
        File(appContext.cacheDir, "profile-photo-capture").apply { mkdirs() }
    }
    var permissionGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var frontFacing by rememberSaveable { mutableStateOf(true) }
    var ready by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var capturedFile by remember { mutableStateOf<File?>(null) }
    var pendingFile by remember { mutableStateOf<File?>(null) }
    var handedOffFile by remember { mutableStateOf<File?>(null) }
    val preview = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // A texture stays inside the square it is given, so nothing shows that will not be saved.
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        session.endExternalFilePicker()
        permissionGranted = granted
    }

    /** Deletes any temporary capture that has not been handed off for saving. */
    fun discardTempFiles() {
        capturedFile?.takeIf { it != handedOffFile }?.delete()
        pendingFile?.takeIf { it != handedOffFile }?.delete()
        capturedFile = null
        pendingFile = null
        cameraError = null
    }

    LaunchedEffect(captureFolder) {
        withContext(Dispatchers.IO) {
            captureFolder.listFiles()?.forEach(File::delete)
        }
    }

    LaunchedEffect(permissionGranted, capturedFile, frontFacing) {
        if (!permissionGranted || capturedFile != null) return@LaunchedEffect
        ready = false
        cameraError = null
        val bound = try {
            camera.bind(lifecycleOwner, preview, frontFacing)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (bound) {
            ready = true
        } else {
            try {
                camera.bind(lifecycleOwner, preview, !frontFacing)
                frontFacing = !frontFacing
                ready = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                cameraError = appContext.failureText(R.string.ft_camera_start_failed, failure)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            camera.unbind()
            capturedFile?.takeIf { it != handedOffFile }?.delete()
            pendingFile?.takeIf { it != handedOffFile }?.delete()
            captureFolder.listFiles()?.forEach { file ->
                if (file != handedOffFile) file.delete()
            }
        }
    }

    Dialog(
        onDismissRequest = {
            discardTempFiles()
            onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            securePolicy = SecureFlagPolicy.SecureOn,
        ),
    ) {
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black)
                .testTag("profile_photo_camera_dialog"),
        ) {
            when {
                !permissionGranted -> ProfileCameraPermissionPrompt(
                    onRequest = {
                        session.beginExternalFilePicker()
                        runCatching {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }.onFailure {
                            session.endExternalFilePicker()
                        }
                    },
                    onCancel = {
                        discardTempFiles()
                        onDismiss()
                    },
                )

                capturedFile != null -> ProfileCameraReview(
                    file = capturedFile!!,
                    onRetake = { discardTempFiles() },
                    onUse = {
                        val file = capturedFile ?: return@ProfileCameraReview
                        handedOffFile = file
                        capturedFile = null
                        onCaptured(file)
                    },
                )

                else -> {
                    Box(Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(1f).clipToBounds()) {
                        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                        ProfileCameraCircleGuide(Modifier.fillMaxSize())
                    }
                    if (!ready && cameraError == null) {
                        Surface(Modifier.fillMaxSize(), color = Color.Black) {
                            LoadingSkeleton(
                                SkeletonLayout.Image,
                                Modifier.fillMaxWidth().padding(OliveSpace.lg),
                            )
                        }
                    }
                    ProfileCameraRoundButton(
                        Modifier.align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(start = OliveSpace.md, top = OliveSpace.sm),
                    ) {
                        OliveIconButton(
                            onClick = {
                                discardTempFiles()
                                onDismiss()
                            },
                            modifier = Modifier.fillMaxSize().testTag("profile_camera_close"),
                        ) {
                            Icon(
                                Icons.Outlined.Close,
                                stringResource(R.string.back),
                                Modifier.size(28.dp),
                                tint = Color.White,
                            )
                        }
                    }
                    cameraError?.let { message ->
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
                                Icon(
                                    Icons.Outlined.ErrorOutline,
                                    null,
                                    tint = OliveErrorContainer,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(message, color = Color.White, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                    Row(
                        Modifier.align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = OliveSpace.lg, end = OliveSpace.lg, bottom = ProfileCameraBottomGap),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        Spacer(Modifier.size(ProfileCameraButtonSize))
                        ProfileCameraShutter(
                            enabled = ready && !busy,
                            onClick = {
                                if (busy || !ready) return@ProfileCameraShutter
                                busy = true
                                cameraError = null
                                val file = File(captureFolder, "${UUID.randomUUID()}.jpg")
                                pendingFile = file
                                scope.launch {
                                    try {
                                        val saved = camera.capture(file)
                                        camera.unbind()
                                        ready = false
                                        pendingFile = null
                                        capturedFile = saved
                                    } catch (cancelled: CancellationException) {
                                        file.delete()
                                        pendingFile = null
                                        throw cancelled
                                    } catch (failure: Exception) {
                                        file.delete()
                                        pendingFile = null
                                        cameraError = appContext.failureText(R.string.ft_camera_photo_failed, failure)
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                        )
                        ProfileCameraRoundButton {
                            OliveIconButton(
                                onClick = { if (ready && !busy) frontFacing = !frontFacing },
                                enabled = ready && !busy,
                                modifier = Modifier.fillMaxSize().testTag("profile_camera_flip"),
                            ) {
                                Icon(
                                    Icons.Outlined.Cameraswitch,
                                    stringResource(R.string.camera_flip),
                                    Modifier.size(28.dp),
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }
            }
            if (quickExit != null) {
                FloatingQuickExit(
                    onClick = {
                        discardTempFiles()
                        camera.unbind()
                        onDismiss()
                        quickExit()
                    },
                    compact = true,
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = OliveSpace.lg, bottom = 12.dp),
                )
            }
        }
    }
}

/**
 * Camera for the profile picture. Preview and capture share one square view port, so the saved file
 * holds exactly the square on screen and the circle drawn inside it is the avatar.
 */
private class ProfilePhotoCapture(private val context: Context) {
    private var provider: ProcessCameraProvider? = null
    private var imageCapture: ImageCapture? = null
    private var mirrored = false

    /** Shows the chosen camera in [view] until the screen stops or [unbind] is called. */
    suspend fun bind(owner: LifecycleOwner, view: PreviewView, frontFacing: Boolean) {
        val cameras = ProcessCameraProvider.awaitInstance(context)
        val rotation = view.display?.rotation ?: AndroidSurface.ROTATION_0
        val preview = Preview.Builder().setTargetRotation(rotation).build()
            .also { it.surfaceProvider = view.surfaceProvider }
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setTargetRotation(rotation)
            .build()
        val group = UseCaseGroup.Builder()
            .setViewPort(ViewPort.Builder(Rational(1, 1), rotation).build())
            .addUseCase(preview)
            .addUseCase(capture)
            .build()
        cameras.unbindAll()
        provider = cameras
        cameras.bindToLifecycle(
            owner,
            if (frontFacing) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,
            group,
        )
        mirrored = frontFacing
        imageCapture = capture
    }

    /** Saves the square on screen to [file]; a front camera picture is mirrored like its preview. */
    suspend fun capture(file: File): File = suspendCancellableCoroutine { continuation ->
        val capture = imageCapture
        if (capture == null) {
            continuation.resumeWithException(IllegalStateException("Camera not ready"))
            return@suspendCancellableCoroutine
        }
        val options = ImageCapture.OutputFileOptions.Builder(file)
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = mirrored })
            .build()
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    // A picture that lands after the dialog is gone must not stay in the cache.
                    if (continuation.isActive) continuation.resume(file) else file.delete()
                }

                override fun onError(exception: ImageCaptureException) {
                    file.delete()
                    if (continuation.isActive) continuation.resumeWithException(exception)
                }
            },
        )
    }

    /** Stops the camera. */
    fun unbind() {
        provider?.unbindAll()
        imageCapture = null
    }
}

/** Dims the corners of the square preview and rings the circle that becomes the profile picture. */
@Composable
private fun ProfileCameraCircleGuide(modifier: Modifier = Modifier) {
    Canvas(modifier.testTag("profile_camera_circle")) {
        val circle = Rect(center, size.minDimension / 2f)
        val outside = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(Rect(Offset.Zero, size))
            addOval(circle)
        }
        drawPath(outside, Color.Black.copy(alpha = 0.65f))
        val ring = 3.dp.toPx()
        drawCircle(Color.White, radius = circle.width / 2f - ring / 2f, style = Stroke(ring))
    }
}

@Composable
private fun ProfileCameraPermissionPrompt(onRequest: () -> Unit, onCancel: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(48.dp), tint = Color.White)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.camera_permission_required),
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        OliveButton(onClick = onRequest, modifier = Modifier.testTag("profile_camera_grant_permission")) {
            Text(stringResource(R.string.grant_camera_permission))
        }
        Spacer(Modifier.height(OliveSpace.sm))
        OliveTextButton(onClick = onCancel, modifier = Modifier.testTag("profile_camera_cancel_permission")) {
            Text(stringResource(R.string.cancel), color = Color.White)
        }
    }
}

@Composable
private fun ProfileCameraReview(file: File, onRetake: () -> Unit, onUse: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = file,
            contentDescription = stringResource(R.string.captured_photo_review),
            contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(CircleShape)
                .border(3.dp, Color.White, CircleShape),
        )
        Row(
            Modifier.align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = OliveSpace.xl, end = OliveSpace.xl, bottom = ProfileCameraBottomGap),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveOutlinedButton(
                onClick = onRetake,
                modifier = Modifier.weight(1f).heightIn(min = OliveSpace.chapter + OliveSpace.sm).testTag("profile_camera_retake"),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = CallControlBackground.copy(alpha = 0.72f),
                    contentColor = Paper,
                ),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
            ) {
                Text(stringResource(R.string.take_again))
            }
            OliveButton(
                onClick = onUse,
                modifier = Modifier.weight(1f).heightIn(min = OliveSpace.chapter + OliveSpace.sm).testTag("profile_camera_use"),
            ) {
                Text(stringResource(R.string.list_account_use_photo))
            }
        }
    }
}

@Composable
private fun ProfileCameraRoundButton(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier.size(ProfileCameraButtonSize),
        color = CameraControlScrim,
        contentColor = Color.White,
        shape = CircleShape,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
        content = content,
    )
}

@Composable
private fun ProfileCameraShutter(enabled: Boolean, onClick: () -> Unit) {
    val description = stringResource(R.string.camera_take_photo)
    Box(
        Modifier.size(88.dp)
            .border(4.dp, Color.White.copy(alpha = if (enabled) 1f else .4f), CircleShape)
            .padding(8.dp),
    ) {
        OliveIconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.fillMaxSize()
                .testTag("profile_camera_shutter")
                .semantics { contentDescription = description },
        ) {
            Box(
                Modifier.size(68.dp)
                    .background(Paper.copy(alpha = if (enabled) 1f else .4f), CircleShape),
            )
        }
    }
}
