// What the map sheet shows: live sharing for users, navigation for safe contacts, and the active route.
package com.olive.app.ui.users.user.location

import com.olive.app.ui.shared.OlivePill
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material3.ButtonDefaults
import com.olive.app.ui.shared.OliveFilterChip as FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.messaging.Friend
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveSwitch
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors

/**
 * Shows map problems first, with the button that fixes a missing location permission.
 *
 * @param permissionDenied Whether location access was refused.
 * @param onAllow Asks for location access again.
 */
@Composable
internal fun MapProblems(state: LocationMapState, permissionDenied: Boolean, onAllow: () -> Unit) {
    if (permissionDenied) OliveButton(
        onClick = onAllow,
        modifier = Modifier.fillMaxWidth().testTag("map_allow_location"),
    ) {
        Text(
            stringResource(R.string.app_permissions_request, stringResource(R.string.app_permissions_location)),
            textAlign = TextAlign.Center,
        )
    }
    state.error?.let { MapProblemNotice(it) }
    state.routeError?.let { MapProblemNotice(it) }
}

@Composable
private fun MapProblemNotice(message: String) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(OliveSpace.md),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.ErrorOutline, contentDescription = null, Modifier.size(24.dp))
            AccessibleMessage(
                message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * Lets a user choose who receives the live location and start or stop sharing.
 *
 * @param accountId Account whose friend search is remembered.
 * @param friends Accepted friends that can receive the location.
 * @param contactNames Names the user gave their safe contacts, by account.
 * @param loadingFriends Whether the friend list is still loading.
 * @param canShare Whether sharing is available in this session.
 * @param onSelect Runs when a friend is chosen or removed.
 * @param onStart Opens the duration choices.
 * @param onStop Stops sharing.
 * @param always Shows a switch next to each name for sharing without an end.
 */
@Composable
internal fun MapSharingChoices(
    accountId: String,
    state: LocationMapState,
    friends: List<Friend>,
    contactNames: Map<String, String>,
    loadingFriends: Boolean,
    canShare: Boolean,
    onSelect: (String, Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    always: AlwaysToggles? = null,
) {
    OliveBlock(OliveTint.Olive) {
        Text(
            stringResource(R.string.share_live_location_with),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        if (loadingFriends) LoadingSkeleton(SkeletonLayout.Contacts, rows = 1)
        else LocationShareFriendPicker(
            accountId = accountId,
            friends = friends,
            contactNames = contactNames,
            selected = state.selected,
            enabled = !state.liveActive && !state.working,
            onSelectionChange = onSelect,
            always = always,
        )
        always?.error?.let {
            AccessibleMessage(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        // The status line also stops sharing; this one stays in reach after scrolling.
        if (state.liveActive) OliveFilledTonalButton(
            onClick = onStop,
            border = null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
        ) { Text(stringResource(R.string.stop_sharing_location)) }
        else OliveButton(
            onClick = onStart,
            enabled = state.selected.isNotEmpty() && !state.working && canShare,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("start_location_sharing"),
        ) { MapButtonLabel(Icons.Outlined.LocationOn, stringResource(R.string.start_sharing_location)) }
        if (!canShare) Text(
            stringResource(R.string.location_firebase_required),
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
    }
}

/**
 * Lets a safe contact pick a person who shares a live location and get directions to them.
 *
 * @param liveUsers People sharing their live location now.
 * @param onTarget Runs when a person is chosen.
 * @param onStart Starts guidance.
 */
@Composable
internal fun ContactNavigationChoices(
    state: LocationMapState,
    liveUsers: List<MapLocationPoint>,
    onTarget: (String) -> Unit,
    onRouteProfile: (com.olive.app.data.location.RouteProfile) -> Unit = {},
    onStart: () -> Unit,
) {
    Text(
        stringResource(R.string.safe_contact_live_location),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
    )
    if (liveUsers.isEmpty()) OliveNotice(
        text = stringResource(R.string.location_no_shared_users),
        icon = Icons.Outlined.LocationOff,
        tint = OliveTileColor.Sky,
    ) else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            liveUsers.forEach { point ->
                val selected = point.uid == state.navigationTargetUid
                FilterChip(
                    selected = selected,
                    onClick = { onTarget(point.uid) },
                    label = { Text(point.name) },
                    colors = oliveFilterChipColors(selected),
                    shape = OlivePill,
                    border = if (LocalOliveDark.current && !selected) oliveFilterChipBorder(false) else null,
                )
            }
        }
    }
    OliveButton(
        onClick = onStart,
        enabled = !state.routeWorking && state.ownPoint != null && state.navigationTargetUid != null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("location_navigate"),
    ) { MapButtonLabel(Icons.Outlined.Navigation, stringResource(R.string.location_start_navigation)) }
}

/**
 * Lets a safe contact share their saved address with friends.
 *
 * @param enabled Whether the setting can change now.
 * @param onChange Receives the new choice.
 */
@Composable
internal fun SavedLocationSharingRow(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    OliveSection {
        OliveRow(
            title = stringResource(R.string.share_saved_location),
            subtitle = stringResource(R.string.share_saved_location_help),
            icon = Icons.Outlined.LocationOn,
            iconTint = OliveTileColor.Teal,
            divider = false,
            trailing = {
                OliveSwitch(checked, onChange, enabled = enabled, modifier = Modifier.testTag("share_saved_location"))
            },
        )
    }
}

/**
 * Shows the running route while the map is not in full screen.
 *
 * @param own Position used for progress along the route.
 * @param destinationName Name of the place or person being navigated to.
 * @param onFullScreen Opens the driving view.
 * @param onStop Ends guidance.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActiveRouteCard(
    state: LocationMapState,
    own: MapLocationPoint?,
    destinationName: String,
    onFullScreen: () -> Unit,
    onStop: () -> Unit,
) {
    OliveBlock(
        OliveTint.Gold,
        Modifier.testTag("active_route_card"),
    ) {
        val route = state.route
        TripSummaryMetrics(
            route = route,
            progress = own?.let { route?.progress(it.latitude, it.longitude) },
            destinationName = destinationName,
            routeProfile = state.routeProfile,
        )
        own?.let { route?.nextDirection(it.latitude, it.longitude) }?.let {
            Text(it.text, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (state.routeWorking && route == null) LoadingSkeleton(SkeletonLayout.Directions)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveButton(
                onClick = onFullScreen,
                modifier = Modifier.heightIn(min = 48.dp).testTag("location_full_screen_navigation"),
            ) { MapButtonLabel(Icons.Outlined.Fullscreen, stringResource(R.string.map4_resume)) }
            OliveButton(
                onClick = onStop,
                modifier = Modifier.heightIn(min = 48.dp).testTag("location_navigate"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { MapButtonLabel(Icons.Outlined.Close, stringResource(R.string.map4_end)) }
        }
    }
}
