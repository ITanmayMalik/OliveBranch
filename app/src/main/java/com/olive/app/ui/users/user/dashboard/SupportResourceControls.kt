// Compact search, location and filter pill controls for the hotline support directory.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutline
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OlivePill
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.compose.foundation.LocalIndication
import com.olive.app.R
import com.olive.app.data.safety.CanadianRegion
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.keepVisibleWhileTyping
import com.olive.app.ui.shared.walkthroughTarget

/** Compact pill search input that keeps a 48dp touch target without tall floating-label margins. */
@Composable
internal fun CompactHotlineSearchField(
    query: String,
    label: String,
    onQueryChange: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val clearLabel = stringResource(R.string.clear_search)
    Surface(
        shape = OlivePill,
        color = ElevatedPaper,
        border = BorderStroke(1.dp, OliveOutline),
        shadowElevation = if (LocalOliveDark.current) 0.dp else 3.dp,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = OliveSpace.md, end = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(20.dp),
            )
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("hotline_search")
                    .semantics { contentDescription = label }
                    .keepVisibleWhileTyping(),
                decorationBox = { innerTextField ->
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.testTag("hotline_search_clear"),
                ) {
                    Icon(
                        Icons.Outlined.Close,
                        contentDescription = clearLabel,
                        tint = Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                Spacer(Modifier.width(OliveSpace.sm))
            }
        }
    }
}

/**
 * Wide province drop-down with a device-location icon button beside it.
 */
@Composable
internal fun HotlineLocationBar(
    selection: String,
    locating: Boolean,
    largeText: Boolean,
    choosingRegion: Boolean,
    onChoosingRegion: (Boolean) -> Unit,
    onSelectSaved: () -> Unit,
    onSelectRegion: (String) -> Unit,
    onLocate: () -> Unit,
    locationError: Int?,
    permissionDenied: Boolean,
    onOpenPermissions: () -> Unit,
) {
    val regionLabel = if (selection.isBlank()) stringResource(R.string.support_choose_region)
    else hotlineRegionName(selection)
    val deviceLabel = stringResource(
        if (locating) R.string.support_finding_location else R.string.support_use_device_location,
    )
    var anchorWidth by remember { mutableIntStateOf(0) }
    val menuWidth = with(LocalDensity.current) { anchorWidth.toDp() }

    Column(
        Modifier.fillMaxWidth().walkthroughTarget("hotline_location_bar"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The province drop-down takes the whole row, and its menu opens just as wide.
            Box(Modifier.weight(1f).onSizeChanged { anchorWidth = it.width }) {
                OutlinedButton(
                    onClick = { onChoosingRegion(true) },
                    enabled = !locating,
                    contentPadding = PaddingValues(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("hotline_region"),
                ) {
                    Icon(
                        Icons.Outlined.LocationOn,
                        contentDescription = stringResource(R.string.resources_region_heading),
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(
                        text = regionLabel,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = if (largeText) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(22.dp))
                }
                DropdownMenu(
                    expanded = choosingRegion,
                    onDismissRequest = { onChoosingRegion(false) },
                    modifier = Modifier.width(menuWidth),
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.support_saved_location)) },
                        onClick = onSelectSaved,
                    )
                    (listOf("CA") + CanadianRegion.entries.map { it.code }).forEach { code ->
                        DropdownMenuItem(
                            text = { Text(hotlineRegionName(code)) },
                            onClick = { onSelectRegion(code) },
                            modifier = Modifier.testTag("hotline_region_$code"),
                        )
                    }
                }
            }
            OliveFilledTonalButton(
                onClick = onLocate,
                enabled = !locating,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(56.dp).testTag("hotline_use_device_location")
                    .semantics { contentDescription = deviceLabel },
            ) {
                if (locating) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }
        }
        if (locationError != null || permissionDenied) {
            Column(
                Modifier.padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                locationError?.let { error ->
                    AccessibleMessage(
                        stringResource(error),
                        modifier = Modifier.testTag("hotline_location_error"),
                    )
                }
                if (permissionDenied) OutlinedButton(
                    onClick = onOpenPermissions,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("hotline_location_permissions"),
                ) {
                    Text(stringResource(R.string.support_location_permissions))
                }
            }
        }
    }
}

