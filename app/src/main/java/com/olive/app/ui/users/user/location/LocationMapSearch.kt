// Search for the map: the floating field, results that update while typing, and the chosen place.
package com.olive.app.ui.users.user.location

import androidx.compose.ui.platform.LocalLocale
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.shared.OliveSheet
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.PersonPinCircle
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.location.DestinationAutocompleteClient
import com.olive.app.data.location.DestinationSuggestion
import com.olive.app.data.location.DestinationSuggestionKind
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.location.RouteProfile
import com.olive.app.data.location.localDestinationSuggestions
import com.olive.app.data.location.parseCoordinates
import com.olive.app.data.location.supportDistanceMeters
import com.olive.app.data.safety.HotlineResource
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.OliveArrive
import com.olive.app.ui.shared.isMotionEnabled
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext
import com.olive.app.ui.shared.walkthroughTarget
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/** Search text, online results and the chosen place, shared by the search bar and the sheet. */
@Stable
internal class MapSearch(private val text: MutableState<String>, private val scope: CoroutineScope) {
    val query: String get() = text.value
    var chosen by mutableStateOf<DestinationSuggestion?>(null)
        private set
    /** Online matches. Older ones stay until newer ones arrive, so the list does not flicker. */
    var online by mutableStateOf<List<DestinationSuggestion>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    private var submit: Job? = null
    private var resets = 0

    /** Whether the user is looking for a place and has not picked one yet. */
    val searching: Boolean get() = chosen == null && query.isNotBlank()

    /** Text worth sending to the address service, or blank when nothing should be looked up. */
    private val lookupText: String
        get() = query.trim().takeIf { searching && it.length >= 2 && parseCoordinates(it) == null }.orEmpty()

    /** Changes the text. Results are dropped at once when the new text cannot have any. */
    fun edit(value: String) {
        submit?.cancel()
        submit = null
        chosen = null
        text.value = value.take(180)
        if (lookupText.isEmpty()) {
            resets++
            online = emptyList()
            loading = false
        }
    }

    /** Picks one place and closes the results. */
    fun choose(place: DestinationSuggestion) {
        submit?.cancel()
        submit = null
        resets++
        chosen = place
        text.value = place.title
        online = emptyList()
        loading = false
    }

    /**
     * Looks up addresses while the user types. One lookup runs at a time and always finishes, then the
     * newest text is looked up, so results keep updating during fast typing.
     */
    suspend fun watch(lookup: suspend (String) -> List<DestinationSuggestion>) {
        snapshotFlow { lookupText }.conflate().collect { typed ->
            if (typed.isEmpty()) return@collect
            loading = true
            do {
                delay(50.milliseconds)
                val asked = lookupText
                val started = resets
                val found = try {
                    if (asked.isEmpty()) emptyList() else lookup(asked)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    emptyList()
                }
                val current = lookupText
                when {
                    // The text was cleared meanwhile, so this answer belongs to an older search.
                    current.isEmpty() || started != resets -> Unit
                    // An empty answer for older text must not clear results while the newest lookup is still due.
                    found.isNotEmpty() || current == asked -> online = found
                }
            } while (current != asked || started != resets)
            loading = false
        }
    }

