// The map's support directory: the list of places and the sheet for one place.
package com.olive.app.ui.users.user.location

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Schedule
import com.olive.app.ui.shared.OliveFilterChip as FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.HotlineResource
import com.olive.app.data.safety.HotlineResourceKind
import com.olive.app.ui.shared.Cream
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveActionSurface
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveFilledTonalIconButton
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.WalkthroughInWindowDialog
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.rememberOliveMotion
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.user.dashboard.hotlineKindLabel
import com.olive.app.ui.users.user.dashboard.hotlineRegionName

/**
 * Scrollable list of mapped hotline directory places with save toggles and quick inspection.
 *
 * @param places The directory places available to show or search.
 * @param savedIds The IDs of bookmarked directory resources.
 * @param onToggleSave Runs when the user changes whether the item is saved.
 * @param onSelect Runs when the user chooses a place from the list.
 * @param onDismiss Runs when the user dismisses the list.
 * @param inWindow Whether the list is hosted in the current window for the walkthrough.
 */
@Composable
internal fun DirectoryPlacesListDialog(
    places: List<HotlineResource>,
    savedIds: Set<String>,
    onToggleSave: (HotlineResource) -> Unit,
    onSelect: (HotlineResource) -> Unit,
    onDismiss: () -> Unit,
    inWindow: Boolean = false,
) {
    var selectedKind by remember { mutableStateOf<HotlineResourceKind?>(null) }
    val filteredPlaces = remember(places, selectedKind) {
        places.filter { selectedKind == null || it.kind == selectedKind }
    }
    val bodyContent: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                (listOf<HotlineResourceKind?>(null) + HotlineResourceKind.entries).forEach { kind ->
                    val selected = selectedKind == kind
                    FilterChip(
                        selected = selected,
                        onClick = { selectedKind = kind },
                        label = {
                            Text(if (kind == null) stringResource(R.string.support_tab_all) else hotlineKindLabel(kind))
                        },
                        shape = OlivePill,
                        colors = oliveFilterChipColors(selected),
                        border = if (LocalOliveDark.current && !selected) oliveFilterChipBorder(false) else null,
                        modifier = Modifier.testTag("map_directory_filter_${kind?.name?.lowercase() ?: "all"}"),
                    )
                }
            }
            Text(
                stringResource(R.string.support_directory_map_locations, filteredPlaces.size),
                style = MaterialTheme.typography.labelMedium,
                color = Muted,
            )
            if (filteredPlaces.isEmpty()) {
                OliveEmptyState(
                    icon = Icons.Outlined.LocationOn,
                    title = stringResource(R.string.resources_no_results_title),
                    message = stringResource(R.string.support_no_results),
                )
            } else {
                val motion = rememberOliveMotion()
                val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = if (inWindow) 190.dp else 420.dp),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    items(filteredPlaces, key = { it.id }) { place ->
                        val saved = place.id in savedIds
                        OliveActionSurface(
                            onClick = { onSelect(place) },
                            modifier = (if (motion) Modifier.animateItem() else Modifier).fillMaxWidth(),
                            shape = MaterialTheme.shapes.large,
                            color = Cream,
                            contentColor = Ink,
                        ) {
                            Row(
                                Modifier.padding(start = OliveSpace.md, end = OliveSpace.xs, top = OliveSpace.sm, bottom = OliveSpace.sm),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                            ) {
                                if (!largeText) {
                                    OliveIconBadge(Icons.Outlined.LocationOn, OliveTileColor.Teal, 40.dp)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(place.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${hotlineKindLabel(place.kind)} · ${place.city}, ${place.region}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Muted,
                                    )
                                }
                                OliveIconButton(
                                    onClick = { onToggleSave(place) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = if (saved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = stringResource(
                                            if (saved) R.string.support_unsave_resource else R.string.support_save_resource,
                                            place.name,
                                        ),
                                        tint = if (saved) MaterialTheme.colorScheme.error else Muted,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (inWindow) {
        WalkthroughInWindowDialog(
            dialogTargetId = "location_directory_dialog",
            title = { Text(stringResource(R.string.support_map_directory_title)) },
            onDismiss = onDismiss,
            confirmButton = { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
            text = bodyContent,
        )
    } else {
        OliveSheet(
            onDismiss = onDismiss,
            title = stringResource(R.string.support_map_directory_title),
            quickExit = LocalQuickExit.current,
        ) { bodyContent() }
    }
}

/**
 * One directory place, with its actions stacked full width so none of them can collide.
 *
 * @param resource The hotline resource to display or act on.
 * @param saved The existing saved record, if one is available.
 * @param onToggleSave Runs when the user changes whether the item is saved.
 * @param onDial Runs when the user chooses to call a resource.
 * @param onStartNavigation Runs when the user starts directions to the selected place.
 * @param onDismiss Runs when the user closes the sheet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectoryPlaceDetailDialog(
    resource: HotlineResource,
    saved: Boolean,
    onToggleSave: () -> Unit,
    onDial: () -> Unit,
    onStartNavigation: () -> Unit,
    onDismiss: () -> Unit,
) {
    OliveSheet(onDismiss = onDismiss, quickExit = LocalQuickExit.current) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                Text(
                    resource.name,
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                OliveFilledTonalIconButton(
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
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                OliveChip(hotlineKindLabel(resource.kind), tint = OliveTileColor.Teal)
                if (resource.is247) {
                    OliveChip(
                        stringResource(R.string.support_badge_247),
                        icon = Icons.Outlined.Schedule,
                        tint = OliveTileColor.Leaf,
                    )
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = oliveBlockShape(),
                color = Cream,
                contentColor = Ink,
            ) {
                Column(
                    Modifier.padding(OliveSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    Text(
                        "${resource.city}, ${hotlineRegionName(resource.region)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    Text(resource.description, style = MaterialTheme.typography.bodyMedium)
                    if (resource.address.isNotBlank()) Text(
                        stringResource(R.string.support_address_label, resource.address),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    if (resource.hours.isNotBlank()) Text(
                        stringResource(R.string.resource_hours, resource.hours),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    Text(resource.phone, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            OliveButton(
                onClick = onStartNavigation,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("map_detail_navigate"),
            ) { MapButtonLabel(Icons.Outlined.Navigation, stringResource(R.string.location_start_navigation)) }
            OliveFilledTonalButton(
                onClick = onDial,
                border = null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("map_detail_dial"),
            ) { MapButtonLabel(Icons.Outlined.Phone, stringResource(R.string.support_open_dialer)) }
            OliveTextButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("map_detail_cancel"),
            ) { Text(stringResource(R.string.cancel)) }
        }
    }
}
