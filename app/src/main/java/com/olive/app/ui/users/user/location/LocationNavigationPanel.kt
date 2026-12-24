// Bottom panel of the full screen map: sharing state, trip figures and the actions that stay reachable.
package com.olive.app.ui.users.user.location

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.location.LocationRoute
import com.olive.app.data.location.RouteProfile
import com.olive.app.data.location.RouteProgress
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.SkeletonLayout

/**
 * Live sharing details shown on the full screen map.
 *
 * @property names Display names of the people receiving the location; may be empty while friends load.
 * @property expiresAt Sharing end time as epoch milliseconds.
 * @property onStop Stops live sharing.
 */
internal class FullScreenSharing(val names: List<String>, val expiresAt: Long, val onStop: () -> Unit)

/**
 * Lays out the full screen bottom panel. Details scroll, while stopping sharing and ending guidance
 * stay pinned below them.
 *
 * @param modifier Modifier that limits the panel size.
 * @param sharing Live sharing details, or null when not sharing.
 * @param navigating Whether route guidance is running.
 * @param sideBySideActions Whether the pinned actions share one row because height is scarce.
 * @param route The active route.
 * @param progress Progress along the active route.
 * @param destinationName The name of the selected route destination.
 * @param routeProfile The travel mode used to request directions.
 * @param routeError Routing failure to show, if any.
 * @param loadingMoreSupport Whether more support places are loading.
 * @param onLoadMoreSupport Asks for more support places, when offered.
 * @param onExitFullScreen Returns to the smaller map.
 * @param onStopNavigation Stops route guidance.
 */
@Composable
internal fun LocationNavigationPanel(
    modifier: Modifier,
    sharing: FullScreenSharing?,
    navigating: Boolean,
    sideBySideActions: Boolean,
    route: LocationRoute?,
    progress: RouteProgress?,
    destinationName: String,
    routeProfile: RouteProfile,
    routeError: String?,
    loadingMoreSupport: Boolean,
    onLoadMoreSupport: (() -> Unit)?,
    onExitFullScreen: () -> Unit,
    onStopNavigation: () -> Unit,
) {
    // The exit button at the top also returns to the map, so this copy scrolls when space is tight.
    val pinMapView = !sideBySideActions && LocalDensity.current.fontScale < LARGE_TEXT_SCALE
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = RaisedPaper,
        border = BorderStroke(0.5.dp, OliveHairline),
        shadowElevation = 4.dp,
    ) {
        Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                sharing?.let {
                    LocationSharingSummary(true, it.names, it.expiresAt, Modifier.testTag("location_sharing_status"))
                }
                if (navigating) TripSummaryMetrics(
                    route = route,
                    progress = progress,
                    destinationName = destinationName,
                    routeProfile = routeProfile,
                )
                routeError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (loadingMoreSupport) LoadingSkeleton(SkeletonLayout.NearbySupport)
                else if (onLoadMoreSupport != null) OliveOutlinedButton(
                    onClick = onLoadMoreSupport,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.load_more_hotline_locations))
                }
                if (navigating && !pinMapView) MapViewButton(onExitFullScreen, Modifier.fillMaxWidth())
            }
            if (sideBySideActions) {
                if (sharing != null || navigating) Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    sharing?.let { LocationStopSharingButton(it.onStop, Modifier.weight(1f)) }
                    if (navigating) EndNavigationButton(onStopNavigation, Modifier.weight(1f))
                }
            } else {
                sharing?.let { LocationStopSharingButton(it.onStop, Modifier.fillMaxWidth()) }
                if (navigating) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    if (pinMapView) MapViewButton(onExitFullScreen, Modifier.weight(1f))
                    EndNavigationButton(onStopNavigation, Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * Returns from full screen guidance to the smaller map.
 *
 * @param onClick Leaves full screen.
 * @param modifier Modifier that sizes the button.
 */
@Composable
private fun MapViewButton(onClick: () -> Unit, modifier: Modifier) {
    OliveOutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Icon(Icons.Outlined.FullscreenExit, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.location_map_view), textAlign = TextAlign.Center)
    }
}

/**
 * Ends route guidance.
 *
 * @param onClick Stops navigation.
 * @param modifier Modifier that sizes the button.
 */
@Composable
private fun EndNavigationButton(onClick: () -> Unit, modifier: Modifier) {
    OliveButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).testTag("full_screen_stop_navigation"),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Outlined.Close, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.location_stop_navigation), textAlign = TextAlign.Center)
    }
}
