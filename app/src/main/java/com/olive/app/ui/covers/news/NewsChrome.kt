// Masthead, date line and local-edition location picker of the Daily Digest.
package com.olive.app.ui.covers.news

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.EditLocationAlt
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.news.NewsScope
import com.olive.app.ui.covers.CoverSegmented
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * How far the masthead has folded away. Scrolling down folds it before the stories move, scrolling up brings it back.
 *
 * @param motion False when the phone has animations off. The masthead then settles at once.
 */
@Stable
internal class NewsMastheadState(private val motion: Boolean) : NestedScrollConnection {
    private var offset by mutableFloatStateOf(0f)
    private var range by mutableIntStateOf(0)

    /** Keeps the masthead open, for a page where something hangs from it. */
    var locked = false

    /** 0 is fully open, 1 is fully folded. */
    val folded: Float get() = if (range == 0) 0f else (-offset / range).coerceIn(0f, 1f)

    /** Called while measuring with the height that can fold away. */
    fun fit(pixels: Int) {
        if (range == pixels) return
        range = pixels
        offset = offset.coerceIn(-pixels.toFloat(), 0f)
    }

    /** Opens the masthead again. */
    suspend fun open() = settle(0f)

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (locked || available.y == 0f) return Offset.Zero
        val before = offset
        offset = (before + available.y).coerceIn(-range.toFloat(), 0f)
        return Offset(0f, offset - before)
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (folded > 0f && folded < 1f) settle(if (folded > .5f) -range.toFloat() else 0f)
        return Velocity.Zero
    }

    private suspend fun settle(target: Float) {
        if (offset == target) return
        if (motion) animate(offset, target, animationSpec = tween(220, easing = NewsMotion.arrive)) { value, _ -> offset = value }
        else offset = target
    }
}

@Composable
internal fun rememberNewsMasthead(): NewsMastheadState {
    val context = LocalContext.current
    return remember(context) { NewsMastheadState(isMotionEnabled(context)) }
}

/** Height the name row loses when it is folded. */
private val MASTHEAD_SHRINK = 10.dp

/** Size of the folded name compared with the open one. */
private const val MASTHEAD_SMALL = .74f

