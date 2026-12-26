// Live pictures on the call screen: full screen video, group grid, self preview, and camera visibility.
package com.olive.app.ui.users.shared.messaging

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.VoipRemoteParticipant
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.VoipVideoFeed
import com.olive.app.data.messaging.VoipVideoView
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.isMotionEnabled
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Finds the name of someone in the current call from the chat the call belongs to.
 *
 * @param userId Person in the call room.
 * @param state Current call state, which knows the chat.
 * @param conversations Chats this person can open.
 */
internal fun callParticipantName(
    userId: String,
    state: VoipSessionState,
    conversations: List<ChatConversation>,
): String? {
    val conversationId = (state as? VoipSessionState.Active)?.call?.conversationId.orEmpty()
    return conversations.firstOrNull { it.id == conversationId }
        ?.participantUsernames?.get(userId)?.takeIf(String::isNotBlank)
}

/**
 * Reports when the full call screen is really in front of the person. It reports hidden when the call
 * is minimized, the app is paused, or Quick Exit removes the screen, so the camera can switch off.
 *
 * @param shown Whether the full call screen is part of the current page.
 * @param onVisible Receives the visibility after every change.
 */
@Composable
internal fun CallScreenVisibility(shown: Boolean, onVisible: (Boolean) -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val report by rememberUpdatedState(onVisible)
    DisposableEffect(shown, lifecycleOwner) {
        if (!shown) return@DisposableEffect onDispose {}
        // A resumed activity delivers ON_RESUME as soon as the observer is added.
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) report(true)
            if (event == Lifecycle.Event.ON_PAUSE) report(false)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            report(false)
        }
    }
}

/**
 * Draws one camera and frees its graphics memory as soon as it leaves the screen.
 *
 * @param feed Camera to draw. A different camera gets a new view.
 * @param description Spoken description of the picture.
 * @param modifier Modifier that sizes and clips the picture.
 * @param mirrored Whether to show it like a mirror, used for your own front camera.
 */
@Composable
internal fun CallVideo(
    feed: VoipVideoFeed,
    description: String,
    modifier: Modifier = Modifier,
    mirrored: Boolean = false,
) {
    key(feed) {
        AndroidView(
            factory = { context ->
                FrameLayout(context).apply {
                    feed.open(context)?.let { video ->
                        tag = video
                        addView(
                            video.view,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ),
                        )
                    }
                }
            },
            modifier = modifier.semantics { contentDescription = description },
            onRelease = { frame ->
                (frame.tag as? VoipVideoView)?.close()
                frame.tag = null
                frame.removeAllViews()
            },
            update = { frame -> (frame.tag as? VoipVideoView)?.setMirrored(mirrored) },
        )
    }
}

/**
 * Fills the call screen with the other people's cameras: one full screen, or a simple grid.
 *
 * @param participants Other people in the call.
 * @param name Resolves the name shown for each person.
 * @param modifier Modifier applied to the whole stage.
 */
