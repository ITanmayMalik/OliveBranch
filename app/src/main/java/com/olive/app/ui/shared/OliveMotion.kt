// Shared motion: how pages, sheets and cards arrive and leave. Everything is instant when the phone has animations off.
package com.olive.app.ui.shared

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Starts quickly and settles slowly, so things arrive smoothly instead of stopping dead. */
internal val OliveArrive = CubicBezierEasing(.05f, .7f, .1f, 1f)

/** Leaves at a steady, slightly rising pace. */
internal val OliveLeave = CubicBezierEasing(.3f, 0f, .8f, .15f)

/**
 * Page change: the new page slides in while the old one drifts away. Going back runs the other way.
 *
 * @param direction 1 when the new page comes from the right, -1 when it comes from the left.
 */
internal fun olivePageMove(direction: Int): ContentTransform =
    (slideInHorizontally(tween(340, easing = OliveArrive)) { direction * it / 5 } + fadeIn(tween(220)))
        .togetherWith(slideOutHorizontally(tween(260, easing = OliveArrive)) { -direction * it / 10 } + fadeOut(tween(130)))

internal val OliveNoMove: ContentTransform get() = EnterTransition.None togetherWith ExitTransition.None

/**
 * Lets a card rise into place the first time its page opens.
 *
 * @param order Position on the page. Later cards follow a moment after the ones above.
 */
@Composable
internal fun Modifier.oliveAppear(order: Int): Modifier {
    val context = LocalContext.current
    var shown by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (shown || !isMotionEnabled(context)) 1f else 0f) }
    LaunchedEffect(Unit) {
        shown = true
        if (progress.value == 1f) return@LaunchedEffect
        delay(order * 45L)
        progress.animateTo(1f, tween(420, easing = OliveArrive))
    }
    return graphicsLayer {
        val left = 1f - progress.value
        alpha = progress.value
        translationY = 28.dp.toPx() * left
        scaleX = 1f - .03f * left
        scaleY = scaleX
    }
}

/** Whether movement is allowed on this phone. */
@Composable
internal fun rememberOliveMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) { isMotionEnabled(context) }
}

/**
 * Eases a value in again whenever it changes, so new numbers and labels do not just snap. It never moves the first value.
 */
@Composable
internal fun Modifier.oliveFreshen(value: Any?): Modifier {
    val motion = rememberOliveMotion()
    val progress = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (seen == value) return@LaunchedEffect
        seen = value
        if (!motion) return@LaunchedEffect
        progress.snapTo(0f)
        progress.animateTo(1f, tween(260, easing = OliveArrive))
    }
    return graphicsLayer {
        alpha = .25f + .75f * progress.value
        translationY = 6.dp.toPx() * (1f - progress.value)
    }
}

/** Gives a badge one small bounce whenever its [value] changes. */
@Composable
internal fun Modifier.oliveBump(value: Any?): Modifier {
    val motion = rememberOliveMotion()
    val grow = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (seen == value) return@LaunchedEffect
        seen = value
        if (!motion) return@LaunchedEffect
        grow.snapTo(.82f)
        grow.animateTo(1f, spring(dampingRatio = .5f, stiffness = 500f))
    }
    return graphicsLayer {
        scaleX = grow.value
        scaleY = grow.value
    }
}

/** Springs a decorative picture into place the first time it is shown. */
@Composable
internal fun Modifier.olivePopIn(): Modifier {
    val motion = rememberOliveMotion()
    var shown by rememberSaveable { mutableStateOf(false) }
    val grow = remember { Animatable(if (shown || !motion) 1f else .72f) }
    LaunchedEffect(Unit) {
        shown = true
        grow.animateTo(1f, spring(dampingRatio = .58f, stiffness = 320f))
    }
    return graphicsLayer {
        scaleX = grow.value
        scaleY = grow.value
    }
}

/** Eases a short message in from just above. It starts faintly visible, so TalkBack still announces it at once. */
@Composable
internal fun Modifier.oliveEaseIn(): Modifier {
    val motion = rememberOliveMotion()
    var shown by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (shown || !motion) 1f else 0f) }
    LaunchedEffect(Unit) {
        shown = true
        progress.animateTo(1f, tween(240, easing = OliveArrive))
    }
    return graphicsLayer {
        alpha = .15f + .85f * progress.value
        translationY = -5.dp.toPx() * (1f - progress.value)
    }
}

/**
 * Opens a message's actions on press and hold. A tap, a scroll or a swipe passes through, so cards keep their own tap.
 *
 * @param label What TalkBack says the hold does.
 */
