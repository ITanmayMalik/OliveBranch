// All safe app roles, the camera mode switch, shutter, round buttons and document guide.
package com.olive.app.ui.users.shared.camera

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import com.olive.app.ui.shared.OliveIconButton as IconButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*

/** Length of every camera mode animation. */
private const val CAMERA_ANIMATION_MS = 220

/** Size of the round Close, flip and Quick Exit buttons. */
internal val CameraButtonSize = 56.dp

/** Dark round backing that keeps a white camera icon readable over any scene. */
@Composable
internal fun CameraRoundButton(
    modifier: Modifier = Modifier,
    color: Color = CameraControlScrim,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier.size(CameraButtonSize),
        color = color,
        contentColor = Color.White,
        shape = CircleShape,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
        content = content,
    )
}

/** Quick Exit sits in a row with the other camera buttons, in its own red so it is found at once. */
@Composable
internal fun CameraQuickExit(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.a11y_quick_exit)
    CameraRoundButton(modifier, QuickExitRed) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.fillMaxSize().walkthroughTarget("quick_exit").testTag("quick_exit")
                .semantics { contentDescription = label },
        ) {
            Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(28.dp), tint = Color.White)
        }
    }
}

/** Red dot and label shown while a video records. */
@Composable
internal fun RecordingBadge() {
    Surface(
        Modifier.testTag("camera_recording_active"),
        color = CameraControlScrim,
        shape = OlivePill,
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f)),
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(CallRed))
            Text(
                stringResource(R.string.camera_recording),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/**
 * Fades a page-shaped frame in over the preview while scanning documents.
 *
 * @param visible Whether document mode is selected.
 */
@Composable
internal fun BoxScope.DocumentGuide(visible: Boolean) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    AnimatedVisibility(
        visible,
        Modifier.matchParentSize().statusBarsPadding().navigationBarsPadding()
            .padding(start = 40.dp, end = 72.dp, top = 80.dp, bottom = 188.dp),
        enter = if (motion) fadeIn(tween(CAMERA_ANIMATION_MS)) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(CAMERA_ANIMATION_MS)) else ExitTransition.None,
    ) {
        Canvas(Modifier.fillMaxSize().testTag("camera_document_guide")) {
            val radius = 16.dp.toPx()
            drawRoundRect(
                Color.White.copy(alpha = .35f),
                cornerRadius = CornerRadius(radius),
                style = Stroke(1.dp.toPx()),
            )
            val arm = minOf(32.dp.toPx(), size.minDimension / 3f)
            val line = 4.dp.toPx()
            listOf(0f to 1f, size.width to -1f).forEach { (x, dx) ->
                listOf(0f to 1f, size.height to -1f).forEach { (y, dy) ->
                    drawLine(Color.White, Offset(x, y), Offset(x + dx * arm, y), line, StrokeCap.Round)
                    drawLine(Color.White, Offset(x, y), Offset(x, y + dy * arm), line, StrokeCap.Round)
                }
            }
        }
    }
}

/** A quick white blink over the preview each time a picture is taken. It takes no touches. */
@Composable
internal fun BoxScope.CameraFlash(shots: Int) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val light = remember { Animatable(0f) }
    LaunchedEffect(shots) {
        if (shots == 0 || !motion) return@LaunchedEffect
        light.snapTo(.7f)
        light.animateTo(0f, tween(300))
    }
    Box(Modifier.matchParentSize().graphicsLayer { alpha = light.value }.background(Color.White))
}

/**
 * Photo, Video and Document in three equal segments with a soft green pill that slides to the selection.
 * A sideways swipe moves to the neighbouring mode.
 *
 * @param enabled Whether this feature or control is currently enabled.
 * @param onModeSelected Called when mode selected is triggered.
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
internal fun CameraModeSelector(
    mode: CameraMode,
    enabled: Boolean,
    onModeSelected: (CameraMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val position by animateFloatAsState(
        mode.ordinal.toFloat(),
        if (motion) spring(dampingRatio = .8f, stiffness = 500f) else snap(),
        label = "camera mode",
    )
    val pill = OliveTint.Olive.darkSolid
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentMode by rememberUpdatedState(mode)
    val select by rememberUpdatedState(onModeSelected)
    Surface(
        modifier,
        color = CameraControlScrim,
        contentColor = Paper,
        shape = OlivePill,
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .pointerInput(enabled, rtl) {
                    if (!enabled) return@pointerInput
                    var dragged = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = 0f },
                        onDragEnd = {
                            if (kotlin.math.abs(dragged) >= 32.dp.toPx()) {
                                // Swiping towards the start reveals the next mode, as in the phone's camera.
                                val step = if ((dragged < 0f) != rtl) 1 else -1
                                CameraMode.entries.getOrNull(currentMode.ordinal + step)?.let(select)
                            }
                        },
                    ) { change, amount ->
                        change.consume()
                        dragged += amount
                    }
                }
                .padding(4.dp)
                .height(IntrinsicSize.Min)
                .drawBehind {
                    val width = size.width / CameraMode.entries.size
                    val x = if (layoutDirection == LayoutDirection.Ltr) position * width
                    else size.width - (position + 1f) * width
                    drawRoundRect(
                        pill,
                        topLeft = Offset(x, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                }
                .selectableGroup(),
        ) {
            CameraMode.entries.forEach { option ->
                CameraModeButton(
                    mode = option,
                    selected = mode == option,
                    enabled = enabled,
                    onClick = { onModeSelected(option) },
                )
            }
        }
    }
}

/**
 * One capture mode. The sliding pill behind it marks the selection.
 *
 * @receiver The row layout scope that contains the control.
 * @param enabled Whether this feature or control is currently enabled.
 * @param onClick Callback invoked when the control is activated.
 */
