// Tracks meals, macros, calories, and daily steps.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.covers.coverSosTaps
import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.olive.app.R
import com.olive.app.ui.covers.CoverSettingsPage
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import java.time.LocalDate


internal enum class FitnessPage { HOME, ACTIVITY, VITALS, NUTRITION, FOOD_SEARCH, HISTORY, GOALS, GOAL_QUESTIONNAIRE, ACCOUNT }

/** Pages opened from a main page. They show Back and their own name in place of the tabs. */
private val innerPages = setOf(FitnessPage.HISTORY, FitnessPage.GOALS, FitnessPage.GOAL_QUESTIONNAIRE)

/**
 * Shows the fitness cover and keeps its selected page and saved health data in sync.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun FitnessCover(session: SessionViewModel, interactive: Boolean = true) {
    CompositionLocalProvider(LocalCoverTextCheck provides { text -> session.account.interceptSearchAsync(text) }) {
        FitnessCoverPages(session, interactive)
    }
}

/** The fitness pages, inside the check that every submitted text goes through. */
@Composable
private fun FitnessCoverPages(session: SessionViewModel, interactive: Boolean) {
    val context = LocalContext.current
    val accountId = session.coverAccountId ?: "guest"
    val store = remember(context, accountId) { FitnessStore(context, accountId) }
    val foodLibrary = remember(store) { FitnessFoodLibrary(store.preferences) }
    var loaded by remember(store) { mutableStateOf<Pair<FitnessSnapshot, List<FitnessHistoryDay>>?>(store.snapshot() to emptyList()) }
    var pendingSnapshot by remember(store) { mutableStateOf<FitnessSnapshot?>(null) }
    val snapshot = pendingSnapshot ?: loaded?.first
    val history = loaded?.second.orEmpty()
    val pageSaver = remember {
        Saver<FitnessPage, String>(
            save = { (if (it == FitnessPage.ACCOUNT) FitnessPage.HOME else it).name },
            restore = { saved ->
                val parsed = runCatching { FitnessPage.valueOf(saved) }.getOrNull() ?: FitnessPage.HOME
                if (parsed == FitnessPage.ACCOUNT) FitnessPage.HOME else parsed
            },
        )
    }
    var page by rememberSaveable(accountId, stateSaver = pageSaver) { mutableStateOf(FitnessPage.HOME) }
    var historyReturnPage by rememberSaveable(accountId, stateSaver = pageSaver) { mutableStateOf(FitnessPage.HOME) }
    var questionnaireReturnPage by rememberSaveable(accountId, stateSaver = pageSaver) { mutableStateOf(FitnessPage.HOME) }
    // Set by Home's workout card, so Activity opens at the workout controls instead of at its top.
    var openAtWorkout by rememberSaveable(accountId) { mutableStateOf(false) }
    // The day History opens at, as days before today, so it survives the page being recreated.
    var historyDaysAgo by rememberSaveable(accountId) { mutableIntStateOf(0) }
    var promptVersion by remember(store) { mutableIntStateOf(0) }
    var foodSection by rememberSaveable(accountId) { mutableStateOf(FoodLibrarySection.Search) }
    var foodMeal by rememberSaveable(accountId) { mutableStateOf<MealType?>(null) }
    var foodScan by rememberSaveable(accountId) { mutableStateOf(false) }
    var savedFoods by remember(foodLibrary) { mutableStateOf<List<SavedFood>?>(null) }
    var workoutStore by remember(context, accountId) { mutableStateOf<FitnessWorkoutStore?>(null) }
    var cachedWorkoutState by remember(context, accountId) {
        mutableStateOf<Pair<OutdoorWorkoutSnapshot, List<OutdoorWorkoutSnapshot>>?>(null)
    }
    val snackbars = remember(store) { SnackbarHostState() }
    var removedFood by remember(store) { mutableStateOf<Pair<LocalDate, FoodLogEntry>?>(null) }
    val removedMessage = stringResource(R.string.fitness_diary_food_removed)
    val undoLabel = stringResource(R.string.fitness_diary_undo)
    LaunchedEffect(store, removedFood, interactive, page) {
        val removal = removedFood ?: return@LaunchedEffect
        if (interactive && page == FitnessPage.NUTRITION && snackbars.showSnackbar(
                removedMessage, actionLabel = undoLabel, withDismissAction = true,
                duration = SnackbarDuration.Long,
            ) == SnackbarResult.ActionPerformed
        ) {
            store.restoreFood(removal.second, removal.first)
            pendingSnapshot = store.snapshot()
        }
        removedFood = null
    }
    val pageFocus = remember { FocusRequester() }
    val pageLabel = when (page) {
        FitnessPage.HOME -> stringResource(R.string.today)
        FitnessPage.ACTIVITY -> stringResource(R.string.activity)
        FitnessPage.VITALS -> stringResource(R.string.fitness_vitals)
        FitnessPage.NUTRITION -> stringResource(R.string.fitring_food)
        FitnessPage.FOOD_SEARCH -> stringResource(R.string.find_food)
        FitnessPage.HISTORY -> stringResource(R.string.fitness_history_title)
        FitnessPage.GOALS -> stringResource(R.string.fitness_goals)
        FitnessPage.GOAL_QUESTIONNAIRE -> stringResource(R.string.fitness_questionnaire_title)
        FitnessPage.ACCOUNT -> stringResource(R.string.settings)
    }

    var sensorPermissionSettled by remember(accountId) { mutableStateOf(false) }
    val ready by FitnessAccountSync.ready.collectAsState()
    val cloudFailed by FitnessAccountSync.failed.collectAsState()
    if (session.localMode || accountId == "guest" || ready) FitnessStepSensor(
        store, interactive, onPermissionSettled = { sensorPermissionSettled = true },
    ) { pendingSnapshot = it }
    var storeRevision by remember(store) { mutableIntStateOf(0) }
    DisposableEffect(store, interactive) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            if (interactive) {
                storeRevision++
            }
        }
        store.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { store.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(store, storeRevision) {
        val refreshed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            store.snapshot() to store.history(days = 14)
        }
        loaded = refreshed
        pendingSnapshot = null
    }
    LaunchedEffect(store) {
        var date = LocalDate.now()
        while (true) {
            val nextDay = date.plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()
            delay(java.time.Duration.between(java.time.Instant.now(), nextDay).toMillis().coerceAtLeast(1000L).milliseconds)
            val today = LocalDate.now()
            if (today != date) {
                date = today
                pendingSnapshot = null
                storeRevision++
            }
        }
    }
    LaunchedEffect(context, accountId, foodLibrary) {
        val (preloadedFoods, preloadedWorkout) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val activeWorkoutStore = FitnessWorkoutStore(context, accountId)
            foodLibrary.savedFoods() to (activeWorkoutStore to (activeWorkoutStore.snapshot() to activeWorkoutStore.history()))
        }
        savedFoods = preloadedFoods
        workoutStore = preloadedWorkout.first
        cachedWorkoutState = preloadedWorkout.second
    }
    DisposableEffect(foodLibrary) {
        val observer = foodLibrary.observeSavedFoods(emitInitial = false) { savedFoods = it }
        onDispose { observer.close() }
    }
    DisposableEffect(workoutStore) {
        val activeWorkoutStore = workoutStore ?: return@DisposableEffect onDispose { }
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            cachedWorkoutState = activeWorkoutStore.snapshot() to activeWorkoutStore.history()
        }
        activeWorkoutStore.preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { activeWorkoutStore.preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(accountId, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                if (accountId != "guest") try {
                    FitnessHealthConnect.read(context, accountId)
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                  catch (_: Exception) { /* Permission/provider changes are retried on the next foreground read. */ }
                delay(15_000.milliseconds)
            }
        }
    }
    LaunchedEffect(snapshot, ready) {
        snapshot ?: return@LaunchedEffect
        if (!session.localMode && accountId != "guest" && !ready) return@LaunchedEffect
        FitnessWatchSync.publish(context, accountId, snapshot)
        if (!session.localMode) {
            FitnessCloudSync.upload(accountId, snapshot, history)
        }
    }
    // Back returns from a fitness submenu or section before it is allowed to leave the cover app.
    var backProgress by remember { mutableFloatStateOf(0f) }
    val backTo = when (page) {
        FitnessPage.FOOD_SEARCH -> FitnessPage.NUTRITION
        FitnessPage.GOAL_QUESTIONNAIRE -> questionnaireReturnPage
        FitnessPage.HISTORY -> historyReturnPage
        else -> FitnessPage.HOME
    }
    PredictiveBackHandler(enabled = interactive) { progress ->
        val currentPage = page
        val destination = backTo
        try {
            progress.collect { if (destination != currentPage) backProgress = it.progress }
            if (page == currentPage) page = destination
        } finally {
            backProgress = 0f
        }
    }
    // Announce the new fitness page from its heading after a navigation tab is selected.
    // coverReset changes whenever Quick Exit brings the already-composed cover back on screen.
    // Include it so HOME receives focus even when its page enum was already HOME and therefore
    // would not restart a page-only effect.
    LaunchedEffect(interactive, page, session.coverReset) {
        if (interactive && page !in setOf(FitnessPage.ACCOUNT, FitnessPage.GOALS, FitnessPage.GOAL_QUESTIONNAIRE, FitnessPage.FOOD_SEARCH)) {
            withFrameNanos { }
            pageFocus.requestFocusSafely()
        }
    }

    var handledCoverReset by remember { mutableIntStateOf(session.coverReset) }
    LaunchedEffect(interactive, session.coverReset) {
        val resetChanged = session.coverReset != handledCoverReset
        handledCoverReset = session.coverReset
        if ((!interactive || resetChanged) && page == FitnessPage.ACCOUNT) {
            page = FitnessPage.HOME
        }
    }

    if (page == FitnessPage.ACCOUNT) {
        FitnessTheme { CoverSettingsPage(session) { page = FitnessPage.HOME } }
        return
    }

    // Pages slide in from the side their tab is on.
    val lastPage = remember { intArrayOf(page.ordinal) }
    val pageDirection = remember(page) {
        (if (page.ordinal >= lastPage[0]) 1 else -1).also { lastPage[0] = page.ordinal }
    }

    OliveTheme { FitnessTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = FitColors.page,
            contentColor = FitColors.ink,
        ) {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).graphicsLayer {
                    scaleX = 1f - backProgress * 0.045f
                    scaleY = scaleX
                }.padding(top = 8.dp),
            ) {
                FitnessHeader(
                    pageLabel = pageLabel,
                    pageFocus = pageFocus,
                    enabled = interactive,
                    onBack = if (page in innerPages) ({ page = backTo }) else null,
                    onHistory = { historyDaysAgo = 0; historyReturnPage = page; page = FitnessPage.HISTORY },
                    onSettings = { page = FitnessPage.ACCOUNT },
                    sos = Modifier.coverSosTaps(session),
                )
                if (page !in innerPages) FitnessTabBar(page, interactive) {
                    openAtWorkout = false
                    page = it
                }
                // Opens the selected fitness overview, activity, nutrition, or vitals page.
                FitnessHealthConnection(accountId, interactive && sensorPermissionSettled)
                if (cloudFailed) Text(
                    stringResource(R.string.fitness_sync_pending), Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    color = FitColors.subtle, style = MaterialTheme.typography.bodySmall,
                )
                val dataLoading = snapshot == null || loaded == null ||
                    (!session.localMode && accountId != "guest" && !ready)
                val showGoalQuestionnairePrompt = !dataLoading &&
                    remember(store, snapshot, loaded, ready, promptVersion) {
                        store.shouldPromptGoalQuestionnaire()
                    }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                Box(Modifier.fillMaxSize().fitPageEnter(page, pageDirection)) {
                if (dataLoading || snapshot == null) {
                    val skeleton = when (page) {
                        FitnessPage.HOME -> SkeletonLayout.FitnessSummary
                        FitnessPage.ACTIVITY -> SkeletonLayout.FitnessActivity
                        FitnessPage.VITALS -> SkeletonLayout.FitnessVitals
                        FitnessPage.NUTRITION -> SkeletonLayout.FitnessNutrition
                        FitnessPage.FOOD_SEARCH -> SkeletonLayout.FoodResults
                        FitnessPage.HISTORY -> SkeletonLayout.FitnessActivity
                        FitnessPage.GOALS, FitnessPage.GOAL_QUESTIONNAIRE, FitnessPage.ACCOUNT -> SkeletonLayout.Form
                    }
                    LoadingSkeleton(skeleton, Modifier.fillMaxWidth().padding(16.dp))
                } else {
                    val pageEnabled = interactive
                    // No scroll state is kept up here: each page makes its own, so it always opens at the top.
                    when (page) {
                        FitnessPage.HOME -> FitnessHomePage(
                            snapshot = snapshot,
                            onGoals = { page = FitnessPage.GOALS },
                            showGoalQuestionnairePrompt = showGoalQuestionnairePrompt,
                            onStartQuestionnaire = {
                                questionnaireReturnPage = FitnessPage.HOME
                                page = FitnessPage.GOAL_QUESTIONNAIRE
                            },
                            onDismissQuestionnaire = {
                                store.dismissGoalQuestionnaire()
                                promptVersion++
                            },
                            history = history,
                            workouts = cachedWorkoutState?.second.orEmpty(),
                            onOpenActivity = { openAtWorkout = false; page = FitnessPage.ACTIVITY },
                            onStartWorkout = { openAtWorkout = true; page = FitnessPage.ACTIVITY },
                            onOpenVitals = { page = FitnessPage.VITALS },
                            onOpenNutrition = { page = FitnessPage.NUTRITION },
                            activeWorkout = cachedWorkoutState?.first?.takeIf { it.active },
                            onOpenDay = { historyDaysAgo = it; historyReturnPage = page; page = FitnessPage.HISTORY },
                        )
                        FitnessPage.HISTORY -> FitnessHistoryPage(
                            snapshot = snapshot,
                            history = history,
                            workouts = cachedWorkoutState?.second.orEmpty(),
                            daysAgo = historyDaysAgo,
                            onDay = { historyDaysAgo = it },
                            loadDay = { store.snapshot(it) },
                        )
                        FitnessPage.ACTIVITY -> FitnessActivityPage(
                            snapshot = snapshot,
                            history = history,
                            accountId = accountId,
                            enabled = pageEnabled,
                            listState = rememberLazyListState(if (openAtWorkout) ACTIVITY_WORKOUT_ITEM else 0),
                            workoutStore = workoutStore,
                            initialWorkoutState = cachedWorkoutState,
                            onOpenHistory = { historyDaysAgo = 0; historyReturnPage = page; page = FitnessPage.HISTORY },
                        )
                        FitnessPage.VITALS -> FitnessVitalsPage(snapshot)
                        FitnessPage.NUTRITION -> TodayPage(
                            snapshot = snapshot,
                            enabled = pageEnabled,
                            padding = PaddingValues(0.dp),
                            onAddFood = {
                                foodMeal = null
                                foodScan = false
                                foodSection = FoodLibrarySection.Search
                                page = FitnessPage.FOOD_SEARCH
                            },
                            onScanFood = {
                                foodMeal = null
                                foodScan = true
                                foodSection = FoodLibrarySection.Search
                                page = FitnessPage.FOOD_SEARCH
                            },
                            onRemoveFood = { logId ->
                                val date = LocalDate.now()
                                val entry = store.snapshot(date).foodsToday.firstOrNull { it.logId == logId }
                                if (entry != null) {
                                    pendingSnapshot = store.removeFood(logId, date)
                                    removedFood = date to entry
                                }
                            },
                            onAddWater = { amount, goal -> pendingSnapshot = store.addWater(amount, goal) },
                            onUpdateFood = { pendingSnapshot = store.updateFood(it) },
                            library = foodLibrary,
                            onOpenLibrary = { foodMeal = null; foodScan = false; foodSection = it; page = FitnessPage.FOOD_SEARCH },
                            onLogMeal = {
                                foodMeal = it
                                foodScan = false
                                foodSection = FoodLibrarySection.Search
                                page = FitnessPage.FOOD_SEARCH
                            },
                            preloadedSavedFoods = savedFoods,
                        )
                        FitnessPage.FOOD_SEARCH -> FoodSearchPage(
                            enabled = pageEnabled,
                            padding = PaddingValues(0.dp),
                            library = foodLibrary,
                            initialSection = foodSection,
                            initialMeal = foodMeal,
                            startWithBarcode = foodScan,
                            recentFoods = store.recentFoods(),
                            preloadedSavedFoods = savedFoods,
                            onFoodAdded = { food, servings, meal, logId ->
                                pendingSnapshot = store.addFood(food, servings, meal, logId = logId)
                                page = FitnessPage.NUTRITION
                            },
                        )
                        FitnessPage.GOALS -> FitnessGoalsPage(
                            profile = snapshot.profile,
                            enabled = pageEnabled,
                            padding = PaddingValues(0.dp),
                            onSave = {
                                store.saveProfile(it)
                                pendingSnapshot = store.snapshot()
                                promptVersion++
                                page = FitnessPage.HOME
                            },
                            onOpenQuestionnaire = {
                                questionnaireReturnPage = FitnessPage.GOALS
                                page = FitnessPage.GOAL_QUESTIONNAIRE
                            },
                        )
                        FitnessPage.GOAL_QUESTIONNAIRE -> FitnessGoalQuestionnairePage(
                            initialInput = remember(store, page) { store.savedQuestionnaireInput() },
                            enabled = pageEnabled,
                            padding = PaddingValues(0.dp),
                            onSaveGoals = { input, profile ->
                                pendingSnapshot = store.saveQuestionnaireGoals(input, profile)
                                promptVersion++
                                page = questionnaireReturnPage
                            },
                            onCustomizeGoals = { input, profile ->
                                pendingSnapshot = store.saveQuestionnaireGoals(input, profile)
                                promptVersion++
                                page = FitnessPage.GOALS
                            },
                            onCancel = { page = questionnaireReturnPage },
                        )
                        FitnessPage.ACCOUNT -> Unit
                    }
                }
                }
                if (interactive && page == FitnessPage.NUTRITION) {
                    SnackbarHost(snackbars, Modifier.align(Alignment.BottomCenter).padding(12.dp))
                }
                }
            }
        }
    } }
}

