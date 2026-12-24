// Provides full screen route guidance and location-sharing dialogs.
package com.olive.app.ui.users.user.location

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.RoundaboutRight
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Straight
import androidx.compose.material.icons.outlined.TurnLeft
import androidx.compose.material.icons.outlined.TurnRight
import androidx.compose.material.icons.outlined.TurnSlightLeft
import androidx.compose.material.icons.outlined.TurnSlightRight
import androidx.compose.material.icons.outlined.UTurnLeft
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.location.LocationRoute
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.RouteDirection
import com.olive.app.data.location.RouteProfile
import com.olive.app.data.location.supportDistanceMeters
import com.olive.app.data.safety.HotlineResource
import com.olive.app.ui.shared.OliveProgressTrack
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveGreen
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutline
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OlivePrivateLayout
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.PaleOlive
import com.olive.app.ui.shared.Paper
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.WalkthroughInWindowDialog
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.user.dashboard.hotlineKindLabel
import com.olive.app.ui.users.user.dashboard.hotlineRegionName
import kotlin.math.ceil

/**
 * Expands the same map for browsing or route guidance.
 *
 * @param showOwnPointInBlue Whether to show own point in blue.
 * @param onExitFullScreen Called when the user leaves full screen mode.
 * @param onStopNavigation Called when the user stops route guidance.
 * @param onSupportSelected Called when the user selects a support place on the map.
 * @param onViewportCenterChanged Called when the visible map center moves.
 * @param onLoadMoreSupport Called when the user asks for more support places.
 * @param headingUp Whether the map rotates to keep the current heading at the top.
 * @param headingDegrees The current heading in degrees.
 * @param headingState The observable heading used to update the map.
 * @param onToggleHeadingUp Runs when the user changes the map's heading mode.
 * @param showSavedOnly Whether the list is filtered to saved items.
 * @param savedCount The number of currently saved items.
 * @param onToggleSavedOnly Runs when the user changes the saved-only filter.
 * @param routeProfile The travel mode used to request directions.
 * @param onUserGesture Runs when the user manually interacts with the map.
 * @param sharing Who can see the live location, until when, and how to stop it; null when not sharing.
 */