@Composable
private fun RowScope.CameraModeButton(
    mode: CameraMode,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // Large text needs the whole segment for the word, so the icon steps aside.
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val contentColor by animateColorAsState(
        if (selected) OliveLight.Ink else Color.White.copy(alpha = if (enabled) 1f else .6f),
        if (motion) tween(CAMERA_ANIMATION_MS) else snap(),
        label = "camera mode label",
    )
    Box(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
            .clip(OlivePill)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .testTag("camera_mode_${mode.name.lowercase(java.util.Locale.ROOT)}")
            .padding(horizontal = if (largeText) 4.dp else OliveSpace.sm, vertical = OliveSpace.sm),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
        ) {
            if (!largeText) Icon(
                when (mode) {
                    CameraMode.Photo -> Icons.Outlined.PhotoCamera
                    CameraMode.Video -> Icons.Outlined.Videocam
                    CameraMode.Document -> Icons.Outlined.DocumentScanner
                },
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Text(
                stringResource(
                    when (mode) {
                        CameraMode.Photo -> R.string.camera_photo
                        CameraMode.Video -> R.string.camera_video
                        CameraMode.Document -> R.string.camera_document
                    }
                ),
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
 * Draws the shutter as a ringed round button whose centre morphs between modes: a white disc for photos,
 * a red disc for video, a red square to stop, and a page for documents.
 *
 * @param modifier Compose modifier applied to the root layout.
 * @param onClick Callback invoked when the control is activated.
 */
@Composable
internal fun CameraShutter(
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
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val document = mode == CameraMode.Document && !recording
    val width by animateDpAsState(
        when {
            recording -> 32.dp
            document -> 48.dp
            else -> 68.dp
        },
        if (motion) tween(CAMERA_ANIMATION_MS) else snap(),
        label = "shutter width",
    )
    val height by animateDpAsState(
        when {
            recording -> 32.dp
            document -> 60.dp
            else -> 68.dp
        },
        if (motion) tween(CAMERA_ANIMATION_MS) else snap(),
        label = "shutter height",
    )
    val corner by animateDpAsState(
        when {
            recording -> 8.dp
            document -> 10.dp
            else -> 34.dp
        },
        if (motion) tween(CAMERA_ANIMATION_MS) else snap(),
        label = "shutter corner",
    )
    val color by animateColorAsState(
        if (recording || mode == CameraMode.Video) CallRed else Paper,
        if (motion) tween(CAMERA_ANIMATION_MS) else snap(),
        label = "shutter colour",
    )
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val squeeze by animateFloatAsState(
        if (pressed) .84f else 1f,
        if (motion) spring(dampingRatio = .5f, stiffness = 700f) else snap(),
        label = "shutter press",
    )
    Box(
        modifier.size(88.dp).border(4.dp, Color.White.copy(alpha = if (enabled) 1f else .4f), CircleShape).padding(8.dp),
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            interactionSource = source,
            modifier = Modifier.fillMaxSize().testTag("camera_shutter")
                .semantics { contentDescription = description },
        ) {
            Box(
                Modifier.graphicsLayer { scaleX = squeeze; scaleY = squeeze }.size(width, height)
                    .background(color.copy(alpha = if (enabled) 1f else .4f), RoundedCornerShape(corner)),
                contentAlignment = Alignment.Center,
            ) {
                if (document) Icon(
                    Icons.Outlined.Description,
                    contentDescription = null,
                    tint = Color.Black,
                    modifier = Modifier.size(32.dp),
                )
            }
        }
    }
}
