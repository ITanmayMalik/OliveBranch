// Loads story pictures at the size shown and gets the next few ready early.
package com.olive.app.ui.covers.news

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Scale
import com.olive.app.data.news.NewsArticle
import com.olive.app.data.news.NewsMetadataRepository
import com.olive.app.data.news.isSecureNewsUrl
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Side of the square picture on a story row. */
internal val NEWS_THUMBNAIL_SIZE = 96.dp

/** How long a photo takes to fade in. */
private const val FADE_MS = 300

/** Stories made ready from the first one on screen. */
private const val NEWS_PREFETCH_COUNT = 6

/** Feed items above the first story: the search block and the section title. */
private const val NEWS_ITEMS_BEFORE_STORIES = 2

/**
 * Story picture in a space that is reserved from the start, so nothing moves when the photo arrives.
 * It shimmers while the photo loads, then the photo fades in. A story without one gets a tinted panel
 * with the publisher's first letter.
 *
 * @param url Photo address, or blank while it is unknown or when the story has none.
 * @param tag Test tag of the photo itself.
 * @param modifier Sets the size of the space.
 * @param tint Colour of the panel, usually the section colour.
 * @param initial Letter drawn on the panel. A newspaper icon is drawn when it is blank.
 * @param shape Shape of the space.
 */
@Composable
internal fun NewsPicture(
    url: String,
    tag: String,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    initial: String = "",
    shape: Shape = NewsShape.picture,
) {
    val context = LocalContext.current
    var failed by remember(url) { mutableStateOf(false) }
    var loaded by remember(url) { mutableStateOf(false) }
    val usable = !failed && isSecureNewsUrl(url)
    val color = if (tint == Color.Unspecified) NewsStyle.colors.accent else tint
    Box(modifier.newsShimmer(usable && !loaded, shape), contentAlignment = Alignment.Center) {
        if (!usable) Box(
            Modifier.matchParentSize().background(color.copy(alpha = .16f)),
            contentAlignment = Alignment.Center,
        ) {
            if (initial.isBlank()) Icon(Icons.Outlined.Newspaper, null, Modifier.size(32.dp), tint = color)
            else Text(initial, Modifier.clearAndSetSemantics {}, color = color, style = NewsType.masthead)
        }
        if (usable) {
            val request = remember(context, url) {
                ImageRequest.Builder(context).data(url).crossfade(if (isMotionEnabled(context)) FADE_MS else 0).build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().testTag(tag).semantics { hideFromAccessibility() },
                onSuccess = { loaded = true },
                onError = { failed = true },
            )
        }
    }
}

/**
 * Finds and caches the pictures of the stories on screen and just below it. It starts while the feed is
 * still refreshing. The repository and the image loader both limit how many run at once.
 *
 * @param stories Stories in feed order.
 * @param listState Scroll position of the feed.
 */
@Composable
internal fun NewsPicturePrefetch(stories: List<NewsArticle>, listState: LazyListState) {
    val context = LocalContext.current.applicationContext
    val density = LocalDensity.current
    val leadWidth = with(density) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val thumbnail = with(density) { NEWS_THUMBNAIL_SIZE.roundToPx() }
    LaunchedEffect(stories, leadWidth, thumbnail, listState) {
        val metadata = NewsMetadataRepository(context)
        val started = mutableSetOf<String>()
        snapshotFlow { listState.firstVisibleItemIndex }.collect { first ->
            val start = (first - NEWS_ITEMS_BEFORE_STORIES).coerceAtLeast(0)
            for (index in start until minOf(start + NEWS_PREFETCH_COUNT, stories.size)) {
                val story = stories[index]
                if (!started.add(story.link)) continue
                launch(Dispatchers.IO) {
                    val url = metadata.load(story).applyTo(story).imageUrl
                    if (index == 0) cachePicture(context, url, leadWidth, leadWidth * 9 / 16)
                    else cachePicture(context, url, thumbnail, thumbnail)
                }
            }
        }
    }
}

/** Puts one picture, already reduced to the size shown, into the image cache. */
private suspend fun cachePicture(context: Context, url: String, width: Int, height: Int) {
    if (!isSecureNewsUrl(url)) return
    SingletonImageLoader.get(context).execute(
        ImageRequest.Builder(context).data(url).size(width, height).scale(Scale.FILL).build(),
    )
}
