// Lists safety resources and the hotline directory for the user.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.olive.app.R
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.UserProfile
import com.olive.app.data.location.DeviceLocation
import com.olive.app.data.safety.HotlineDirectory
import com.olive.app.data.safety.HotlineResourceKind
import com.olive.app.data.safety.SavedHotlineStore
import com.olive.app.data.safety.hotlineDialNumber
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalPrivateBottomClearance
import com.olive.app.ui.shared.LocalTopEndReserve
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveIdea
import com.olive.app.ui.shared.OliveIdeas
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveShapes
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val LocalHotlineLocationLookup =
    staticCompositionLocalOf<suspend (Context) -> DeliveryAddress?> { DeviceLocation::address }
internal val LocalLocationPermissionRequest =
    staticCompositionLocalOf<suspend () -> Boolean> { { false } }
internal val LocalBackgroundLocationPermissionRequest =
    staticCompositionLocalOf<(suspend () -> Boolean)?> { null }

private val SecondaryHotlineTabs = setOf(
    HotlineTab.Shelters,
    HotlineTab.LegalAid,
    HotlineTab.Counseling,
    HotlineTab.CrisisServices,
)

/**
 * Start from the saved address. Device lookup is explicit and never writes the detected address to the account.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile whose saved address seeds the search.
 */
