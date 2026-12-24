// Renders the Daily Digest hero story card and compact Google-News-style headline rows.
package com.olive.app.ui.covers.news

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.olive.app.R
import com.olive.app.data.news.NewsArticle
import com.olive.app.data.news.NewsMetadataRepository
import com.olive.app.data.news.estimateReadingMinutes
import com.olive.app.data.news.fallbackNewsTopic
import com.olive.app.data.news.isSecureNewsUrl
import com.olive.app.data.news.localPublishedDate
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveIconButton as IconButton

/** Drops publisher-duplicated summaries that simply repeat the article headline. */
private fun cleanSummary(title: String, source: String, summary: String): String {
    val trimmed = summary.trim()
    if (trimmed.isBlank()) return ""
    val normalizedTitle = title.removeSuffix(" - $source").trim().lowercase().filter(Char::isLetterOrDigit)
    val normalizedSummary = trimmed.removeSuffix(source).trim().lowercase().filter(Char::isLetterOrDigit)
    return if (normalizedTitle.isNotEmpty() && normalizedSummary.startsWith(normalizedTitle.take(32))) "" else trimmed
}

/**
 * Compact Google-News-style story row: source/date metadata, serif headline, optional side thumbnail,
 * topic and paywall tags, reading link, and an independent bookmark button.
 *
 * @param article The news article to display.
 * @param language Current display language code.
 * @param saved Whether the article is currently bookmarked.
 * @param onOpen Runs when the user opens the article.
 * @param onBookmark Runs when the user toggles the bookmark.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewsArticleCard(
    article: NewsArticle,
    language: String,
    saved: Boolean,
    onOpen: () -> Unit,
    onBookmark: () -> Unit,
) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val metadata = remember(context) { NewsMetadataRepository(context.applicationContext) }
    var displayed by remember(article) { mutableStateOf(article) }
    LaunchedEffect(article.link) {
        metadata.cached(article.link, allowStale = true)?.let { displayed = it.applyTo(article) }
        displayed = metadata.load(article).applyTo(article)
    }
    val topic = newsTopicLabel(displayed.topic.ifBlank { fallbackNewsTopic(displayed.title) })
    val cleanTitle = displayed.title.removeSuffix(" - ${displayed.source}")
    val summary = cleanSummary(displayed.title, displayed.source, displayed.summary)
    val readingTime = uiText(
        R.string.news_min_read,
        remember(displayed.title, displayed.summary, displayed.wordCount) {
            estimateReadingMinutes(displayed)
        },
    )
    var imageFailed by remember(displayed.imageUrl) { mutableStateOf(false) }
    val showImage = isSecureNewsUrl(displayed.imageUrl) && !imageFailed
    val dark = LocalOliveDark.current

    Card(
        onClick = onOpen,
        modifier = Modifier
            .animateContentSize()
            .fillMaxWidth()
            .testTag("news_article_card")
            .semantics(mergeDescendants = true) {},
        colors = CardDefaults.cardColors(containerColor = ElevatedPaper),
        elevation = CardDefaults.cardElevation(defaultElevation = if (dark) 0.dp else 1.dp),
        border = BorderStroke(if (dark) 1.dp else 0.6.dp, OliveHairline),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            displayed.source.ifBlank { uiText(R.string.ui_daily_digest) },
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge,
                            color = Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            "· ${displayed.localPublishedDate(language)}",
                            color = Muted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                    Text(
                        cleanTitle,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        lineHeight = 23.sp,
                        color = Ink,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (summary.isNotBlank()) {
                        Text(
                            summary,
                            color = Muted,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (showImage) {
                    AsyncImage(
                        model = displayed.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(88.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(LightSage)
                            .testTag("news_article_image")
                            .semantics { hideFromAccessibility() },
                        onError = { imageFailed = true },
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    Surface(
                        color = PaleOlive,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("news_article_topic"),
                    ) {
                        Text(
                            topic,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (displayed.isPaywalled == true) {
                        Surface(
                            color = WarmWhite,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.6.dp, OliveHairline),
                            modifier = Modifier.testTag("news_article_paywall"),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.Lock, null, Modifier.size(13.dp), tint = Ink)
                                Text(
                                    uiText(R.string.ui_paywall),
                                    color = Ink,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Text(
                        readingTime,
                        color = Muted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
                IconButton(
                    onClick = onBookmark,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                        if (saved) uiText(R.string.a11y_remove_bookmark) else uiText(R.string.a11y_save_article),
                        tint = if (saved) MaterialTheme.colorScheme.primary else Muted,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.read_full_story),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.AutoMirrored.Outlined.ArrowForward,
                    null,
                    Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/**
 * Featured lead story card at the top of the Today feed with crisp 16:9 artwork,
 * editorial serif headline, deduplicated summary, topic badge, and reading time.
 *
 * @param article The featured [NewsArticle] to render.
 * @param language User's current display language code.
 * @param saved Whether this article is currently bookmarked.
 * @param onOpen Callback invoked when the user taps the card to read the article.
 * @param onBookmark Callback invoked when the user toggles the bookmark status.
 * @param modifier Compose modifier applied to the card layout.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val context = LocalContext.current
    val metadata = remember(context) { NewsMetadataRepository(context.applicationContext) }
    var displayed by remember(article) { mutableStateOf(article) }
    var imageFailed by remember(displayed.imageUrl) { mutableStateOf(false) }

    LaunchedEffect(article.link) {
        metadata.cached(article.link, allowStale = true)?.let { displayed = it.applyTo(article) }
        displayed = metadata.load(article).applyTo(article)
    }

    val topic = newsTopicLabel(displayed.topic.ifBlank { fallbackNewsTopic(displayed.title) })
    val summary = cleanSummary(displayed.title, displayed.source, displayed.summary)
    val readingTime = uiText(
        R.string.news_min_read,
        remember(displayed.title, displayed.summary, displayed.wordCount) {
            estimateReadingMinutes(displayed)
        },
    )
    val dark = LocalOliveDark.current

    Card(
        onClick = onOpen,
        modifier = modifier
            .animateContentSize()
            .fillMaxWidth()
            .testTag("news_hero_card")
            .semantics(mergeDescendants = true) {},
        colors = CardDefaults.cardColors(containerColor = ElevatedPaper),
        elevation = CardDefaults.cardElevation(defaultElevation = if (dark) 0.dp else 2.dp),
        border = BorderStroke(if (dark) 1.dp else 0.7.dp, OliveHairline),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(
            modifier = Modifier.padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Outlined.Star, null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onPrimary)
                        Text(
                            text = uiText(R.string.news_top_story),
                            color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(readingTime, color = Muted, style = MaterialTheme.typography.labelSmall)
                    IconButton(onClick = onBookmark, modifier = Modifier.size(48.dp)) {
                        Icon(
                            if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                            if (saved) uiText(R.string.a11y_remove_bookmark) else uiText(R.string.a11y_save_article),
                            tint = if (saved) MaterialTheme.colorScheme.primary else Ink,
                        )
                    }
                }
            }

            if (isSecureNewsUrl(displayed.imageUrl) && !imageFailed) {
                AsyncImage(
                    model = displayed.imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(LightSage)
                        .testTag("news_hero_image")
                        .semantics { hideFromAccessibility() },
                    onError = { imageFailed = true },
                )
            }

            Text(
                text = displayed.title.removeSuffix(" - ${displayed.source}"),
                fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                color = Ink,
                maxLines = 4,
                modifier = Modifier.semantics { heading() },
            )

            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    color = Muted,
                    fontFamily = FontFamily.Serif,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Surface(color = PaleOlive, shape = RoundedCornerShape(8.dp)) {
                        Text(
                            text = topic,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = displayed.source.ifBlank { uiText(R.string.ui_daily_digest) },
                        color = Ink,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.read_full_story),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Icon(
                        Icons.AutoMirrored.Outlined.ArrowForward,
                        null,
                        Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
