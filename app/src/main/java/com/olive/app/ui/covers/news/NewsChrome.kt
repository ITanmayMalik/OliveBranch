// Editorial date strip and local-edition location picker for the Daily Digest cover.
package com.olive.app.ui.covers.news

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.data.news.NewsScope
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Dialog letting the reader override or reset the city/region used for local news queries.
 *
 * @param value Current text inside the location field.
 * @param onValueChange Called when the input value changes.
 * @param onDismiss Runs when the location dialog is dismissed.
 * @param onSave Runs when the user saves the new news location.
 * @param onUseDeviceLocation Called when the user switches back to device location.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewsLocationDialog(
    value: String,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
    onUseDeviceLocation: () -> Unit,
) {
    val uiText = rememberResourceText()
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            Modifier.fillMaxWidth().imePadding(),
            shape = RoundedCornerShape(24.dp),
            color = RaisedPaper,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
        ) {
            Column(Modifier.padding(OliveSpace.xxl), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ) {
                        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.LocationOn, null)
                        }
                    }
                    Text(
                        stringResource(R.string.change_local_news_location),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.weight(1f),
                    )
                }
                var showLocationError by remember { mutableStateOf(false) }
                var locationShake by remember { mutableIntStateOf(0) }
                val locationErrorShake = rememberFieldErrorShakeTrigger(
                    if (showLocationError && value.isBlank()) "location_required" else null,
                    locationShake,
                )
                Text(
                    uiText(R.string.ui_this_changes_the_local_news_search_on_this_device),
                    color = Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value,
                    {
                        onValueChange(it)
                        showLocationError = false
                    },
                    label = { Text(stringResource(R.string.city_or_region)) },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    singleLine = true,
                    isError = showLocationError && value.isBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("news_location_input")
                        .oliveErrorShake(locationErrorShake)
                        .keepVisibleWhileTyping(),
                )
                OutlinedButton(
                    onClick = onUseDeviceLocation,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("news_location_device"),
                ) {
                    Icon(Icons.Outlined.MyLocation, null)
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.use_device_location))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("news_location_cancel"),
                    ) { Text(stringResource(R.string.cancel)) }
                    Button(
                        onClick = {
                            if (value.isBlank()) {
                                showLocationError = true
                                locationShake += 1
                            } else {
                                onSave()
                            }
                        },
                        enabled = true,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("news_location_save"),
                    ) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

/**
 * Editorial date and location strip above the feed showing today's date, the local edition/location,
 * location picker action, and an offline badge when stories come from the device cache.
 *
 * @param edition Edition label, such as the local city or "Global".
 * @param isOffline Whether stories are currently served from cache or offline fallback.
 * @param onEditLocation Callback invoked to open the location picker dialog, or null if editing is not applicable.
 * @param loading Whether the local place or news is currently loading.
 * @param scope News scope (Local or Global).
 * @param modifier Compose modifier applied to the strip.
 */
@Composable
internal fun NewsDateHeader(
    edition: String,
    isOffline: Boolean,
    onEditLocation: (() -> Unit)? = null,
    loading: Boolean = false,
    scope: NewsScope = NewsScope.LOCAL,
    modifier: Modifier = Modifier,
) {
    val uiText = rememberResourceText()
    val locale = systemLocale()
    val dateFormat = remember(locale) {
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEMMMMd")
        DateTimeFormatter.ofPattern(pattern, locale)
    }
    val dateText = LocalDate.now().format(dateFormat)
    Surface(
        modifier = modifier.fillMaxWidth().testTag("news_date_header"),
        color = ElevatedPaper,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.6.dp, OliveHairline),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = OliveSpace.md, end = OliveSpace.xs, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveIconBadge(
                icon = if (scope == NewsScope.LOCAL) Icons.Outlined.LocationOn else Icons.Outlined.Today,
                tint = OliveTileColor.Leaf,
                size = 34.dp,
                filled = false,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    dateText,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    color = Ink,
                )
                if (loading) {
                    SkeletonBlock(Modifier.width(110.dp).height(14.dp))
                } else {
                    Text(
                        if (scope == NewsScope.LOCAL) uiText(R.string.news_near_location, edition)
                        else uiText(R.string.news_daily_edition, edition),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
            }
            if (isOffline) {
                OliveChip(
                    text = uiText(R.string.news_offline),
                    icon = Icons.Outlined.CloudOff,
                    tint = OliveTileColor.Honey,
                )
            }
            if (scope == NewsScope.LOCAL && onEditLocation != null) {
                IconButton(
                    onClick = onEditLocation,
                    modifier = Modifier.size(48.dp).testTag("change_news_location"),
                ) {
                    Icon(
                        Icons.Outlined.Edit,
                        uiText(R.string.change_local_news_location),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/**
 * Switches the headlines between the local and global editions.
 *
 * @param scope Edition currently shown.
 * @param onSelect Called with the chosen edition.
 * @param modifier Compose modifier applied to the switch.
 */
@Composable
internal fun NewsScopeToggle(scope: NewsScope, onSelect: (NewsScope) -> Unit, modifier: Modifier = Modifier) {
    val uiText = rememberResourceText()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = OliveTrack,
        border = BorderStroke(0.6.dp, OliveHairline),
        modifier = modifier,
    ) {
        Row(Modifier.padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf(NewsScope.LOCAL, NewsScope.GLOBAL).forEach { choice ->
                val selected = scope == choice
                val local = choice == NewsScope.LOCAL
                Surface(
                    onClick = { onSelect(choice) },
                    shape = RoundedCornerShape(18.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else Ink,
                    modifier = Modifier.heightIn(min = 36.dp).testTag(if (local) "news_scope_local" else "news_scope_global"),
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(if (local) Icons.Outlined.LocationOn else Icons.Outlined.Public, null, Modifier.size(14.dp))
                        Text(
                            uiText(if (local) R.string.local else R.string.global),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}
