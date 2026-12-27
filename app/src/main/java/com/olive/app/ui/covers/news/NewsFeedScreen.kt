// Lists headlines and opens saved articles.
package com.olive.app.ui.covers.news

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.news.NewsArticle
import com.olive.app.data.news.NewsScope
import com.olive.app.ui.covers.CoverAccountPanel
import com.olive.app.ui.covers.CoverSegmented
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.users.shared.navigation.*
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// A feed snapshot keeps rendering independent of location lookup, cache loading and tab history.
internal data class NewsFeedState(
    val tab: String,
    val scope: NewsScope,
    val query: String,
    val articles: List<NewsArticle>,
    val saved: List<NewsArticle>,
    val loading: Boolean,
    val newsError: Boolean,
    val currentPlace: String,
    val category: String = "All",
    val history: List<NewsArticle> = emptyList(),
    val showHistory: Boolean = false,
    val offline: Boolean = false,
    /** The same feed is being fetched again, so its stories stay on screen meanwhile. */
    val refreshing: Boolean = false,
) {
    val visibleArticles
        get() = (when {
            tab == "Saved" && showHistory -> history
            tab == "Saved" -> saved
            else -> articles
        }).filter { article ->
            query.isBlank() || article.title.contains(query, true) || article.source.contains(
                query,
                true
            )
        }
}

