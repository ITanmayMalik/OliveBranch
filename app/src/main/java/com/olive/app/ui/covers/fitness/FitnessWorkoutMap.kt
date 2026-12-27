// GPS style workout map: follows the runner, draws the route, and offers a full screen view.
package com.olive.app.ui.covers.fitness

import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.olive.app.R
import com.olive.app.data.location.LocationRoute
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.RouteCoordinate
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.user.location.applyOliveMapBackground
import com.olive.app.ui.users.user.location.createLocationMapWebView
import com.olive.app.ui.users.user.location.loadOliveMap
import com.olive.app.ui.users.user.location.rememberDeviceHeadingState
import com.olive.app.ui.users.user.location.updateMapPoints
import com.olive.app.ui.users.user.location.updateMapRoute
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject

/** Camera choices shared by the card map and the full screen map. */
@Stable
internal class FitnessWorkoutMapState {
    /** Whether the camera stays on the runner. Panning the map turns this off. */
    var following by mutableStateOf(true)

    /** Whether the map turns with the direction the phone faces, instead of keeping north up. */
    var headingUp by mutableStateOf(false)
}

private enum class WorkoutMapLoad { Loading, Ready, Error }

/**
 * Draws the live route map with its controls, or a waiting message until the first GPS point arrives.
 *
 * @param label Name shown on the runner marker.
 * @param state Follow and heading choices, kept while switching to and from full screen.
 * @param onOpenFullScreen Opens the full screen view. `null` hides that button.
 */
