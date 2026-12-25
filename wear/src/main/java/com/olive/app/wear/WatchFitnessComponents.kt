// Watch fitness users: provides the cards, tabs, and progress displays used by the watch screen.
package com.olive.app.wear

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.LocalReduceMotion
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.LocalTextStyle
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val WatchTabShape = RoundedCornerShape(18.dp)
private val WatchCardShape = RoundedCornerShape(22.dp)

/** Side space, as a share of screen width, that keeps full-width content off the round edge. */
internal const val WATCH_SIDE_SHARE = .09f

/** Space under the last item, as a share of screen height, so it can scroll clear of the round edge. */
private const val WATCH_END_SHARE = .2f

/** Icon that goes with the word on each tab. */
private val WatchPage.icon: ImageVector
    get() = when (this) {
        WatchPage.HOME -> WatchIcons.Home
        WatchPage.MOVE -> WatchIcons.Move
        WatchPage.VITALS -> WatchIcons.Heart
        WatchPage.FOOD -> WatchIcons.Food
    }

/**
 * Picks a short animation, or none when the wearer has asked the watch to reduce motion.
 *
 * @return The animation used for tab changes.
 */
@Composable
private fun <T> watchMotion(): AnimationSpec<T> =
    if (LocalReduceMotion.current) snap() else tween(durationMillis = 220)

/**
 * Shows a large number whose digits keep the same width while it changes.
 *
 * @param text Number to show.
 * @param size Font size of the number.
 * @param modifier Layout changes applied to the number.
 * @param color Colour of the number.
 */
@Composable
internal fun WatchNumber(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = WatchInk,
) {
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = size,
        lineHeight = size * 1.1f,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
    )
}

/**
 * Shows today's heart-rate range and explains when the watch has no usable reading.
 *
 * @param state Fitness state whose heart-rate summary is shown.
 */
@Composable
internal fun WatchVitalsSummary(state: WatchFitnessState) {
    val summary = state.heartRateSummary
    val current = state.heartRate?.toString() ?: "--"
    val average = summary.averageBpm?.toString() ?: "--"
    val resting = summary.restingBpm?.toString() ?: "--"
    val description = buildString {
        append("Current heart rate $current beats per minute. ")
        append("Peak ${summary.peakBpm.takeIf { it > 0 } ?: "no data"}. ")
        append("Lowest ${summary.lowestBpm.takeIf { it > 0 } ?: "no data"}. ")
        append("Resting $resting. Average $average.")
    }
    Column(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WatchShapeBadge(WatchIcons.Heart, WatchHeart, 40.dp, WatchFlower)
                WatchNumber(current, 44.sp, color = if (state.heartRate == null) WatchInkSubtle else WatchHeartLight)
            }
            // Without a reading the status takes this line, so it stays clear of the round edge.
            if (state.heartRate != null) {
                Text("bpm now", color = WatchInk, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(
                state.heartRateStatus, Modifier.fillMaxWidth(.8f), color = WatchInkSubtle,
                fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
            )
        }
        WatchSummaryCard(title = null) {
            Row(Modifier.fillMaxWidth()) {
                TinyMetric(summary.peakBpm.takeIf { it > 0 }?.toString() ?: "--", "peak", Modifier.weight(1f))
                TinyMetric(summary.lowestBpm.takeIf { it > 0 }?.toString() ?: "--", "lowest", Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth()) {
                TinyMetric(resting, "resting", Modifier.weight(1f))
                TinyMetric(average, "average", Modifier.weight(1f))
            }
        }
    }
}

/**
 * Draws today's steps inside one readable circular progress indicator.
 *
 * @param state Fitness state with the step count and goal to display.
 * @param stepProgress Step progress supplied to [CircularStepSummary].
 * @param totalCaloriesBurned Total calories burned supplied to [CircularStepSummary].
 */
@Composable
internal fun CircularStepSummary(
    state: WatchFitnessState,
    stepProgress: Float,
    totalCaloriesBurned: Int,
) {
    val steps = state.displayedSteps.toString()
    val ringSize = (LocalConfiguration.current.screenWidthDp * .53f).coerceIn(96f, 124f).dp
    val stepsShare = when (steps.length) {
        in 0..4 -> .27f
        5 -> .22f
        else -> .19f
    }
    // The number has to fit the ring, so it follows the ring size instead of the text-size setting.
    val stepsSize = with(LocalDensity.current) { (ringSize * stepsShare).toSp() }
    val captionSize = with(LocalDensity.current) { (ringSize * .13f).toSp() }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // A scalloped green block sits behind the ring, so the ring reads as a playful outline.
        Box(
            modifier = Modifier.size(ringSize).background(WatchAccent, WatchCookie).semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(stepProgress, 0f..1f)
                contentDescription = "$steps steps of ${state.stepGoal} total steps"
            },
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                progress = { stepProgress },
                modifier = Modifier.fillMaxSize(),
                colors = ProgressIndicatorDefaults.colors(
                    indicatorColor = WatchAccentLight,
                    trackColor = WatchRingTrack,
                ),
                strokeWidth = 10.dp,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                WatchNumber(steps, stepsSize, color = WatchSurface)
                Text("steps", color = WatchSurface, fontSize = captionSize, lineHeight = captionSize * 1.2f)
            }
        }
        Text("Goal ${state.stepGoal} steps", color = WatchInkSubtle, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        WatchSummaryCard(title = null) {
            Row(Modifier.fillMaxWidth()) {
                TinyMetric(state.heartRate?.toString() ?: "--", "bpm", Modifier.weight(1f), WatchHeart)
                TinyMetric(totalCaloriesBurned.toString(), "kcal burned", Modifier.weight(1.65f), WatchBurned)
            }
        }
    }
}