@Composable
internal fun hotlineTabLabel(tab: HotlineTab): String = stringResource(
    when (tab) {
        HotlineTab.All -> R.string.support_tab_all
        HotlineTab.Hotlines -> R.string.support_tab_hotlines
        HotlineTab.Shelters -> R.string.support_tab_shelters
        HotlineTab.LegalAid -> R.string.support_tab_legal_aid
        HotlineTab.Counseling -> R.string.support_tab_counseling
        HotlineTab.CrisisServices -> R.string.support_tab_crisis_services
    },
)

/**
 * One scrolling strip of categories, with the Saved and 24/7 filters as small toggles under it.
 * The two filters combine with each other and with any category.
 *
 * @param selected Category that is currently selected.
 * @param savedCount The number of currently saved items.
 * @param onSelect Called with the category the user chooses.
 * @param onlySaved Whether only saved listings are shown.
 * @param onToggleSaved Called when the user toggles the Saved filter.
 * @param onlyAlwaysOpen Whether the 24/7 filter is active.
 * @param onToggleAlwaysOpen Called when the user toggles the 24/7 filter.
 */
@Composable
internal fun HotlineCategoryTabs(
    selected: HotlineTab,
    savedCount: Int,
    onSelect: (HotlineTab) -> Unit,
    onlySaved: Boolean,
    onToggleSaved: () -> Unit,
    onlyAlwaysOpen: Boolean,
    onToggleAlwaysOpen: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .walkthroughTarget("hotline_tabs")
            .testTag("hotline_tabs"),
    ) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
                .testTag("hotline_category_strip"),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            HotlineTab.entries.forEach { tab ->
                HotlineFilterPill(
                    label = hotlineTabLabel(tab),
                    selected = selected == tab,
                    isToggle = false,
                    onClick = { onSelect(tab) },
                    modifier = Modifier.testTag("hotline_tab_${tab.name.lowercase()}"),
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            HotlineFilterPill(
                label = stringResource(R.string.support_tab_saved, savedCount),
                selected = onlySaved,
                isToggle = true,
                onClick = onToggleSaved,
                modifier = Modifier.testTag("hotline_tab_saved"),
                icon = Icons.Filled.Favorite,
            )
            HotlineFilterPill(
                label = stringResource(R.string.hotline_filter_247),
                selected = onlyAlwaysOpen,
                isToggle = true,
                onClick = onToggleAlwaysOpen,
                modifier = Modifier.testTag("hotline_filter_247"),
                icon = Icons.Outlined.Schedule,
            )
        }
    }
}

/** Filter pill with a roomy touch area and a solid selected state. */
@Composable
private fun HotlineFilterPill(
    label: String,
    selected: Boolean,
    isToggle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val content = if (selected) scheme.onPrimary else scheme.onSurface
    val source = remember { MutableInteractionSource() }
    // The press highlight is drawn on the pill itself, so no square outline shows around it.
    val interaction = if (isToggle) {
        Modifier.toggleable(
            value = selected, interactionSource = source, indication = null,
            role = Role.Checkbox, onValueChange = { onClick() },
        )
    } else {
        Modifier.selectable(
            selected = selected, interactionSource = source, indication = null,
            role = Role.Tab, onClick = onClick,
        )
    }
    Box(
        modifier.heightIn(min = 52.dp).widthIn(min = 56.dp).then(interaction),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = 44.dp)
                .shadow(if (LocalOliveDark.current || selected) 0.dp else 3.dp, OlivePill, clip = false)
                .clip(OlivePill)
                .background(if (selected) scheme.primary else ElevatedPaper)
                .border(1.dp, if (selected) scheme.primary else OliveOutline, OlivePill)
                .indication(source, LocalIndication.current)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = content)
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = content,
                maxLines = 1,
            )
        }
    }
}
