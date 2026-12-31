// Shows the daily digest cover.
package com.olive.app.ui.covers.news

import com.olive.app.ui.covers.coverSosTaps
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.location.CoverLocation
import com.olive.app.data.news.*
import com.olive.app.ui.covers.rememberCoverSearchSubmit
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Daily Digest refreshes local/global headlines while bookmarks stay saved separately. Its look comes from NewsStyle.kt.
 *
 * @param session Session view model supplying digest state and actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewsCover(
    session: SessionViewModel,
    locationPermissionVersion: Int = 0,
    interactive: Boolean = true
) = NewsTheme {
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
    val masthead = rememberNewsMasthead()
    val motion = remember(context) { isMotionEnabled(context) }
    LaunchedEffect(tab) {
        // The appearance cord hangs over the Account page, so the masthead above it stays still.
        masthead.locked = tab == "Account"
        masthead.open()
    }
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
            masthead.open()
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
    // Which feed the stories on screen belong to. Fetching the same feed again keeps them visible.
    val feedKey = listOf(languageTag, scope, fallbackPlace, customPlace, locationPreferenceKey, category)
    var shownFeed by remember { mutableStateOf<List<Any>?>(null) }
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
            if (cached.isNotEmpty() && instant.isNotEmpty()) shownFeed = feedKey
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
        shownFeed = feedKey
        completedRequest = request
    }
    val submitSearch = rememberCoverSearchSubmit(session, interactive) { query = "" }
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
                    if (session.account.interceptSearchAsync(candidate)) {
                        locationDraft = ""
                        locationEditorOpen = false
                    } else if (locationEditorOpen && locationDraft == candidate) {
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
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Scaffold(
            modifier = if (reading) Modifier.clearAndSetSemantics { hideFromAccessibility() } else Modifier,
            containerColor = NewsStyle.colors.page,
            contentColor = NewsStyle.colors.ink,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                NewsMasthead(
                    masthead,
                    onRefresh = if (tab == "Today") ({ refresh++ }) else null,
                    refreshEnabled = !loading,
                    edition = if (tab == "Today") ({ NewsScopeToggle(scope, { scope = it }) }) else null,
                    sos = Modifier.coverSosTaps(session),
                )
            },
            bottomBar = {
                Column {
                    NewsDivider()
                    NavigationBar(
                        modifier = Modifier.testTag("cover_navigation"),
                        containerColor = NewsStyle.colors.raised,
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
                                    locationSaveScope.launch {
                                        if (motion) activeListState.animateScrollToItem(0) else activeListState.scrollToItem(0)
                                        masthead.open()
                                    }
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
                                        "Today" -> if (tab == choice) Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Outlined.Article
                                        "Saved" -> if (tab == choice) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
                                        else -> if (tab == choice) Icons.Filled.Person else Icons.Outlined.PersonOutline
                                    }, null, Modifier.size(26.dp)
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NewsStyle.colors.accent,
                                indicatorColor = NewsStyle.colors.accentSoft,
                                selectedTextColor = NewsStyle.colors.accent,
                                unselectedIconColor = NewsStyle.colors.muted,
                                unselectedTextColor = NewsStyle.colors.muted,
                            ),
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
            Box(
                Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().nestedScroll(masthead),
            ) {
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
                                refreshing = loading && shownFeed == feedKey && articles.isNotEmpty(),
                            ),
                            NewsFeedActions(
                                search = { value ->
                                    query = value
                                },
                                submitSearch = { submitSearch(query) },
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
        // Hangs from the top edge of the bar. The Account page has no bar buttons at that end.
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
            transitionSpec = { newsReaderMove(targetState != null, initialState != null, motion) },
            contentKey = { it?.link },
            label = "News article reader",
        ) { article ->
            if (article != null) {
                val readerActive = interactive && selected?.link == article.link
                Surface(
                    Modifier.fillMaxSize(),
                    color = NewsStyle.colors.page,
                    contentColor = NewsStyle.colors.ink,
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