internal data class NewsFeedActions(
    val search: (String) -> Unit,
    val changeScope: (NewsScope) -> Unit,
    val editLocation: () -> Unit,
    val refresh: () -> Unit,
    val openArticle: (NewsArticle) -> Unit,
    val changeCategory: (String) -> Unit = {},
    val toggleHistory: (Boolean) -> Unit = {},
    val clearHistory: () -> Unit = {},
    val submitSearch: () -> Unit = {},
)
/**
 * Shows loading, error, and article-list states for the Daily Digest.
 *
 * @param session Session view model supplying digest state and actions.
 * @param modifier Modifier applied to the feed container.
 * @param listState The scroll state of the displayed list.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun NewsFeed(
    session: SessionViewModel,
    feed: NewsFeedState,
    actions: NewsFeedActions,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val languageTag = systemLocale().toLanguageTag()
    val shareTitle = uiText(R.string.news_share_article)
    with(feed) {
        if (tab == "Today") NewsPicturePrefetch(articles, listState)
        // Large text needs the full width, so two stories never share a line then.
        val roomForPairs = LocalDensity.current.fontScale < LARGE_TEXT_SCALE
        PullToRefreshBox(isRefreshing = refreshing, onRefresh = actions.refresh, modifier = modifier) {
            key(tab) {
                LazyColumn(
                    Modifier.fillMaxSize().oliveScrollbar(listState).testTag("news_cover"),
                    state = listState,
                    contentPadding = PaddingValues(top = NewsSpace.sm, bottom = NewsSpace.section),
                ) {
                // Shows loading, articles, or an error for the current news request.
                when (tab) {
                    "Account" -> {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(start = NewsSpace.page, end = 64.dp, top = NewsSpace.sm)
                                    // The lamp cord ends above the card below.
                                    .heightIn(min = PULL_CHAIN_LENGTH_DP - 20.dp),
                                verticalArrangement = Arrangement.spacedBy(NewsSpace.sm),
                            ) {
                                Text(
                                    stringResource(R.string.account),
                                    style = NewsType.lead,
                                    modifier = Modifier.semantics { heading() })
                                Text(
                                    stringResource(R.string.manage_the_profile_details_shown_in_daily_digest),
                                    style = NewsType.meta,
                                    color = NewsStyle.colors.muted,
                                )
                            }
                        }
                        item {
                            NewsSurface(Modifier.fillMaxWidth().padding(horizontal = NewsSpace.page, vertical = NewsSpace.md)) {
                                Box(Modifier.padding(NewsSpace.lg)) { CoverAccountPanel(session) }
                            }
                        }
                        item { AppVersionFooter() }
                    }

                    else -> {
                        val today = tab == "Today"
                        val margin = Modifier.padding(horizontal = NewsSpace.page)
                        item(key = "news_top") {
                            Column(margin, verticalArrangement = Arrangement.spacedBy(NewsSpace.xs)) {
                                if (today) NewsDateHeader(
                                    edition = if (scope == NewsScope.LOCAL) currentPlace else uiText(R.string.global),
                                    isOffline = offline && !loading,
                                    onEditLocation = if (scope == NewsScope.LOCAL) actions.editLocation else null,
                                    loading = loading && !refreshing && scope == NewsScope.LOCAL,
                                    scope = scope,
                                )
                                NewsSearchField(query, tab == "Saved", actions)
                                if (!today) NewsSavedToggle(
                                    showHistory, history.isNotEmpty(), actions.toggleHistory, actions.clearHistory,
                                    Modifier.padding(top = NewsSpace.sm),
                                )
                            }
                        }
                        // The sections stay under the masthead while the stories scroll.
                        if (today) stickyHeader(key = "news_sections") {
                            NewsCategoryChips(category, actions.changeCategory)
                        } else item(key = "news_saved_title") {
                            NewsSectionLabel(
                                uiText(if (showHistory) R.string.news_recently_read else R.string.saved_stories),
                                margin.padding(top = NewsSpace.xl),
                            ) {
                                if (visibleArticles.isNotEmpty()) Text(
                                    visibleArticles.size.toString(),
                                    color = NewsStyle.colors.muted, style = NewsType.control,
                                )
                            }
                        }
                        val firstLoad = today && loading && !refreshing
                        val unavailable = today && newsError && !loading && articles.isEmpty()
                        val visible = if (firstLoad) emptyList() else visibleArticles
                        if (firstLoad) item(key = "news_loading") {
                            NewsFeedSkeleton(margin.padding(top = NewsSpace.lg))
                        }
                        if (unavailable) item(key = "news_unavailable") {
                            NewsNotice(
                                Icons.Outlined.CloudOff,
                                stringResource(R.string.live_news_is_unavailable_check_your_connection_and_try_again),
                                margin,
                                action = stringResource(R.string.retry),
                                onAction = actions.refresh,
                            )
                        }
                        // Show the empty message only when nothing is loading and there is no error to show instead.
                        if (visible.isEmpty() && !firstLoad && !unavailable) item(key = "news_empty") {
                            NewsNotice(
                                when {
                                    query.isNotBlank() -> Icons.Outlined.SearchOff
                                    today -> Icons.AutoMirrored.Outlined.Article
                                    showHistory -> Icons.Outlined.History
                                    else -> Icons.Outlined.BookmarkBorder
                                },
                                uiText(
                                    when {
                                        query.isNotBlank() || today -> R.string.no_stories_found
                                        showHistory -> R.string.news_no_recent_stories
                                        else -> R.string.no_saved_stories_yet
                                    },
                                ),
                                margin,
                            )
                        }
                        // The first Today story leads the page when not searching.
                        val hero = visible.firstOrNull()?.takeIf { today && query.isBlank() }
                        if (hero != null) item(key = "hero_${hero.link}") {
                            NewsHeroCard(
                                hero,
                                languageTag,
                                saved.any { it.link == hero.link },
                                onOpen = { actions.openArticle(hero) },
                                onBookmark = newsBookmarkAction(session, hero),
                                modifier = margin.padding(top = NewsSpace.lg).newsAppear(),
                            )
                        }
                        if (hero != null && visible.size > 1) item(key = "news_latest") {
                            NewsSectionLabel(uiText(R.string.latest_stories), margin.padding(top = NewsSpace.xl))
                        }
                        val blocks = newsFeedBlocks(
                            if (hero != null) visible.drop(1) else visible,
                            pairs = hero != null && roomForPairs,
                        )
                        itemsIndexed(blocks, key = { _, block -> block.key }) { index, block ->
                            // Only the first screen of stories rises in. Later ones are ready as they scroll up.
                            val arrival = if (index < NEWS_ARRIVING_BLOCKS) Modifier.newsAppear(index + 1) else Modifier
                            Column(margin.then(arrival)) {
                                if (index > 0) NewsDivider()
                                val second = block.second
                                if (second != null) Row(
                                    Modifier.padding(vertical = NewsSpace.lg),
                                    horizontalArrangement = Arrangement.spacedBy(NewsSpace.lg),
                                ) {
                                    listOf(block.first, second).forEach { article ->
                                        NewsPairStory(
                                            article,
                                            languageTag,
                                            saved.any { it.link == article.link },
                                            onOpen = { actions.openArticle(article) },
                                            onBookmark = newsBookmarkAction(session, article),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                } else {
                                    val article = block.first
                                    SwipeableNewsArticleCard(
                                        article,
                                        languageTag,
                                        saved.any { it.link == article.link },
                                        onOpen = { actions.openArticle(article) },
                                        onBookmark = newsBookmarkAction(session, article),
                                        onShare = {
                                            val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(android.content.Intent.EXTRA_SUBJECT, article.title)
                                                putExtra(
                                                    android.content.Intent.EXTRA_TEXT,
                                                    "${article.title}\n\n${article.publisherUrl.ifBlank { article.link }}"
                                                )
                                            }
                                            context.startActivity(android.content.Intent.createChooser(shareIntent, shareTitle))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}

/** Stories below the lead that rise in when the feed opens. */
private const val NEWS_ARRIVING_BLOCKS = 4

