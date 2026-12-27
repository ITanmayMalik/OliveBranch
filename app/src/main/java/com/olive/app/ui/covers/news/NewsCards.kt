// Story cards of the Daily Digest: the lead story and the list row.
package com.olive.app.ui.covers.news

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.news.NewsArticle
import com.olive.app.data.news.NewsMetadataRepository
import com.olive.app.data.news.estimateReadingMinutes
import com.olive.app.data.news.fallbackNewsTopic
import com.olive.app.data.news.localPublishedDate
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** Drops publisher-duplicated summaries that simply repeat the article headline. */
private fun cleanSummary(title: String, source: String, summary: String): String {
    val trimmed = summary.trim()
    if (trimmed.isBlank()) return ""
    val normalizedTitle = title.removeSuffix(" - $source").trim().lowercase().filter(Char::isLetterOrDigit)
    val normalizedSummary = trimmed.removeSuffix(source).trim().lowercase().filter(Char::isLetterOrDigit)
    return if (normalizedTitle.isNotEmpty() && normalizedSummary.startsWith(normalizedTitle.take(32))) "" else trimmed
}

/** A story with its saved publisher details and the words a card shows. */
private class NewsStory(
    val article: NewsArticle,
    val topicKey: String,
    val title: String,
    val summary: String,
    val source: String,
    val initial: String,
    val minutes: Int,
)

/** Details saved earlier are there on the first frame, so the photo can start at once. */
@Composable
private fun rememberNewsStory(article: NewsArticle): NewsStory {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val metadata = remember(context) { NewsMetadataRepository(context.applicationContext) }
    var displayed by remember(article) {
        mutableStateOf(metadata.cached(article.link, allowStale = true)?.applyTo(article) ?: article)
    }
    LaunchedEffect(article) {
        displayed = metadata.load(article).applyTo(article)
    }
    val minutes = remember(displayed.title, displayed.summary, displayed.wordCount) {
        estimateReadingMinutes(displayed)
    }
    val source = displayed.source.ifBlank { uiText(R.string.ui_daily_digest) }
    return NewsStory(
        article = displayed,
        topicKey = displayed.topic.ifBlank { fallbackNewsTopic(displayed.title) },
        title = displayed.title.removeSuffix(" - ${displayed.source}"),
        summary = cleanSummary(displayed.title, displayed.source, displayed.summary),
        source = source,
        initial = source.take(1).uppercase(),
        minutes = minutes,
    )
}

/** Publisher, date, reading time and the subscription note. It wraps onto more lines with large text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewsStoryMeta(story: NewsStory, language: String, paywallTag: Modifier = Modifier) {
    val uiText = rememberResourceText()
    val muted = NewsStyle.colors.muted
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(NewsSpace.sm),
        verticalArrangement = Arrangement.spacedBy(NewsSpace.xs),
    ) {
        Text(
            story.source,
            Modifier.align(Alignment.CenterVertically),
            color = NewsStyle.colors.ink,
            style = NewsType.topic,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "· ${story.article.localPublishedDate(language)}",
            Modifier.align(Alignment.CenterVertically),
            color = muted,
            style = NewsType.meta,
        )
        Text(
            "· ${uiText(R.string.news_min_read, story.minutes)}",
            Modifier.align(Alignment.CenterVertically),
            color = muted,
            style = NewsType.meta,
        )
        if (story.article.isPaywalled == true) NewsNoteTag(uiText(R.string.ui_paywall), Icons.Outlined.Lock, paywallTag)
    }
}

/** Read link on one side and the save button, a separate target, on the other. */
@Composable
private fun NewsStoryActions(saved: Boolean, onBookmark: () -> Unit) {
    val accent = NewsStyle.colors.accent
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NewsSpace.xs),
        ) {
            Text(
                stringResource(R.string.read_full_story),
                Modifier.weight(1f, fill = false),
                color = accent,
                style = NewsType.control,
            )
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp), tint = accent)
        }
        NewsBookmarkButton(saved, onBookmark)
    }
}

/**
 * Compact story row: section, serif headline beside a small picture, short summary, source and date,
 * reading link and an independent save button.
 *
 * @param article The news article to display.
 * @param language Current display language code.
 * @param saved Whether the article is currently bookmarked.
 * @param onOpen Runs when the user opens the article.
 * @param onBookmark Runs when the user toggles the bookmark.
 */
