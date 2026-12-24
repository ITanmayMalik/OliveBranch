// Kind switch, date and time card, and place card for the note editor.
package com.olive.app.ui.users.user.notes

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.location.AddressSuggestion
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSegmentThumb
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTrack
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.keepVisibleWhileTyping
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
    val uiText = rememberResourceText()
    val options = remember { listOf(PrivateEntryKind.Note, PrivateEntryKind.Incident) }
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val thumbColor = OliveSegmentThumb
    val thumbShape = MaterialTheme.shapes.small
    val position by animateFloatAsState(
        targetValue = if (kind == PrivateEntryKind.Incident) 1f else 0f,
        animationSpec = if (motion) spring(dampingRatio = .82f, stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "Entry kind segment",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(OliveTrack)
            .padding(3.dp)
            .selectableGroup()
            .height(IntrinsicSize.Min)
            .drawBehind {
                val width = size.width / 2f
                val x = if (layoutDirection == LayoutDirection.Ltr) position * width else size.width - (position + 1f) * width
                val outline = thumbShape.createOutline(Size(width, size.height), layoutDirection, this)
                translate(left = x) { drawOutline(outline, thumbColor) }
            },
    ) {
        options.forEach { value ->
            val selected = kind == value
            val label = if (value == PrivateEntryKind.Note) uiText(R.string.note) else uiText(R.string.incident)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(thumbShape)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(value) })
                    .heightIn(min = 48.dp)
                    .testTag("private_kind_${value.name.lowercase()}"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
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
                OliveIconBadge(Icons.Outlined.CalendarMonth, OliveTileColor.Honey, 32.dp)
                Text(
                    stringResource(R.string.incident_optional_fields),
                    style = MaterialTheme.typography.titleSmall,
                    color = Muted,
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
                OliveIconBadge(Icons.Outlined.LocationOn, OliveTileColor.Sky, 32.dp)
                Text(
                    stringResource(R.string.incident_location),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
            }
            OutlinedTextField(
                value = incidentLocation,
                onValueChange = onLocationChange,
                label = { Text(stringResource(R.string.incident_location)) },
                supportingText = { Text(stringResource(R.string.incident_location_formats)) },
                enabled = !session.busy,
                singleLine = true,
                trailingIcon = {
                    IconButton(
                        onClick = onToggleMap,
                        enabled = !session.busy,
                        modifier = Modifier.testTag("incident_location_pin"),
                    ) {
                        Icon(
                            Icons.Outlined.PushPin,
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
                TextButton(
                    onClick = { onSelectSuggestion(suggestion) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        listOf(suggestion.primary, suggestion.secondary)
                            .filter(String::isNotBlank).joinToString(", "),
                    )
                }
            }
            if (locationSearchFailed) {
                AccessibleMessage(uiText(R.string.incident_no_address_suggestions))
                TextButton(onClick = onRetryLocationSearch) {
                    Text(uiText(R.string.retry))
                }
            }
            if (incidentMapOpen) {
                Spacer(Modifier.height(OliveSpace.xs))
                Text(
                    stringResource(R.string.incident_pin_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.testTag("incident_map_title")
                        .focusRequester(mapTitleFocus).focusable().semantics {
                            heading()
                            paneTitle = uiText(R.string.incident_pin_title)
                        },
                )
                if (locationLookupFailed) {
                    AccessibleMessage(stringResource(R.string.incident_location_lookup_failed))
                }
                InteractiveLocationMap(
                    points = currentLocationPoint?.let(::listOf)
                        ?: session.locationMap.state.displayedOwn(session.accountRole)?.let(::listOf).orEmpty(),
                    selectedLocation = incidentLatitude?.let { lat -> incidentLongitude?.let { lat to it } },
                    onSelectedLocationChange = onPickMapPoint,
                    modifier = Modifier.fillMaxWidth().height(280.dp).testTag("incident_location_map"),
                )
            }
        }
    }
}