/**
 * Search field of the feed. Typing filters the stories shown; Enter or the search icon submits the text.
 *
 * @param inSaved Whether it searches the saved stories.
 */
@Composable
private fun NewsSearchField(query: String, inSaved: Boolean, actions: NewsFeedActions) {
    val uiText = rememberResourceText()
    OutlinedTextField(
        query,
        actions.search,
        placeholder = {
            Text(uiText(if (inSaved) R.string.search_saved_stories else R.string.search_headlines), maxLines = 1)
        },
        leadingIcon = {
            IconButton(
                onClick = actions.submitSearch,
                modifier = Modifier.size(48.dp).testTag("news_search_submit"),
            ) { Icon(Icons.Outlined.Search, uiText(R.string.search), Modifier.size(24.dp)) }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { actions.submitSearch() }),
        trailingIcon = if (query.isNotBlank()) {
            {
                IconButton(onClick = { actions.search("") }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, uiText(R.string.clear_search), Modifier.size(24.dp))
                }
            }
        } else null,
        singleLine = true,
        shape = NewsShape.control,
        modifier = Modifier.fillMaxWidth().testTag("news_search").keepVisibleWhileTyping(),
        colors = newsFieldColors(),
    )
}

/**
 * Applies a bookmark change immediately and offers to restore a removed article.
 *
 * @param session Session view model providing the bookmark state and actions.
 * @param article The news article to display or bookmark.
 * @return A click handler that applies the bookmark change and offers undo when removing it.
 */
@Composable
internal fun newsBookmarkAction(session: SessionViewModel, article: NewsArticle): () -> Unit {
    val undo = LocalOliveUndo.current
    val removed = stringResource(R.string.undo_bookmark_removed)
    return {
        val wasSaved = session.savedNews.any { it.link == article.link }
        session.setNewsBookmark(article, !wasSaved)
        if (wasSaved) undo(removed) { session.setNewsBookmark(article, true) }
    }
}

/**
 * Switches the Saved tab between bookmarks and on device reading history using a compact segmented toggle.
 *
 * @param showHistory Whether reading history is currently shown.
 * @param hasHistory Whether any reading history exists, enabling the clear action.
 * @param onToggle Callback receiving `true` to show history or `false` for bookmarks.
 * @param onClear Callback that clears reading history.
 * @param modifier Compose modifier applied to the row.
 */