@Composable
internal fun SafeResourcesScreen(
    session: SessionViewModel, profile: UserProfile, onBack: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val directory by produceState<Result<HotlineDirectory>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            runCatching { HotlineDirectory.readBundled(context) }
        }
    }
    val catalog = directory?.getOrNull()
    val address = profile.address
    val savedRegion = catalog?.regionFor(address)
    val savedSelection = savedRegion ?: if (catalog?.isCanada(address) == true) "CA" else ""
    var selection by rememberSaveable(catalog != null, address) {
        mutableStateOf(savedSelection)
    }
    var city by rememberSaveable(address) { mutableStateOf(address.city) }
    var locating by remember { mutableStateOf(false) }
    var locationError by remember { mutableStateOf<Int?>(null) }
    var permissionDenied by remember { mutableStateOf(false) }
    val requestLocationPermission = LocalLocationPermissionRequest.current
    val lookupLocation = LocalHotlineLocationLookup.current
    val scope = rememberCoroutineScope()
    /** Requests location access, then updates the directory search area. */
    fun locate() {
        if (locating) return
        locating = true
        locationError = null
        permissionDenied = false
        scope.launch {
            try {
                if (!requestLocationPermission()) {
                    permissionDenied = true
                    locationError = R.string.support_location_denied
                    return@launch
                }
                val found = lookupLocation(context)
                if (found == null) {
                    locationError = R.string.support_location_unavailable
                    return@launch
                }
                selection = catalog?.regionFor(found) ?: if (catalog?.isCanada(found) == true) "CA" else ""
                city = found.city
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                locationError = R.string.support_location_unavailable
            } finally {
                locating = false
            }
        }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var onlyAlwaysOpen by rememberSaveable { mutableStateOf(false) }
    var activeTab by rememberSaveable { mutableStateOf(HotlineTab.All) }
    var moreFiltersOpen by rememberSaveable { mutableStateOf(false) }
    var choosingRegion by remember { mutableStateOf(false) }
    var openFailed by remember { mutableStateOf(false) }
    val open: (String, Boolean) -> Unit =
        { url, dial -> openFailed = !openHotlineDestination(context, url, dial) }

    val savedVersion by SavedHotlineStore.updates.collectAsState()
    val accountId = session.coverAccountId.orEmpty()
    val savedIds = remember(catalog, accountId, savedVersion) {
        SavedHotlineStore.savedIds(context, accountId, catalog?.resources.orEmpty())
    }

    val savedOnly = activeTab == HotlineTab.Saved
    val hasSearchRegion = savedOnly || selection.isNotBlank()
    val matched = if (hasSearchRegion) {
        catalog?.matching(
            region = if (savedOnly) "CA" else selection,
            city = if (savedOnly) "" else city,
            query = query,
            kind = activeTab.resourceKind(),
            savedIds = savedIds.takeIf { savedOnly },
            onlyAlwaysOpen = onlyAlwaysOpen,
        ).orEmpty()
    } else emptyList()

    val text = rememberResourceText()
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val topEndReserve = LocalTopEndReserve.current
    val showMoreInTopBar = catalog != null && !largeText && topEndReserve == 0.dp
    val listState = rememberLazyListState()
    var lastFilter by remember { mutableStateOf(Triple(selection, activeTab, onlyAlwaysOpen)) }
    LaunchedEffect(selection, activeTab, onlyAlwaysOpen) {
        val current = Triple(selection, activeTab, onlyAlwaysOpen)
        if (current != lastFilter) {
            lastFilter = current
            listState.scrollToItem(0)
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    start = OliveSpace.sm,
                    end = OliveSpace.lg + topEndReserve,
                    top = OliveSpace.xs,
                )
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            IconButton(
                onClick = onBack ?: session.navigation::back,
                modifier = if (onBack == null) Modifier.testTag("safe_home") else Modifier,
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                )
            }
            SupportPageTitle(
                title = stringResource(R.string.support_hotlines),
                subtitle = if (catalog != null && hasSearchRegion) {
                    stringResource(R.string.support_result_count, matched.size)
                } else null,
                modifier = Modifier.weight(1f),
                subtitleLiveRegion = true,
            )
            if (showMoreInTopBar) {
                MoreCategoriesToggle(
                    expanded = moreFiltersOpen,
                    activeExtraTab = activeTab.takeIf { it in SecondaryHotlineTabs },
                    onToggle = { moreFiltersOpen = !moreFiltersOpen },
                )
            }
        }

        LazyColumn(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .oliveScrollbar(listState)
                .testTag("hotline_page"),
            state = listState,
            contentPadding = PaddingValues(
                start = OliveSpace.lg,
                end = OliveSpace.lg,
                top = OliveSpace.xs,
                bottom = LocalPrivateBottomClearance.current,
            ),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (catalog == null) item {
                if (directory == null) LoadingSkeleton(SkeletonLayout.HotlineDirectory) else {
                    AccessibleMessage(stringResource(R.string.support_load_failed))
                    CanadaDirectoryButton(open)
                }
            }
            if (catalog != null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (hasSearchRegion) {
                            CompactHotlineSearchField(
                                query = query,
                                label = text(R.string.support_search),
                                onQueryChange = { query = it.take(160) },
                            )
                        } else {
                            OliveNotice(stringResource(R.string.support_outside_canada))
                        }

                        HotlineLocationBar(
                            selection = selection,
                            locating = locating,
                            largeText = largeText,
                            choosingRegion = choosingRegion,
                            onChoosingRegion = { choosingRegion = it },
                            onSelectSaved = {
                                selection = savedSelection
                                city = address.city
                                locationError = null
                                choosingRegion = false
                            },
                            onSelectRegion = { code ->
                                selection = code
                                city = if (code == savedRegion) address.city else ""
                                locationError = null
                                choosingRegion = false
                            },
                            onLocate = ::locate,
                            locationError = locationError,
                            permissionDenied = permissionDenied,
                            onOpenPermissions = {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null),
                                        )
                                    )
                                }
                            },
                        )

                        HotlineCategoryTabs(
                            selected = activeTab,
                            savedCount = savedIds.size,
                            onSelect = { activeTab = it },
                            onlyAlwaysOpen = onlyAlwaysOpen,
                            onToggleAlwaysOpen = { onlyAlwaysOpen = !onlyAlwaysOpen },
                            showMore = moreFiltersOpen,
                            inlineMoreToggle = if (!showMoreInTopBar) {
                                {
                                    MoreCategoriesToggle(
                                        expanded = moreFiltersOpen,
                                        activeExtraTab = activeTab.takeIf { it in SecondaryHotlineTabs },
                                        onToggle = { moreFiltersOpen = !moreFiltersOpen },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else null,
                        )
                    }
                }

                if (hasSearchRegion) {
                    if (matched.isEmpty()) item {
                        if (savedOnly && savedIds.isEmpty()) {
                            SavedResourcesEmptyCard()
                        } else {
                            OliveEmptyState(
                                icon = Icons.Outlined.SearchOff,
                                title = stringResource(R.string.resources_no_results_title),
                                message = stringResource(R.string.support_no_results),
                            )
                        }
                    }
                    // Groups keep the order in which the directory first ranks each kind, so local matches stay on top.
                    val groups = matched.groupBy { it.kind }.entries.toList()
                    val showGroupHeadings = groups.size > 1
                    groups.forEachIndexed { index, (kind, group) ->
                        if (showGroupHeadings) {
                            item(key = "group_${kind.name}") {
                                Text(
                                    hotlineGroupTitle(kind),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Muted,
                                    modifier = Modifier
                                        .padding(top = if (index == 0) 0.dp else OliveSpace.xs)
                                        .semantics { heading() },
                                )
                            }
                        }
                        items(group, key = { it.id }) { resource ->
                            val onNavigate: (() -> Unit)? = if (onBack == null && resource.hasMapLocation) {
                                {
                                    session.locationMap.queuePrivateDestination(
                                        resource.name,
                                        resource.latitude!!,
                                        resource.longitude!!,
                                    )
                                    session.navigation.openSafePage(SafePage.Location)
                                }
                            } else null
                            HotlineResourceCard(
                                resource = resource,
                                saved = resource.id in savedIds,
                                onToggleSave = {
                                    if (accountId.isNotBlank()) {
                                        SavedHotlineStore.toggle(context, accountId, resource.id)
                                    }
                                },
                                onOpen = open,
                                onNavigate = onNavigate,
                            )
                        }
                    }
                }

                item {
                    OliveIdeas(
                        listOf(
                            OliveIdea(stringResource(R.string.support_idea_favourites), Icons.Outlined.FavoriteBorder, OliveTint.Rose, OliveShapes.Clover),
                            OliveIdea(stringResource(R.string.support_idea_text), Icons.AutoMirrored.Outlined.Message, OliveTint.Sky, OliveShapes.Flower),
                        ),
                    )
                }
                item {
                    val date = LocalDate.parse(catalog.checkedOn)
                        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
                    OliveSection(
                        title = stringResource(R.string.resources_more_directories),
                        footer = stringResource(R.string.support_checked_on, date),
                    ) {
                        OliveRow(
                            title = stringResource(R.string.support_full_directory),
                            icon = Icons.AutoMirrored.Outlined.OpenInNew,
                            iconTint = OliveTileColor.Sky,
                            onClick = { open(CANADA_SUPPORT_DIRECTORY_URL, false) },
                        )
                        OliveRow(
                            title = stringResource(R.string.support_world_directory),
                            icon = Icons.Outlined.Public,
                            iconTint = OliveTileColor.Teal,
                            divider = false,
                            onClick = { open("https://lila.help/", false) },
                        )
                    }
                }
            }
            if (openFailed) item {
                AccessibleMessage(
                    stringResource(R.string.support_open_failed),
                    modifier = Modifier.testTag("hotline_open_failed"),
                )
            }
        }
    }
}