    /** Resolves the typed text when the keyboard's search key is pressed before any result is listed. */
    fun resolve(find: suspend (String) -> DestinationSuggestion?, onFound: (DestinationSuggestion) -> Unit) {
        val asked = query.trim()
        if (asked.isEmpty() || submit?.isActive == true) return
        submit = scope.launch {
            val found = try {
                find(asked)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            submit = null
            if (found != null && searching && query.trim() == asked) onFound(found)
        }
    }
}

/** Joins instant matches with online ones and removes repeats of the same spot. */
internal fun mergeMapResults(
    local: List<DestinationSuggestion>,
    online: List<DestinationSuggestion>,
): List<DestinationSuggestion> = (local + online).distinctBy { "${it.latitude},${it.longitude}" }.take(MAX_RESULTS)

/**
 * Remembers the search for one account and keeps its online results up to date.
 *
 * @param ownerUid Account the text belongs to.
 * @param ownPoint Current position, used only to rank nearby results first.
 */
@Composable
internal fun rememberMapSearch(ownerUid: String, ownPoint: MapLocationPoint?): MapSearch {
    val text = rememberSaveable(ownerUid) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val search = remember(text, scope) { MapSearch(text, scope) }
    val near by rememberUpdatedState(ownPoint)
    LaunchedEffect(search) {
        search.watch { typed ->
            DestinationAutocompleteClient.suggest(
                query = typed,
                proximityLatitude = near?.latitude,
                proximityLongitude = near?.longitude,
                includePlaces = true,
            )
        }
    }
    return search
}

/** Instant matches plus the latest online ones for the current text. */
@Composable
internal fun rememberMapResults(search: MapSearch, directoryPlaces: List<HotlineResource>): List<DestinationSuggestion> {
    if (!search.searching) return emptyList()
    val coordinates = stringResource(R.string.location_gps_coordinates_label, "%1\$s")
    val coordinatesHelp = stringResource(R.string.location_gps_coordinates_hint)
    val locale = LocalLocale.current.platformLocale
    val local = remember(search.query, directoryPlaces, coordinates, coordinatesHelp, locale) {
        localDestinationSuggestions(
            query = search.query,
            directoryPlaces = directoryPlaces,
            coordinateTitle = { String.format(locale, coordinates, it) },
            coordinateSubtitle = coordinatesHelp,
        )
    }
    return remember(local, search.online) { mergeMapResults(local, search.online) }
}

/**
 * Search field that floats over the map, with the back button inside it and an optional attached dropdown.
 *
 * @param onEdit Receives every change to the text.
 * @param onSubmit Runs when the keyboard's search key is pressed.
 * @param dropdown Attached search results shown directly beneath the field while searching, or null when closed.
 */
@Composable
internal fun MapSearchBar(
    query: String,
    onEdit: (String) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    dropdown: (@Composable () -> Unit)? = null,
) {
    val open = dropdown != null
    val shape = if (open) RoundedCornerShape(24.dp) else OlivePill
    Surface(
        modifier = modifier
            .walkthroughTarget("map_gps_destination_card")
            .testTag("map_gps_destination_card")
            .oliveLayer(OliveLevel.Floating, shape, rim = LocalOliveDark.current),
        shape = shape,
        color = RaisedPaper,
        contentColor = Ink,
    ) {
        // The results unfold from the field instead of jumping open.
        val context = LocalContext.current
        val motion = remember(context) { isMotionEnabled(context) }
        Column(Modifier.fillMaxWidth().then(if (motion) Modifier.animateContentSize(tween(260, easing = OliveArrive)) else Modifier)) {
            Row(Modifier.padding(start = OliveSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                OliveIconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("location_back")) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), Modifier.size(24.dp))
                }
                TextField(
                    value = query,
                    onValueChange = onEdit,
                    placeholder = {
                        Text(
                            stringResource(R.string.map4_search_hint),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Muted,
                        )
                    },
                    trailingIcon = if (query.isEmpty()) null else ({
                        OliveIconButton(
                            onClick = { onEdit("") },
                            modifier = Modifier.size(48.dp).testTag("map_search_clear"),
                        ) { Icon(Icons.Outlined.Clear, stringResource(R.string.map4_clear_search), Modifier.size(24.dp)) }
                    }),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = Ink),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary,
                        focusedTextColor = Ink,
                        unfocusedTextColor = Ink,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier.weight(1f).testTag("map_gps_destination_input"),
                )
            }
            if (dropdown != null) {
                HorizontalDivider(color = OliveHairline)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs)
                        .testTag("map_search_dropdown"),
                ) {
                    dropdown()
                }
            }
        }
    }
}

/**
 * Lists the places that match the search.
 *
 * @param ownPoint Current position, used to show how far away each place is.
 * @param onChoose Receives the tapped place.
 */
