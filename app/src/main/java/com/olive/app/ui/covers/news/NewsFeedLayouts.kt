// Arranges the feed: which stories share a line, the two-up pair, and the loading and message states.
package com.olive.app.ui.covers.news

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.news.NewsArticle
import com.olive.app.data.news.NewsMetadataRepository
import com.olive.app.data.news.fallbackNewsTopic
import com.olive.app.data.news.localPublishedDate
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.LocalizedIcon as Icon

/** One line of the feed below the lead story: a single row, or two stories side by side. */
internal data class NewsBlock(val first: NewsArticle, val second: NewsArticle? = null) {
    val key get() = if (second == null) first.link else "pair_${first.link}"
}

/** Lines in one repeat of the feed: a pair, then single rows. */
private const val NEWS_ROWS_AFTER_PAIR = 4

/** Fewer stories than this are always a plain list. */
private const val NEWS_MIN_FOR_PAIRS = 4

/**
 * Splits stories into lines, keeping their order: two side by side, then four rows, and so on.
 *
 * @param pairs False for searches, saved stories and large text, where every story gets its own row.
 */
internal fun newsFeedBlocks(stories: List<NewsArticle>, pairs: Boolean): List<NewsBlock> {
    if (!pairs || stories.size < NEWS_MIN_FOR_PAIRS) return stories.map { NewsBlock(it) }
    return stories.chunked(NEWS_ROWS_AFTER_PAIR + 2).flatMap { group ->
        if (group.size < 2) group.map { NewsBlock(it) }
        else listOf(NewsBlock(group[0], group[1])) + group.drop(2).map { NewsBlock(it) }
    }
}

/**
 * Story in one half of a two-up line: picture, section, headline, publisher and a save button.
 *
 * @param language Language tag used for the date.
 * @param saved Whether the story is saved now.
 */
@Composable
internal fun NewsPairStory(
    article: NewsArticle,
    language: String,
    saved: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val metadata = remember(context) { NewsMetadataRepository(context.applicationContext) }
    var displayed by remember(article) {
        mutableStateOf(metadata.cached(article.link, allowStale = true)?.applyTo(article) ?: article)
    }
    LaunchedEffect(article) { displayed = metadata.load(article).applyTo(article) }
    val topic = displayed.topic.ifBlank { fallbackNewsTopic(displayed.title) }
    val source = remember { MutableInteractionSource() }
    val news = NewsStyle.colors
    Column(
        modifier.newsPress(source).clip(NewsShape.picture)
            .clickable(source, LocalIndication.current, role = Role.Button, onClick = onOpen)
            .testTag("news_pair_card"),
        verticalArrangement = Arrangement.spacedBy(NewsSpace.sm),
    ) {
        NewsPicture(
            displayed.imageUrl, "news_pair_image", Modifier.fillMaxWidth().aspectRatio(4f / 3f),
            tint = newsTopicColor(topic), initial = displayed.source.take(1).uppercase(),
        )
        NewsTopicTag(newsTopicLabel(topic), topic)
        Text(
            displayed.title.removeSuffix(" - ${displayed.source}"),
            color = news.ink, style = NewsType.storySmall, maxLines = 5, overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    displayed.source.ifBlank { uiText(R.string.ui_daily_digest) },
                    color = news.ink, style = NewsType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    displayed.localPublishedDate(language),
                    color = news.muted, style = NewsType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            NewsBookmarkButton(saved, onBookmark)
        }
    }
}

/** Empty shapes of a lead story and a few rows, shown while the first stories load. */
@Composable
internal fun NewsFeedSkeleton(modifier: Modifier = Modifier, rows: Int = 3) {
    val label = rememberResourceText()(R.string.ui_loading)
    Column(
        modifier.fillMaxWidth().testTag("loading_skeleton").semantics { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(NewsSpace.md),
    ) {
        Spacer(Modifier.fillMaxWidth().aspectRatio(16f / 9f).newsShimmer(true, NewsShape.picture))
        SkeletonLine(1f, 24)
        SkeletonLine(.7f, 24)
        SkeletonLine(.4f, 14)
        repeat(rows) {
            NewsDivider(Modifier.padding(vertical = NewsSpace.xs))
            Row(horizontalArrangement = Arrangement.spacedBy(NewsSpace.lg)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NewsSpace.sm)) {
                    SkeletonLine(.35f, 12)
                    SkeletonLine(1f, 18)
                    SkeletonLine(.8f, 18)
                }
                Spacer(Modifier.size(NEWS_THUMBNAIL_SIZE).newsShimmer(true, NewsShape.picture))
            }
        }
    }
}

@Composable
private fun SkeletonLine(width: Float, height: Int) =
    Spacer(Modifier.fillMaxWidth(width).height(height.dp).newsShimmer(true, NewsShape.tag))

/**
 * Message in place of stories: nothing found, nothing saved, or no connection.
 *
 * @param action Label of the button, or null when there is nothing to do.
 */
@Composable
internal fun NewsNotice(
    icon: ImageVector,
    message: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    val news = NewsStyle.colors
    Column(
        modifier.fillMaxWidth().padding(vertical = NewsSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(NewsSpace.lg),
    ) {
        Box(Modifier.size(64.dp).background(news.accentSoft, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(32.dp), tint = news.accent)
        }
        Text(message, color = news.ink, style = NewsType.standfirst, textAlign = TextAlign.Center)
        if (action != null) NewsButton(onClick = onAction) {
            Text(action, style = NewsType.control)
        }
    }
}