@Composable
private fun NewsSavedToggle(
    showHistory: Boolean,
    hasHistory: Boolean,
    onToggle: (Boolean) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiText = rememberResourceText()
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverSegmented(
            track = NewsStyle.colors.quiet,
            options = listOf(uiText(R.string.news_bookmarks), uiText(R.string.news_history)),
            tags = listOf("news_saved_bookmarks", "news_saved_history"),
            selectedIndex = if (showHistory) 1 else 0,
            onSelect = { onToggle(it == 1) },
            modifier = Modifier.weight(1f),
        )
        if (showHistory && hasHistory) IconButton(
            onClick = onClear,
            modifier = Modifier.size(48.dp).testTag("news_clear_history"),
        ) {
            Icon(Icons.Outlined.DeleteOutline, uiText(R.string.news_clear_history), tint = NewsStyle.colors.muted, modifier = Modifier.size(24.dp))
        }
    }
}

/** Sections in display order. Each maps to a Google News topic section except "All". */
internal val NEWS_TOPIC_CATEGORIES = listOf(
    "All", "World", "Business", "Technology", "Science", "Health", "Sports", "Culture"
)

/**
 * Localized label for a news topic or category key, falling back to the raw topic text.
 *
 * @param topic Topic key such as "Business" or a publisher-provided section name.
 * @return Display label in the current app language.
 */
@Composable
internal fun newsTopicLabel(topic: String): String {
    val uiText = rememberResourceText()
    return when (topic) {
        "All" -> uiText(R.string.news_category_all)
        "World" -> uiText(R.string.news_category_world)
        "News" -> uiText(R.string.ui_news)
        "Politics" -> uiText(R.string.ui_politics)
        "Sports" -> uiText(R.string.ui_sports)
        "Business" -> uiText(R.string.ui_business)
        "Technology" -> uiText(R.string.ui_technology)
        "Health" -> uiText(R.string.ui_health)
        "Science" -> uiText(R.string.ui_science)
        "Environment" -> uiText(R.string.ui_environment)
        "Culture" -> uiText(R.string.culture)
        else -> topic
    }
}

/**
 * Strip of section names. A bar in the section's colour glides under the chosen one, which scrolls to the middle.
 *
 * @param selectedCategory Currently active category ("All" shows the default edition).
 * @param onSelectCategory Callback triggered when a section is tapped.
 * @param modifier Compose modifier applied to the strip.
 */
@Composable
internal fun NewsCategoryChips(
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val news = NewsStyle.colors
    val scroll = rememberScrollState()
    val places = remember { mutableStateMapOf<String, Rect>() }
    val start = remember { Animatable(0f) }
    val end = remember { Animatable(0f) }
    var drawn by remember { mutableStateOf(false) }
    val place = places[selectedCategory]
    LaunchedEffect(place, motion) {
        if (place == null) return@LaunchedEffect
        if (!drawn || !motion) {
            start.snapTo(place.left)
            end.snapTo(place.right)
            drawn = true
        } else {
            // The leading edge moves first, so the bar stretches towards the new section and then catches up.
            val forward = place.left > start.value
            val fast = spring<Float>(dampingRatio = .9f, stiffness = 700f)
            val slow = spring<Float>(dampingRatio = .9f, stiffness = 320f)
            launch { start.animateTo(place.left, if (forward) slow else fast) }
            launch { end.animateTo(place.right, if (forward) fast else slow) }
        }
        val fromStart = if (rtl) scroll.maxValue + scroll.viewportSize - place.center.x else place.center.x
        val target = (fromStart - scroll.viewportSize / 2f).roundToInt().coerceIn(0, scroll.maxValue)
        if (motion) scroll.animateScrollTo(target) else scroll.scrollTo(target)
    }
    val barColor by animateColorAsState(
        newsTopicColor(selectedCategory), if (motion) tween(240) else snap(), label = "News section bar",
    )
    Column(modifier.fillMaxWidth().background(news.page).testTag("news_category_chips")) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = NewsSpace.sm).selectableGroup()
                .drawBehind {
                    if (!drawn) return@drawBehind
                    val inset = NewsSpace.md.toPx()
                    val thick = 3.dp.toPx()
                    drawRoundRect(
                        barColor,
                        topLeft = Offset(start.value + inset, size.height - thick),
                        size = Size((end.value - start.value - inset * 2).coerceAtLeast(0f), thick),
                        cornerRadius = CornerRadius(thick / 2),
                    )
                },
        ) {
            NEWS_TOPIC_CATEGORIES.forEach { category ->
                val isSelected = selectedCategory == category
                Box(
                    Modifier.heightIn(min = 48.dp)
                        .onGloballyPositioned { places[category] = it.boundsInParent() }
                        .clip(NewsShape.tag)
                        .selectable(isSelected, role = Role.Tab) { onSelectCategory(category) }
                        .testTag("news_category_$category")
                        .padding(horizontal = NewsSpace.md),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        newsTopicLabel(category),
                        color = if (isSelected) newsTopicColor(category) else news.muted,
                        style = NewsType.control,
                        maxLines = 1,
                    )
                }
            }
        }
        NewsDivider()
    }
}

