// Watch fitness users: shows short, readable dashboards for activity and nutrition.
package com.olive.app.wear

import kotlin.time.Duration.Companion.milliseconds

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScrollIndicator
import androidx.wear.compose.material3.ScrollIndicatorDefaults
import androidx.wear.compose.material3.Text
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// Same light palette as Olive Fitness on the phone: neutral surfaces and one green for actions.
internal val WatchBackground = Color(0xFFF6F7F8)
internal val WatchSurface = Color.White
internal val WatchAccent = Color(0xFF175438)
internal val WatchText = Color(0xFF16201B)
internal val WatchSubtle = Color(0xFF3B4650)
internal val WatchPaleOlive = Color(0xFFEDF2EF)
internal val WatchLightSage = Color(0xFFE9ECEF)
internal val WatchTrack = Color(0xFFDFE4E8)
internal val WatchHairline = Color(0xFFDDE1E6)
internal val WatchRed = Color(0xFF8A453E)

// Each measure keeps its own colour on every page and tile. Words always name it too.
internal val WatchProtein = Color(0xFF1F5A99)
internal val WatchCarbs = Color(0xFF7A4B00)
internal val WatchFat = Color(0xFF93285C)
internal val WatchHeart = Color(0xFFA3183A)
internal val WatchBurned = Color(0xFF8F3E0A)

internal enum class WatchPage(val label: String) {
    HOME("Home"),
    MOVE("Move"),
    VITALS("Vitals"),
    FOOD("Food"),
}
/**
 * Builds the light neutral fitness theme used throughout the watch app.
 *
 * @param state Fitness state shown by the watch app.
 */
@Composable
internal fun OliveWatchFitnessApp(state: WatchFitnessState) {
    MaterialTheme(
        colorScheme = ColorScheme(
            primary = WatchAccentLight,
            primaryDim = WatchAccentLight,
            primaryContainer = WatchAccent,
            onPrimary = WatchNight,
            onPrimaryContainer = WatchSurface,
            background = WatchNight,
            onBackground = WatchInk,
            surfaceContainerLow = WatchNightCard,
            surfaceContainer = WatchNightCard,
            surfaceContainerHigh = WatchNightTrack,
            onSurface = WatchInk,
            onSurfaceVariant = WatchInkSubtle,
            error = WatchRed,
            errorDim = WatchRed,
            onError = WatchSurface,
        )
    ) {
        val screen = LocalConfiguration.current
        val scrollState = rememberScrollState()
        Box(Modifier.fillMaxSize().background(WatchNight)) {
            Column(
                modifier = Modifier.fillMaxSize()
                    .padding(horizontal = (screen.screenWidthDp * WATCH_SIDE_SHARE).dp)
                    .padding(top = (screen.screenHeightDp * .075f).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Olive Fitness",
                    color = WatchAccentLight,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier.semantics { heading() },
                )
                WatchDashboard(state, scrollState)
            }
            ScrollIndicator(
                state = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd),
                colors = ScrollIndicatorDefaults.colors(indicatorColor = WatchAccentLight, trackColor = WatchNightTrack),
            )
        }
    }
}
/**
 * Shows the selected watch summary while keeping navigation usable on a round display.
 *
 * @param state Fitness state used to render the page content.
 * @param scrollState Scroll position of the page, shared with the edge indicator.
 */