/**
 * Starts and stops the phone step sensor with the screen lifecycle.
 *
 * @param enabled Whether the permission prompt may be shown now.
 * @param onPermissionSettled Called once the activity recognition permission has been decided.
 * @param onUpdate Called with the new snapshot after each step reading.
 */
@Composable
private fun FitnessStepSensor(store: FitnessStore, enabled: Boolean, onPermissionSettled: () -> Unit, onUpdate: (FitnessSnapshot) -> Unit) {
    val context = LocalContext.current
    val sensorManager = remember(context) { context.getSystemService(SensorManager::class.java) }
    val stepSensor = remember(sensorManager) { sensorManager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) }
    var permissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACTIVITY_RECOGNITION,
                    ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionGranted = it; onPermissionSettled() }

    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        if (!permissionGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            permissionLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
        } else onPermissionSettled()
    }
    // Start or stop the phone step sensor as permission and lifecycle change.
    DisposableEffect(stepSensor, permissionGranted, store) {
        // Stop listening when the phone has no step sensor or activity permission.
        if (stepSensor == null || !permissionGranted) return@DisposableEffect onDispose { }
        val listener = object : SensorEventListener {
            /**
             * Adds new step-counter readings to today's fitness total.
             *
             * @param event Sensor event carrying the new step-counter reading.
             */
            override fun onSensorChanged(event: SensorEvent) {
                event.values.firstOrNull()?.roundToInt()?.let {
                    onUpdate(store.recordSensorValue(it))
                }
            }

            /**
             * The step counter does not need accuracy changes, so this callback stays empty.
             */
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, stepSensor, SensorManager.SENSOR_DELAY_NORMAL)
        onDispose { sensorManager.unregisterListener(listener) }
    }
}