/**
 * Lets watch users switch between Home, Move, Vitals, and Food summaries.
 *
 * @param selectedPage Selected page supplied to [WatchTabs].
 * @param onSelected Callback invoked when selected changes or occurs.
 */
@Composable
internal fun WatchTabs(selectedPage: WatchPage, onSelected: (WatchPage) -> Unit) {
    val scroll = rememberScrollState()
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
        // Four tabs fit side by side at normal text size, even on a 192dp round screen.
        // Scroll rather than clip at larger font scales.
        val minimumWidth = (39f * fontScale.coerceAtLeast(1f)).dp
        val scrolling = maxWidth < minimumWidth * WatchPage.entries.size
        val tabWidth = if (scrolling) minimumWidth else maxWidth / WatchPage.entries.size
        val pillOffset by animateDpAsState(tabWidth * selectedPage.ordinal, watchMotion(), label = "selected tab")
        // Tabs sit on a dark track; the chosen tab is a bright pill with dark words.
        val density = LocalDensity.current
        val scrollMotion = watchMotion<Float>()
        LaunchedEffect(selectedPage, maxWidth, fontScale) {
            if (scrolling) {
                val target = with(density) {
                    (tabWidth * selectedPage.ordinal - (maxWidth - tabWidth) / 2).roundToPx()
                }
                scroll.animateScrollTo(target.coerceAtLeast(0), scrollMotion)
            }
        }
        Box(Modifier.fillMaxWidth().height(40.dp).clip(WatchTabShape).background(WatchNightCard))
        Box(
            modifier = Modifier.fillMaxWidth().clip(WatchTabShape)
                .then(if (scrolling) Modifier.horizontalScroll(scroll) else Modifier),
        ) {
            Box(
                Modifier.offset { IntOffset(pillOffset.roundToPx(), 0) }.width(tabWidth).height(48.dp).padding(vertical = 4.dp)
                    .clip(WatchTabShape).background(WatchAccentLight),
            )
            Row(Modifier.selectableGroup()) {
                WatchPage.entries.forEach { page ->
                    val selected = page == selectedPage
                    val color by animateColorAsState(
                        if (selected) WatchNight else WatchInkSubtle, watchMotion(), label = "tab text",
                    )
                    Column(
                        modifier = Modifier.width(tabWidth).height(48.dp).clip(WatchTabShape)
                            .selectable(selected = selected, role = Role.Tab, onClick = { onSelected(page) })
                            .semantics { contentDescription = "${page.label} tab" },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(page.icon, null, Modifier.size(16.dp), tint = color)
                        Text(
                            page.label, color = color, fontSize = 11.sp, lineHeight = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1,
                            textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Lets the crown scroll long pages while preventing sideways movement.
 *
 * @param pageTitle Page title supplied to [ScrollableWatchPage].
 * @param scrollState Scroll position, shared with the indicator at the screen edge.
 * @param content Page content laid out in the scrollable column.
 */
@Composable
internal fun ScrollableWatchPage(
    pageTitle: String,
    scrollState: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val endSpace = (LocalConfiguration.current.screenHeightDp * WATCH_END_SHARE).dp
    LaunchedEffect(pageTitle) {
        scrollState.scrollTo(0)
        focusRequester.requestFocus()
    }
    Column(
        modifier = Modifier.fillMaxSize().clipToBounds()
            .onRotaryScrollEvent {
                scope.launch { scrollState.scrollBy(it.verticalScrollPixels) }
                true
            }
            .focusRequester(focusRequester).focusable().verticalScroll(scrollState)
            .semantics {
                paneTitle = pageTitle
                contentDescription = "$pageTitle fitness summary"
            }
            .padding(top = 4.dp, bottom = endSpace),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/**
 * Places related watch values inside one card so they are easy to scan.
 *
 * @param title Primary display title text, or null when not provided.
 * @param content Card content laid out in a column.
 */
@Composable
internal fun WatchSummaryCard(
    title: String?,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(WatchCardShape)
            .background(WatchNightCard)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (title != null) {
            Text(
                title,
                color = WatchInk,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
        }
        content()
    }
}

/**
 * Fills a rounded bar to show how much of a goal is done.
 *
 * @param progress Share of the goal reached, from 0 to 1.
 * @param color Colour of the filled part.
 */
@Composable
internal fun WatchProgressBar(progress: Float, color: Color, track: Color = WatchNightTrack) {
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(track)) {
        Box(Modifier.fillMaxWidth(progress).height(8.dp).clip(CircleShape).background(color))
    }
}

/**
 * Shows one nutrition goal and how close the user is to reaching it.
 *
 * @param label Nutrient name shown above the progress bar.
 * @param value Grams consumed so far.
 * @param goal Goal supplied to [MacroProgressRow].
 * @param color Colour that belongs to this nutrient.
 */
@Composable
internal fun MacroProgressRow(label: String, value: Float, goal: Int, color: Color) {
    val progress = (value / goal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    Column(
        modifier = Modifier.fillMaxWidth().clip(WatchMetricShape).background(color, WatchMetricShape)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label, ${value.roundToInt()} of $goal grams"
            },
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = WatchSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text("${value.roundToInt()} / $goal g", color = WatchSurface, fontSize = 13.sp)
        }
        WatchProgressBar(progress, WatchSurface, track = WatchSurface.copy(alpha = .35f))
    }
}

/**
 * Displays one small value and label as a colour block, so each measure stands out on the black page.
 *
 * @param value Text shown as the metric value.
 * @param label Short caption describing the metric.
 * @param modifier Layout changes, such as an equal share of a row.
 * @param color Colour of the block. A missing reading always shows as a neutral block.
 */
@Composable
internal fun TinyMetric(value: String, label: String, modifier: Modifier = Modifier, color: Color = WatchNightTrack) {
    val block = if (value == "--") WatchNightTrack else color
    val onBlock = if (block == WatchNightTrack) WatchInk else WatchSurface
    val captionColor = if (block == WatchNightTrack) WatchInkSubtle else WatchSurface
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = 3.dp, vertical = 3.dp)
            .clip(WatchMetricShape).background(block, WatchMetricShape)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label, $value"
            },
    ) {
        WatchNumber(value, 21.sp, color = if (value == "--") WatchInkSubtle else onBlock)
        Text(label, color = captionColor, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
    }
}

/** Rounded block that holds one metric or one nutrient. */
private val WatchMetricShape = RoundedCornerShape(20.dp)
