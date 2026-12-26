// The swipeable sheet at the bottom of the map, with peek, half and full heights.
package com.olive.app.ui.users.user.location

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveLayer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal enum class MapSheetStop { Peek, Half, Full }

/** Pixel heights of the three places where the sheet rests. */
internal data class MapSheetHeights(val peek: Float, val half: Float, val full: Float) {
    /** Height for one resting place. */
    fun of(stop: MapSheetStop): Float = when (stop) {
        MapSheetStop.Peek -> peek
        MapSheetStop.Half -> half
        MapSheetStop.Full -> full
    }
}

/**
 * Works out the resting heights, keeping them in order even on short screens or with the keyboard open.
 *
 * @param wantedPeek Height of the content that should stay visible when the sheet is down.
 * @param available Height of the area that holds the sheet.
 * @param topReserve Space kept free above the sheet for the search bar.
 */
internal fun mapSheetHeights(wantedPeek: Float, available: Float, topReserve: Float): MapSheetHeights {
    val full = (available - topReserve).coerceAtLeast(0f)
    val peek = wantedPeek.coerceIn(0f, minOf(full, available * MAX_PEEK_SHARE))
    return MapSheetHeights(peek, (available * HALF_SHARE).coerceIn(peek, full), full)
}

/**
 * Chooses where the sheet rests after a drag.
 *
 * @param height Current height.
 * @param upwardVelocity Release speed in pixels per second, positive when moving up.
 * @param flingSpeed Speed from which the direction matters more than the position.
 */
internal fun mapSheetStopAfterDrag(
    height: Float,
    upwardVelocity: Float,
    heights: MapSheetHeights,
    flingSpeed: Float,
): MapSheetStop {
    val stops = MapSheetStop.entries
    return when {
        upwardVelocity >= flingSpeed -> stops.firstOrNull { heights.of(it) > height + 1f } ?: MapSheetStop.Full
        upwardVelocity <= -flingSpeed -> stops.lastOrNull { heights.of(it) < height - 1f } ?: MapSheetStop.Peek
        else -> stops.minBy { abs(heights.of(it) - height) }
    }
}

/** Holds the sheet's height and moves it between its resting places. */
@Stable
internal class MapSheetState(private val scope: CoroutineScope, private val motion: Boolean) {
    /** Resting place the sheet is at or moving to. */
    var stop by mutableStateOf(MapSheetStop.Peek)
        private set
    var height by mutableFloatStateOf(0f)
        private set
    var heights by mutableStateOf(MapSheetHeights(0f, 0f, 0f))
        private set
    private var move: Job? = null
    private var dragging = false

    /** Moves the sheet to [target], at once when animations are switched off. */
    fun moveTo(target: MapSheetStop, upwardVelocity: Float = 0f) {
        dragging = false
        stop = target
        val goal = heights.of(target)
        move?.cancel()
        if (!motion || height == 0f) {
            height = goal
            return
        }
        if (abs(goal - height) < 1f) {
            height = goal
            return
        }
        move = scope.launch {
            // A soft spring carries on from the speed of the finger.
            val settle = spring(dampingRatio = .86f, stiffness = 380f, visibilityThreshold = .5f)
            animate(height, goal, upwardVelocity, settle) { value, _ -> height = value }
        }
    }

    /**
     * Follows the finger.
     *
     * @param downward Drag distance, positive when moving down.
     * @return The part of the drag that the sheet used.
     */
    fun dragBy(downward: Float): Float {
        move?.cancel()
        dragging = true
        val before = height
        height = (height - downward).coerceIn(heights.peek, heights.full)
        return before - height
    }

    /** Settles after the finger lifts. */
    fun release(downwardVelocity: Float, flingSpeed: Float) =
        moveTo(mapSheetStopAfterDrag(height, -downwardVelocity, heights, flingSpeed), -downwardVelocity)

    /** Applies new resting heights, for example when the keyboard opens or the content changes. */
    fun updateHeights(next: MapSheetHeights) {
        if (next == heights) return
        heights = next
        if (dragging) height = height.coerceIn(next.peek, next.full) else moveTo(stop)
    }
}