@Composable
private fun WatchDashboard(state: WatchFitnessState, scrollState: ScrollState) {
    var selectedPageName by rememberSaveable { mutableStateOf(WatchPage.HOME.name) }
    val selectedPage = WatchPage.entries.firstOrNull { it.name == selectedPageName } ?: WatchPage.HOME
    var workoutRunning by rememberSaveable { mutableStateOf(false) }
    var workoutStartMillis by rememberSaveable { mutableLongStateOf(0L) }
    var workoutStartSteps by rememberSaveable { mutableIntStateOf(state.displayedSteps) }
    var elapsedSeconds by rememberSaveable { mutableLongStateOf(0L) }

    // Reload phone and sensor summaries whenever the watch app becomes active.
    LaunchedEffect(workoutRunning, workoutStartMillis) {
        while (workoutRunning) {
            elapsedSeconds = ((System.currentTimeMillis() - workoutStartMillis) / 1_000L)
                .coerceAtLeast(0L)
            delay(1_000.milliseconds)
        }
    }

    val workoutSteps = (state.displayedSteps - workoutStartSteps).coerceAtLeast(0)
    val hours = elapsedSeconds / 3_600L
    val minutes = (elapsedSeconds % 3_600L) / 60L
    val seconds = elapsedSeconds % 60L
    val timer = String.format(java.util.Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
    val stepProgress = (
        state.displayedSteps.toFloat() / state.stepGoal.coerceAtLeast(1).toFloat()
    ).coerceIn(0f, 1f)
    val totalCaloriesBurned = (state.displayedSteps * 0.04f).roundToInt()

    WatchTabs(selectedPage = selectedPage, onSelected = { selectedPageName = it.name })

    ScrollableWatchPage(selectedPage.label, scrollState) {
        if (selectedPage == WatchPage.HOME) {
            CircularStepSummary(state, stepProgress, totalCaloriesBurned)
        }

        // Puts the timer and its button first so a workout starts without scrolling.
        if (selectedPage == WatchPage.MOVE) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                WatchNumber(timer, 31.sp, color = if (workoutRunning) WatchAccentLight else WatchInk)
                WorkoutButton(workoutRunning) {
                    // Starts a new timer or stops the outdoor workout already in progress.
                    if (workoutRunning) {
                        workoutRunning = false
                    } else {
                        workoutStartSteps = state.displayedSteps
                        workoutStartMillis = System.currentTimeMillis()
                        elapsedSeconds = 0L
                        workoutRunning = true
                    }
                }
            }
            WatchSummaryCard(title = "Workout") {
                Row(Modifier.fillMaxWidth()) {
                    TinyMetric(workoutSteps.toString(), "steps", Modifier.weight(1f), WatchAccent)
                    TinyMetric(state.heartRate?.toString() ?: "--", "bpm", Modifier.weight(1f), WatchHeart)
                    TinyMetric(
                        (workoutSteps * 0.04f).roundToInt().toString(), "kcal", Modifier.weight(1f), WatchBurned,
                    )
                }
            }
            CircularStepSummary(state, stepProgress, totalCaloriesBurned)
        }

        if (selectedPage == WatchPage.VITALS) {
            WatchVitalsSummary(state)
        }

        // Shows phone-synchronized calorie and macro progress on the Food page.
        if (selectedPage == WatchPage.FOOD) {
            NutritionSummary(state)
        }
    }
}

/**
 * Starts or finishes a workout. The colour, icon, and word all change with the state.
 *
 * @param running Whether a workout is being timed.
 * @param onClick Called when the button is pressed.
 */
@Composable
private fun WorkoutButton(running: Boolean, onClick: () -> Unit) {
    val content = if (running) WatchSurface else WatchNight
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(.88f).height(48.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (running) WatchRed else WatchAccentLight,
            contentColor = content,
        ),
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (running) WatchIcons.Finish else WatchIcons.Start, null, Modifier.size(22.dp), tint = content,
            )
            Text(if (running) "Finish" else "Start", fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

/**
 * Shows calories first, then protein, carbs, and fat against their goals.
 *
 * @param state Fitness state with the nutrition totals sent by the phone.
 */
@Composable
private fun NutritionSummary(state: WatchFitnessState) {
    val calorieProgress = (state.calories / state.calorieGoal.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            "Nutrition", color = WatchInkSubtle, fontSize = 13.sp, lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        WatchNumber("${state.calories.roundToInt()} kcal", 27.sp)
        Box(Modifier.fillMaxWidth(.8f)) { WatchProgressBar(calorieProgress, WatchAccentLight) }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Goal ${state.calorieGoal}", color = WatchInkSubtle, fontSize = 12.sp, lineHeight = 15.sp)
            Text(
                if (state.phoneConnected) "Synced" else "Not synced",
                color = if (state.phoneConnected) WatchAccentLight else WatchBurnedLight,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
    WatchSummaryCard(title = null) {
        MacroProgressRow("Protein", state.protein, state.proteinGoal, WatchProtein)
        MacroProgressRow("Carbs", state.carbohydrates, state.carbohydrateGoal, WatchCarbs)
        MacroProgressRow("Fat", state.fat, state.fatGoal, WatchFat)
    }
}
