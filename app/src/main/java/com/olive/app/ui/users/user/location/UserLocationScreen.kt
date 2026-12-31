// The map page: search, live location sharing, support places and guidance over one map.
package com.olive.app.ui.users.user.location

import androidx.compose.ui.platform.LocalResources
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.location.DestinationAutocompleteClient
import com.olive.app.data.location.DestinationSuggestion
import com.olive.app.data.location.DestinationSuggestionKind
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.NearbySupportService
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
import com.olive.app.ui.shared.oliveTextFieldColors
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
    val resources = LocalResources.current
    val profile = session.profile ?: return
    val uid = session.coverAccountId ?: return
    val wt = LocalWalkthroughDirective.current
    val touring = wt != null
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
        if (touring) {
            fun granted(permission: String) =
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            val allowed = granted(Manifest.permission.ACCESS_COARSE_LOCATION) || granted(Manifest.permission.ACCESS_FINE_LOCATION)
            foregroundDenied = !allowed
            return allowed
        }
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
    var headingUp by rememberSaveable(uid) { mutableStateOf(true) }

    val configuration = LocationMapConfiguration(
        AccountIdentity(uid, profile.username), profile, session.messages.friends,
        session.localMode, youLabel, savedLocationLabel,
    )
    val alwaysViewer = remember { Any() }
    LaunchedEffect(controller, uid, profile, session.messages.friends, youLabel, savedLocationLabel, session.localMode, touring) {
        controller.open(configuration) { requestMapAccess() }
        controller.always.open(alwaysViewer, configuration)
    }
    DisposableEffect(controller) { onDispose { controller.closeMap(); controller.always.close(alwaysViewer) } }

    val state = controller.state
    val sheetState = rememberMapSheetState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val displayedOwn = state.displayedOwn(profile.role)
    val stayNames = profile.contacts.filter { it.safeToStay && it.linkedUid.isNotBlank() }
        .associate { it.linkedUid to it.name }
    val stayMarker = stringResource(R.string.contacts_fb_stay_marker, "%1\$s")
    // A shared location belonging to a safe to stay contact says so on its marker.
    val contactPoints = if (profile.role != AccountRole.USER) state.contacts else state.contacts.map { point ->
        stayNames[point.uid]?.let { name ->
            point.copy(name = String.format(stayMarker, name.ifBlank { point.name }))
        } ?: point
    }
    val points = listOfNotNull(displayedOwn, state.privateDestination) + contactPoints
    val liveUsers = state.contacts.filter { it.live }
    val origin = state.ownPoint

    // Guidance opens in full screen and returns to normal heading-up browsing when it ends.
    var wasNavigating by rememberSaveable(uid) { mutableStateOf(false) }
    LaunchedEffect(state.navigating) {
        if (state.navigating == wasNavigating) return@LaunchedEffect
        wasNavigating = state.navigating
        headingUp = true
        fullScreenMap = state.navigating
        if (state.navigating) focusManager.clearFocus()
    }

    val liveHeadingState = rememberDeviceHeadingState(
        enabled = true,
        latitude = origin?.latitude,
        longitude = origin?.longitude,
        gpsBearing = if (state.navigating) state.ownBearing else null,
        gpsSpeedMetersPerSecond = if (state.navigating) state.ownSpeedMps else null,
    )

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
    var wtPopup by remember(uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(wt?.stepId, wt?.action) {
        if (wt?.action == "location_open_directory") { showDirectoryList = true; durationDialog = false; wtPopup = "dir" }
        else if (wt?.action == "location_open_duration") { durationDialog = true; showDirectoryList = false; wtPopup = "dur" }
        else if (wtPopup != null) { showDirectoryList = false; durationDialog = false; wtPopup = null }
    }

    val isUser = profile.role == AccountRole.USER
    val searchPlaces = if (isUser) directoryPlaces else emptyList()
    val search = rememberMapSearch(uid, origin)
    val results = rememberMapResults(search, searchPlaces)
    var sharingOpen by rememberSaveable(uid) { mutableStateOf(false) }

    // Directions always ask walk or drive first. This holds what starts once the user has answered.
    var travelAsk by remember(uid) { mutableStateOf<(() -> Unit)?>(null) }
    var awaitingFix by remember(uid) { mutableStateOf(false) }

    fun choose(place: DestinationSuggestion) {
        focusManager.clearFocus()
        keyboard?.hide()
        sharingOpen = false
        awaitingFix = false
        // A new destination replaces the guidance that was running to the old one.
        if (controller.state.navigating) controller.stopNavigation()
        search.choose(place)
        controller.selectPrivateDestination(place.title, place.latitude, place.longitude)
    }

    fun beginGuidance() {
        controller.startNavigation(routeNotConfigured, routeUnavailable, routeFailed)
        if (controller.state.navigating) {
            focusManager.clearFocus()
            fullScreenMap = true
            headingUp = true
        }
    }

    fun askTravel(start: () -> Unit) {
        focusManager.clearFocus()
        keyboard?.hide()
        travelAsk = start
    }

    fun editSearch(text: String) {
        awaitingFix = false
        search.edit(text)
        controller.clearPrivateDestination()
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

    fun guideTo(name: String, latitude: Double, longitude: Double) {
        sharingOpen = false
        controller.selectPrivateDestination(name, latitude, longitude)
        if (controller.state.ownPoint != null) beginGuidance()
        else {
            // Guidance starts by itself once the first position arrives. Selecting drops older queued directions.
            awaitingFix = true
            controller.queuePrivateDestination(name, latitude, longitude, autoStart = true)
        }
    }

    fun directionsTo(place: DestinationSuggestion) = askTravel { guideTo(place.title, place.latitude, place.longitude) }

    // Directions queued here or from another page. Those from another page still need the travel mode.
    LaunchedEffect(origin != null, state.privateDestination) {
        if (controller.consumePendingAutoStart()) {
            if (search.query != controller.state.privateDestination?.name) search.edit("")
            if (awaitingFix) {
                awaitingFix = false
                beginGuidance()
            } else askTravel(::beginGuidance)
        }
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
                askTravel {
                    // The search still holds the old place, which would keep its card on screen.
                    search.edit("")
                    guideTo(resource.name, lat, lng)
                }
            },
            onDismiss = { selectedResource = null },
        )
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
        state.navigating && routeToChosen -> MapSheetContent.Route
        sharingOpen || place == null -> MapSheetContent.Home
        else -> MapSheetContent.Place
    }
    LaunchedEffect(content, sharingOpen) {
        val open = sharingOpen && content == MapSheetContent.Home
        sheetState.moveTo(if (open) MapSheetStop.Half else MapSheetStop.Peek)
    }
    LaunchedEffect(sheetState.stop) { if (sheetState.stop == MapSheetStop.Peek) sharingOpen = false }

    var searchFocused by remember { mutableStateOf(false) }
    val typingDestination = WindowInsets.ime.getBottom(LocalDensity.current) > 0 && (searchFocused || search.searching)
    DisposableEffect(typingDestination) {
        MapSearchTyping.active = typingDestination
        onDispose { MapSearchTyping.active = false }
    }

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
    var alwaysAsk by remember(uid) { mutableStateOf<Friend?>(null) }
    fun nameOf(contactUid: String) = contactNames[contactUid]?.takeIf(String::isNotBlank)
        ?: session.messages.friends.firstOrNull { it.uid == contactUid }?.username ?: resources.getString(R.string.location_always_someone)
    val sharing = if (!isUser) null else FullScreenSharing(
        names = session.messages.friends.filter { it.uid in state.selected }
            .map { friend -> contactNames[friend.uid]?.takeIf(String::isNotBlank) ?: friend.username },
        expiresAt = state.expiresAt,
        onStop = controller::stopSharing,
        active = state.liveActive,
        onShare = ::openSharing,
        lastKnown = state.lastKnown,
        always = alwaysLines(controller.always.shares, ::nameOf, controller.always::turnOff),
    )
    val guiding = state.navigating && fullScreenMap

    // The last enabled handler wins: clear search or place, then lower the sheet, then leave full screen.
    BackHandler(fullScreenMap) { fullScreenMap = false }
    BackHandler(!guiding && !fullScreenMap && !search.searching && sheetState.stop != MapSheetStop.Peek) {
        sheetState.moveTo(MapSheetStop.Peek)
    }
    BackHandler(!guiding && (search.searching || chosen != null)) { editSearch("") }

    // A saved contact opened from the contacts page: its address, or the location they share.
    var awaitedContact by remember(uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(controller) {
        val request = controller.takeContactPlace() ?: return@LaunchedEffect
        if (request.address.isBlank()) {
            awaitedContact = request.uid
            sharingOpen = true
            return@LaunchedEffect
        }
        search.edit(request.address)
        search.resolve(
            find = { text ->
                DestinationAutocompleteClient.resolveFreeText(
                    context = context,
                    query = text,
                    directoryPlaces = emptyList(),
                    proximityLatitude = controller.state.ownPoint?.latitude,
                    proximityLongitude = controller.state.ownPoint?.longitude,
                )
            },
            onFound = { found ->
                choose(found)
                if (request.directions) directionsTo(found)
            },
        )
    }
    LaunchedEffect(awaitedContact, contactPoints) {
        val point = contactPoints.firstOrNull { it.uid == awaitedContact } ?: return@LaunchedEffect
        awaitedContact = null
        choose(point.asPlace())
    }

    val showSheet = !fullScreenMap || content == MapSheetContent.Place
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
        headingState = liveHeadingState,
        onToggleHeadingUp = { headingUp = !headingUp },
        showSavedOnly = showSavedOnly,
        savedCount = savedMappedCount,
        sharing = sharing,
        fullScreen = fullScreenMap,
        onEnterFullScreen = { fullScreenMap = true },
        focusPlace = chosen?.let { it.latitude to it.longitude },
        sheetPeek = with(LocalDensity.current) { sheetState.heights.peek.toDp() },
        freezeTopChrome = search.searching,
        topBar = {
            Column(
                Modifier.fillMaxWidth().padding(top = OliveSpace.sm, bottom = if (search.searching) OliveSpace.sm else 0.dp),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                MapSearchBar(
                    query = search.query,
                    onEdit = ::editSearch,
                    onSubmit = ::submitSearch,
                    onBack = session.navigation::back,
                    modifier = Modifier
                        // Quick Exit is away while typing here, so the field and its results use the full width.
                        .padding(start = 12.dp, end = (if (typingDestination) 0.dp else LocalTopEndReserve.current) + 12.dp)
                        .widthIn(max = 560.dp).fillMaxWidth()
                        .onFocusChanged { searchFocused = it.hasFocus },
                    dropdown = if (!search.searching) null else ({
                        MapSearchResults(results, search.loading, origin, ::choose)
                    }),
                )
                if (isUser && !fullScreenMap && !search.searching) Box(Modifier.padding(horizontal = 12.dp)) {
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
                    if (sharing != null && (sharing.visibleToOthers || content == MapSheetContent.Home)) LocationSharingBar(sharing)
                    MapProblems(state, foregroundDenied) {
                        permissionScope.launch {
                            if (requestMapAccess(retry = true)) controller.open(configuration) { true }
                        }
                    }
                    when (content) {
                        MapSheetContent.Route -> ActiveRouteCard(
                            state = state,
                            own = displayedOwn,
                            destinationName = navigationTarget?.name.orEmpty(),
                            onFullScreen = { fullScreenMap = true },
                            onStop = controller::stopNavigation,
                        )
                        MapSheetContent.Place -> if (place != null) MapPlaceCard(
                            place = place,
                            ownPoint = origin,
                            busy = state.routeWorking && !state.navigating,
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
                            onStart = { askTravel(::beginGuidance) },
                        ) else Unit
                    }
                },
                content = {
                    if (isUser) {
                        if (requestBackgroundPermission != null) BackgroundLocationButton(
                            requestPermission = { if (touring) false else requestBackgroundPermission() },
                            autoExplain = explainBackground,
                            onExplained = { explainBackground = false },
                        )
                        SafeToStayPlaces(
                            names = stayNames,
                            points = state.contacts,
                            onShow = { point -> choose(point.asPlace()) },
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
                            always = AlwaysToggles(
                                shares = controller.always.shares.associateBy { it.contactUid },
                                enabled = !touring && !session.localMode && !state.working && controller.always.working == null,
                                error = controller.always.error,
                                onTurnOn = { alwaysAsk = it },
                                onTurnOff = { share -> controller.always.turnOff(listOf(share)) },
                            ),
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
    travelAsk?.let { start ->
        TravelModeSheet(
            onPick = { mode ->
                travelAsk = null
                controller.stopNavigation()
                controller.setRouteProfile(mode)
                start()
            },
            onDismiss = { travelAsk = null },
        )
    }
    if (profile.role == AccountRole.USER && durationDialog) {
        ShareDurationDialog(
            inWindow = touring || wtPopup == "dur",
            onDismiss = { durationDialog = false; wtPopup = null },
            onSelected = { durationMillis ->
                durationDialog = false; wtPopup = null
                if (!touring) controller.startSharing(configuration, durationMillis, requestPermission, permissionRequired, startFailed)
            },
        )
    }
    alwaysAsk?.let { friend ->
        AlwaysShareDialog(
            name = nameOf(friend.uid),
            onDismiss = { alwaysAsk = null },
            onConfirm = {
                alwaysAsk = null
                controller.selectContact(friend.uid, false)
                controller.always.turnOn(configuration, friend, requestPermission, permissionRequired, startFailed)
            },
        )
    }
    if (showDirectoryList) {
        DirectoryPlacesListDialog(
            places = visibleDirectoryPlaces,
            savedIds = savedIds,
            onToggleSave = { if (!touring) SavedHotlineStore.toggle(context, uid, it.id) },
            onSelect = {
                if (!touring) selectedResource = it
                showDirectoryList = false; wtPopup = null
            },
            inWindow = touring || wtPopup == "dir",
            onDismiss = { showDirectoryList = false; wtPopup = null },
        )
    }
}

/** What the map sheet is about at the moment. */
private enum class MapSheetContent { Home, Place, Route }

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
 * @param always Shows a switch next to each name for sharing without an end.
 */
@Composable
internal fun LocationShareFriendPicker(
    accountId: String,
    friends: List<Friend>,
    contactNames: Map<String, String>,
    selected: Set<String>,
    enabled: Boolean,
    onSelectionChange: (String, Boolean) -> Unit,
    always: AlwaysToggles? = null,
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
        colors = oliveTextFieldColors(),
    )
    if (matches.isEmpty()) {
        Text(stringResource(R.string.location_no_matching_friends), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(search) { listState.scrollToItem(0) }
    if (always != null) Text(stringResource(R.string.location_always_hint), style = MaterialTheme.typography.bodySmall, color = Muted)
    val rowHeight = 56.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    LazyColumn(
        modifier = Modifier.fillMaxWidth().height(rowHeight * minOf(3, matches.size))
            .oliveScrollbar(listState).testTag("location_friend_list"),
        state = listState,
    ) {
        items(matches, key = { it.uid }) { friend ->
            val share = always?.shares?.get(friend.uid)
            val checked = friend.uid in selected
            // Someone who always gets the location needs no share for a time.
            val selectable = enabled && share?.turnedOn != true
            val contactName = contactNames[friend.uid]?.takeIf(String::isNotBlank)
            Row(
                Modifier.fillMaxWidth().height(rowHeight).clip(MaterialTheme.shapes.medium)
                    .testTag("location_friend_${friend.uid}")
                    .toggleable(checked, enabled = selectable, role = Role.Checkbox) {
                        onSelectionChange(friend.uid, it)
                    }.padding(end = OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Checkbox(checked = checked, onCheckedChange = null, enabled = selectable)
                }
                OliveAvatar(contactName ?: friend.username, size = 32.dp)
                Spacer(Modifier.width(OliveSpace.md))
                Column(Modifier.weight(1f)) {
                    Text(contactName ?: friend.username, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (share != null) Text(
                        shortSharingText(share), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    ) else if (contactName != null) Text(
                        "@${friend.username}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (always != null) AlwaysSwitch(contactName ?: friend.username, friend, share, always)
            }
        }
    }
}
