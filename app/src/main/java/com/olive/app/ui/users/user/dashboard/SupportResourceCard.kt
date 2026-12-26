// Draws one support directory entry and the labels shared with the map screens.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.HotlineResource
import com.olive.app.data.safety.HotlineResourceKind
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveCard
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton

/**
 * Shows a support directory entry with its type, availability, contact details and clear call, text and website buttons.
 *
 * @param resource The hotline resource to display or act on.
 * @param saved Whether the entry is saved for this account.
 * @param onToggleSave Runs when the user changes whether the item is saved.
 * @param onOpen Opens the dialer (true), or the website or text message (false), for the given value.
 * @param onNavigate Runs when the user chooses to start navigation, or null when there is no address.
 */
@Composable
internal fun HotlineResourceCard(
    resource: HotlineResource,
    saved: Boolean,
    onToggleSave: () -> Unit,
    onOpen: (String, Boolean) -> Unit,
    onNavigate: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val (kindIcon, kindColor) = when (resource.kind) {
        HotlineResourceKind.Hotline -> Icons.Outlined.Phone to OliveTileColor.Rose
        HotlineResourceKind.Shelter -> Icons.Outlined.Home to OliveTileColor.Plum
        HotlineResourceKind.LegalAid -> Icons.Outlined.Balance to OliveTileColor.Sky
        HotlineResourceKind.Counseling -> Icons.Outlined.Psychology to OliveTileColor.Teal
        HotlineResourceKind.CrisisService -> Icons.Outlined.HealthAndSafety to colors.error
    }
    OliveCard(Modifier.fillMaxWidth().testTag("hotline_${resource.id}")) {
        Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                OliveIconBadge(kindIcon, kindColor, 52.dp)
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        resource.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        "${resource.city}, ${hotlineRegionName(resource.region)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                val saveDesc = stringResource(
                    if (saved) R.string.support_unsave_resource else R.string.support_save_resource,
                    resource.name,
                )
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier.testTag("hotline_save_${resource.id}")
                        .semantics { contentDescription = saveDesc },
                ) {
                    Icon(
                        imageVector = if (saved) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = saveDesc,
                        tint = if (saved) colors.error else Muted,
                    )
                }
            }

            Column(
                Modifier.semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    resource.phone,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.primary,
                )
                if (resource.textNumber.isNotBlank()) {
                    Text(
                        stringResource(R.string.support_text_number, resource.textNumber),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    OliveChip(hotlineKindLabel(resource.kind), tint = kindColor)
                    if (resource.is247) {
                        val description = stringResource(R.string.hotline_available_247)
                        OliveChip(
                            stringResource(R.string.support_badge_247),
                            modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(description) },
                            icon = Icons.Outlined.Schedule,
                            tint = OliveTileColor.Leaf,
                        )
                    }
                    if (resource.hours.isNotBlank()) {
                        // Opening hours sit in a sky pill so they are easy to spot before a call.
                        Row(
                            Modifier.clip(OlivePill).background(OliveTint.Sky.soft)
                                .padding(horizontal = 10.dp, vertical = OliveSpace.xs),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Schedule,
                                contentDescription = null,
                                tint = OliveTint.Sky.solid,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                stringResource(R.string.resource_hours, resource.hours),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = OliveTint.Sky.solid,
                            )
                        }
                    }
                }
                Text(resource.description, style = MaterialTheme.typography.bodyMedium)
                if (resource.address.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = Muted,
                            modifier = Modifier.size(18.dp).padding(top = 2.dp),
                        )
                        SelectionContainer {
                            Text(
                                stringResource(R.string.support_address_label, resource.address),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            val callLabel = stringResource(R.string.v4_resource_call_label, resource.name, resource.phone)
            Button(
                onClick = { onOpen(resource.phoneUri, true) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp)
                    .testTag("hotline_call_${resource.id}").semantics { contentDescription = callLabel },
            ) { ResourceAction(Icons.Outlined.Phone, stringResource(R.string.v4_resource_call), large = true) }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                if (resource.textNumber.isNotBlank()) {
                    val textLabel = stringResource(R.string.v4_resource_text_label, resource.name, resource.textNumber)
                    OliveFilledTonalButton(
                        onClick = { onOpen("smsto:" + resource.textNumber.filter { it.isDigit() || it == '+' }, false) },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("hotline_text_${resource.id}")
                            .semantics { contentDescription = textLabel },
                    ) { ResourceAction(Icons.AutoMirrored.Outlined.Message, stringResource(R.string.v4_resource_text)) }
                }
                val websiteLabel = stringResource(R.string.v4_resource_website_label, resource.name)
                OliveOutlinedButton(
                    onClick = { onOpen(resource.website, false) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("hotline_website_${resource.id}")
                        .semantics { contentDescription = websiteLabel },
                ) { ResourceAction(Icons.Outlined.Public, stringResource(R.string.v4_resource_website)) }
                if (onNavigate != null) OliveOutlinedButton(
                    onClick = onNavigate,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("hotline_route_${resource.id}"),
                ) { ResourceAction(Icons.Outlined.Navigation, stringResource(R.string.support_route_on_map)) }
            }
        }
    }
}

