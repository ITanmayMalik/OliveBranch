// Compact search, location and filter pill controls for the hotline support directory.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutline
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.oliveCorners
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.text.input.ImeAction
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

private val HotlineControlShape = oliveCorners(12.dp)
private val HotlineFilterShape = oliveCorners(10.dp)

/** Compact search input that keeps a 48dp touch target without tall floating-label margins. */
@Composable
internal fun CompactHotlineSearchField(
    query: String,
    label: String,
    onQueryChange: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val clearLabel = stringResource(R.string.clear_search)
    Surface(
        shape = HotlineControlShape,
        color = ElevatedPaper,
        border = BorderStroke(1.dp, OliveOutline),
        shadowElevation = if (LocalOliveDark.current) 0.dp else 3.dp,
        modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = OliveSpace.lg, end = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Icon(
                Icons.Outlined.Search,
                contentDescription = null,
                tint = Muted,
                modifier = Modifier.size(OliveSpace.xl),
            )
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = OliveSpace.control)
                    .testTag("hotline_search")
                    .semantics { contentDescription = label }
                    .keepVisibleWhileTyping(),
                decorationBox = { innerTextField ->
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = OliveSpace.control),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.isEmpty()) {
                            Text(
                                label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Muted,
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
                        modifier = Modifier.size(OliveSpace.xl),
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
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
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
                    shape = HotlineControlShape,
                    contentPadding = PaddingValues(
                        horizontal = if (largeText) OliveSpace.sm else OliveSpace.lg,
                        vertical = OliveSpace.sm,
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control).testTag("hotline_region"),
                ) {
                    Icon(
                        Icons.Outlined.LocationOn,
                        contentDescription = stringResource(R.string.resources_region_heading),
                        modifier = Modifier.size(OliveSpace.xl),
                    )
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(
                        text = regionLabel,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(OliveSpace.xl))
                }
                DropdownMenu(
                    expanded = choosingRegion,
                    onDismissRequest = { onChoosingRegion(false) },
                    modifier = Modifier.width(menuWidth),
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.support_saved_location), style = MaterialTheme.typography.bodyLarge) },
                        onClick = onSelectSaved,
                    )
                    (listOf("CA") + CanadianRegion.entries.map { it.code }).forEach { code ->
                        DropdownMenuItem(
                            text = { Text(hotlineRegionName(code), style = MaterialTheme.typography.bodyLarge) },
                            onClick = { onSelectRegion(code) },
                            modifier = Modifier.testTag("hotline_region_$code"),
                        )
                    }
                }
            }
            OliveFilledTonalButton(
                onClick = onLocate,
                enabled = !locating,
                shape = HotlineControlShape,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(OliveSpace.control).testTag("hotline_use_device_location")
                    .semantics { contentDescription = deviceLabel },
            ) {
                if (locating) {
                    CircularProgressIndicator(Modifier.size(OliveSpace.xl), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(OliveSpace.xl))
                }
            }
        }
        if (locationError != null || permissionDenied) {
            Column(
                Modifier.padding(vertical = OliveSpace.sm),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                locationError?.let { error ->
                    AccessibleMessage(
                        stringResource(error),
                        modifier = Modifier.testTag("hotline_location_error"),
                    )
                }
                if (permissionDenied) OutlinedButton(
                    onClick = onOpenPermissions,
                    shape = HotlineControlShape,
                    modifier = Modifier.heightIn(min = OliveSpace.control).testTag("hotline_location_permissions"),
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
 * Wrapping categories, with the Saved and 24/7 filters as small toggles under them.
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
@OptIn(ExperimentalLayoutApi::class)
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
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup().testTag("hotline_category_strip"),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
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
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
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
        modifier.heightIn(min = OliveSpace.control).widthIn(min = OliveSpace.control).then(interaction),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .heightIn(min = OliveSpace.chapter)
                .shadow(if (LocalOliveDark.current || selected) 0.dp else 3.dp, HotlineFilterShape, clip = false)
                .clip(HotlineFilterShape)
                .background(if (selected) scheme.primary else ElevatedPaper)
                .border(1.dp, if (selected) scheme.primary else OliveOutline, HotlineFilterShape)
                .indication(source, LocalIndication.current)
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(OliveSpace.xl), tint = content)
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = content,
            )
        }
    }
}
