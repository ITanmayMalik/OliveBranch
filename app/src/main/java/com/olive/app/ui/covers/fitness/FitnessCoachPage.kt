package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveOutlinedCard as OutlinedCard
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.ui.shared.Cream
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveTypingPause
import com.stripe.android.PaymentConfiguration
import com.stripe.android.paymentsheet.PaymentSheet
import com.stripe.android.paymentsheet.PaymentSheetResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/**
 * Renders the fitness coach page UI.
 *
 * @param initialTurns Preloaded chat history turns across tab switches, if any.
 * @param onTurnsChanged Notifies the parent when chat turns change.
 * @param onGoalsSaved Called with the updated snapshot after coach goals are saved.
 */
@Composable
internal fun FitnessCoachPage(
    accountId: String,
    cloudAvailable: Boolean,
    store: FitnessStore,
    dataLoading: Boolean,
    initialTurns: List<CoachTurn>? = null,
    onTurnsChanged: (List<CoachTurn>) -> Unit = {},
    onGoalsSaved: (FitnessSnapshot) -> Unit,
) {
    val coachClient = remember(accountId) { FitnessCoachClient(accountId) }
    FitnessCoachPage(accountId, cloudAvailable, store, dataLoading, coachClient, initialTurns, onTurnsChanged, onGoalsSaved)
}

/**
 * Renders the fitness coach page UI.
 *
 * @param initialTurns Preloaded chat history turns across tab switches, if any.
 * @param onTurnsChanged Notifies the parent when chat turns change.
 * @param onGoalsSaved Called with the updated snapshot after coach goals are saved.
 */
