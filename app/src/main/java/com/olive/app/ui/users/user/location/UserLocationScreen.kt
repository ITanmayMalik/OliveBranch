// The map page: search, live location sharing, support places and guidance over one map.
package com.olive.app.ui.users.user.location

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.location.DestinationAutocompleteClient
import com.olive.app.data.location.DestinationSuggestion
import com.olive.app.data.location.DestinationSuggestionKind
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.NearbySupportService
import com.olive.app.data.location.RouteProfile
import com.olive.app.data.location.drivingHeading
import com.olive.app.data.location.supportDistanceMeters
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.HotlineDirectory
import com.olive.app.data.safety.HotlineResource
import com.olive.app.data.safety.SavedHotlineStore
import com.olive.app.data.safety.hotlineDialNumber
import com.olive.app.ui.shared.LocalTopEndReserve
import com.olive.app.ui.shared.LocalWalkthroughDirective
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.dashboard.LocalBackgroundLocationPermissionRequest
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows the user and trusted contact map, sharing controls, directory places, and route tools.
 *
 * @param session Session view model whose map controller is shown.
 */
@Composable
internal fun LocationMapScreen(session: SessionViewModel) {
    LocationMapScreen(session, session.locationMap)
}

/**
 * Renders the location workspace bound to a specific [LocationMapController] instance.
 *
 * @param session Session view model for the signed-in session.
 * @param controller Map controller whose state and actions drive the screen.
 */