/**
 * Wraps a [NewsArticleCard] with swipe gestures to quickly bookmark or share an article.
 *
 * @param article News article being displayed.
 * @param language Current language code.
 * @param saved Whether the article is currently bookmarked.
 * @param onOpen Callback invoked when the article is tapped to read.
 * @param onBookmark Callback invoked when the user swipes to toggle bookmark.
 * @param onShare Callback invoked when the user swipes to share the article.
 * @param modifier Compose modifier applied to the container.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
internal fun SwipeableNewsArticleCard(
    article: NewsArticle,
    language: String,
    saved: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
    onShare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val uiText = rememberResourceText()
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    onBookmark()
                    false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    onShare()
                    false
                }
                SwipeToDismissBoxValue.Settled -> false
            }
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier.fillMaxWidth(),
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val alignment = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
                SwipeToDismissBoxValue.EndToStart -> Alignment.CenterEnd
                SwipeToDismissBoxValue.Settled -> Alignment.Center
            }
            val backgroundColor = when (direction) {
                SwipeToDismissBoxValue.StartToEnd -> NewsStyle.colors.accentSoft
                SwipeToDismissBoxValue.EndToStart -> NewsStyle.colors.accentSoft
                SwipeToDismissBoxValue.Settled -> Color.Transparent
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(NewsShape.card)
                    .background(backgroundColor)
                    .padding(horizontal = 24.dp),
                contentAlignment = alignment
            ) {
                when (direction) {
                    SwipeToDismissBoxValue.StartToEnd -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NewsSpace.xs)
                    ) {
                        Icon(
                            if (saved) Icons.Outlined.BookmarkBorder else Icons.Outlined.Bookmark,
                            null,
                            tint = NewsStyle.colors.accent,
                            modifier = Modifier.size(24.dp)
                        )
                        Text(
                            uiText(R.string.news_swipe_bookmark),
                            color = NewsStyle.colors.accent,
                            style = NewsType.control
                        )
                    }
                    SwipeToDismissBoxValue.EndToStart -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NewsSpace.xs)
                    ) {
                        Text(
                            uiText(R.string.news_swipe_share),
                            color = NewsStyle.colors.accent,
                            style = NewsType.control
                        )
                        Icon(
                            Icons.Outlined.Share,
                            null,
                            tint = NewsStyle.colors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    SwipeToDismissBoxValue.Settled -> {}
                }
            }
        }
    ) {
        // Opaque, so the swipe hint only shows where the row has moved away.
        Box(Modifier.fillMaxWidth().background(NewsStyle.colors.page)) {
            NewsArticleCard(
                article = article,
                language = language,
                saved = saved,
                onOpen = onOpen,
                onBookmark = onBookmark
            )
        }
    }
}
