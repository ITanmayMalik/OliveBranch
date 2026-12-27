// All safe app roles, previews a capture before it is saved or retaken.
package com.olive.app.ui.users.shared.camera

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import android.widget.VideoView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*

/**
 * Gives a video's own surface the same capture protection as the app window. Call before it is attached.
 *
 * @param context Screen context whose activity window may block screenshots and recording.
 */
internal fun VideoView.followSecureWindow(context: Context) {
    val flags = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
        .filterIsInstance<Activity>().firstOrNull()?.window?.attributes?.flags ?: 0
    setSecure(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
}

/**
 * Previews the captured file before the user saves or retakes it.
 *
 * @param onRetake Called when retake is triggered.
 * @param onSave Called when changes are saved.
 * @param onQuickExit Leaves the private area at once. Null for roles without Quick Exit.
 */
@Composable
internal fun CameraReview(
    media: CapturedMedia,
    controllerLoading: Boolean,
    uploadError: String?,
    onRetake: () -> Unit,
    onQuickExit: (() -> Unit)? = null,
    onSave: (CapturedMedia) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        if (media.mimeType.startsWith("image/") || media.previewFile != null) AsyncImage(
            model = media.previewFile ?: media.file,
            contentDescription = stringResource(R.string.captured_photo_review),
            contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()
        )
        else AndroidView(factory = { context ->
            VideoView(context).apply {
                followSecureWindow(context)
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
                .padding(start = OliveSpace.xl, end = OliveSpace.xl, top = OliveSpace.xxl, bottom = OliveSpace.lg),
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
                                stringResource(if (result.success) R.string.camera_ocr_complete else R.string.fb_errchat_ocr),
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
                                    modifier = Modifier.padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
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
                            style = MaterialTheme.typography.bodyLarge,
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
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onRetake,
                    enabled = !controllerLoading,
                    modifier = Modifier.weight(1f).heightIn(min = OliveSpace.chapter + OliveSpace.sm).testTag("camera_retake"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = CallControlBackground.copy(alpha = 0.72f),
                        contentColor = Paper,
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                ) { Text(stringResource(R.string.take_again)) }
                Button(
                    onClick = { onSave(media) },
                    enabled = !controllerLoading,
                    modifier = Modifier.weight(1f).heightIn(min = OliveSpace.chapter + OliveSpace.sm).testTag("camera_save"),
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
                if (onQuickExit != null) CameraQuickExit(onQuickExit)
            }
        }
    }
}