@Composable
internal fun MapSearchResults(
    results: List<DestinationSuggestion>,
    loading: Boolean,
    ownPoint: MapLocationPoint?,
    onChoose: (DestinationSuggestion) -> Unit,
) {
    if (results.isEmpty()) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = OliveSpace.md),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            AccessibleMessage(
                stringResource(if (loading) R.string.location_gps_searching else R.string.map4_no_results),
                color = Muted,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (loading) LoadingSkeleton(SkeletonLayout.Action)
        }
        return
    }
    Column(Modifier.fillMaxWidth()) {
        results.forEachIndexed { index, place ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp), color = OliveHairline)
            val source = rememberOliveInteraction()
            Surface(
                onClick = { onChoose(place) },
                interactionSource = source,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .olivePress(source, depth = .016f)
                    .oliveAppear(index)
                    .testTag("map_gps_suggestion_$index"),
                shape = MaterialTheme.shapes.medium,
                color = Color.Transparent,
                contentColor = Ink,
            ) {
                Row(
                    Modifier.heightIn(min = 64.dp).padding(horizontal = OliveSpace.xs, vertical = OliveSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    MapPlaceBadge(place.kind)
                    Column(Modifier.weight(1f)) {
                        Text(
                            place.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (place.subtitle.isNotBlank()) Text(
                            place.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Muted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    distanceTo(place, ownPoint)?.let {
                        Text(it, style = MaterialTheme.typography.labelLarge, color = Muted)
                    }
                }
            }
        }
    }
}

/**
 * Shows the chosen place with its actions.
 *
 * @param routeProfile Travel mode used for directions.
 * @param busy Whether a route is being requested.
 * @param onShare Opens location sharing, or null for accounts that cannot share live location.
 * @param onDetails Opens the directory entry, or null when the place is not in the directory.
 * @param onClose Clears the place.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MapPlaceCard(
    place: DestinationSuggestion,
    ownPoint: MapLocationPoint?,
    routeProfile: RouteProfile = RouteProfile.WALKING,
    busy: Boolean,
    onRouteProfile: (RouteProfile) -> Unit = {},
    onDirections: () -> Unit,
    onShare: (() -> Unit)?,
    onDetails: (() -> Unit)?,
    onClose: () -> Unit,
) {
    OliveBlock(OliveTint.Sky, Modifier.oliveAppear(0).testTag("map_place_card")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MapPlaceBadge(place.kind)
            Column(Modifier.weight(1f)) {
                Text(
                    place.title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val details = listOfNotNull(
                    place.subtitle.takeIf(String::isNotBlank),
                    distanceTo(place, ownPoint)?.let { stringResource(R.string.map4_distance_away, it) },
                )
                if (details.isNotEmpty()) Text(
                    details.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
            OliveIconButton(onClick = onClose, modifier = Modifier.size(48.dp).testTag("map_place_close")) {
                Icon(Icons.Outlined.Close, stringResource(R.string.close), Modifier.size(24.dp))
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveButton(onClick = onDirections, enabled = !busy, modifier = Modifier.testTag("map_gps_start_route")) {
                MapButtonLabel(Icons.Outlined.Navigation, stringResource(R.string.map4_directions))
            }
            if (onShare != null) OliveFilledTonalButton(
                onClick = onShare,
                border = null,
                modifier = Modifier.testTag("map_place_share"),
            ) {
                MapButtonLabel(Icons.Outlined.PersonPinCircle, stringResource(R.string.map4_share_location))
            }
            if (onDetails != null) OliveFilledTonalButton(
                onClick = onDetails,
                border = null,
                modifier = Modifier.testTag("map_place_details"),
            ) {
                MapButtonLabel(Icons.Outlined.Info, stringResource(R.string.map4_details))
            }
        }
    }
}

/**
 * Asks how the user will travel before directions start.
 *
 * @param onPick Receives the chosen travel mode.
 * @param onDismiss Closes the question without starting anything.
 */
@Composable
internal fun TravelModeSheet(onPick: (RouteProfile) -> Unit, onDismiss: () -> Unit) {
    OliveSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.map_fb_travel_title),
        quickExit = LocalQuickExit.current,
    ) {
        OliveButton(
            onClick = { onPick(RouteProfile.WALKING) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("map_travel_walk"),
        ) { MapButtonLabel(Icons.AutoMirrored.Outlined.DirectionsWalk, stringResource(R.string.location_route_walking)) }
        OliveFilledTonalButton(
            onClick = { onPick(RouteProfile.DRIVING) },
            border = null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("map_travel_drive"),
        ) { MapButtonLabel(Icons.Outlined.DirectionsCar, stringResource(R.string.location_route_driving)) }
    }
}

/** Whether the map's destination field is being typed in. Quick Exit stays out of the way meanwhile. */
internal object MapSearchTyping {
    var active by mutableStateOf(false)
}

/** Icon and label used inside the map's buttons. */
@Composable
internal fun MapButtonLabel(icon: ImageVector, label: String) {
    Icon(icon, null, Modifier.size(24.dp))
    Spacer(Modifier.width(OliveSpace.sm))
    Text(label, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun MapPlaceBadge(kind: DestinationSuggestionKind) {
    val (icon, tint) = when (kind) {
        DestinationSuggestionKind.Coordinates -> Icons.Outlined.MyLocation to OliveTileColor.Sky
        DestinationSuggestionKind.DirectoryPlace -> Icons.Outlined.LocationOn to OliveTileColor.Teal
        DestinationSuggestionKind.BusinessOrLandmark -> Icons.Outlined.Storefront to OliveTileColor.Honey
        DestinationSuggestionKind.Address -> Icons.Outlined.LocationOn to OliveTileColor.Rose
    }
    OliveIconBadge(icon, tint, 40.dp)
}

/** Straight-line distance to a place, or null while the position is unknown. */
private fun distanceTo(place: DestinationSuggestion, ownPoint: MapLocationPoint?): String? = ownPoint?.let {
    formatRouteDistance(supportDistanceMeters(it.latitude, it.longitude, place.latitude, place.longitude))
}

private const val MAX_RESULTS = 8
