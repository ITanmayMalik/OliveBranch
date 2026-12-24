// Shows the daily digest cover.
package com.olive.app.ui.covers.news

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.location.CoverLocation
import com.olive.app.data.news.*
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.users.shared.navigation.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Daily Digest refreshes local/global headlines while bookmarks stay saved separately. UI sizing/color, the feed uses Cream bars, 20dp side padding, 14dp gaps, and the shared Olive typography/colors.
 *
 * @param session Session view model supplying digest state and actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewsCover(
    session: SessionViewModel,
    locationPermissionVersion: Int = 0,
    interactive: Boolean = true
) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val locale = systemLocale()
    val languageTag = locale.toLanguageTag()
    val tabSaver = remember {
        Saver<String, String>(
            save = { if (it == "Account") "Today" else it },
            restore = { if (it == "Account") "Today" else it },
        )
    }
    var tab by rememberSaveable(session.coverAccountId, stateSaver = tabSaver) { mutableStateOf("Today") }
    var scope by rememberSaveable(session.coverAccountId) { mutableStateOf(NewsScope.LOCAL) }
    var query by remember { mutableStateOf("") }
    val articleSaver = remember {
        androidx.compose.runtime.saveable.Saver<NewsArticle?, String>(
            save = { it?.toJson()?.toString() },
            restore = { runCatching { NewsArticle.fromJson(org.json.JSONObject(it)) }.getOrNull() },
        )
    }
    var selected by rememberSaveable(session.coverAccountId, stateSaver = articleSaver) { mutableStateOf<NewsArticle?>(null) }
    var articles by remember(languageTag) { mutableStateOf<List<NewsArticle>>(emptyList()) }
    var completedRequest by remember { mutableStateOf<List<Any>?>(null) }
    var newsError by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val tabHistory = remember { mutableListOf<String>() }
    val saved = session.savedNews
    val fallbackPlace = session.deliveryAddress.generalLocation.ifBlank { "Canada" }
    val locationPreferenceKey = "custom_location_${session.coverAccountId ?: "guest"}"
    val locationPreferences = remember(context) {
        context.getSharedPreferences(
            "daily_digest_preferences",
            android.content.Context.MODE_PRIVATE
        )
    }
    val feedCache = remember(context) { NewsFeedCacheStore(context.applicationContext) }
    var customPlace by rememberSaveable(locationPreferenceKey) {
        mutableStateOf(
            locationPreferences.getString(
                locationPreferenceKey,
                ""
            ).orEmpty()
        )
    }
    var currentPlace by rememberSaveable(locationPreferenceKey) { mutableStateOf(customPlace.ifBlank { fallbackPlace }) }
    var locationEditorOpen by remember { mutableStateOf(false) }
    var locationDraft by remember { mutableStateOf("") }
    var category by rememberSaveable(session.coverAccountId) { mutableStateOf("All") }
    var showHistory by rememberSaveable(session.coverAccountId) { mutableStateOf(false) }
    val historyStore = remember(context) { NewsReadingHistoryStore(context.applicationContext) }
    var readingHistory by remember { mutableStateOf<List<NewsArticle>>(emptyList()) }
    // Reload history whenever the user returns from an article or opens the Saved tab.
    LaunchedEffect(selected, tab) {
        if (selected == null) readingHistory = withContext(Dispatchers.IO) { historyStore.load() }
    }
    var handledCoverReset by remember { mutableIntStateOf(session.coverReset) }
    LaunchedEffect(interactive, session.coverReset) {
        val resetChanged = session.coverReset != handledCoverReset
        handledCoverReset = session.coverReset
        if (!interactive || resetChanged) {
            if (tab == "Account") {
                tab = "Today"
                selected = null
            }
            tabHistory.removeAll { it == "Account" }
            locationEditorOpen = false
        }
    }
    val todayListState = rememberLazyListState()
    val savedListState = rememberLazyListState()
    val accountListState = rememberLazyListState()
    var lastTab by remember { mutableStateOf(tab) }
    LaunchedEffect(tab) {
        if (tab != lastTab) {
            lastTab = tab
            when (tab) {
                "Today" -> todayListState
                "Saved" -> savedListState
                else -> accountListState
            }.scrollToItem(0)
        }
    }
    var lastFeedFilter by remember { mutableStateOf(Triple(scope, category, customPlace)) }
    LaunchedEffect(scope, category, customPlace) {
        val current = Triple(scope, category, customPlace)
        if (current != lastFeedFilter) {
            lastFeedFilter = current
            todayListState.scrollToItem(0)
        }
    }
    var lastShowHistory by remember { mutableStateOf(showHistory) }
    LaunchedEffect(showHistory) {
        if (showHistory != lastShowHistory) {
            lastShowHistory = showHistory
            savedListState.scrollToItem(0)
        }
    }
    // Back closes an article first, then returns through the previous news tabs.
    val back = rememberOliveBack(interactive && selected == null, preview = tab != "Today" || tabHistory.isNotEmpty()) {
        // Opens the selected news section or saved-article view.
        when {
            selected != null -> selected = null
            tabHistory.isNotEmpty() -> {
                selected = null
                tab = tabHistory.removeAt(tabHistory.lastIndex)
            }

            tab != "Today" -> {
                selected = null
                tab = "Today"
            }
        }
    }
    val request = listOf(
        languageTag,
        scope,
        refresh,
        session.coverReset,
        fallbackPlace,
        locationPermissionVersion,
        customPlace,
        locationPreferenceKey,
        category,
    )
    val loading = request != completedRequest
    LaunchedEffect(request) {
        if (!interactive && articles.isNotEmpty()) {
            completedRequest = request
            return@LaunchedEffect
        }
        newsError = false
        if (scope == NewsScope.LOCAL) currentPlace =
            customPlace.ifBlank { CoverLocation.city(context, fallbackPlace) }
        if (articles.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { feedCache.load(languageTag, scope) }
                ?.takeIf { scope != NewsScope.LOCAL || it.place == currentPlace }?.articles.orEmpty()
            val instant = cached.ifEmpty {
                if (locale.language == "en") curatedOfflineArticles(currentPlace) else emptyList()
            }
                .filter { category == "All" || it.topic.equals(category, true) }
            if (instant.isNotEmpty()) articles = instant
        }
        // Use the fallback when news cover is unavailable.
        try {
            GoogleNewsRepository().latest(languageTag, scope, currentPlace, category).also {
                articles = it
                newsError = it.isEmpty()
                // Only the unfiltered edition is cached so category feeds never overwrite it.
                if (category == "All") withContext(Dispatchers.IO) {
                    feedCache.save(
                        languageTag,
                        scope,
                        currentPlace,
                        it
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            val cached = withContext(Dispatchers.IO) { feedCache.load(languageTag, scope) }
                ?.takeIf { scope != NewsScope.LOCAL || it.place == currentPlace }?.articles.orEmpty()
            // Bundled evergreen articles are available in English.
            articles = cached.ifEmpty {
                if (locale.language == "en") curatedOfflineArticles(currentPlace) else emptyList()
            }
                .filter { category == "All" || it.topic.equals(category, true) }
            newsError = true
        }
        completedRequest = request
    }
    LaunchedEffect(query) {
        if (session.account.interceptSearchAsync(query)) query = ""
    }
    LaunchedEffect(locationEditorOpen, locationDraft) {
        if (locationEditorOpen && session.account.interceptSearchAsync(locationDraft)) locationDraft = ""
    }
    val locationSaveScope = rememberCoroutineScope()
    var savingLocation by remember { mutableStateOf(false) }
    if (locationEditorOpen) NewsLocationDialog(locationDraft, { value ->
        locationDraft = value.take(120)
    }, onDismiss = { locationEditorOpen = false }, onSave = {
        if (!savingLocation) {
            val candidate = locationDraft
            savingLocation = true
            locationSaveScope.launch {
                try {
                    if (!session.account.interceptSearchAsync(candidate) &&
                        locationEditorOpen && locationDraft == candidate
                    ) {
                        customPlace = candidate.trim()
                        currentPlace = customPlace
                        locationPreferences.edit { putString(locationPreferenceKey, customPlace) }
                        locationEditorOpen = false
                        refresh++
                    }
                } finally {
                    savingLocation = false
                }
            }
        }
    }, onUseDeviceLocation = {
        customPlace = ""
        currentPlace = fallbackPlace
        locationPreferences.edit { remove(locationPreferenceKey) }
        locationEditorOpen = false
        refresh++
    })
    val reading = selected != null
    // Narrow screens and large text give the edition switch its own line so the masthead stays whole.
    val scopeBelow = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE || LocalConfiguration.current.screenWidthDp < 400
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Scaffold(
            modifier = if (reading) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier,
            containerColor = Cream,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column {
                    TopAppBar(
                        title = {
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Outlined.Newspaper,
                                        null,
                                        Modifier.size(22.dp).testTag("cover_brand_news"),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        uiText(R.string.ui_daily_digest),
                                        fontFamily = FontFamily.Serif,
                                        fontSize = 21.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (tab == "Today") Text(
                                    if (scope == NewsScope.LOCAL) uiText(R.string.local_edition)
                                    else uiText(R.string.global_edition),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Muted,
                                )
                            }
                        },
                        actions = {
                            if (tab == "Today") {
                                if (!scopeBelow) NewsScopeToggle(scope, { scope = it }, Modifier.padding(end = 2.dp))
                                IconButton(
                                    onClick = { refresh++ },
                                    enabled = !loading,
                                    modifier = Modifier.size(48.dp),
                                ) { Icon(Icons.Outlined.Refresh, uiText(R.string.refresh), Modifier.size(20.dp)) }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Cream),
                    )
                    if (scopeBelow && tab == "Today") NewsScopeToggle(
                        scope, { scope = it }, Modifier.padding(start = OliveSpace.lg, bottom = OliveSpace.sm),
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                }
            },
            bottomBar = {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                    NavigationBar(
                        modifier = Modifier.testTag("cover_navigation"),
                        containerColor = Cream,
                        tonalElevation = 0.dp,
                    ) {
                    listOf("Today", "Saved", "Account").forEach { choice ->
                        NavigationBarItem(
                            selected = tab == choice, onClick = {
                                if (choice == tab && selected == null) {
                                    val activeListState = when (tab) {
                                        "Today" -> todayListState
                                        "Saved" -> savedListState
                                        else -> accountListState
                                    }
                                    locationSaveScope.launch { activeListState.scrollToItem(0) }
                                } else {
                                    if (choice != tab) tabHistory += tab
                                    selected = null
                                    tab = choice
                                    if (choice == "Account") session.recordSettingsInteraction(
                                        "Daily Digest",
                                        "Opened account page"
                                    )
                                }
                            },
                            icon = {
                                Icon(
                                    when (choice) {
                                        "Today" -> Icons.AutoMirrored.Outlined.Article
                                        "Saved" -> if (tab == choice) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder
                                        else -> Icons.Outlined.PersonOutline
                                    }, null
                                )
                            },
                            label = {
                                Text(
                                    // Opens the selected news section or saved-article view.
                                    when (choice) {
                                        "Today" -> uiText(R.string.today)
                                        "Saved" -> uiText(R.string.saved)
                                        else -> uiText(
                                            R.string.account
                                        )
                                    }
                                )
                            })
                    }
                }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
                OliveUndoOverlay(scopeKey = session.coverAccountId, enabled = interactive && !reading) {
                    OliveRouteEntrance(tab, back) {
                        NewsFeed(
                            session,
                            NewsFeedState(
                                tab, scope, query, articles, saved, loading, newsError, currentPlace,
                                category = category,
                                history = readingHistory,
                                showHistory = showHistory,
                                offline = newsError && articles.isNotEmpty(),
                            ),
                            NewsFeedActions(
                                search = { value ->
                                    query = value
                                },
                                changeScope = { scope = it },
                                editLocation = {
                                    locationDraft = currentPlace
                                    locationEditorOpen = true
                                },
                                refresh = { refresh++ },
                                openArticle = { selected = it },
                                changeCategory = { category = it },
                                toggleHistory = { showHistory = it },
                                clearHistory = {
                                    historyStore.clear()
                                    readingHistory = emptyList()
                                },
                            ),
                            Modifier.fillMaxSize(),
                            listState = when (tab) {
                                "Today" -> todayListState
                                "Saved" -> savedListState
                                else -> accountListState
                            },
                        )
                    }
                }
            }
        }
        if (tab == "Account" && !reading) {
            com.olive.app.ui.shared.AppearancePullChain(
                modifier = Modifier.align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(end = 8.dp),
            )
        }
        AnimatedContent(
            targetState = selected,
            modifier = Modifier.matchParentSize(),
            transitionSpec = {
                val enter = if (targetState != null) slideInVertically(tween(280)) { it }
                    else EnterTransition.None
                val exit = if (initialState != null) slideOutVertically(tween(220)) { it }
                    else ExitTransition.None
                enter togetherWith exit
            },
            contentKey = { it?.link },
            label = "News article reader",
        ) { article ->
            if (article != null) {
                val readerActive = interactive && selected?.link == article.link
                Surface(
                    Modifier.fillMaxSize(),
                    color = Cream,
                    contentColor = Ink,
                ) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        OliveUndoOverlay(scopeKey = session.coverAccountId, enabled = readerActive) {
                            NewsArticleReader(
                                article = article,
                                saved = saved.any { it.link == article.link },
                                active = readerActive,
                                modifier = Modifier.fillMaxSize().testTag("news_cover"),
                                onBack = { selected = null },
                                onBookmark = newsBookmarkAction(session, article),
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.fillMaxSize())
            }
        }
    }
}
