// Route guidance over the map: the next turn at the top and the rest of the trip at the bottom.
package com.olive.app.ui.users.user.location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.location.LocationRoute
import com.olive.app.data.location.RouteDirection
import com.olive.app.data.location.RouteProgress
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.SkeletonLayout

/**
 * Shows the next turn in large text.
 *
 * @param direction Next instruction, or null while the route is being found.
 * @param distanceMeters Distance to that turn, or null when unknown.
 */
@Composable
internal fun GuidanceTurnCard(direction: RouteDirection?, distanceMeters: Double?, modifier: Modifier = Modifier) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Surface(
        modifier = modifier.testTag("guidance_turn"),
        shape = RoundedCornerShape(32.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = MapShadow,
        border = mapBorder(),
    ) {
        Row(
            Modifier.padding(OliveSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            Icon(maneuverIconFor(direction?.text), null, Modifier.size(48.dp))
            Column(Modifier.weight(1f)) {
                if (distanceMeters != null && distanceMeters >= AT_TURN_METERS) Text(
                    formatRouteDistance(distanceMeters),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    direction?.text ?: stringResource(R.string.map4_finding_route),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (largeText) 4 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Shows the time, distance and arrival time left, with the End button always in reach.
 *
 * @param route Active route.
 * @param progress Progress along the route.
 * @param routeError Routing failure to show, if any.
 * @param sharing Live sharing details, shown only while sharing is on.
 * @param onEnd Stops guidance.
 */
@Composable
internal fun GuidanceTripBar(
    route: LocationRoute?,
    progress: RouteProgress?,
    routeError: String?,
    sharing: FullScreenSharing?,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val seconds = progress?.durationSeconds ?: route?.durationSeconds
    val meters = progress?.distanceMeters ?: route?.distanceMeters
    val trip: @Composable (Modifier) -> Unit = { slot ->
        Column(slot.semantics(mergeDescendants = true) {}) {
            if (seconds != null && meters != null) {
                Text(
                    formatRouteDuration(seconds),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "${formatRouteDistance(meters)} · ${formatArrivalTime(seconds)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = Muted,
                )
            } else if (routeError == null) Text(
                stringResource(R.string.map4_finding_route),
                style = MaterialTheme.typography.titleMedium,
                color = Muted,
            )
            routeError?.let {
                AccessibleMessage(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    MapBottomCard(modifier.testTag("guidance_trip")) {
        // This part scrolls when space is very short, so End never leaves the screen.
        if (stacked || sharing?.active == true) Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            if (sharing?.active == true) {
                LocationSharingBar(sharing)
                HorizontalDivider(color = OliveHairline)
            }
            if (stacked) trip(Modifier.fillMaxWidth())
        }
        if (stacked) EndGuidanceButton(onEnd, Modifier.fillMaxWidth())
        else Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            trip(Modifier.weight(1f))
            EndGuidanceButton(onEnd)
        }
    }
}

/**
 * Small card at the bottom of the full screen map while no route is running.
 *
 * @param sharing Whether the location is shared, or null for accounts that cannot share live location.
 * @param routeError Routing failure to show, if any.
 * @param loadingMoreSupport Whether more support places are loading.
 * @param onLoadMoreSupport Asks for more support places, when offered.
 */
@Composable
internal fun MapStatusCard(
    sharing: FullScreenSharing?,
    routeError: String?,
    loadingMoreSupport: Boolean,
    onLoadMoreSupport: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    MapBottomCard(modifier) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            sharing?.let { LocationSharingBar(it) }
            routeError?.let {
                AccessibleMessage(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            if (loadingMoreSupport) LoadingSkeleton(SkeletonLayout.NearbySupport)
            else if (onLoadMoreSupport != null) OliveOutlinedButton(onLoadMoreSupport, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.load_more_hotline_locations))
            }
        }
    }
}

@Composable
private fun MapBottomCard(
    modifier: Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = RaisedPaper,
        contentColor = Ink,
        shadowElevation = MapShadow,
        border = mapBorder(),
    ) {
        Column(
            Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            content = content,
        )
    }
}

/** Ends route guidance in one tap. */
@Composable
private fun EndGuidanceButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OliveButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 52.dp).testTag("full_screen_stop_navigation"),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
    ) { MapButtonLabel(Icons.Outlined.Close, stringResource(R.string.map4_end)) }
}

/** Below this distance the turn is here, so only the instruction is shown. */
private const val AT_TURN_METERS = 15.0