@Composable
internal fun LocationMapScreen(session: SessionViewModel, controller: LocationMapController) {
    val context = LocalContext.current
    val profile = session.profile ?: return
    val uid = session.coverAccountId ?: return
    val requestPermission = LocalLocationPermissionRequest.current
    val requestBackgroundPermission = LocalBackgroundLocationPermissionRequest.current
    val youLabel = stringResource(R.string.you)
    val savedLocationLabel = stringResource(R.string.your_saved_location)
    val permissionRequired = stringResource(R.string.location_permission_required)
    val startFailed = stringResource(R.string.location_start_failed)
    val routeUnavailable = stringResource(R.string.location_route_unavailable)
    val routeFailed = stringResource(R.string.location_route_failed)
    val routeNotConfigured = stringResource(R.string.location_route_not_configured)
    var permissionResult by remember(uid) { mutableStateOf<Boolean?>(null) }
    var foregroundDenied by remember(uid) { mutableStateOf(false) }
    var explainBackground by remember(uid) { mutableStateOf(false) }
    var offeredBackground by remember(uid) { mutableStateOf(false) }
    val permissionScope = rememberCoroutineScope()

    /**
     * Prompts for location permission when needed and tracks foreground/background prompts.
     *
     * @param retry Whether to request foreground permission again even if a previous result exists.
     * @return True when the current location permission is sufficient to open the map.
     */
    suspend fun requestMapAccess(retry: Boolean = false): Boolean {
        val granted = if (retry || permissionResult == null) requestPermission() else permissionResult == true
        permissionResult = granted
        foregroundDenied = !granted
        if (granted && profile.role == AccountRole.USER && requestBackgroundPermission != null && !offeredBackground) {
            offeredBackground = true
            explainBackground = true
        }
        return granted
    }

    var durationDialog by remember { mutableStateOf(false) }
    var fullScreenMap by rememberSaveable(uid) { mutableStateOf(false) }
    var showSavedOnly by rememberSaveable(uid) { mutableStateOf(false) }
    var headingUp by rememberSaveable(uid) { mutableStateOf(false) }

    val configuration = LocationMapConfiguration(
        AccountIdentity(uid, profile.username), profile, session.messages.friends,
        session.localMode, youLabel, savedLocationLabel,
    )
    LaunchedEffect(controller, uid, profile, session.messages.friends, youLabel, savedLocationLabel, session.localMode) {
        controller.open(configuration) { requestMapAccess() }
    }
    DisposableEffect(controller) { onDispose(controller::closeMap) }

    val state = controller.state
    val sheetState = rememberMapSheetState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val displayedOwn = state.displayedOwn(profile.role)
    val points = listOfNotNull(displayedOwn, state.privateDestination) + state.contacts
    val liveUsers = state.contacts.filter { it.live }
    val origin = state.ownPoint

    // Guidance opens in the driving view and the page returns when it ends. Leaving full screen keeps it running.
    var wasNavigating by rememberSaveable(uid) { mutableStateOf(false) }
    LaunchedEffect(state.navigating) {
        if (state.navigating == wasNavigating) return@LaunchedEffect
        wasNavigating = state.navigating
        headingUp = state.navigating
        fullScreenMap = state.navigating
        if (state.navigating) focusManager.clearFocus()
    }

    LaunchedEffect(origin != null, state.privateDestination) {
        if (controller.consumePendingAutoStart()) {
            controller.startNavigation(routeNotConfigured, routeUnavailable, routeFailed)
        }
    }

    val liveHeadingState = rememberDeviceHeadingState(
        enabled = true,
        latitude = origin?.latitude,
        longitude = origin?.longitude,
        gpsBearing = state.ownBearing,
        gpsSpeedMetersPerSecond = state.ownSpeedMps,
    )
    val latestState by rememberUpdatedState(state)
    val mapHeadingState = remember(liveHeadingState) {
        derivedStateOf {
            val now = latestState
            if (now.navigating && now.routeProfile == RouteProfile.DRIVING) drivingHeading(
                now.route, now.ownPoint?.latitude, now.ownPoint?.longitude, now.ownBearing, now.ownSpeedMps,
                liveHeadingState.value,
            ) else liveHeadingState.value
        }
    }

    val directory by produceState<HotlineDirectory?>(null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching { HotlineDirectory.readBundled(context) }.getOrNull()
        }
    }
    val savedVersion by SavedHotlineStore.updates.collectAsState()
    val savedIds = remember(directory, uid, savedVersion) {
        SavedHotlineStore.savedIds(context, uid, directory?.resources.orEmpty())
    }
    val directoryRegion = remember(directory, profile.address) {
        directory?.regionFor(profile.address)
    }
    val allDirectoryPlaces = remember(directory, origin?.latitude, origin?.longitude) {
        val mapped = directory?.mapLocations().orEmpty()
        if (origin == null) mapped
        else mapped.sortedBy {
            supportDistanceMeters(origin.latitude, origin.longitude, it.latitude!!, it.longitude!!)
        }
    }
    val directoryPlaces = remember(allDirectoryPlaces, directoryRegion) {
        if (directoryRegion == null) allDirectoryPlaces
        else allDirectoryPlaces.filter { it.region == directoryRegion }
    }
    val savedDirectoryPlaces = remember(directoryPlaces, allDirectoryPlaces, savedIds) {
        directoryPlaces.filter { it.id in savedIds }.ifEmpty {
            allDirectoryPlaces.filter { it.id in savedIds }
        }
    }
    val savedMappedCount = savedDirectoryPlaces.size
    val visibleDirectoryPlaces = if (showSavedOnly) savedDirectoryPlaces else directoryPlaces
    val supportServices = remember(profile.role, visibleDirectoryPlaces, savedIds) {
        if (profile.role == AccountRole.USER) {
            visibleDirectoryPlaces.map { place ->
                NearbySupportService(
                    id = place.id,
                    name = place.name,
                    address = place.address,
                    latitude = place.latitude!!,
                    longitude = place.longitude!!,
                    saved = place.id in savedIds,
                )
            }
        } else emptyList()
    }

    var selectedResource by remember(uid) { mutableStateOf<HotlineResource?>(null) }
    var showDirectoryList by remember(uid) { mutableStateOf(false) }
    val wt = LocalWalkthroughDirective.current
    var wtPopup by remember(uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(wt?.stepId, wt?.action) {
        if (wt?.action == "location_open_directory") { showDirectoryList = true; durationDialog = false; wtPopup = "dir" }
        else if (wt?.action == "location_open_duration") { durationDialog = true; showDirectoryList = false; wtPopup = "dur" }
        else if (wtPopup != null) { showDirectoryList = false; durationDialog = false; wtPopup = null }
    }

    selectedResource?.let { resource ->
        DirectoryPlaceDetailDialog(
            resource = resource,
            saved = resource.id in savedIds,
            onToggleSave = { SavedHotlineStore.toggle(context, uid, resource.id) },
            onDial = {
                hotlineDialNumber(resource.phoneUri)?.let { dial ->
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", dial, null)))
                    }
                }
            },
            onStartNavigation = {
                val lat = resource.latitude ?: return@DirectoryPlaceDetailDialog
                val lng = resource.longitude ?: return@DirectoryPlaceDetailDialog
                selectedResource = null
                controller.stopNavigation()
                controller.selectPrivateDestination(resource.name, lat, lng)
                controller.startNavigation(routeNotConfigured, routeUnavailable, routeFailed)
            },
            onDismiss = { selectedResource = null },
        )
    }

    val isUser = profile.role == AccountRole.USER
    val searchPlaces = if (isUser) directoryPlaces else emptyList()
    val search = rememberMapSearch(uid, origin)
    val results = rememberMapResults(search, searchPlaces)
    var sharingOpen by rememberSaveable(uid) { mutableStateOf(false) }

    fun choose(place: DestinationSuggestion) {
        focusManager.clearFocus()
        keyboard?.hide()
        sharingOpen = false
        search.choose(place)
        controller.selectPrivateDestination(place.title, place.latitude, place.longitude)
    }

    fun editSearch(text: String) {
        search.edit(text)
        controller.clearPrivateDestination()
        if (search.searching && sheetState.stop == MapSheetStop.Peek) sheetState.moveTo(MapSheetStop.Half)
    }

    fun submitSearch() {
        if (search.chosen != null) return
        keyboard?.hide()
        val first = results.firstOrNull()
        // Results for older text can still be listed while the newest lookup runs.
        if (first != null && !search.loading) choose(first)
        else search.resolve(
            find = { text ->
                DestinationAutocompleteClient.resolveFreeText(
                    context = context,
                    query = text,
                    directoryPlaces = searchPlaces,
                    proximityLatitude = origin?.latitude,
                    proximityLongitude = origin?.longitude,
                )
            },
            onFound = ::choose,
        )
    }

    fun directionsTo(place: DestinationSuggestion) {
        controller.stopNavigation()
        if (controller.state.ownPoint != null) {
            controller.selectPrivateDestination(place.title, place.latitude, place.longitude)
            controller.startNavigation(routeNotConfigured, routeUnavailable, routeFailed)
        } else {
            // Guidance starts by itself once the first position arrives. Selecting drops older queued directions.
            controller.selectPrivateDestination(place.title, place.latitude, place.longitude)
            controller.queuePrivateDestination(place.title, place.latitude, place.longitude, autoStart = true)
        }
    }

    fun openSharing() {
        fullScreenMap = false
        sharingOpen = true
        sheetState.moveTo(MapSheetStop.Half)
    }

    // The typed text outlives the choice when the activity is recreated, so match them up again.
    LaunchedEffect(search) {
        val kept = controller.state.privateDestination
        if (search.searching && kept != null && kept.name == search.query) search.choose(kept.asPlace())
    }

    val destination = state.privateDestination
    val chosen = search.chosen
    val place = chosen ?: destination?.asPlace()
    val routeToChosen = chosen == null ||
        (destination != null && chosen.latitude == destination.latitude && chosen.longitude == destination.longitude)
    val content = when {
        search.searching -> MapSheetContent.Results
        state.navigating && routeToChosen -> MapSheetContent.Route
        sharingOpen || place == null -> MapSheetContent.Home
        else -> MapSheetContent.Place
    }
    LaunchedEffect(content, sharingOpen) {
        val open = content == MapSheetContent.Results || (sharingOpen && content == MapSheetContent.Home)
        sheetState.moveTo(if (open) MapSheetStop.Half else MapSheetStop.Peek)
    }
    LaunchedEffect(sheetState.stop) { if (sheetState.stop == MapSheetStop.Peek) sharingOpen = false }

    val selectSupportMarker: (NearbySupportService) -> Unit = { service ->
        if (state.navigating) selectedResource = visibleDirectoryPlaces.firstOrNull { it.id == service.id }
        else choose(
            DestinationSuggestion(
                id = "dir:${service.id}",
                title = service.name,
                subtitle = service.address,
                latitude = service.latitude,
                longitude = service.longitude,
                kind = DestinationSuggestionKind.DirectoryPlace,
            ),
        )
    }
    val navigationTarget = destination ?: liveUsers.firstOrNull { it.uid == state.navigationTargetUid }
    val contactNames = profile.contacts.associate { it.linkedUid to it.name }
    val sharing = if (!isUser) null else FullScreenSharing(
        names = session.messages.friends.filter { it.uid in state.selected }
            .map { friend -> contactNames[friend.uid]?.takeIf(String::isNotBlank) ?: friend.username },
        expiresAt = state.expiresAt,
        onStop = controller::stopSharing,
        active = state.liveActive,
        onShare = ::openSharing,
    )
    val guiding = state.navigating && fullScreenMap

    // The last enabled handler wins: lower the sheet, then clear the search, then leave full screen.
    BackHandler(fullScreenMap) { fullScreenMap = false }
    BackHandler(!guiding && (search.searching || chosen != null)) { editSearch("") }
    BackHandler(!guiding && !fullScreenMap && content != MapSheetContent.Results && sheetState.stop != MapSheetStop.Peek) {
        sheetState.moveTo(MapSheetStop.Peek)
    }

    val showSheet = !fullScreenMap || content == MapSheetContent.Results || content == MapSheetContent.Place
    FullScreenLocationMap(
        points = points,
        ownPoint = displayedOwn,
        route = state.route,
        routeError = state.routeError,
        navigating = state.navigating,
        showOwnPointInBlue = state.navigating || !isUser,
        onExitFullScreen = { fullScreenMap = false },
        onStopNavigation = controller::stopNavigation,
        supportServices = supportServices,
        onSupportSelected = selectSupportMarker,
        headingUp = headingUp,
        headingState = mapHeadingState,
        onToggleHeadingUp = { headingUp = !headingUp },
        showSavedOnly = showSavedOnly,
        savedCount = savedMappedCount,
        onUserGesture = { if (headingUp) headingUp = false },
        sharing = sharing,
        fullScreen = fullScreenMap,
        onEnterFullScreen = { fullScreenMap = true },
        focusPlace = chosen?.let { it.latitude to it.longitude },
        sheetPeek = with(LocalDensity.current) { sheetState.heights.peek.toDp() },
        topBar = {
            Column(
                Modifier.fillMaxWidth().padding(top = OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                MapSearchBar(
                    query = search.query,
                    onEdit = ::editSearch,
                    onSubmit = ::submitSearch,
                    onBack = session.navigation::back,
                    modifier = Modifier.padding(start = 12.dp, end = LocalTopEndReserve.current + 12.dp)
                        .widthIn(max = 560.dp).fillMaxWidth(),
                )
                if (isUser && !fullScreenMap && content != MapSheetContent.Results) Box(Modifier.padding(horizontal = 12.dp)) {
                    DirectoryMapFilterRow(
                        visibleCount = visibleDirectoryPlaces.size,
                        savedMappedCount = savedMappedCount,
                        showSavedOnly = showSavedOnly,
                        headingUp = headingUp,
                        onToggleSavedOnly = { showSavedOnly = !showSavedOnly },
                        onToggleHeadingUp = { headingUp = !headingUp },
                        onOpenDirectoryList = { showDirectoryList = true },
                    )
                }
            }
        },
        sheet = if (!showSheet) null else ({ space ->
            MapSheet(
                state = sheetState,
                availableHeight = space.available,
                topReserve = space.topReserve,
                bottomClearance = space.bottomClearance,
                peek = {
                    if (sharing != null && (state.liveActive || content == MapSheetContent.Home)) LocationSharingBar(sharing)
                    MapProblems(state, foregroundDenied) {
                        permissionScope.launch {
                            if (requestMapAccess(retry = true)) controller.open(configuration) { true }
                        }
                    }
                    when (content) {
                        MapSheetContent.Results -> Text(
                            stringResource(R.string.map4_results),
                            Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        MapSheetContent.Route -> ActiveRouteCard(
                            state = state,
                            own = displayedOwn,
                            destinationName = navigationTarget?.name.orEmpty(),
                            onFullScreen = { fullScreenMap = true; headingUp = true },
                            onStop = controller::stopNavigation,
                        )
                        MapSheetContent.Place -> if (place != null) MapPlaceCard(
                            place = place,
                            ownPoint = origin,
                            routeProfile = state.routeProfile,
                            busy = state.routeWorking && !state.navigating,
                            onRouteProfile = controller::setRouteProfile,
                            onDirections = { directionsTo(place) },
                            onShare = if (isUser) ::openSharing else null,
                            onDetails = allDirectoryPlaces.firstOrNull { isUser && "dir:${it.id}" == place.id }
                                ?.let { resource -> { selectedResource = resource } },
                            onClose = { editSearch("") },
                        ) else Unit
                        MapSheetContent.Home -> if (!isUser) ContactNavigationChoices(
                            state = state,
                            liveUsers = liveUsers,
                            onTarget = controller::selectNavigationTarget,
                            onRouteProfile = controller::setRouteProfile,
                            onStart = { controller.startNavigation(routeNotConfigured, routeUnavailable, routeFailed) },
                        ) else Unit
                    }
                },
                content = {
                    if (content == MapSheetContent.Results) MapSearchResults(results, search.loading, origin, ::choose)
                    else if (isUser) {
                        if (requestBackgroundPermission != null) BackgroundLocationButton(
                            requestBackgroundPermission, explainBackground, { explainBackground = false },
                        )
                        MapSharingChoices(
                            accountId = uid,
                            state = state,
                            friends = session.messages.friends,
                            contactNames = contactNames,
                            loadingFriends = session.messages.loadingIndex,
                            canShare = !session.localMode,
                            onSelect = controller::selectContact,
                            onStart = { durationDialog = true },
                            onStop = controller::stopSharing,
                        )
                    } else {
                        Text(
                            stringResource(R.string.safe_contact_live_location_help),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                        )
                        SavedLocationSharingRow(state.staticSharing, !state.working && !session.localMode) {
                            controller.updateStaticSharing(configuration, it)
                        }
                    }
                },
            )
        }),
    )
    if (profile.role == AccountRole.USER && durationDialog) {
        ShareDurationDialog(
            inWindow = wtPopup == "dur",
            onDismiss = { durationDialog = false; wtPopup = null },
            onSelected = { durationMillis ->
                durationDialog = false; wtPopup = null
                controller.startSharing(configuration, durationMillis, requestPermission, permissionRequired, startFailed)
            },
        )
    }
    if (showDirectoryList) {
        DirectoryPlacesListDialog(
            places = visibleDirectoryPlaces,
            savedIds = savedIds,
            onToggleSave = { SavedHotlineStore.toggle(context, uid, it.id) },
            onSelect = {
                selectedResource = it
                showDirectoryList = false; wtPopup = null
            },
            inWindow = wtPopup == "dir",
            onDismiss = { showDirectoryList = false; wtPopup = null },
        )
    }
}

/** What the map sheet is about at the moment. */
private enum class MapSheetContent { Home, Results, Place, Route }

/** Shows a destination that did not come from the search as a place. */
private fun MapLocationPoint.asPlace() = DestinationSuggestion(
    id = uid,
    title = name,
    subtitle = "",
    latitude = latitude,
    longitude = longitude,
    kind = DestinationSuggestionKind.Address,
)

/**
 * Renders the searchable friend picker used to choose live location recipients.
 *
 * @param accountId Account whose search state is kept across recompositions.
 * @param friends Accepted friends that can receive the share.
 * @param contactNames The display names associated with sharing recipients.
 * @param selected UIDs of the friends currently chosen to receive location.
 * @param enabled False to disable the checkboxes and selection.
 * @param onSelectionChange Runs when the selected contacts change.
 */
@Composable
internal fun LocationShareFriendPicker(
    accountId: String,
    friends: List<Friend>,
    contactNames: Map<String, String>,
    selected: Set<String>,
    enabled: Boolean,
    onSelectionChange: (String, Boolean) -> Unit,
) {
    if (friends.isEmpty()) {
        Text(stringResource(R.string.location_no_friends), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    var query by rememberSaveable(accountId) { mutableStateOf("") }
    val search = query.trim().removePrefix("@")
    val matches = friends.filter { friend ->
        friend.username.contains(search, ignoreCase = true) ||
            contactNames[friend.uid].orEmpty().contains(search, ignoreCase = true)
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it.take(120) },
        modifier = Modifier.fillMaxWidth().testTag("location_friend_search"),
        label = { Text(stringResource(R.string.location_search_friends)) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        singleLine = true,
    )
    if (matches.isEmpty()) {
        Text(stringResource(R.string.location_no_matching_friends), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(search) { listState.scrollToItem(0) }
    val rowHeight = 56.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().height(rowHeight * minOf(3, matches.size))
            .oliveScrollbar(listState).testTag("location_friend_list"),
        state = listState,
    ) {
        items(matches, key = { it.uid }) { friend ->
            val checked = friend.uid in selected
            val contactName = contactNames[friend.uid]?.takeIf(String::isNotBlank)
            Row(
                Modifier.fillMaxWidth().height(rowHeight).testTag("location_friend_${friend.uid}")
                    .toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                        onSelectionChange(friend.uid, it)
                    }.padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                }
                OliveAvatar(contactName ?: friend.username, size = 36.dp)
                Spacer(Modifier.width(OliveSpace.md))
                Column(Modifier.weight(1f)) {
                    Text(contactName ?: friend.username, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (contactName != null) Text(
                        "@${friend.username}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