@Composable
internal fun FitnessWorkoutMapSurface(
    workout: OutdoorWorkoutSnapshot,
    label: String,
    state: FitnessWorkoutMapState,
    modifier: Modifier = Modifier,
    onOpenFullScreen: (() -> Unit)? = null,
) {
    val webView = remember { arrayOfNulls<WebView>(1) }
    var load by remember { mutableStateOf(WorkoutMapLoad.Loading) }
    var attempt by remember { mutableIntStateOf(0) }
    val points = workout.route
    val latest = points.lastOrNull()
    val hasFix = latest != null
    val headingUp = state.headingUp && state.following
    val headingState = rememberDeviceHeadingState(
        enabled = headingUp && hasFix,
        latitude = latest?.latitude,
        longitude = latest?.longitude,
    )
    val darkTheme = LocalOliveDark.current
    val description = stringResource(R.string.location_map_accessibility)

    /** Runs one command on the bundled map page. */
    fun command(script: String) {
        webView[0]?.evaluateJavascript(script, null)
    }

    if (hasFix) {
        LaunchedEffect(attempt) {
            delay(15.seconds)
            if (load == WorkoutMapLoad.Loading) load = WorkoutMapLoad.Error
        }
        // The runner marker and the travelled line are refreshed whenever a new point is saved.
        LaunchedEffect(points, workout.active, workout.paused, label, load, attempt) {
            val view = webView[0]
            val point = points.lastOrNull()
            if (load != WorkoutMapLoad.Ready || view == null || point == null) return@LaunchedEffect
            val marker = MapLocationPoint(
                uid = FITNESS_WORKOUT_MAP_UID,
                name = label,
                latitude = point.latitude,
                longitude = point.longitude,
                updatedAt = point.recordedAt,
                live = workout.active && !workout.paused,
            )
            view.updateMapPoints(listOf(marker), FITNESS_WORKOUT_MAP_UID, true, "", false, false)
            val route = points.takeIf { it.size >= 2 }?.let { travelled ->
                LocationRoute(
                    coordinates = travelled.map { RouteCoordinate(it.latitude, it.longitude) },
                    distanceMeters = workout.distanceMeters,
                    durationSeconds = 0.0,
                    directions = emptyList(),
                )
            }
            view.updateMapRoute(route, false)
        }
        LaunchedEffect(state.following, headingUp, load, attempt) {
            if (load != WorkoutMapLoad.Ready) return@LaunchedEffect
            command("window.oliveSetFollow(${state.following},${JSONObject.quote(FITNESS_WORKOUT_MAP_UID)},false);")
            if (state.following && !headingUp) command("window.oliveRecenter(false);")
        }
        LaunchedEffect(headingUp, load, attempt) {
            if (load != WorkoutMapLoad.Ready) return@LaunchedEffect
            snapshotFlow { headingState.value.takeIf { headingUp } }
                .distinctUntilChanged()
                .collect { degrees ->
                    val heading = degrees?.takeIf { it.isFinite() }?.toString() ?: "null"
                    command("window.oliveSetHeading($heading,$headingUp,false);")
                }
        }
        LaunchedEffect(darkTheme, load, attempt) {
            webView[0]?.applyOliveMapBackground(darkTheme)
            if (load == WorkoutMapLoad.Ready) command("window.oliveSetTheme&&window.oliveSetTheme($darkTheme);")
        }
    }

    BoxWithConstraints(modifier.background(FitColors.track), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 310.dp
        if (hasFix) {
            key(attempt) {
                AndroidView(
                    factory = { context ->
                        createLocationMapWebView(
                            context = context,
                            onViewportCenter = null,
                            onSelectSupport = null,
                            onSelectLocation = null,
                            onGesture = { state.following = false },
                            onBearing = {},
                            onResize = { view -> resizeWorkoutMap(view) },
                            onError = { view -> if (webView[0] === view) load = WorkoutMapLoad.Error },
                            onReady = ready@{ view ->
                                if (webView[0] !== view) return@ready
                                resizeWorkoutMap(view)
                                load = WorkoutMapLoad.Ready
                            },
                            darkTheme = darkTheme,
                        ).apply {
                            webView[0] = this
                            loadOliveMap(darkTheme = darkTheme)
                        }
                    },
                    update = { view -> view.alpha = if (load == WorkoutMapLoad.Ready) 1f else 0f },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                        if (webView[0] === view) webView[0] = null
                    },
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = description }
                        .testTag("fitness_map_view"),
                )
            }
            if (load == WorkoutMapLoad.Error) {
                Column(
                    Modifier.padding(OliveSpace.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    Text(
                        stringResource(R.string.location_map_unavailable),
                        color = FitColors.ink,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                    OliveOutlinedButton(onClick = {
                        load = WorkoutMapLoad.Loading
                        attempt++
                    }) { Text(stringResource(R.string.retry)) }
                }
            }
        } else {
            Column(
                Modifier.padding(OliveSpace.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Icon(Icons.Outlined.GpsNotFixed, null, Modifier.size(40.dp), tint = FitColors.subtle)
                Text(
                    stringResource(R.string.fitness_waiting_for_gps),
                    color = FitColors.subtle,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // The bottom gap keeps the map attribution readable.
        val placement = Modifier.align(Alignment.BottomEnd).padding(end = FitSpace.sm, bottom = FitSpace.section)
        val buttons: @Composable () -> Unit = {
            if (hasFix) {
                RecenterButton(visible = !state.following) { state.following = true }
            }
            if (onOpenFullScreen != null) {
                MapButton(
                    Icons.Outlined.Fullscreen,
                    stringResource(R.string.fitness_map_full_screen),
                    "fitness_map_full_screen",
                    onClick = onOpenFullScreen,
                )
            }
            if (hasFix) {
                MapButton(
                    if (state.headingUp) Icons.Outlined.Navigation else Icons.Outlined.Explore,
                    stringResource(
                        if (state.headingUp) R.string.fitness_map_heading_up else R.string.fitness_map_north_up
                    ),
                    "fitness_map_heading",
                    selected = state.headingUp,
                ) {
                    state.headingUp = !state.headingUp
                    if (state.headingUp) state.following = true
                }
                MapButton(Icons.Outlined.Add, stringResource(R.string.location_zoom_in), "fitness_map_zoom_in") {
                    command("window.oliveZoomIn();")
                }
                MapButton(Icons.Outlined.Remove, stringResource(R.string.location_zoom_out), "fitness_map_zoom_out") {
                    command("window.oliveZoomOut();")
                }
            }
        }
        // Short maps, such as in landscape, lay the buttons in a row so none are cut off.
        if (compact) {
            Row(placement, horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        } else {
            Column(placement, verticalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
    }
}

/**
 * Shows the map edge to edge above a live workout panel. Back closes only this view.
 *
 * @param onExit Returns to the workout card without changing the workout.
 * @param panel Live values and workout controls drawn under the map.
 */
@Composable
internal fun FitnessWorkoutFullScreen(
    workout: OutdoorWorkoutSnapshot,
    label: String,
    state: FitnessWorkoutMapState,
    onExit: () -> Unit,
    panel: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onExit,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = FitColors.page, contentColor = FitColors.ink) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    FitnessWorkoutMapSurface(workout, label, state, Modifier.fillMaxSize())
                    Surface(
                        onClick = onExit,
                        modifier = Modifier.align(Alignment.TopStart)
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                            )
                            .padding(12.dp)
                            .heightIn(min = 48.dp)
                            .testTag("fitness_map_exit_full_screen"),
                        shape = OlivePill,
                        color = FitColors.card,
                        contentColor = FitColors.ink,
                        shadowElevation = 4.dp,
                    ) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Outlined.FullscreenExit, null, Modifier.size(26.dp))
                            Text(
                                stringResource(R.string.fitness_map_exit_full_screen),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                panel()
            }
        }
    }
}

/** Offers to follow the runner again after the map has been moved by hand. */
@Composable
private fun RecenterButton(visible: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    AnimatedVisibility(
        visible = visible,
        enter = if (motion) fadeIn(tween(200)) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(150)) else ExitTransition.None,
    ) {
        MapButton(
            Icons.Outlined.MyLocation,
            stringResource(R.string.recenter_map),
            "fitness_map_recenter",
            onClick = onClick,
        )
    }
}

/** One 48dp map control: a card-coloured button with a soft shadow, or solid Leaf while switched on. */
@Composable
private fun MapButton(
    icon: ImageVector,
    description: String,
    tag: String,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(48.dp).testTag(tag),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) FitColors.primary else FitColors.card,
        contentColor = if (selected) FitColors.onPrimary else FitColors.ink,
        shadowElevation = 4.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, description, Modifier.size(26.dp))
        }
    }
}

/** Tells the map page its new height so the canvas fills the view. */
private fun resizeWorkoutMap(view: WebView) {
    if (view.height <= 0) return
    val cssHeight = (view.height / view.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
    view.evaluateJavascript("window.oliveResizeTo&&window.oliveResizeTo($cssHeight);", null)
}

private const val FITNESS_WORKOUT_MAP_UID = "private-fitness-workout"