/**
 * Links to the Government of Canada's support directory.
 *
 * @param open Opens the directory URL using the screen's link handler.
 */
@Composable
private fun CanadaDirectoryButton(open: (String, Boolean) -> Unit) {
    TextButton(onClick = { open(CANADA_SUPPORT_DIRECTORY_URL, false) }) {
        Text(stringResource(R.string.support_full_directory))
    }
}

private const val CANADA_SUPPORT_DIRECTORY_URL =
    "https://www.canada.ca/en/women-gender-equality/gender-based-violence/get-help-now.html"

/**
 * Opens a validated `tel:` dialer, `smsto:` text or `https://` support website intent outside the app.
 *
 * @param context Context used to start the dialer, messaging or browser intent.
 * @param value The telephone number, text number or HTTPS link from the hotline entry.
 * @param dial Whether to open the dialer for a tel: number instead of a text or website.
 * @return True when an approved intent was started. Nothing is called or sent without the user.
 */
private fun openHotlineDestination(context: Context, value: String, dial: Boolean): Boolean {
    val uri = value.toUri()
    val intent = when {
        dial -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", hotlineDialNumber(value) ?: return false, null))
        uri.scheme == "smsto" -> {
            val number = value.removePrefix("smsto:")
            if (!number.matches(Regex("[+]?[0-9]+"))) return false
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
        }
        uri.scheme == "https" && !uri.host.isNullOrBlank() -> Intent(Intent.ACTION_VIEW, uri)
        else -> return false
    }
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

internal enum class HotlineTab {
    All,
    Saved,
    Hotlines,
    Shelters,
    LegalAid,
    Counseling,
    CrisisServices,
}

/**
 * Maps a directory tab to its optional [HotlineResourceKind] filter.
 *
 * @receiver The directory tab that determines the resource filter.
 * @return The category associated with this tab, or null when the tab shows all categories.
 */
internal fun HotlineTab.resourceKind(): HotlineResourceKind? = when (this) {
    HotlineTab.All, HotlineTab.Saved -> null
    HotlineTab.Hotlines -> HotlineResourceKind.Hotline
    HotlineTab.Shelters -> HotlineResourceKind.Shelter
    HotlineTab.LegalAid -> HotlineResourceKind.LegalAid
    HotlineTab.Counseling -> HotlineResourceKind.Counseling
    HotlineTab.CrisisServices -> HotlineResourceKind.CrisisService
}