@Composable
internal fun CallVideoStage(
    participants: List<VoipRemoteParticipant>,
    name: @Composable (String) -> String,
    modifier: Modifier = Modifier,
) {
    val only = participants.singleOrNull()
    if (only != null) {
        CallTile(only, name(only.userId), showName = false, modifier = modifier.fillMaxSize())
        return
    }
    val columns = when {
        participants.size <= 2 -> 1
        participants.size <= 8 -> 2
        else -> 3
    }
    val tileShape = RoundedCornerShape(22.dp)
    Column(modifier.fillMaxSize().padding(OliveSpace.sm), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        participants.chunked(columns).forEach { row ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                row.forEach { person ->
                    key(person.userId) {
                        CallTile(
                            person,
                            name(person.userId),
                            showName = true,
                            modifier = Modifier.weight(1f).clip(tileShape),
                        )
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Shows one person's camera, or their initials while it is off.
 *
 * @param person Person shown in this tile.
 * @param name Name used for the initials, caption, and spoken description.
 * @param showName Whether the name is written on the tile.
 * @param modifier Modifier that sizes the tile.
 */
@Composable
private fun CallTile(person: VoipRemoteParticipant, name: String, showName: Boolean, modifier: Modifier) {
    val tileShape = RoundedCornerShape(22.dp)
    Box(
        modifier.background(CallPalette.Surface)
            .then(if (showName) Modifier.border(1.dp, CallPalette.Hairline, tileShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val video = person.video
        if (video == null) OliveAvatar(name, size = 72.dp)
        else CallVideo(video, stringResource(R.string.call_video_from, name), Modifier.fillMaxSize())
        if (showName) Surface(
            color = CallPalette.Scrim,
            shape = OlivePill,
            border = BorderStroke(1.dp, CallPalette.Hairline),
            modifier = Modifier.align(Alignment.BottomStart).padding(OliveSpace.sm),
        ) {
            Text(
                name,
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            )
        }
    }
}

/**
 * Shows your own camera in a small rounded window that can be moved to any corner.
 *
 * @param feed This phone's camera.
 * @param mirrored Whether the front camera is in use.
 * @param modifier Area the preview may move in. Its top edge must start below Quick Exit, which sits in the top end corner.
 * @param small Whether to use a smaller window because the phone is on its side.
 */
@Composable
internal fun CallSelfPreview(
    feed: VoipVideoFeed,
    mirrored: Boolean,
    modifier: Modifier = Modifier,
    small: Boolean = false,
) {
    val shape = RoundedCornerShape(20.dp)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    DraggableInside(
        modifier = modifier,
        start = { area, child -> Offset(if (rtl) 0f else (area.width - child.width).toFloat(), 0f) },
        snapToCorner = true,
    ) { drag ->
        CallVideo(
            feed,
            stringResource(R.string.call_self_preview),
            drag.size(width = if (small) 72.dp else 104.dp, height = if (small) 100.dp else 148.dp).testTag("self_video_call").clip(shape)
                .border(1.5.dp, Color.White.copy(alpha = .24f), shape),
            mirrored = mirrored,
        )
    }
}

/**
 * Lets one item be dragged anywhere inside an area without leaving it.
 *
 * @param start First position for the measured area and item.
 * @param modifier Modifier for the area.
 * @param snapToCorner Whether the item glides to the nearest corner when it is let go.
 * @param content Item to move. It must apply the given modifier first.
 */
@Composable
internal fun DraggableInside(
    start: (area: IntSize, child: IntSize) -> Offset,
    modifier: Modifier = Modifier,
    snapToCorner: Boolean = false,
    content: @Composable (drag: Modifier) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val position = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var area by remember { mutableStateOf(IntSize.Zero) }
    var child by remember { mutableStateOf(IntSize.Zero) }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(area, child) {
        if (area == IntSize.Zero || child == IntSize.Zero) return@LaunchedEffect
        position.snapTo((if (placed) position.value else start(area, child)).coerceInside(area, child))
        placed = true
    }
    // Absolute placement keeps the item under the finger in right-to-left languages.
    Box(modifier.fillMaxSize().onSizeChanged { area = it }, contentAlignment = AbsoluteAlignment.TopLeft) {
        content(
            Modifier
                .absoluteOffset { IntOffset(position.value.x.roundToInt(), position.value.y.roundToInt()) }
                .onSizeChanged { child = it }
                .pointerInput(snapToCorner) {
                    detectDragGestures(
                        onDragEnd = {
                            if (snapToCorner) scope.launch {
                                val corner = nearestCorner(position.value, area, child)
                                if (isMotionEnabled(context)) position.animateTo(corner, spring())
                                else position.snapTo(corner)
                            }
                        },
                    ) { change, amount ->
                        change.consume()
                        scope.launch { position.snapTo((position.value + amount).coerceInside(area, child)) }
                    }
                }
        )
    }
}

/**
 * Finds the corner closest to an item's current position.
 *
 * @param position Current top left position.
 * @param area Size of the area it moves in.
 * @param child Size of the item.
 */
internal fun nearestCorner(position: Offset, area: IntSize, child: IntSize): Offset {
    val right = (area.width - child.width).coerceAtLeast(0).toFloat()
    val bottom = (area.height - child.height).coerceAtLeast(0).toFloat()
    return Offset(
        x = if (position.x > right / 2) right else 0f,
        y = if (position.y > bottom / 2) bottom else 0f,
    )
}

/**
 * Keeps a dragged item from leaving the area it moves in.
 *
 * @receiver Position to limit.
 */
private fun Offset.coerceInside(area: IntSize, child: IntSize): Offset = Offset(
    x = x.coerceIn(0f, (area.width - child.width).coerceAtLeast(0).toFloat()),
    y = y.coerceIn(0f, (area.height - child.height).coerceAtLeast(0).toFloat()),
)
