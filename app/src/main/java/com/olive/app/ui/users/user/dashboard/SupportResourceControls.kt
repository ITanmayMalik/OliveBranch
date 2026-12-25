// Compact search, location, and 2x1 filter controls for the hotline support directory.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OlivePill
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.CanadianRegion
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTint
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
        border = BorderStroke(1.dp, OliveHairline),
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
 * Province dropdown and device-location trigger sharing one horizontal bar, stacking only at large text scale.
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
    val regionButton: @Composable (Modifier) -> Unit = { boxModifier ->
        Box(boxModifier) {
            OutlinedButton(
                onClick = { onChoosingRegion(true) },
                enabled = !locating,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (!largeText) Modifier.fillMaxHeight() else Modifier)
                    .heightIn(min = 48.dp)
                    .testTag("hotline_region"),
            ) {
                Icon(
                    Icons.Outlined.LocationOn,
                    contentDescription = stringResource(R.string.resources_region_heading),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = regionLabel,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = if (largeText) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(
                expanded = choosingRegion,
                onDismissRequest = { onChoosingRegion(false) },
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
    }
    val deviceButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        OliveFilledTonalButton(
            onClick = onLocate,
            enabled = !locating,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            modifier = buttonModifier.heightIn(min = 48.dp).testTag("hotline_use_device_location"),
        ) {
            Icon(Icons.Outlined.MyLocation, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                deviceLabel,
                style = MaterialTheme.typography.labelMedium,
                maxLines = if (largeText) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }

    Column(
        Modifier.fillMaxWidth().walkthroughTarget("hotline_location_bar"),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        if (largeText) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                regionButton(Modifier.fillMaxWidth())
                deviceButton(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                regionButton(Modifier.weight(1f).fillMaxHeight())
                deviceButton(Modifier.weight(1f).fillMaxHeight())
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

/** Toggle pill for revealing the additional 2x1 service type rows without adding height when collapsed. */
@Composable
internal fun MoreCategoriesToggle(
    expanded: Boolean,
    activeExtraTab: HotlineTab?,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val hasActiveExtra = !expanded && activeExtraTab != null
    val label = when {
        expanded -> stringResource(R.string.list_hotline_fewer_types)
        activeExtraTab != null -> hotlineTabLabel(activeExtraTab, 0)
        else -> stringResource(R.string.list_hotline_more_types)
    }
    val stateText = stringResource(if (expanded) R.string.support_expanded else R.string.support_collapsed)
    val toggleDesc = stringResource(R.string.list_hotline_more_types_desc)
    val container = if (hasActiveExtra) scheme.primary else OliveTint.Rose.soft
    val content = if (hasActiveExtra) scheme.onPrimary else OliveTint.Rose.solid
    Surface(
        onClick = onToggle,
        shape = OlivePill,
        color = container,
        contentColor = content,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("hotline_more_filters")
            .semantics {
                contentDescription = "$toggleDesc, $label"
                stateDescription = stateText
            },
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun hotlineTabLabel(tab: HotlineTab, savedCount: Int): String = when (tab) {
    HotlineTab.All -> stringResource(R.string.support_tab_all)
    HotlineTab.Saved -> stringResource(R.string.support_tab_saved, savedCount)
    HotlineTab.Hotlines -> stringResource(R.string.support_tab_hotlines)
    HotlineTab.Shelters -> stringResource(R.string.support_tab_shelters)
    HotlineTab.LegalAid -> stringResource(R.string.support_tab_legal_aid)
    HotlineTab.Counseling -> stringResource(R.string.support_tab_counseling)
    HotlineTab.CrisisServices -> stringResource(R.string.support_tab_crisis_services)
}

/**
 * Half-width (2x1) directory filter pills arranged in equal-width rows of two, stacking at large text scale.
 *
 * @param selected Tab that is currently selected.
 * @param savedCount The number of currently saved items.
 * @param onSelect Called with the tab the user chooses.
 * @param onlyAlwaysOpen Whether the 24/7 filter pill is active.
 * @param onToggleAlwaysOpen Called when the user toggles the 24/7 filter pill.
 * @param showMore Whether the secondary category rows are expanded.
 * @param inlineMoreToggle Optional inline toggle shown below the primary rows when the top bar is tight.
 */
@Composable
internal fun HotlineCategoryTabs(
    selected: HotlineTab,
    savedCount: Int,
    onSelect: (HotlineTab) -> Unit,
    onlyAlwaysOpen: Boolean = false,
    onToggleAlwaysOpen: (() -> Unit)? = null,
    showMore: Boolean = false,
    inlineMoreToggle: (@Composable () -> Unit)? = null,
) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .walkthroughTarget("hotline_tabs")
            .testTag("hotline_tabs"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HotlineFilterRow(
            largeText = largeText,
            first = { mod ->
                HotlineCategoryPill(HotlineTab.All, selected == HotlineTab.All, savedCount, onSelect, mod)
            },
            second = { mod ->
                HotlineCategoryPill(HotlineTab.Hotlines, selected == HotlineTab.Hotlines, savedCount, onSelect, mod)
            },
        )
        HotlineFilterRow(
            largeText = largeText,
            first = { mod ->
                HotlineCategoryPill(
                    tab = HotlineTab.Saved,
                    selected = selected == HotlineTab.Saved,
                    savedCount = savedCount,
                    onSelect = onSelect,
                    modifier = mod,
                    icon = Icons.Filled.Favorite,
                )
            },
            second = { mod ->
                HotlineFilterPill(
                    label = stringResource(R.string.hotline_filter_247),
                    selected = onlyAlwaysOpen,
                    isToggle = true,
                    onClick = { onToggleAlwaysOpen?.invoke() },
                    modifier = mod.testTag("hotline_filter_247"),
                    icon = Icons.Outlined.Schedule,
                    largeText = largeText,
                )
            },
        )
        if (showMore) {
            HotlineFilterRow(
                largeText = largeText,
                first = { mod ->
                    HotlineCategoryPill(HotlineTab.Shelters, selected == HotlineTab.Shelters, savedCount, onSelect, mod)
                },
                second = { mod ->
                    HotlineCategoryPill(HotlineTab.LegalAid, selected == HotlineTab.LegalAid, savedCount, onSelect, mod)
                },
            )
            HotlineFilterRow(
                largeText = largeText,
                first = { mod ->
                    HotlineCategoryPill(HotlineTab.Counseling, selected == HotlineTab.Counseling, savedCount, onSelect, mod)
                },
                second = { mod ->
                    HotlineCategoryPill(HotlineTab.CrisisServices, selected == HotlineTab.CrisisServices, savedCount, onSelect, mod)
                },
            )
        }
        inlineMoreToggle?.invoke()
    }
}

/** Pairs two equal-width filter pills in one row, or stacks them when text is enlarged. */
@Composable
private fun HotlineFilterRow(
    largeText: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (largeText) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun HotlineCategoryPill(
    tab: HotlineTab,
    selected: Boolean,
    savedCount: Int,
    onSelect: (HotlineTab) -> Unit,
    modifier: Modifier,
    icon: ImageVector? = null,
) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    HotlineFilterPill(
        label = hotlineTabLabel(tab, savedCount),
        selected = selected,
        isToggle = false,
        onClick = { onSelect(tab) },
        modifier = modifier.testTag("hotline_tab_${tab.name.lowercase()}"),
        icon = icon,
        largeText = largeText,
    )
}

/** Flat Expressive filter pill with a 48dp minimum touch target and solid selected state. */
@Composable
private fun HotlineFilterPill(
    label: String,
    selected: Boolean,
    isToggle: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    largeText: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (selected) scheme.primary else ElevatedPaper
    val content = if (selected) scheme.onPrimary else scheme.onSurface
    val border = if (selected) null else BorderStroke(1.dp, OliveHairline)
    val interaction = if (isToggle) {
        Modifier.toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
    } else {
        Modifier.selectable(selected = selected, role = Role.Tab, onClick = onClick)
    }
    Surface(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(OlivePill)
            .then(interaction),
        shape = OlivePill,
        color = container,
        contentColor = content,
        border = border,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = if (largeText) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