@Composable
internal fun FullScreenLocationMap(
    points: List<MapLocationPoint>,
    ownPoint: MapLocationPoint?,
    route: LocationRoute?,
    destinationName: String,
    routeWorking: Boolean,
    routeError: String?,
    navigating: Boolean,
    showOwnPointInBlue: Boolean,
    onExitFullScreen: () -> Unit,
    onStopNavigation: () -> Unit,
    supportServices: List<com.olive.app.data.location.NearbySupportService> = emptyList(),
    onSupportSelected: ((com.olive.app.data.location.NearbySupportService) -> Unit)? = null,
    onViewportCenterChanged: ((Double, Double) -> Unit)? = null,
    onLoadMoreSupport: (() -> Unit)? = null,
    loadingMoreSupport: Boolean = false,
    headingUp: Boolean = false,
    headingDegrees: Float? = null,
    headingState: State<Float?>? = null,
    onToggleHeadingUp: (() -> Unit)? = null,
    showSavedOnly: Boolean = false,
    savedCount: Int = 0,
    onToggleSavedOnly: (() -> Unit)? = null,
    routeProfile: RouteProfile = RouteProfile.DRIVING,
    onUserGesture: (() -> Unit)? = null,
    showFollowButton: Boolean = false,
    sharing: FullScreenSharing? = null,
) {
    val direction = ownPoint?.let { route?.nextDirection(it.latitude, it.longitude) }
    val upcoming = route?.let { upcomingRouteDirection(it, direction) }
    val distanceToNextTurn = if (route != null && ownPoint != null && direction != null) {
        distanceToDirectionMeters(route, ownPoint.latitude, ownPoint.longitude, direction)
    } else null
    val progress = ownPoint?.let { route?.progress(it.latitude, it.longitude) }
    val view = LocalView.current
    val density = LocalDensity.current
    val hasFloatingChrome = LocalQuickExit.current != null
    val bottomCardClearance = if (hasFloatingChrome) OlivePrivateLayout.FloatingActionClearance else 14.dp
    val showBottomCard = navigating || loadingMoreSupport || onLoadMoreSupport != null || routeError != null ||
        sharing != null
    val largeText = density.fontScale >= LARGE_TEXT_SCALE
    var bottomOverlayHeight by remember { mutableStateOf(0.dp) }
    DisposableEffect(view, navigating) {
        val previous = view.keepScreenOn
        if (navigating) view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag(if (navigating) "full_screen_navigation" else "full_screen_location_map")
    ) {
        // Landscape puts the panel and the instruction side by side so the map stays visible between them.
        val wide = maxWidth > maxHeight
        val short = maxHeight < 560.dp
        val panelMaxHeight = maxHeight * PANEL_HEIGHT_FRACTION
        InteractiveLocationMap(
            points = points,
            modifier = Modifier.fillMaxSize(),
            ownPointUid = ownPoint?.uid,
            showOwnPointInBlue = showOwnPointInBlue,
            route = route,
            navigationActive = navigating,
            supportServices = supportServices,
            onSupportSelected = onSupportSelected,
            onViewportCenterChanged = onViewportCenterChanged,
            headingUp = headingUp,
            headingDegrees = headingDegrees,
            headingState = headingState,
            onToggleHeadingUp = onToggleHeadingUp,
            fitSupportServices = (onLoadMoreSupport == null && ownPoint == null) || (showSavedOnly && savedCount > 0),
            bottomControlsPadding = if (showBottomCard && !wide) (bottomOverlayHeight + 8.dp)
            else if (hasFloatingChrome) OlivePrivateLayout.FloatingActionClearance else 28.dp,
            onUserGesture = onUserGesture,
            showFollowButton = showFollowButton,
        )
        IconButton(
            onClick = onExitFullScreen,
            modifier = Modifier.statusBarsPadding().padding(12.dp).align(Alignment.TopStart)
                .shadow(4.dp, CircleShape)
                .testTag("exit_full_screen_navigation"),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = RaisedPaper,
                contentColor = Ink,
            ),
        ) {
            Icon(Icons.Outlined.FullscreenExit, stringResource(R.string.location_exit_full_screen))
        }
        if (!navigating && onToggleSavedOnly != null) {
            FilterChip(
                selected = showSavedOnly,
                onClick = onToggleSavedOnly,
                label = {
                    Text(
                        stringResource(R.string.support_map_filter_saved_only, savedCount),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                leadingIcon = {
                    Icon(
                        if (showSavedOnly) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = RaisedPaper,
                    labelColor = Ink,
                    iconColor = MaterialTheme.colorScheme.primary,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = showSavedOnly,
                    borderColor = OliveOutline,
                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                    borderWidth = 1.dp,
                    selectedBorderWidth = 1.dp,
                ),
                elevation = FilterChipDefaults.elevatedFilterChipElevation(elevation = 4.dp),
                modifier = Modifier.statusBarsPadding().padding(start = 68.dp, top = 12.dp)
                    .align(Alignment.TopStart).testTag("full_screen_saved_filter"),
            )
        }
        if (navigating) Surface(
            modifier = if (wide) Modifier.align(Alignment.TopEnd).statusBarsPadding()
                .fillMaxWidth(0.5f).padding(start = 8.dp, end = 64.dp, top = 10.dp)
            else Modifier.statusBarsPadding().padding(start = 64.dp, end = 64.dp, top = 10.dp)
                .fillMaxWidth().align(Alignment.TopCenter),
            shape = RoundedCornerShape(20.dp),
            color = OliveGreen,
            contentColor = Paper,
            shadowElevation = 8.dp,
        ) {
            Column {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Paper.copy(alpha = 0.16f),
                        contentColor = Paper,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(maneuverIconFor(direction?.text), null, Modifier.size(26.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (routeWorking) com.olive.app.ui.shared.LoadingSkeleton(SkeletonLayout.Directions)
                        else {
                            if (distanceToNextTurn != null && distanceToNextTurn >= 15.0) Text(
                                formatRouteDistance(distanceToNextTurn),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Paper,
                            )
                            Text(
                                direction?.text ?: stringResource(R.string.location_finding_route),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = if (largeText) 4 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (!routeWorking && upcoming != null && !wide && !short) {
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.18f))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            maneuverIconFor(upcoming.text),
                            null,
                            Modifier.size(16.dp),
                            tint = Paper,
                        )
                        Text(
                            stringResource(R.string.location_next_direction, upcoming.text),
                            style = MaterialTheme.typography.bodySmall,
                            color = Paper,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (showBottomCard) Box(
            modifier = (if (wide) Modifier.align(Alignment.BottomStart).statusBarsPadding()
                // Leaves the exit and saved filter controls at the top uncovered.
                .padding(top = 68.dp).fillMaxWidth(0.5f)
            else Modifier.align(Alignment.BottomCenter).fillMaxWidth())
                .onSizeChanged { bottomOverlayHeight = with(density) { it.height.toDp() } }
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = bottomCardClearance),
        ) {
            LocationNavigationPanel(
                modifier = if (wide) Modifier else Modifier.heightIn(max = panelMaxHeight),
                sharing = sharing,
                navigating = navigating,
                sideBySideActions = wide || short,
                route = route,
                progress = progress,
                destinationName = destinationName,
                routeProfile = routeProfile,
                routeError = routeError,
                loadingMoreSupport = loadingMoreSupport,
                onLoadMoreSupport = onLoadMoreSupport,
                onExitFullScreen = onExitFullScreen,
                onStopNavigation = onStopNavigation,
            )
        }
    }
}

/** The most of the portrait screen height that the full screen bottom panel may cover. */
private const val PANEL_HEIGHT_FRACTION = 0.45f

/**
 * Shared trip summary metrics showing ETA duration, remaining distance, arrival clock badge,
 * travel mode, destination name, and trip progress bar.
 *
 * @param route The active route and its navigation directions.
 * @param progress The current progress of the back gesture.
 * @param destinationName The name of the selected route destination.
 * @param routeProfile The travel mode used to request directions.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TripSummaryMetrics(
    route: LocationRoute?,
    progress: com.olive.app.data.location.RouteProgress?,
    destinationName: String,
    routeProfile: RouteProfile,
) {
    val remainingMeters = progress?.distanceMeters ?: route?.distanceMeters
    val remainingSeconds = progress?.durationSeconds ?: route?.durationSeconds
    if (route != null && remainingMeters != null && remainingSeconds != null) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    formatRouteDuration(remainingSeconds),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Text(
                    "· ${formatRouteDistance(remainingMeters)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = PaleOlive,
                contentColor = Ink,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(14.dp))
                    Text(
                        formatArrivalTime(remainingSeconds),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (routeProfile == RouteProfile.WALKING) Icons.AutoMirrored.Outlined.DirectionsWalk
            else Icons.Outlined.DirectionsCar,
            contentDescription = null,
            tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Text(
            destinationName.ifBlank { stringResource(R.string.location_finding_route) },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    if (route != null && remainingMeters != null) {
        LinearProgressIndicator(
            progress = { routeCompletionProgress(route.distanceMeters, remainingMeters) },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            color = MaterialTheme.colorScheme.primary,
            trackColor = OliveProgressTrack,
        )
    }
}

/**
 * Computes normalized [0f..1f] completion ratio along the active route.
 *
 * @param totalMeters The total route length in meters.
 * @param remainingMeters The distance still to travel in meters.
 * @return The completed fraction of the route, from 0 to 1.
 */
internal fun routeCompletionProgress(totalMeters: Double, remainingMeters: Double): Float {
    if (!totalMeters.isFinite() || !remainingMeters.isFinite() || totalMeters <= 0.0) return 0f
    val completed = (totalMeters - remainingMeters).coerceIn(0.0, totalMeters)
    return (completed / totalMeters).toFloat()
}

/**
 * Returns the next navigation instruction following [current], or null at the final leg.
 *
 * @param route The active route and its navigation directions.
 * @param current The current position, instruction, or value used as the starting point.
 * @return The next maneuver, or null when there is no later instruction.
 */
internal fun upcomingRouteDirection(route: LocationRoute, current: RouteDirection?): RouteDirection? {
    if (current == null) return null
    val index = route.directions.indexOf(current)
    return if (index in 0 until route.directions.lastIndex) route.directions[index + 1] else null
}

/**
 * Estimates remaining distance along [route] from ([latitude], [longitude]) to the end of [direction].
 *
 * @param route The active route and its navigation directions.
 * @param latitude The latitude in decimal degrees.
 * @param longitude The longitude in decimal degrees.
 * @param direction The turn-by-turn instruction being evaluated.
 * @return The estimated travel distance to the maneuver in meters, or null if it cannot be estimated.
 */
internal fun distanceToDirectionMeters(
    route: LocationRoute,
    latitude: Double,
    longitude: Double,
    direction: RouteDirection,
): Double? {
    val coords = route.coordinates
    if (coords.isEmpty()) return null
    val targetIndex = direction.toIndex.coerceIn(0, coords.lastIndex)
    val nearestIndex = coords.indices.minByOrNull { index ->
        val c = coords[index]
        val dLat = c.latitude - latitude
        val dLon = c.longitude - longitude
        dLat * dLat + dLon * dLon
    } ?: 0
    if (nearestIndex >= targetIndex) return 0.0
    var sum = 0.0
    for (i in nearestIndex until targetIndex) {
        val a = coords[i]
        val b = coords[i + 1]
        sum += supportDistanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
    }
    return sum
}

/**
 * Formats the estimated arrival clock time from [remainingSeconds] and [nowMillis].
 *
 * @param remainingSeconds The estimated travel seconds remaining.
 * @param nowMillis The current time as Unix epoch milliseconds.
 * @return The localized estimated arrival time.
 */
internal fun formatArrivalTime(
    remainingSeconds: Double,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    val safeSeconds = remainingSeconds.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val arrivalMillis = nowMillis + (safeSeconds * 1_000.0).toLong()
    return java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(arrivalMillis))
}

/**
 * Selects the directional icon matching a turn-by-turn [instruction] text string.
 *
 * @param instruction The navigation instruction whose maneuver icon is needed.
 * @return The icon matching the maneuver described by the instruction.
 */
private fun maneuverIconFor(instruction: String?): ImageVector {
    val text = instruction?.lowercase().orEmpty()
    return when {
        text.isBlank() -> Icons.Outlined.Navigation
        "roundabout" in text || "traffic circle" in text || "rotary" in text -> Icons.Outlined.RoundaboutRight
        "u-turn" in text || "make a u" in text -> Icons.Outlined.UTurnLeft
        "slight left" in text || "keep left" in text || "bear left" in text -> Icons.Outlined.TurnSlightLeft
        "slight right" in text || "keep right" in text || "bear right" in text -> Icons.Outlined.TurnSlightRight
        "left" in text -> Icons.Outlined.TurnLeft
        "right" in text -> Icons.Outlined.TurnRight
        "arrive" in text || "destination" in text || "you have arrived" in text -> Icons.Outlined.Flag
        "continue" in text || "straight" in text || "head " in text -> Icons.Outlined.Straight
        else -> Icons.Outlined.Navigation
    }
}

/**
 * Formats route length as metres or kilometres for the navigation summary.
 */
internal fun formatRouteDistance(meters: Double): String =
    if (meters < 1_000) "${meters.toInt()} m"
    else String.format(java.util.Locale.getDefault(), "%.1f km", meters / 1_000)

/**
 * Rounds the remaining route time up to a whole number of minutes.
 */
internal fun formatRouteDuration(seconds: Double): String =
    "${ceil(seconds / 60.0).toInt().coerceAtLeast(1)} min"

/**
 * Lets a user choose how long trusted contacts may see their live location.
 *
 * @param onDismiss Callback invoked when the dialog or sheet is dismissed.
 * @param onSelected Called with the chosen sharing duration in milliseconds.
 */
@Composable
internal fun ShareDurationDialog(onDismiss: () -> Unit, onSelected: (Long) -> Unit) =
    ShareDurationDialog(onDismiss = onDismiss, inWindow = false, onSelected = onSelected)

/**
 * Lets the user choose a preset or custom duration for live location sharing.
 *
 * @param onDismiss Runs when the user dismisses the dialog.
 * @param inWindow Whether the dialog is hosted in the current window.
 * @param onSelected Receives the selected sharing duration in milliseconds.
 */
@Composable
internal fun ShareDurationDialog(onDismiss: () -> Unit, inWindow: Boolean, onSelected: (Long) -> Unit) {
    var custom by remember { mutableStateOf("") }
    val customDuration = ShareDurationPolicy.customDurationMilliseconds(custom)
    val bodyContent: @Composable () -> Unit = {
        // The walkthrough dialog handles its own layout, so only the alert dialog scrolls here.
        Column(
            if (inWindow) Modifier else Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { onSelected(ShareDurationPolicy.TEST_DURATION_MILLISECONDS) },
                modifier = Modifier.fillMaxWidth().testTag("location_duration_10_seconds"),
            ) {
                Text(stringResource(R.string.location_ten_seconds_testing))
            }
            listOf(1L, 2L, 8L, 24L).forEach { hours ->
                OutlinedButton(
                    onClick = {
                        ShareDurationPolicy.millisecondsForHours(hours)?.let(onSelected)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        if (hours == 1L) stringResource(R.string.location_one_hour)
                        else pluralStringResource(R.plurals.location_hours, hours.toInt(), hours)
                    )
                }
            }
            OutlinedTextField(
                value = custom,
                onValueChange = { custom = it.filter(Char::isDigit).take(2) },
                singleLine = true,
                label = { Text(stringResource(R.string.location_custom_hours)) },
                supportingText = { Text(stringResource(R.string.location_custom_range)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = oliveTextFieldColors(),
                modifier = Modifier.fillMaxWidth().testTag("location_custom_hours"),
            )
        }
    }
    val confirmBtn: @Composable () -> Unit = {
        TextButton(
            onClick = { customDuration?.let(onSelected) },
            enabled = customDuration != null,
            modifier = Modifier.testTag("location_custom_confirm"),
        ) {
            Text(stringResource(R.string.location_share_for_custom))
        }
    }
    val dismissBtn: @Composable () -> Unit = {
        TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
    }
    if (inWindow) {
        WalkthroughInWindowDialog(
            dialogTargetId = "location_duration_dialog",
            title = { Text(stringResource(R.string.location_choose_duration)) },
            onDismiss = onDismiss,
            confirmButton = confirmBtn,
            dismissButton = dismissBtn,
            text = bodyContent,
        )
    } else {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.location_choose_duration)) },
            text = bodyContent,
            confirmButton = confirmBtn,
            dismissButton = dismissBtn,
        )
    }
}

/**
 * Formats a location-sharing expiry time using the phone's time style.
 *
 * @param timestamp Expiry time to format, as epoch milliseconds.
 */
@Composable
internal fun formatShareTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    val expiry = java.util.Date(timestamp)
    // A time alone is ambiguous when sharing runs into another day, so the date is added then.
    val sameDay = java.text.DateFormat.getDateInstance().let { it.format(expiry) == it.format(java.util.Date()) }
    val formatter = if (sameDay) java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
    else java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
    return formatter.format(expiry)
}

/**
 * Detailed place card shown when tapping a directory marker on the map.
 *
 * @param resource The hotline resource to display or act on.
 * @param saved The existing saved record, if one is available.
 * @param onToggleSave Runs when the user changes whether the item is saved.
 * @param onDial Runs when the user chooses to call a resource.
 * @param onStartNavigation Runs when the user starts directions to the selected place.
 * @param onDismiss Runs when the user dismisses the dialog.
 */
@Composable
internal fun DirectoryPlaceDetailDialog(
    resource: HotlineResource,
    saved: Boolean,
    onToggleSave: () -> Unit,
    onDial: () -> Unit,
    onStartNavigation: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(resource.name, Modifier.weight(1f))
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier.testTag("map_detail_save"),
                ) {
                    Icon(
                        imageVector = if (saved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = stringResource(
                            if (saved) R.string.support_unsave_resource else R.string.support_save_resource,
                            resource.name,
                        ),
                        tint = if (saved) MaterialTheme.colorScheme.error else Muted,
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OliveChip(hotlineKindLabel(resource.kind), tint = OliveTileColor.Teal)
                    if (resource.is247) {
                        OliveChip(
                            stringResource(R.string.support_badge_247),
                            icon = Icons.Outlined.Schedule,
                            tint = OliveTileColor.Leaf,
                        )
                    }
                }
                Text(
                    "${resource.city}, ${hotlineRegionName(resource.region)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
                Text(resource.description, style = MaterialTheme.typography.bodyMedium)
                if (resource.address.isNotBlank()) {
                    Text(
                        stringResource(R.string.support_address_label, resource.address),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (resource.hours.isNotBlank()) {
                    Text(
                        stringResource(R.string.resource_hours, resource.hours),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                Text(resource.phone, style = MaterialTheme.typography.titleMedium)
            }
        },
        confirmButton = {
            TextButton(onClick = onStartNavigation) {
                Icon(Icons.Outlined.Navigation, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.location_start_navigation))
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onDial) {
                    Icon(Icons.Outlined.Phone, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.support_open_dialer))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    )
}