@Composable
internal fun Modifier.oliveHold(label: String, onHold: () -> Unit): Modifier {
    val hold by rememberUpdatedState(onHold)
    val haptics = LocalHapticFeedback.current
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val held = try {
                withTimeout(viewConfiguration.longPressTimeoutMillis) {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        val moved = change == null || (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                        if (moved || change.changedToUp()) break
                    }
                    false
                }
            } catch (_: PointerEventTimeoutCancellationException) {
                true
            }
            if (held) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                hold()
                // The rest of this touch belongs to the hold, so letting go never also opens the card.
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }.semantics { onLongClick(label) { hold(); true } }
}

/** Open and close state of an [OliveSlideSheet]. */
@Stable
internal class OliveSlideSheetState(private val scope: CoroutineScope, private val motion: Boolean, private val onClosed: () -> Unit) {
    /** 0 is off the bottom of the screen, 1 is fully open. */
    internal val open = Animatable(if (motion) 0f else 1f)
    internal var height by mutableIntStateOf(0)
    private var closing = false

    internal suspend fun show() {
        if (open.value < 1f) open.animateTo(1f, tween(420, easing = OliveArrive))
    }

    /** Slides the sheet away, then reports that it closed. */
    fun close() {
        if (closing) return
        closing = true
        if (!motion) return onClosed()
        scope.launch {
            try {
                // A sheet that is already half dragged away has less far to go.
                open.animateTo(0f, tween((240 * open.value).toInt().coerceAtLeast(120), easing = OliveLeave))
            } finally {
                onClosed()
            }
        }
    }

    internal fun drag(pixels: Float) {
        if (height > 0 && !closing) scope.launch { open.snapTo((open.value - pixels / height).coerceIn(0f, 1f)) }
    }

    internal fun release(velocity: Float) {
        if (velocity > 1400f || open.value < .7f) close()
        else if (!closing) scope.launch { open.animateTo(1f, spring(dampingRatio = 1f, stiffness = 500f)) }
    }
}

@Composable
internal fun rememberOliveSlideSheet(onClosed: () -> Unit): OliveSlideSheetState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val closed by rememberUpdatedState(onClosed)
    return remember { OliveSlideSheetState(scope, isMotionEnabled(context)) { closed() } }
}

/**
 * Sheet inside the page's own window: it slides up, follows a downward drag, and slides away when closed.
 *
 * @param title Read by TalkBack when the sheet opens.
 * @param quickExit Leaves the private area. It stays still at the bottom end while the sheet moves, or null to hide it.
 */
@Composable
internal fun OliveSlideSheet(
    state: OliveSlideSheetState,
    title: String,
    tag: String,
    quickExit: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    LaunchedEffect(state) { state.show() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetHeight = maxHeight * .94f
        val density = LocalDensity.current
        var exitHeight by remember { mutableIntStateOf(0) }
        Box(
            Modifier.matchParentSize().graphicsLayer { alpha = state.open.value }
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = .42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.close),
                    onClick = state::close,
                ),
        )
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp).fillMaxWidth()
                .heightIn(max = sheetHeight)
                .onSizeChanged { state.height = it.height }
                .graphicsLayer { translationY = (1f - state.open.value).coerceAtLeast(0f) * size.height }
                .draggable(
                    rememberDraggableState(state::drag), Orientation.Vertical,
                    onDragStopped = { state.release(it) },
                )
                .testTag(tag).semantics { paneTitle = title },
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
            color = MaterialTheme.colorScheme.background,
            shadowElevation = if (LocalOliveDark.current) 0.dp else 18.dp,
            // Shadows vanish on dark pages, so a fine light edge lifts the sheet there.
            border = if (LocalOliveDark.current) BorderStroke(1.dp, Color.White.copy(alpha = .12f)) else null,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().padding(top = OliveSpace.sm), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 40.dp, height = 5.dp).background(MaterialTheme.colorScheme.outline.copy(alpha = .55f), OlivePill))
                }
                Box(Modifier.weight(1f, fill = false)) { content() }
                // Room for Quick Exit, so it never covers the list or the actions.
                if (quickExit != null) Spacer(Modifier.height(with(density) { exitHeight.toDp() }))
            }
        }
        if (quickExit != null) Box(
            Modifier.align(Alignment.BottomEnd).onSizeChanged { exitHeight = it.height }
                .navigationBarsPadding().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
        ) { FloatingQuickExit(quickExit) }
    }
}
