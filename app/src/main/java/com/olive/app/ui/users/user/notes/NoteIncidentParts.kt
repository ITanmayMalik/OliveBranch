// Kind switch, date and time card, and place card for the note editor.
package com.olive.app.ui.users.user.notes

import android.Manifest
import android.content.pm.PackageManager
import com.olive.app.data.network.hasValidatedInternetConnection
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.location.AddressSuggestion
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSegmented
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.oliveEaseIn
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.location.InteractiveLocationMap

/** Segmented switcher choosing between a Note and an Incident report. */
@Composable
internal fun EntryKindSegmented(
    kind: PrivateEntryKind,
    onSelect: (PrivateEntryKind) -> Unit,
) {
    val options = listOf(PrivateEntryKind.Note, PrivateEntryKind.Incident)
    Box(Modifier.fillMaxWidth()) {
        OliveSegmented(
            options = listOf(stringResource(R.string.note), stringResource(R.string.incident)),
            selectedIndex = options.indexOf(kind),
            onSelect = { onSelect(options[it]) },
        )
        // The shared switch has no tag per option. These empty boxes only mark them, and taps pass through.
        Row(Modifier.matchParentSize()) {
            options.forEach {
                Box(Modifier.weight(1f).fillMaxHeight().testTag("private_kind_${it.name.lowercase()}"))
            }
        }
    }
}

/** Optional date and time of an incident. */
@Composable
internal fun IncidentTimeCard(
    incidentDate: String,
    incidentTime: String,
    enabled: Boolean,
    onDateChange: (String) -> Unit,
    onTimeChange: (String) -> Unit,
) {
    OliveSection(modifier = Modifier.walkthroughTarget("private_incident_fields")) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveIconBadge(Icons.Outlined.CalendarMonth, OliveTileColor.Honey, 42.dp)
                Text(
                    stringResource(R.string.notes_v4_when),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            IncidentDateTimeFields(
                date = incidentDate,
                time = incidentTime,
                enabled = enabled,
                onDateChange = onDateChange,
                onTimeChange = onTimeChange,
            )
        }
    }
}

/** Optional place of an incident, typed, picked from suggestions or dropped on the map. */
@Composable
internal fun IncidentPlaceCard(
    session: SessionViewModel,
    incidentLocation: String,
    incidentLatitude: Double?,
    incidentLongitude: Double?,
    incidentMapOpen: Boolean,
    locationSuggestions: List<AddressSuggestion>,
    locationSearchFailed: Boolean,
    currentLocationPoint: MapLocationPoint?,
    locationLookupFailed: Boolean,
    mapTitleFocus: FocusRequester,
    onLocationChange: (String) -> Unit,
    onSelectSuggestion: (AddressSuggestion) -> Unit,
    onRetryLocationSearch: () -> Unit,
    onToggleMap: () -> Unit,
    onPickMapPoint: (Double, Double) -> Unit,
) {
    val uiText = rememberResourceText()
    OliveSection {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveIconBadge(Icons.Outlined.LocationOn, OliveTileColor.Sky, 42.dp)
                Text(
                    stringResource(R.string.incident_location),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
            }
            OutlinedTextField(
                value = incidentLocation,
                onValueChange = onLocationChange,
                label = { Text(stringResource(R.string.incident_location)) },
                shape = MaterialTheme.shapes.medium,
                colors = oliveTextFieldColors(),
                enabled = !session.busy,
                singleLine = true,
                trailingIcon = {
                    IconButton(
                        onClick = onToggleMap,
                        enabled = !session.busy,
                        modifier = Modifier.testTag("incident_location_pin"),
                    ) {
                        Icon(
                            Icons.Outlined.Map,
                            stringResource(R.string.incident_pin_title),
                            tint = if (incidentMapOpen) MaterialTheme.colorScheme.primary else Muted,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
                    .testTag("incident_location")
                    .keepVisibleWhileTyping(),
            )
            locationSuggestions.forEach { suggestion ->
                OutlinedButton(
                    onClick = { onSelectSuggestion(suggestion) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        listOf(suggestion.primary, suggestion.secondary)
                            .filter(String::isNotBlank).joinToString(", "),
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (locationSearchFailed) {
                val searchContext = LocalContext.current
                OliveNotice(
                    text = uiText(
                        if (hasValidatedInternetConnection(searchContext)) R.string.incident_no_address_suggestions
                        else R.string.ft_address_offline,
                    ),
                    icon = Icons.Outlined.ErrorOutline,
                    tint = OliveTileColor.Honey,
                    modifier = Modifier.oliveEaseIn().semantics { liveRegion = LiveRegionMode.Polite },
                    actions = {
                        OutlinedButton(onClick = onRetryLocationSearch) {
                            Text(uiText(R.string.retry))
                        }
                    },
                )
            }
            if (incidentMapOpen) {
                Spacer(Modifier.height(OliveSpace.xs))
                Text(
                    stringResource(R.string.incident_pin_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("incident_map_title")
                        .focusRequester(mapTitleFocus).focusable().semantics {
                            heading()
                            paneTitle = uiText(R.string.incident_pin_title)
                        },
                )
                if (locationLookupFailed) {
                    val lookupContext = LocalContext.current
                    OliveNotice(
                        text = stringResource(
                            when {
                                ContextCompat.checkSelfPermission(
                                    lookupContext,
                                    Manifest.permission.ACCESS_COARSE_LOCATION,
                                ) != PackageManager.PERMISSION_GRANTED -> R.string.ft_location_permission_off
                                else -> R.string.incident_location_lookup_failed
                            },
                        ),
                        icon = Icons.Outlined.LocationOff,
                        tint = OliveTileColor.Honey,
                        modifier = Modifier.oliveEaseIn().semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                // Keeps this list item alive, so scrolling past the map does not load it again.
                val pinnable = LocalPinnableContainer.current
                DisposableEffect(pinnable) {
                    val pin = pinnable?.pin()
                    onDispose { pin?.release() }
                }
                val selected = incidentLatitude?.let { lat -> incidentLongitude?.let { lat to it } }
                val own = currentLocationPoint?.takeIf { !it.lastKnown }
                    ?: session.locationMap.state.displayedOwn(session.accountRole)
                    ?: currentLocationPoint
                InteractiveLocationMap(
                    points = incidentMapPoints(selected, own, stringResource(R.string.incident_location)),
                    selectedLocation = selected,
                    onSelectedLocationChange = onPickMapPoint,
                    modifier = Modifier.fillMaxWidth().height(280.dp)
                        .clip(MaterialTheme.shapes.large)
                        .border(1.dp, OliveHairline, MaterialTheme.shapes.large)
                        .testTag("incident_location_map"),
                )
            }
        }
    }
}

/**
 * Points for the incident map. Its camera goes to the first point it receives, so a place saved earlier comes first
 * and a late location fix never pulls the map away from a pin that was just dropped.
 */
@Composable
private fun incidentMapPoints(
    selected: Pair<Double, Double>?,
    own: MapLocationPoint?,
    placeName: String,
): List<MapLocationPoint> {
    val openedAt = remember { selected }
    var ownShown by remember { mutableStateOf(false) }
    val showOwn = openedAt == null && own != null && (ownShown || selected == null)
    LaunchedEffect(showOwn) { if (showOwn) ownShown = true }
    return when {
        showOwn -> listOfNotNull(own)
        openedAt != null && selected == openedAt ->
            listOf(MapLocationPoint("incident_place", placeName, openedAt.first, openedAt.second, 0L, live = false))
        else -> emptyList()
    }
}