@Composable
internal fun NewsArticleCard(
    article: NewsArticle,
    language: String,
    saved: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
) {
    val story = rememberNewsStory(article)
    val source = remember { MutableInteractionSource() }
    // A flat row on the page colour: the feed draws the dividers, and swipe actions stay hidden behind it.
    Surface(
        onClick = onOpen,
        modifier = Modifier
            .animateContentSize()
            .fillMaxWidth()
            .testTag("news_article_card")
            .semantics(mergeDescendants = true) {}
            .newsPress(source),
        color = NewsStyle.colors.page,
        contentColor = NewsStyle.colors.ink,
        interactionSource = source,
    ) {
        Column(
            Modifier.padding(top = NewsSpace.lg, bottom = NewsSpace.xs),
            verticalArrangement = Arrangement.spacedBy(NewsSpace.sm),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(NewsSpace.sm)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(NewsSpace.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NewsSpace.sm)) {
                        NewsTopicTag(
                            newsTopicLabel(story.topicKey), story.topicKey, Modifier.testTag("news_article_topic"),
                        )
                        Text(
                            story.title,
                            color = NewsStyle.colors.ink,
                            style = NewsType.story,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    NewsPicture(
                        story.article.imageUrl, "news_article_image", Modifier.size(NEWS_THUMBNAIL_SIZE),
                        tint = newsTopicColor(story.topicKey), initial = story.initial,
                    )
                }
                if (story.summary.isNotBlank()) {
                    Text(
                        story.summary,
                        color = NewsStyle.colors.muted,
                        style = NewsType.meta,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                NewsStoryMeta(story, language, Modifier.testTag("news_article_paywall"))
            }
            NewsStoryActions(saved, onBookmark)
        }
    }
}

/**
 * Lead story at the top of the Today feed: a full-width picture, a large serif headline, the summary,
 * source and date.
 *
 * @param article The featured [NewsArticle] to render.
 * @param language User's current display language code.
 * @param saved Whether this article is currently bookmarked.
 * @param onOpen Callback invoked when the user taps the card to read the article.
 * @param onBookmark Callback invoked when the user toggles the bookmark status.
 * @param modifier Compose modifier applied to the card layout.
 */
@Composable
internal fun NewsHeroCard(
    article: NewsArticle,
    language: String,
    saved: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiText = rememberResourceText()
    val story = rememberNewsStory(article)
    val news = NewsStyle.colors
    NewsSurface(
        onClick = onOpen,
        modifier = modifier
            .animateContentSize()
            .fillMaxWidth()
            .testTag("news_hero_card")
            .semantics(mergeDescendants = true) {},
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                NewsPicture(
                    story.article.imageUrl, "news_hero_image", Modifier.matchParentSize(),
                    tint = newsTopicColor(story.topicKey), initial = story.initial, shape = RectangleShape,
                )
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(NewsSpace.md)
                        .background(news.accent, NewsShape.tag)
                        .padding(horizontal = NewsSpace.sm, vertical = NewsSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(NewsSpace.xs),
                ) {
                    Icon(Icons.Outlined.Star, null, Modifier.size(16.dp), tint = news.onAccent)
                    Text(uiText(R.string.news_top_story), color = news.onAccent, style = NewsType.topic)
                }
            }
            Column(
                Modifier.padding(start = NewsSpace.lg, end = NewsSpace.sm, top = NewsSpace.md, bottom = NewsSpace.xs),
                verticalArrangement = Arrangement.spacedBy(NewsSpace.sm),
            ) {
                Column(
                    Modifier.padding(end = NewsSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(NewsSpace.sm),
                ) {
                    NewsTopicTag(newsTopicLabel(story.topicKey), story.topicKey)
                    Text(
                        story.title,
                        Modifier.semantics { heading() },
                        color = news.ink,
                        style = NewsType.lead,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (story.summary.isNotBlank()) {
                        Text(
                            story.summary,
                            color = news.muted,
                            style = NewsType.standfirst,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    NewsStoryMeta(story, language)
                }
                NewsStoryActions(saved, onBookmark)
            }
        }
    }
}
