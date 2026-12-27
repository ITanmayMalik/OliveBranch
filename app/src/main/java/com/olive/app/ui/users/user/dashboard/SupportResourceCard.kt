// Draws one support directory entry and the labels shared with the map screens.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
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
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveCard
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.oliveCorners
import com.olive.app.ui.shared.oliveReadableTint
import com.olive.app.ui.shared.oliveTintWash
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton

private val HotlineCardShape = oliveCorners(14.dp)
private val HotlineControlShape = oliveCorners(12.dp)
private val HotlineChipShape = oliveCorners(10.dp)
private val HotlineIconShape = oliveCorners(10.dp)

/**
 * Shows a support directory entry with its type, availability, contact details and clear call, text and website buttons.
 *
 * @param resource The hotline resource to display or act on.
 * @param saved Whether the entry is saved for this account.
 * @param onToggleSave Runs when the user changes whether the item is saved.
 * @param onOpen Opens the dialer (true), or the website or text message (false), for the given value.
 * @param onNavigate Runs when the user chooses to start navigation, or null when there is no address.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    OliveCard(Modifier.fillMaxWidth().testTag("hotline_${resource.id}"), shape = HotlineCardShape) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                val iconWash = oliveTintWash(kindColor, ElevatedPaper)
                Box(
                    Modifier
                        .size(OliveSpace.chapter)
                        .clip(HotlineIconShape)
                        .background(iconWash),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = kindIcon,
                        contentDescription = null,
                        tint = oliveReadableTint(kindColor, iconWash),
                        modifier = Modifier.size(OliveSpace.xl),
                    )
                }
                Column(
                    Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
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
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Text(
                    resource.phone,
                    style = MaterialTheme.typography.titleMedium,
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
                    HotlineChip(
                        label = hotlineKindLabel(resource.kind),
                        containerColor = colors.surfaceVariant,
                        contentColor = colors.onSurfaceVariant,
                    )
                    if (resource.is247) {
                        val description = stringResource(R.string.hotline_available_247)
                        HotlineChip(
                            label = stringResource(R.string.support_badge_247),
                            containerColor = OliveTint.Olive.soft,
                            contentColor = OliveTint.Olive.solid,
                            modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(description) },
                            icon = Icons.Outlined.Schedule,
                        )
                    }
                    if (resource.hours.isNotBlank()) {
                        HotlineChip(
                            label = stringResource(R.string.resource_hours, resource.hours),
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurfaceVariant,
                            icon = Icons.Outlined.Schedule,
                        )
                    }
                }
                Text(resource.description, style = MaterialTheme.typography.bodyLarge)
                if (resource.address.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        Icon(
                            Icons.Outlined.LocationOn,
                            contentDescription = null,
                            tint = Muted,
                            modifier = Modifier.size(OliveSpace.lg).padding(top = 2.dp),
                        )
                        SelectionContainer {
                            Text(
                                stringResource(R.string.support_address_label, resource.address),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                            )
                        }
                    }
                }
            }

            val callLabel = stringResource(R.string.v4_resource_call_label, resource.name, resource.phone)
            Button(
                onClick = { onOpen(resource.phoneUri, true) },
                shape = HotlineControlShape,
                modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control)
                    .testTag("hotline_call_${resource.id}").semantics { contentDescription = callLabel },
            ) { ResourceAction(Icons.Outlined.Phone, stringResource(R.string.v4_resource_call)) }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                if (resource.textNumber.isNotBlank()) {
                    val textLabel = stringResource(R.string.v4_resource_text_label, resource.name, resource.textNumber)
                    OliveFilledTonalButton(
                        onClick = { onOpen("smsto:" + resource.textNumber.filter { it.isDigit() || it == '+' }, false) },
                        shape = HotlineControlShape,
                        modifier = Modifier.heightIn(min = OliveSpace.control).testTag("hotline_text_${resource.id}")
                            .semantics { contentDescription = textLabel },
                    ) { ResourceAction(Icons.AutoMirrored.Outlined.Message, stringResource(R.string.v4_resource_text)) }
                }
                val websiteLabel = stringResource(R.string.v4_resource_website_label, resource.name)
                OliveOutlinedButton(
                    onClick = { onOpen(resource.website, false) },
                    shape = HotlineControlShape,
                    modifier = Modifier.heightIn(min = OliveSpace.control).testTag("hotline_website_${resource.id}")
                        .semantics { contentDescription = websiteLabel },
                ) { ResourceAction(Icons.Outlined.Public, stringResource(R.string.v4_resource_website)) }
                if (onNavigate != null) OliveOutlinedButton(
                    onClick = onNavigate,
                    shape = HotlineControlShape,
                    modifier = Modifier.heightIn(min = OliveSpace.control).testTag("hotline_route_${resource.id}"),
                ) { ResourceAction(Icons.Outlined.Navigation, stringResource(R.string.support_route_on_map)) }
            }
        }
    }
}

/** Quiet metadata chip with modest corners for hotline cards. */
@Composable
private fun HotlineChip(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    Row(
        modifier
            .clip(HotlineChipShape)
            .background(containerColor)
            .padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(OliveSpace.lg),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
        )
    }
}

/** Icon and label inside one of the entry's buttons. */
@Composable
private fun ResourceAction(icon: ImageVector, label: String) {
    Icon(icon, null, Modifier.size(OliveSpace.xl))
    Spacer(Modifier.width(OliveSpace.sm))
    Text(label, style = MaterialTheme.typography.labelLarge)
}

/**
 * Shown under the Saved filter before anything is hearted: a plain hint, then the way back to the listings.
 *
 * @param onShowAll Turns the Saved filter off so a listing can be saved.
 */
@Composable
internal fun SavedResourcesEmptyCard(onShowAll: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().testTag("hotline_saved_empty"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Text(stringResource(R.string.support_saved_empty_title), style = MaterialTheme.typography.titleLarge)
        OliveHint(stringResource(R.string.fb_home_saved_hint), tint = OliveTint.Clay)
        OliveOutlinedButton(
            onClick = onShowAll,
            shape = HotlineControlShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control).testTag("hotline_saved_show_all"),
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
