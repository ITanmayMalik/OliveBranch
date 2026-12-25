// Opens an article in the app reader.
package com.olive.app.ui.covers.news

import android.graphics.Bitmap
import android.net.http.SslError
import android.view.View
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.data.news.NewsArticle
import com.olive.app.data.news.NewsMetadataRepository
import com.olive.app.data.news.NewsReadingHistoryStore
import com.olive.app.data.news.estimateReadingMinutes
import com.olive.app.data.news.isSecureNewsUrl
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveIconButton as IconButton
import java.net.URI

/**
 * Google News and publisher redirects stay inside the reader. Local files and app intents do not open.
 *
 * @param url URL to check before it opens in the reader.
 * @return True when the URL may open in the news reader.
 */
internal fun isNewsReaderUrlAllowed(url: String): Boolean = isSecureNewsUrl(url)

/**
 * Show the publisher page in an in app WebView. Ads and subscription requirements remain controlled by the publisher. Publisher pages require JavaScript. Navigation remains HTTPS-only and the WebView exposes no native bridge or files.
 *
 * @param modifier Modifier applied to the reader container.
 * @param onBack Runs when the user goes back from the reader.
 * @param onBookmark Runs when the user toggles the bookmark for this article.
 */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun NewsArticleReader(
    article: NewsArticle, saved: Boolean, active: Boolean,
    modifier: Modifier = Modifier, onBack: () -> Unit, onBookmark: () -> Unit
) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val readerUrl = remember(article.link) {
        article.publisherUrl.takeIf(::isSecureNewsUrl)
            ?: NewsMetadataRepository(context.applicationContext).cached(article.link)?.publisherUrl?.takeIf(
                ::isSecureNewsUrl
            )
            ?: article.link
    }
    var browser by remember(article.link) { mutableStateOf<WebView?>(null) }
    var progress by remember(article.link) { mutableIntStateOf(0) }
    var failed by remember(article.link) { mutableStateOf(!isNewsReaderUrlAllowed(readerUrl)) }
    var currentUrl by remember(article.link) { mutableStateOf(readerUrl) }
    var publisherReached by remember(article.link) { mutableStateOf(false) }
    var textZoom by remember(article.link) { mutableIntStateOf(100) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val host = runCatching { URI(currentUrl).host }.getOrNull().orEmpty()
    val cachedMeta = remember(article.link) {
        NewsMetadataRepository(context.applicationContext).cached(article.link)
    }
    val readingTime = uiText(
        R.string.news_min_read,
        remember(article.title, article.summary, article.wordCount, cachedMeta?.wordCount) {
            estimateReadingMinutes(
                article.title,
                article.summary,
                article.wordCount ?: cachedMeta?.wordCount
            )
        }
    )
    val shareTitle = uiText(R.string.news_share_article)

    LaunchedEffect(article.link) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            NewsReadingHistoryStore(context.applicationContext).record(article)
        }
    }

    val backProgress = rememberOliveBack(active) {
        val view = browser
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }
    // Pauses the article browser when this reader is hidden or the app is paused.
    DisposableEffect(browser, active, lifecycle) {
        val view = browser
        /**
         * Pauses the WebView off-screen and resumes it only while this article is visible.
         */
        fun updateVisibility() {
            if (active && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view?.onResume()
            else view?.onPause()
        }

        val observer = LifecycleEventObserver { _, _ -> updateVisibility() }
        lifecycle.addObserver(observer)
        updateVisibility()
        onDispose {
            lifecycle.removeObserver(observer)
            view?.onPause()
        }
    }

    Column(modifier.oliveBackPreview(backProgress)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("news_reader_toolbar"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("news_reader_back")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiText(R.string.back_to_stories))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onBookmark, modifier = Modifier.testTag("news_reader_bookmark")) {
                Icon(
                    if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
                    if (saved) uiText(R.string.a11y_remove_bookmark) else uiText(R.string.a11y_save_article),
                    tint = androidx.compose.material3.MaterialTheme.colorScheme.primary
                )
            }
            IconButton(
                onClick = {
                    textZoom = when (textZoom) {
                        100 -> 125
                        125 -> 150
                        else -> 100
                    }
                    browser?.settings?.textZoom = textZoom
                },
                enabled = browser != null || failed
            ) {
                Icon(Icons.Outlined.FormatSize, uiText(R.string.news_text_size), tint = androidx.compose.material3.MaterialTheme.colorScheme.primary)
            }
            IconButton(
                onClick = {
                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, article.title)
                        putExtra(
                            android.content.Intent.EXTRA_TEXT,
                            "${article.title}\n\n${article.publisherUrl.ifBlank { article.link }}"
                        )
                    }
                    context.startActivity(android.content.Intent.createChooser(shareIntent, shareTitle))
                }
            ) {
                Icon(Icons.Outlined.Share, shareTitle, tint = androidx.compose.material3.MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { browser?.reload() }, enabled = browser != null && !failed) {
                Icon(Icons.Outlined.Refresh, uiText(R.string.a11y_refresh_article))
            }
        }
        Text(
            if (host.isNotBlank()) "$host · $readingTime" else readingTime,
            color = Muted, style = MaterialTheme.typography.labelSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp)
                .testTag("news_reader_host")
        )
        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().height(2.5.dp),
                color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                trackColor = OliveTrack
            )
        } else {
            HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            key(article.link) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().testTag("news_article_webview"),
                    factory = { context ->
                        WebView(context).apply {
                            // Required for interactive publisher articles. Remote scripts still carry XSS risk, so
                            // keep the warning visible. Allow HTTPS only, with no native bridge or file/content access.
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            settings.safeBrowsingEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = false
                            settings.setSupportMultipleWindows(false)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                            webChromeClient = object : WebChromeClient() {
                                /**
                                 * Updates the loading bar as the publisher page loads.
                                 */
                                override fun onProgressChanged(view: WebView, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                /**
                                 * Keeps HTTPS news links in the reader and blocks unsafe link types.
                                 *
                                 * @return True when the app should override URL loading.
                                 */
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): Boolean {
                                    val blocked = !isNewsReaderUrlAllowed(request.url.toString())
                                    if (blocked && request.isForMainFrame) failed = true
                                    return blocked
                                }

                                /**
                                 * Resets the reader state when a new publisher page starts loading.
                                 *
                                 * @param url Publisher page URL that started loading.
                                 */
                                override fun onPageStarted(
                                    view: WebView,
                                    url: String,
                                    favicon: Bitmap?
                                ) {
                                    currentUrl = url
                                    failed = false
                                    progress = 0
                                }

                                /**
                                 * Records the final URL and completes the loading bar.
                                 *
                                 * @param url Final URL reached by the page.
                                 */
                                override fun onPageFinished(view: WebView, url: String) {
                                    currentUrl = url
                                    progress = 100
                                }

                                /**
                                 * Clears only the Google News redirect from Back history.
                                 *
                                 * @param url URL reported in the history update.
                                 * @param isReload Whether the history update came from a page reload.
                                 */
                                override fun doUpdateVisitedHistory(
                                    view: WebView,
                                    url: String,
                                    isReload: Boolean
                                ) {
                                    val pageHost = runCatching { URI(url).host }.getOrNull()
                                    if (!publisherReached && pageHost != null && pageHost != "news.google.com") {
                                        // Skip the Google redirect only. Direct publisher links keep normal history.
                                        if (runCatching { URI(article.link).host }.getOrNull() == "news.google.com") view.clearHistory()
                                        publisherReached = true
                                    }
                                    currentUrl = url
                                }

                                /**
                                 * Shows the reader error screen when the main page fails to load.
                                 *
                                 * @param error Error describing why the main page failed to load.
                                 */
                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (request.isForMainFrame) {
                                        failed = true
                                        progress = 100
                                    }
                                }

                                /**
                                 * Treats a failed HTTP response for the main article as a reader error.
                                 */
                                override fun onReceivedHttpError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    response: WebResourceResponse
                                ) {
                                    if (request.isForMainFrame) {
                                        failed = true
                                        progress = 100
                                    }
                                }

                                /**
                                 * Cancels invalid HTTPS certificates instead of opening an unsafe article.
                                 *
                                 * @param error SSL error reported for the page.
                                 */
                                override fun onReceivedSslError(
                                    view: WebView,
                                    handler: SslErrorHandler,
                                    error: SslError
                                ) {
                                    handler.cancel()
                                    failed = true
                                    progress = 100
                                }
                            }
                            setDownloadListener { _, _, _, _, _ -> failed = true }
                            browser = this
                            if (isNewsReaderUrlAllowed(readerUrl)) loadUrl(readerUrl)
                        }
                    },
                    update = { view ->
                        view.visibility = if (failed || progress < 100) View.INVISIBLE else View.VISIBLE
                        view.importantForAccessibility =
                            if (active && !failed && progress >= 100) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.onPause()
                        view.removeAllViews()
                        view.destroy()
                        if (browser === view) browser = null
                    })
            }
            if (progress < 100 && !failed) LoadingSkeleton(
                SkeletonLayout.NewsArticle, Modifier.fillMaxWidth().padding(16.dp), rows = 1,
            )
            if (failed) Surface(
                Modifier.fillMaxSize(),
                color = Cream,
                contentColor = Ink,
            ) {
                Column(
                    Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val dark = LocalOliveDark.current
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = ElevatedPaper),
                        border = BorderStroke(if (dark) 1.dp else 0.7.dp, OliveHairline),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Surface(
                                color = PaleOlive,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    uiText(R.string.news_offline_reader),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                article.title,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Bold,
                                fontSize = 20.sp * (textZoom / 100f),
                                lineHeight = 26.sp * (textZoom / 100f),
                                color = Ink
                            )
                            if (article.summary.isNotBlank()) {
                                Text(
                                    article.summary,
                                    fontFamily = FontFamily.Serif,
                                    fontSize = 15.sp * (textZoom / 100f),
                                    lineHeight = 22.sp * (textZoom / 100f),
                                    color = Ink
                                )
                            }
                        }
                    }
                    Text(
                        uiText(R.string.ui_this_article_could_not_be_loaded_check_your_connection_and_try_ag),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted
                    )
                    Button(
                        onClick = {
                            if (isNewsReaderUrlAllowed(readerUrl)) {
                                failed = false
                                progress = 0
                                browser?.loadUrl(readerUrl)
                            }
                        },
                        enabled = isNewsReaderUrlAllowed(readerUrl),
                        modifier = Modifier.testTag("news_reader_retry")
                    ) { Text(stringResource(R.string.retry)) }
                }
            }
        }
    }
}