/**
 * Name of the paper across the top. As the stories scroll the name gets smaller and the edition switch slides away.
 *
 * @param state Fold state, also attached to the page as a nested scroll connection.
 * @param onRefresh Fetches the stories again, or null on pages without a refresh button.
 * @param refreshEnabled False while stories are already loading.
 * @param edition Local or global switch, or null on pages without one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewsMasthead(
    state: NewsMastheadState,
    onRefresh: (() -> Unit)?,
    refreshEnabled: Boolean,
    modifier: Modifier = Modifier,
    edition: (@Composable () -> Unit)? = null,
    sos: Modifier = Modifier,
) {
    val uiText = rememberResourceText()
    val news = NewsStyle.colors
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val startEdge = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 0f else 1f
    Column(modifier.fillMaxWidth().background(news.page).windowInsetsPadding(TopAppBarDefaults.windowInsets)) {
        Layout(
            content = {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = NewsSpace.page, end = NewsSpace.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).graphicsLayer {
                            val size = 1f - (1f - MASTHEAD_SMALL) * state.folded
                            scaleX = size
                            scaleY = size
                            transformOrigin = TransformOrigin(startEdge, .5f)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NewsSpace.md),
                    ) {
                        Box(Modifier.size(40.dp).background(news.accent, NewsShape.picture), contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.Newspaper, null,
                                Modifier.size(24.dp).testTag("cover_brand_news"),
                                tint = news.onAccent,
                            )
                        }
                        Text(
                            uiText(R.string.ui_daily_digest),
                            color = news.ink,
                            style = if (largeText) NewsType.section else NewsType.masthead,
                            modifier = sos,
                        )
                    }
                    if (onRefresh != null) NewsRefreshButton(onRefresh, refreshEnabled)
                }
                if (edition != null) Box(
                    Modifier.fillMaxWidth().padding(start = NewsSpace.page, end = NewsSpace.page, bottom = NewsSpace.sm),
                ) { edition() }
            },
            modifier = Modifier.fillMaxWidth().clipToBounds(),
        ) { parts, constraints ->
            val room = constraints.copy(minHeight = 0)
            val name = parts[0].measure(room)
            val switch = parts.getOrNull(1)?.measure(room)
            val switchHeight = switch?.height ?: 0
            val shrink = MASTHEAD_SHRINK.roundToPx()
            state.fit(shrink + switchHeight)
            val fold = state.folded
            val nameHeight = name.height - (shrink * fold).roundToInt()
            layout(name.width, nameHeight + (switchHeight * (1f - fold)).roundToInt()) {
                // A folded switch is not placed at all, so nothing hidden can be tapped or read aloud.
                if (fold < 1f) switch?.placeRelativeWithLayer(0, nameHeight - (switchHeight * fold * .5f).roundToInt()) {
                    alpha = (1f - fold * 1.8f).coerceAtLeast(0f)
                }
                name.placeRelative(0, (nameHeight - name.height) / 2)
            }
        }
        NewsDivider()
    }
}

/** Refresh button. The arrow makes one turn for each tap. */
@Composable
private fun NewsRefreshButton(onRefresh: () -> Unit, enabled: Boolean) {
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val turn = remember { Animatable(0f) }
    IconButton(
        onClick = {
            onRefresh()
            if (isMotionEnabled(context)) scope.launch {
                turn.snapTo(0f)
                turn.animateTo(360f, tween(450, easing = NewsMotion.arrive))
            }
        },
        enabled = enabled,
        modifier = Modifier.size(48.dp),
    ) {
        Icon(
            Icons.Outlined.Refresh, uiText(R.string.refresh),
            Modifier.size(24.dp).graphicsLayer { rotationZ = turn.value },
            tint = if (enabled) NewsStyle.colors.ink else NewsStyle.colors.muted,
        )
    }
}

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
            shape = RoundedCornerShape(20.dp),
            color = NewsStyle.colors.raised,
            contentColor = NewsStyle.colors.ink,
            shadowElevation = 8.dp,
        ) {
            Column(Modifier.padding(OliveSpace.xxl), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = NewsStyle.colors.accentSoft,
                        contentColor = NewsStyle.colors.accent,
                    ) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.LocationOn, null)
                        }
                    }
                    Text(
                        stringResource(R.string.change_local_news_location),
                        style = NewsType.section,
                        modifier = Modifier.weight(1f),
                    )
                }
                var showLocationError by remember { mutableStateOf(false) }
                var locationShake by remember { mutableIntStateOf(0) }
                val locationErrorShake = rememberFieldErrorShakeTrigger(
                    if (showLocationError && value.isBlank()) "location_required" else null,
                    locationShake,
                )
                val submit: () -> Unit = {
                    if (value.isBlank()) {
                        showLocationError = true
                        locationShake += 1
                    } else {
                        onSave()
                    }
                }
                Text(
                    uiText(R.string.ui_this_changes_the_local_news_search_on_this_device),
                    color = NewsStyle.colors.muted,
                    style = NewsType.meta,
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
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    colors = newsFieldColors(),
                    isError = showLocationError && value.isBlank(),
                    shape = NewsShape.control,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("news_location_input")
                        .oliveErrorShake(locationErrorShake)
                        .keepVisibleWhileTyping(),
                )
                NewsOutlinedButton(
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
                    NewsButton(
                        onClick = submit,
                        enabled = true,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("news_location_save"),
                    ) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

/**
 * Date line above the feed: today's date, the place or edition below it, the location button, and an offline note
 * when the stories come from this phone.
 *
 * @param edition Edition label, such as the local city or "Global".
 * @param isOffline Whether stories are currently served from cache or offline fallback.
 * @param onEditLocation Callback invoked to open the location picker dialog, or null if editing is not applicable.
 * @param loading Whether the local place or news is currently loading.
 * @param scope News scope (Local or Global).
 * @param modifier Compose modifier applied to the line.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val news = NewsStyle.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("news_date_header"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NewsSpace.sm),
    ) {
        Column(Modifier.weight(1f)) {
            Text(dateText, color = news.ink, style = NewsType.control)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(NewsSpace.sm),
                verticalArrangement = Arrangement.spacedBy(NewsSpace.xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (loading) Spacer(Modifier.size(width = 120.dp, height = 16.dp).newsShimmer(true, NewsShape.tag))
                else Text(
                    if (scope == NewsScope.LOCAL) uiText(R.string.news_near_location, edition)
                    else uiText(R.string.news_daily_edition, edition),
                    color = news.muted, style = NewsType.meta,
                )
                if (isOffline) NewsNoteTag(uiText(R.string.news_offline), Icons.Outlined.CloudOff)
            }
        }
        if (scope == NewsScope.LOCAL && onEditLocation != null) IconButton(
            onClick = onEditLocation,
            modifier = Modifier.size(48.dp).testTag("change_news_location"),
        ) {
            Icon(
                Icons.Outlined.EditLocationAlt,
                uiText(R.string.change_local_news_location),
                Modifier.size(24.dp),
                tint = news.accent,
            )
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
    CoverSegmented(
        track = NewsStyle.colors.quiet,
        options = listOf(uiText(R.string.local), uiText(R.string.global)),
        tags = listOf("news_scope_local", "news_scope_global"),
        selectedIndex = if (scope == NewsScope.LOCAL) 0 else 1,
        onSelect = { onSelect(if (it == 0) NewsScope.LOCAL else NewsScope.GLOBAL) },
        modifier = modifier,
    )
}
