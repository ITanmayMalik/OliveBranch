// The fitness cover's title bar and the sliding tabs under it.
package com.olive.app.ui.covers.fitness

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ShowChart
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Title bar. The four main pages show the app's name with history and settings. A page inside them shows Back and its own name.
 *
 * @param onBack Goes back from a page inside, or null on a main page.
 */
@Composable
internal fun FitnessHeader(
    pageLabel: String,
    pageFocus: FocusRequester,
    enabled: Boolean,
    onBack: (() -> Unit)?,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
) {
    val appLabel = stringResource(R.string.olive_fitness)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = FitSpace.lg),
        horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) HeaderButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back), enabled, "fitness_back", onBack)
        Text(
            if (onBack != null) pageLabel else stringResource(R.string.fitring_title),
            style = if (onBack != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.weight(1f).testTag("fitness_page_title").focusRequester(pageFocus).focusable(enabled).semantics {
                heading()
                paneTitle = pageLabel
                contentDescription = "$pageLabel, $appLabel"
            },
        )
        if (onBack == null) {
            HeaderButton(Icons.Outlined.History, stringResource(R.string.fitness_history_title), enabled, "fitness_history_open", onHistory)
        }
        HeaderButton(Icons.Outlined.Tune, stringResource(R.string.settings), enabled, "fitness_account_settings", onSettings)
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, label: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    Surface(shape = CircleShape, color = FitColors.card, contentColor = FitColors.ink, border = BorderStroke(1.dp, FitColors.hairline)) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).testTag(tag)) {
            Icon(icon, label, tint = FitColors.ink)
        }
    }
}

/** The four main pages, directly under the title. */
@Composable
internal fun FitnessTabBar(page: FitnessPage, enabled: Boolean, onPage: (FitnessPage) -> Unit) {
    val pages = listOf(FitnessPage.HOME, FitnessPage.ACTIVITY, FitnessPage.VITALS, FitnessPage.NUTRITION)
    FitSlidingTabs(
        tabs = listOf(
            FitTab(stringResource(R.string.today), Icons.Outlined.CalendarToday),
            FitTab(stringResource(R.string.activity), Icons.AutoMirrored.Outlined.ShowChart),
            FitTab(stringResource(R.string.fitness_vitals), Icons.Outlined.FavoriteBorder),
            FitTab(stringResource(R.string.fitring_food), Icons.Outlined.Restaurant),
        ),
        selected = pages.indexOf(if (page == FitnessPage.FOOD_SEARCH) FitnessPage.NUTRITION else page),
        enabled = enabled,
        modifier = Modifier.padding(horizontal = FitSpace.lg, vertical = FitSpace.sm),
        onSelect = { onPage(pages[it]) },
    )
}

/**
 * One choice in [FitSlidingTabs].
 *
 * @param focus Lets a page put the keyboard and TalkBack focus on this choice when it opens.
 * @param asText Reports the label as visible text. The main page tabs report it as their name instead.
 */
internal class FitTab(
    val label: String,
    val icon: ImageVector? = null,
    val tag: String? = null,
    val focus: FocusRequester? = null,
    val asText: Boolean = false,
)

/**
 * Equal choices with a solid pill that springs to the selected one, the way the camera changes mode.
 * The pill also follows a sideways drag and settles on the nearest choice.
 *
 * @param selected Index of the current choice, or -1 for none.
 */
@Composable
internal fun FitSlidingTabs(
    tabs: List<FitTab>,
    selected: Int,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val position = remember { Animatable(selected.coerceAtLeast(0).toFloat()) }
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val settle: suspend (Int) -> Unit = { index ->
        if (motion) position.animateTo(index.toFloat(), spring(dampingRatio = .8f, stiffness = 500f)) else position.snapTo(index.toFloat())
    }
    LaunchedEffect(selected, enabled) { if (selected >= 0) settle(selected) }
    val pill = FitColors.pill
    Surface(modifier.fillMaxWidth(), shape = CircleShape, color = FitColors.cardAlt, contentColor = FitColors.ink) {
        Row(
            Modifier.fillMaxWidth()
                .pointerInput(enabled, rtl, tabs.size) {
                    if (!enabled) return@pointerInput
                    val segment = size.width.toFloat() / tabs.size
                    val finish = {
                        val target = position.value.roundToInt().coerceIn(0, tabs.lastIndex)
                        if (current >= 0 && target != current) select(target)
                        if (current >= 0) scope.launch { settle(target) }
                    }
                    detectHorizontalDragGestures(onDragEnd = { finish() }, onDragCancel = { finish() }) { change, amount ->
                        change.consume()
                        val step = amount / segment * if (rtl) -1 else 1
                        scope.launch { position.snapTo((position.value + step).coerceIn(0f, tabs.lastIndex.toFloat())) }
                    }
                }
                .padding(4.dp)
                .height(IntrinsicSize.Min)
                .drawBehind {
                    if (selected < 0) return@drawBehind
                    val width = size.width / tabs.size
                    val x = if (layoutDirection == LayoutDirection.Ltr) position.value * width else size.width - (position.value + 1f) * width
                    drawRoundRect(pill, Offset(x, 0f), Size(width, size.height), CornerRadius(size.height / 2f))
                }
                .selectableGroup(),
        ) {
            tabs.forEachIndexed { index, tab -> SlidingTab(tab, index == selected, enabled, motion) { onSelect(index) } }
        }
    }
}

/** One segment. The pill behind it marks the selection. */
@Composable
private fun RowScope.SlidingTab(tab: FitTab, selected: Boolean, enabled: Boolean, motion: Boolean, onClick: () -> Unit) {
    // Large text needs the whole segment for the word, so the icon steps aside.
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val ink by animateColorAsState(
        if (selected) FitColors.onPill else FitColors.subtle, if (motion) tween(180) else snap(), label = "fitness tab",
    )
    val style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
    Row(
        Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp).clip(CircleShape)
            .then(if (tab.focus != null) Modifier.focusProperties { canFocus = true }.focusRequester(tab.focus) else Modifier)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .then(if (tab.tag != null) Modifier.testTag(tab.tag) else Modifier)
            .clearAndSetSemantics {
                if (tab.asText) text = AnnotatedString(tab.label) else contentDescription = tab.label
                role = Role.Tab
                this.selected = selected
                onClick(tab.label) {
                    onClick()
                    true
                }
            }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab.icon != null && !largeText) Icon(tab.icon, null, Modifier.size(20.dp), tint = ink)
        BasicText(
            tab.label, Modifier.weight(1f, fill = false), style = style, color = { ink },
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = 14.sp, stepSize = .5.sp),
        )
    }
}