/** Icon and label inside one of the entry's buttons. */
@Composable
private fun ResourceAction(icon: ImageVector, label: String, large: Boolean = false) {
    Icon(icon, null, Modifier.size(if (large) 26.dp else 22.dp))
    Spacer(Modifier.width(OliveSpace.sm))
    if (large) Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    else Text(label)
}

/**
 * Shown under the Saved filter before anything is hearted: a plain hint, then the way back to the listings.
 *
 * @param onShowAll Turns the Saved filter off so a listing can be saved.
 */
@Composable
internal fun SavedResourcesEmptyCard(onShowAll: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("hotline_saved_empty")) {
        Text(stringResource(R.string.support_saved_empty_title), style = MaterialTheme.typography.titleMedium)
        OliveHint(stringResource(R.string.fb_home_saved_hint), tint = OliveTint.Clay)
        OliveOutlinedButton(
            onClick = onShowAll,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("hotline_saved_show_all"),
        ) { Text(stringResource(R.string.fb_home_show_all)) }
    }
}

/**
 * Returns the localized display label for a [HotlineResourceKind] category.
 *
 * @param kind The category of resource or record.
 * @return The localized name of the resource category.
 */
@Composable
internal fun hotlineKindLabel(kind: HotlineResourceKind): String = stringResource(
    when (kind) {
        HotlineResourceKind.Hotline -> R.string.support_resource_hotline
        HotlineResourceKind.Shelter -> R.string.support_resource_shelter
        HotlineResourceKind.LegalAid -> R.string.support_resource_legal_aid
        HotlineResourceKind.Counseling -> R.string.support_resource_counseling
        HotlineResourceKind.CrisisService -> R.string.support_resource_crisis_service
    }
)

/**
 * Returns the heading for a group of directory entries. It differs from the tab labels so the two are not confused.
 *
 * @param kind The category of the group.
 */
@Composable
internal fun hotlineGroupTitle(kind: HotlineResourceKind): String = stringResource(
    when (kind) {
        HotlineResourceKind.Hotline -> R.string.resources_group_hotlines
        HotlineResourceKind.Shelter -> R.string.resources_group_shelters
        HotlineResourceKind.LegalAid -> R.string.resources_group_legal
        HotlineResourceKind.Counseling -> R.string.resources_group_counseling
        HotlineResourceKind.CrisisService -> R.string.resources_group_crisis
    }
)

/**
 * Changes a Canadian region code into the province or territory name shown on the hotline card.
 *
 * @param code Region code stored on the hotline entry.
 * @return The display name for the Canadian province or territory.
 */
@Composable
internal fun hotlineRegionName(code: String): String = stringResource(
    when (code) {
        "AB" -> R.string.support_region_ab
        "BC" -> R.string.support_region_bc
        "MB" -> R.string.support_region_mb
        "NB" -> R.string.support_region_nb
        "NL" -> R.string.support_region_nl
        "NS" -> R.string.support_region_ns
        "NT" -> R.string.support_region_nt
        "NU" -> R.string.support_region_nu
        "ON" -> R.string.support_region_on
        "PE" -> R.string.support_region_pe
        "QC" -> R.string.support_region_qc
        "SK" -> R.string.support_region_sk
        "YT" -> R.string.support_region_yt
        else -> R.string.support_canada
    }
)