/** Remembers the state of the map sheet for this screen. */
@Composable
internal fun rememberMapSheetState(): MapSheetState {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(scope, context) { MapSheetState(scope, isMotionEnabled(context)) }
}

/**
 * Draws the sheet. It only takes touches inside its own bounds, so the map above it keeps its gestures.
 *
 * @param state Height and resting place.
 * @param availableHeight Height of the area that holds the sheet.
 * @param topReserve Space kept free above the full sheet for the search bar.
 * @param bottomClearance Space left under the sheet for a button that floats over the bottom edge.
 * @param peek Content that stays visible when the sheet is down.
 * @param content The rest of the sheet, or null when the peek content is everything.
 */
@Composable
internal fun MapSheet(
    state: MapSheetState,
    availableHeight: Dp,
    topReserve: Dp,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    peek: @Composable ColumnScope.() -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val density = LocalDensity.current
    var peekContentHeight by remember { mutableIntStateOf(0) }
    val flingSpeed = with(density) { FLING_SPEED.toPx() }
    val heights = with(density) {
        mapSheetHeights(
            wantedPeek = peekContentHeight + (HANDLE_HEIGHT + bottomClearance).toPx(),
            available = availableHeight.toPx(),
            topReserve = topReserve.toPx(),
        )
    }
    LaunchedEffect(state, heights, peekContentHeight > 0) {
        if (peekContentHeight > 0) state.updateHeights(heights)
    }
    // The sheet grows before its content scrolls, and shrinks once the content is back at its top.
    val nested = remember(state, flingSpeed) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y < 0f && state.height < state.heights.full) {
                    Offset(0f, state.dragBy(available.y))
                } else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    Offset(0f, state.dragBy(available.y))
                } else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity =
                if (abs(state.height - state.heights.of(state.stop)) > 1f) {
                    state.release(available.y, flingSpeed)
                    available
                } else {
                    state.release(0f, flingSpeed)
                    Velocity.Zero
                }
        }
    }
    val drag = rememberDraggableState { state.dragBy(it) }
    val handleSource = remember { MutableInteractionSource() }
    val held by handleSource.collectIsDraggedAsState()
    // The handle stretches while the finger holds it.
    val handleWidth by animateDpAsState(if (held) 56.dp else 40.dp, label = "Map sheet handle")
    val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    val handleLabel = stringResource(if (state.stop == MapSheetStop.Full) R.string.map4_show_less else R.string.map4_show_more)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val height = state.height.roundToInt().coerceIn(0, constraints.maxHeight)
                val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                layout(placeable.width, height) { placeable.place(0, 0) }
            }
            .oliveLayer(OliveLevel.Floating, shape, rim = LocalOliveDark.current)
            .testTag("map_sheet"),
        shape = shape,
        color = RaisedPaper,
        contentColor = Ink,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier.fillMaxWidth().height(HANDLE_HEIGHT)
                    .draggable(
                        state = drag,
                        orientation = Orientation.Vertical,
                        interactionSource = handleSource,
                        onDragStopped = { velocity -> state.release(velocity, flingSpeed) },
                    )
                    .clickable(role = Role.Button) {
                        state.moveTo(
                            when (state.stop) {
                                MapSheetStop.Peek -> MapSheetStop.Half
                                MapSheetStop.Half -> MapSheetStop.Full
                                MapSheetStop.Full -> MapSheetStop.Peek
                            },
                        )
                    }
                    .semantics { contentDescription = handleLabel }
                    .testTag("map_sheet_handle"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(width = handleWidth, height = 5.dp)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f), OlivePill),
                )
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().nestedScroll(nested).verticalScroll(rememberScrollState()),
            ) {
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { peekContentHeight = it.height }
                        .padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.md),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    content = peek,
                )
                if (content != null) Column(
                    Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg)
                        .padding(top = OliveSpace.xs, bottom = OliveSpace.md),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                    content = content,
                )
                // Keeps the last scrollable item clear above Quick Exit and the support menu button.
                Spacer(Modifier.height(bottomClearance))
            }
        }
    }
}

private val HANDLE_HEIGHT = 48.dp
private val FLING_SPEED = 400.dp
private const val HALF_SHARE = 0.55f
private const val MAX_PEEK_SHARE = 0.5f