@Composable
internal fun FitnessCoachPage(
    accountId: String,
    cloudAvailable: Boolean,
    store: FitnessStore,
    dataLoading: Boolean,
    client: FitnessCoachService,
    initialTurns: List<CoachTurn>? = null,
    onTurnsChanged: (List<CoachTurn>) -> Unit = {},
    onGoalsSaved: (FitnessSnapshot) -> Unit,
) {
    val context = LocalContext.current
    val coachTitle = stringResource(R.string.fitness_coach_title)
    val chatHistory = remember(context, accountId) { FitnessCoachHistory(context, accountId) }
    val scope = rememberCoroutineScope()
    var membership by remember(accountId, cloudAvailable) {
        mutableStateOf(if (cloudAvailable) cachedActiveCoachMembership(store.preferences) else null)
    }
    var forceBillingRefresh by remember(accountId) { mutableStateOf(false) }
    var billingBusy by remember { mutableStateOf(false) }
    var paymentOpen by remember { mutableStateOf(false) }
    var paymentResult by remember { mutableStateOf<PaymentSheetResult?>(null) }
    val paymentSheet = if (cloudAvailable && (membership?.active != true || paymentOpen)) {
        remember { PaymentSheet.Builder { result -> paymentResult = result } }.build()
    } else null
    var pendingMessage by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var draft by remember { mutableStateOf("") }
    var turns by remember(accountId) { mutableStateOf(initialTurns) }
    LaunchedEffect(turns) { turns?.let(onTurnsChanged) }
    var historyFailed by remember { mutableStateOf(false) }
    var historyAttempt by remember { mutableIntStateOf(0) }
    var proposed by remember { mutableStateOf(emptyMap<String, Int>()) }
    var appliedGoals by remember { mutableStateOf(emptyMap<String, Int>()) }
    var autoGoals by remember { mutableStateOf(store.preferences.getBoolean("coach_auto_goals", false)) }
    var showSettings by remember { mutableStateOf(false) }
    var freshReply by remember(accountId) { mutableIntStateOf(-1) }
    val motion = remember(context) { isMotionEnabled(context) }

    /**
     * Executes billing.
     */
    fun runBilling(action: String, verifyPayment: Boolean = false) {
        if (!cloudAvailable || billingBusy || paymentOpen) return
        billingBusy = true
        error = null
        scope.launch {
            try {
                if (action == "status") {
                    val fetched = client.membership()
                    saveCoachMembershipCache(store.preferences, fetched)
                    membership = fetched
                    if (verifyPayment) {
                        repeat(3) {
                            if (membership?.active == true) return@repeat
                            delay(1000)
                            val retried = client.membership()
                            saveCoachMembershipCache(store.preferences, retried)
                            membership = retried
                        }
                        if (membership?.active != true) error = R.string.fitness_coach_payment_pending
                    }
                    if (membership?.active != true) {
                        proposed = emptyMap()
                        appliedGoals = emptyMap()
                        showSettings = false
                    }
                } else if (action == "paymentSheet") {
                    val sheet = paymentSheet ?: return@launch
                    val payment = client.paymentSheet()
                    PaymentConfiguration.init(context, payment.publishableKey)
                    paymentOpen = true
                    sheet.presentWithPaymentIntent(
                        payment.clientSecret,
                        PaymentSheet.Configuration.Builder(coachTitle).build(),
                    )
                } else if (action == "portal") {
                    val portalUri = client.billingPortal()
                    forceBillingRefresh = true
                    context.startActivity(Intent(Intent.ACTION_VIEW, portalUri))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                paymentOpen = false
                if (action == "status") {
                    clearCoachMembershipCache(store.preferences)
                    membership = null
                }
                error = R.string.fitness_coach_billing_error
            } finally {
                billingBusy = false
            }
        }
    }
    LaunchedEffect(paymentResult) {
        val result = paymentResult ?: return@LaunchedEffect
        paymentResult = null
        paymentOpen = false
        when (result) {
            is PaymentSheetResult.Completed -> runBilling("status", verifyPayment = true)
            is PaymentSheetResult.Canceled -> Unit
            is PaymentSheetResult.Failed -> error = R.string.fitness_coach_billing_error
        }
    }
    LifecycleResumeEffect(accountId, cloudAvailable) {
        val now = System.currentTimeMillis()
        val effective = membership?.takeIf { shouldSkipCoachStatusCheck(it, false, now) }
            ?: if (cloudAvailable) cachedActiveCoachMembership(store.preferences, now) else null
        if (shouldSkipCoachStatusCheck(effective, forceBillingRefresh, now)) {
            membership = effective
        } else {
            forceBillingRefresh = false
            runBilling("status")
        }
        onPauseOrDispose {}
    }
    val active = cloudAvailable && membership?.active == true
    LaunchedEffect(active, historyAttempt) {
        if (!active || turns != null) return@LaunchedEffect
        historyFailed = false
        try {
            turns = withContext(Dispatchers.IO) { chatHistory.load() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            historyFailed = true
        }
    }

    /**
     * Saves goals.
     *
     * @param goals Goal values keyed by goal name.
     * @return Goals that were newly applied, keyed by name.
     */
    fun saveGoals(goals: Map<String, Int>, automaticDate: LocalDate? = null): Map<String, Int> {
        val before = store.profile()
        val updated = before.withCoachGoals(goals)
        if (before == updated) return emptyMap()
        store.saveProfile(updated, coachUpdateDate = automaticDate)
        val snapshot = store.snapshot()
        onGoalsSaved(snapshot)
        val saved = coachGoals(snapshot.profile)
        val previous = coachGoals(before)
        return goals.filter { (name, value) -> saved[name] == value && previous[name] != value }
    }

    var sending by remember { mutableStateOf<Job?>(null) }

    /**
     * Sends the target.
     */
    fun send() {
        val previousTurns = turns ?: return
        if (dataLoading || pendingMessage != null || billingBusy || membership?.active != true || draft.isBlank()) return
        val message = draft.trim()
        val before = store.profile()
        val optedInAtSend = autoGoals
        pendingMessage = message
        error = null
        freshReply = -1
        appliedGoals = emptyMap()
        proposed = emptyMap()
        sending = scope.launch {
            try {
                val periodEndMs = membership?.currentPeriodEndMs
                if (periodEndMs != null && System.currentTimeMillis() >= periodEndMs) {
                    val refreshed = client.membership()
                    saveCoachMembershipCache(store.preferences, refreshed)
                    membership = refreshed
                    if (!refreshed.active) {
                        proposed = emptyMap()
                        appliedGoals = emptyMap()
                        showSettings = false
                        error = R.string.fitness_coach_subscription_required
                        return@launch
                    }
                }
                val history = withContext(Dispatchers.IO) { store.coachHistory() }
                val hint = if (isWorkoutOrMealAdvice(message, "")) {
                    "\n(Format with each day/meal section separated by blank lines and each exercise/food as a bulleted item starting with • on its own line. Provide specific exercises, sets, and reps or food ideas, not step count suggestions.)"
                } else {
                    "\n(Respond warmly, naturally, and concisely as a real personal coach. Do NOT give an unprompted workout routine, exercises, meal plan, or step pitch. Only provide workout routines or meal plans if explicitly requested.)"
                }
                val outgoingMessage = if (message.length + hint.length <= 1200) {
                    "$message$hint"
                } else {
                    message
                }
                val response = client.send(outgoingMessage, previousTurns, before, history)
                val replyText = formatCoachReply(response.text)
                withContext(Dispatchers.IO + NonCancellable) { chatHistory.append(message, replyText) }
                val newTurns = previousTurns + CoachTurn("user", message) + CoachTurn("model", replyText)
                // Hand the saved reply up first so leaving the tab during the pause cannot drop it.
                onTurnsChanged(newTurns)
                var saved = emptyMap<String, Int>()
                val now = store.profile()
                val today = LocalDate.now()
                if (optedInAtSend && autoGoals && membership?.active == true) {
                    val lastUpdate = store.preferences.getString("coach_goal_update", null)
                        ?: store.preferences.getString("coach_step_update", "").orEmpty()
                    val updates = automaticCoachGoals(before, now, response.goals, lastUpdate, today)
                    saved = saveGoals(updates, automaticDate = today.takeIf { updates.keys.any { it != "steps" } })
                }
                val current = store.profile()
                val currentGoals = coachGoals(current)
                val review = coachGoals(current.withCoachGoals(response.goals))
                    .filter { (name, value) -> currentGoals[name] != value }
                // Only a successful reply waits; errors below show straight away.
                oliveTypingPause(replyText.length, motion)
                draft = ""
                freshReply = newTurns.lastIndex
                turns = newTurns
                appliedGoals = saved
                proposed = review
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: FirebaseFunctionsException) {
                error = when (failure.code) {
                    FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED -> R.string.fitness_coach_limit
                    FirebaseFunctionsException.Code.PERMISSION_DENIED -> {
                        clearCoachMembershipCache(store.preferences)
                        membership = membership?.copy(active = false, currentPeriodEndMs = null)
                        R.string.fitness_coach_subscription_required
                    }
                    else -> R.string.fitness_coach_reply_error
                }
            } catch (_: Exception) {
                error = R.string.fitness_coach_reply_error
            } finally {
                pendingMessage = null
            }
        }
    }

    val savedTurns = turns
    if (active && savedTurns != null && !dataLoading) {
        val today = remember(store, savedTurns, appliedGoals) { store.snapshot() }
        FitnessCoachFrame(onSettings = { showSettings = true }) {
            FitnessCoachChat(
                turns = savedTurns,
                pendingMessage = pendingMessage,
                draft = if (pendingMessage == null) draft else "",
                onDraftChange = { draft = it.take(1200) },
                onSend = ::send,
                billingBusy = billingBusy,
                error = error,
                appliedGoals = appliedGoals,
                proposed = proposed,
                freshReplyIndex = freshReply,
                today = today,
                onApplyGoals = {
                    if (membership?.active == true && !billingBusy) {
                        appliedGoals = appliedGoals + saveGoals(proposed)
                        proposed = emptyMap()
                    }
                },
            )
        }
        if (showSettings) {
            FitnessCoachSettings(
                autoGoals = autoGoals,
                onAutoGoalsChange = { enabled ->
                    autoGoals = enabled
                    store.preferences.edit { putBoolean("coach_auto_goals", enabled) }
                },
                onClearHistory = {
                    scope.launch {
                        // A reply still on its way would otherwise bring the cleared chat back.
                        sending?.cancelAndJoin()
                        withContext(Dispatchers.IO) { chatHistory.clear() }
                        turns = emptyList()
                        freshReply = -1
                        onTurnsChanged(emptyList())
                    }
                    showSettings = false
                },
                onManageBilling = if (membership?.canManage == true && !billingBusy) {
                    {
                        showSettings = false
                        runBilling("portal")
                    }
                } else null,
                onDismiss = { showSettings = false },
            )
        }
        return
    }

    FitnessCoachFrame {
        Column(
            Modifier.fillMaxSize().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                !cloudAvailable -> FitnessCoachLocked(
                    message = stringResource(R.string.fitness_coach_sign_in),
                )
                billingBusy && membership == null -> LoadingSkeleton(SkeletonLayout.Form)
                active && historyFailed -> OliveNotice(
                    stringResource(R.string.fitness_coach_history_error),
                    icon = Icons.Outlined.ErrorOutline,
                    tint = MaterialTheme.colorScheme.error,
                ) {
                    TextButton(onClick = { historyAttempt++ }) { Text(stringResource(R.string.retry)) }
                }
                active -> LoadingSkeleton(SkeletonLayout.Form)
                else -> FitnessCoachLocked(message = stringResource(R.string.fitness_coach_offer)) {
                    if (membership != null) Button(
                        onClick = { runBilling("paymentSheet") },
                        enabled = !billingBusy && !paymentOpen,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.fitness_coach_subscribe))
                    }
                }
            }
            if (billingBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (membership?.canManage == true) TextButton(onClick = { runBilling("portal") }, enabled = !billingBusy) {
                Text(stringResource(R.string.fitness_coach_manage))
            }
            if (cloudAvailable && membership?.active != true) {
                TextButton(onClick = { runBilling("status") }, enabled = !billingBusy) {
                    Text(stringResource(R.string.fitness_coach_refresh))
                }
            }
            error?.let {
                OliveNotice(
                    stringResource(it),
                    modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    icon = Icons.Outlined.ErrorOutline,
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/**
 * Renders the coach goals card composable.
 *
 * @param title String resource ID for the card heading.
 * @param goals Goal values to list, keyed by goal name.
 * @param onApply Called when the user applies these goals, or null to hide the button.
 * @param enabled Whether the apply button can be tapped.
 */
@Composable
internal fun CoachGoalsCard(title: Int, goals: Map<String, Int>, onApply: (() -> Unit)? = null, enabled: Boolean = true) {
    OutlinedCard(
        Modifier.widthIn(max = 440.dp).fillMaxWidth(),
        shape = FitnessCardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = ElevatedPaper),
        elevation = FitnessCardElevation,
        border = FitnessCardBorder,
    ) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            coachGoalLabels.forEach { (name, label) ->
                goals[name]?.let { Text(stringResource(label, it), style = MaterialTheme.typography.bodyMedium) }
            }
            if (onApply != null) {
                OutlinedButton(onClick = onApply, enabled = enabled) { Text(stringResource(R.string.fitness_coach_apply)) }
            }
        }
    }
}

/**
 * Composes the fitness coach settings UI element.
 *
 * @param onAutoGoalsChange Called with the new value when the auto goals switch changes.
 * @param onClearHistory Callback invoked when clear history is requested.
 * @param onManageBilling Called to open billing management, or null when unavailable.
 * @param onDismiss Callback invoked when the dialog or sheet is dismissed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FitnessCoachSettings(
    autoGoals: Boolean,
    onAutoGoalsChange: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onManageBilling: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Cream,
        modifier = Modifier.testTag("fitness_coach_settings_sheet"),
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = OliveSpace.lg)
                .padding(bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.fitness_coach_settings),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
            }
            FitnessFoodCard {
                OliveRow(
                    title = stringResource(R.string.fitness_coach_auto_goals),
                    modifier = Modifier.toggleable(autoGoals, role = Role.Switch, onValueChange = onAutoGoalsChange),
                    subtitle = stringResource(R.string.fitness_coach_auto_goals_detail),
                    trailing = { Switch(checked = autoGoals, onCheckedChange = null) },
                )
                if (onManageBilling != null) {
                    OliveRow(
                        title = stringResource(R.string.fitness_coach_manage),
                        icon = Icons.Outlined.Settings,
                        onClick = onManageBilling,
                    )
                }
                OliveRow(
                    title = stringResource(R.string.fitness_coach_clear_history),
                    modifier = Modifier.testTag("fitness_coach_clear_history"),
                    icon = Icons.Outlined.DeleteOutline,
                    destructive = true,
                    divider = false,
                    showChevron = false,
                    onClick = onClearHistory,
                )
            }
            Text(
                stringResource(R.string.fitness_coach_privacy),
                modifier = Modifier.padding(horizontal = OliveSpace.lg),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * Composes the fitness coach locked UI element.
 *
 * @param message Message shown in the locked state.
 * @param actions Optional buttons shown below the message.
 */
@Composable
private fun FitnessCoachLocked(message: String, actions: @Composable ColumnScope.() -> Unit = {}) {
    OutlinedCard(
        Modifier.fillMaxWidth().testTag("fitness_coach_locked"),
        shape = FitnessCardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = ElevatedPaper),
        elevation = FitnessCardElevation,
        border = FitnessCardBorder,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(Icons.Outlined.Lock, OliveTileColor.Leaf, 48.dp, filled = false)
            Text(
                stringResource(R.string.fitness_coach_locked),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(message)
            actions()
        }
    }
}

private val coachGoalLabels = mapOf(
    "steps" to R.string.fitness_coach_goal_steps,
    "calories" to R.string.fitness_coach_goal_calories,
    "protein" to R.string.fitness_coach_goal_protein,
    "carbohydrates" to R.string.fitness_coach_goal_carbs,
    "fat" to R.string.fitness_coach_goal_fat,
    "waterMl" to R.string.fitness_coach_goal_water,
)
