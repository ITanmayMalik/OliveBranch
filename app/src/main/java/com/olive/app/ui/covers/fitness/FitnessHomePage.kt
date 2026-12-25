// Shows today's summary, step progress, and the goals shortcut.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveFilledTonalButton as FilledTonalButton
import com.olive.app.ui.shared.OliveFilledTonalIconButton as FilledTonalIconButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shows a quick summary of steps, calories, macros, and goals.
 *
 * @param snapshot Fitness snapshot with today's totals, goals and history.
 * @param onGoals Called when goals is triggered.
 * @param showGoalQuestionnairePrompt Whether to show the guided initial goal questionnaire card.
 * @param onStartQuestionnaire Callback invoked to open the initial goal setup questionnaire.
 * @param onDismissQuestionnaire Callback invoked when the user dismisses the setup prompt.
 */
@Composable
internal fun FitnessHomePage(
    snapshot: FitnessSnapshot,
    onGoals: () -> Unit,
    showGoalQuestionnairePrompt: Boolean = false,
    onStartQuestionnaire: () -> Unit = {},
    onDismissQuestionnaire: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
) {
    val waterLabel = stringResource(R.string.nutrition_water)
    val waterAmount = "${snapshot.waterTodayMl} / " +
        stringResource(R.string.fitness_diary_volume, snapshot.profile.waterGoalMl)
    val summaryDescription = buildString {
        append(stringResource(R.string.today_summary))
        append(". ${snapshot.stepsToday} ${stringResource(R.string.steps_today)}. ")
        append("${snapshot.nutrition.calories.displayAmount()} ${stringResource(R.string.calories)}. ")
        append("${snapshot.nutrition.proteinGrams.displayAmount()} ${stringResource(R.string.protein)}. ")
        append("$waterLabel, $waterAmount.")
    }
    LazyColumn(
        Modifier.fillMaxSize().oliveScrollbar(listState).testTag("fitness_home"),
        state = listState,
        contentPadding = PaddingValues(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        item {
            Text(
                stringResource(R.string.fitness_home_message),
                color = FitnessSubtle,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (showGoalQuestionnairePrompt) {
            item {
                FitnessGoalSetupCard(
                    onStartQuestionnaire = onStartQuestionnaire,
                    onManualGoals = onGoals,
                    onDismiss = onDismissQuestionnaire,
                )
            }
        }
        item {
            StepSummaryCard(snapshot)
        }
        item {
            Card(
                Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = summaryDescription },
                shape = FitnessCardShape,
                colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = Ink),
                border = FitnessCardBorder,
                elevation = FitnessCardElevation,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(OliveSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Text(
                        stringResource(R.string.today_summary),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                    )
                    SummaryMetric(
                        snapshot.nutrition.calories.displayAmount(),
                        stringResource(R.string.calories),
                        Icons.Outlined.LocalFireDepartment,
                        OliveTileColor.Honey,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                    SummaryMetric(
                        "${snapshot.nutrition.proteinGrams.displayAmount()} g",
                        stringResource(R.string.protein),
                        Icons.Outlined.Restaurant,
                        OliveTileColor.Sky,
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                    SummaryMetric(
                        waterAmount,
                        stringResource(R.string.nutrition_water),
                        Icons.Outlined.WaterDrop,
                        OliveTileColor.Teal,
                    )
                }
            }
        }
        if (!showGoalQuestionnairePrompt) {
            item {
                Card(
                    shape = FitnessCardShape,
                    colors = CardDefaults.cardColors(
                        containerColor = ElevatedPaper,
                        contentColor = FitnessText,
                    ),
                    border = FitnessCardBorder,
                    elevation = FitnessCardElevation,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onGoals,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(OliveSpace.lg),
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OliveIconBadge(Icons.Outlined.Flag, OliveTileColor.Leaf, 44.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(R.string.goals), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.edit_fitness_goals), style = MaterialTheme.typography.bodySmall, color = FitnessSubtle)
                        }
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Muted)
                    }
                }
            }
        }
    }
}

/**
 * Renders the dismissible onboarding card inviting the user to configure fitness goals.
 *
 * @param onStartQuestionnaire Runs when the user begins the guided fitness goal setup.
 * @param onManualGoals Runs when the user chooses to enter fitness goals manually.
 * @param onDismiss Runs when the user dismisses the prompt card.
 */
@Composable
private fun FitnessGoalSetupCard(
    onStartQuestionnaire: () -> Unit,
    onManualGoals: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        shape = FitnessCardShape,
        colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = FitnessText),
        border = FitnessCardBorder,
        elevation = FitnessCardElevation,
        modifier = Modifier.fillMaxWidth().testTag("fitness_goal_setup_card"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OliveIconBadge(Icons.Outlined.AutoAwesome, OliveTileColor.Plum, 44.dp)
                Text(
                    stringResource(R.string.fitness_questionnaire_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp).testTag("fitness_dismiss_questionnaire"),
                ) {
                    Icon(Icons.Outlined.Close, stringResource(R.string.fitness_questionnaire_dismiss))
                }
            }
            Text(
                stringResource(R.string.fitness_questionnaire_card_description),
                style = MaterialTheme.typography.bodySmall,
                color = FitnessSubtle,
            )
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onStartQuestionnaire,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("fitness_start_questionnaire"),
            ) {
                Text(stringResource(R.string.fitness_questionnaire_start))
            }
            TextButton(
                onClick = onManualGoals,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("fitness_edit_goals_manual"),
            ) {
                Text(stringResource(R.string.edit_fitness_goals))
            }
        }
    }
}
/**
 * Draws one large summary value on the fitness home page.
 *
 * @param label Caption shown beneath the summary value.
 */
@Composable
private fun SummaryMetric(
    value: String,
    label: String,
    icon: ImageVector,
    tint: Color = OliveTileColor.Leaf,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OliveIconBadge(icon, tint, 44.dp)
        Text(label, color = Ink, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            value,
            color = Ink,
            style = MaterialTheme.typography.titleMedium.tabularDigits,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.widthIn(max = 160.dp),
        )
    }
}

/**
 * Daily step overview combining today's real step ring, goal progress,
 * distance, and active walking calories in one scannable card.
 *
 * @param snapshot Fitness snapshot shown in the step summary card.
 */
@Composable
private fun StepSummaryCard(snapshot: FitnessSnapshot) {
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val progress = (snapshot.stepsToday.toFloat() / snapshot.profile.stepGoal.coerceAtLeast(1)).coerceIn(0f, 1f)
    val distance = FitnessMath.distanceKm(snapshot.stepsToday, snapshot.profile.heightCm).displayAmount()
    val activeCalories = FitnessMath.walkingCalories(snapshot.stepsToday, snapshot.profile).displayAmount()
    val description = buildString {
        append("${stringResource(R.string.steps_today)}, ${snapshot.stepsToday}. ")
        append("${stringResource(R.string.daily_step_goal)}, ${snapshot.profile.stepGoal}. ")
        append("${stringResource(R.string.distance)}, $distance km. ")
        append("${stringResource(R.string.active_calories)}, $activeCalories kcal.")
    }
    val ringColor = MaterialTheme.colorScheme.primary
    val trackColor = OliveProgressTrack
    Card(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = description },
        shape = FitnessCardShape,
        colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = Ink),
        border = FitnessCardBorder,
        elevation = FitnessCardElevation,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            val ring: @Composable () -> Unit = {
                Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val strokeWidth = 11.dp.toPx()
                        val inset = strokeWidth / 2f
                        val ringSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                        drawCircle(color = trackColor, radius = ringSize.minDimension / 2f, style = Stroke(width = strokeWidth))
                        drawArc(
                            color = ringColor,
                            startAngle = -90f,
                            sweepAngle = 360f * progress,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = ringSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.AutoMirrored.Outlined.DirectionsWalk,
                            null,
                            Modifier.size(28.dp),
                            tint = ringColor,
                        )
                        Text(
                            "${(progress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge.tabularDigits,
                            fontWeight = FontWeight.Bold,
                            color = Ink,
                        )
                    }
                }
            }
            val count: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(R.string.steps_today),
                        style = MaterialTheme.typography.labelLarge,
                        color = FitnessSubtle,
                    )
                    Text(
                        snapshot.stepsToday.toString(),
                        style = MaterialTheme.typography.displaySmall.tabularDigits,
                        fontWeight = FontWeight.Bold,
                        color = Ink,
                    )
                    Text(
                        "${stringResource(R.string.daily_step_goal)}: ${snapshot.profile.stepGoal}",
                        style = MaterialTheme.typography.bodySmall.tabularDigits,
                        color = FitnessSubtle,
                    )
                }
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                    ring()
                    count(Modifier.fillMaxWidth())
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ring()
                    count(Modifier.weight(1f))
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
            val distanceStat: @Composable (Modifier) -> Unit = { modifier ->
                CompactStepStat(
                    value = "$distance km",
                    label = stringResource(R.string.distance),
                    icon = Icons.Outlined.Route,
                    tint = OliveTileColor.Sky,
                    modifier = modifier,
                )
            }
            val calorieStat: @Composable (Modifier) -> Unit = { modifier ->
                CompactStepStat(
                    value = "$activeCalories kcal",
                    label = stringResource(R.string.active_calories),
                    icon = Icons.Outlined.LocalFireDepartment,
                    tint = OliveTileColor.Honey,
                    modifier = modifier,
                )
            }
            if (stacked) {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    distanceStat(Modifier.fillMaxWidth())
                    calorieStat(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    distanceStat(Modifier.weight(1f))
                    calorieStat(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun CompactStepStat(
    value: String,
    label: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = OliveTrack.copy(alpha = 0.55f),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveIconBadge(icon, tint, 36.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleSmall.tabularDigits,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = FitnessSubtle,
                )
            }
        }
    }
}

internal val TextStyle.tabularDigits: TextStyle
    get() = copy(fontFeatureSettings = "tnum")

internal val TextStyle.balancedHeadline: TextStyle
    get() = copy(lineBreak = LineBreak.Heading)

/** One card look for every fitness tab. */
internal val FitnessCardShape = RoundedCornerShape(20.dp)

internal val FitnessCardBorder: BorderStroke
    @Composable get() = BorderStroke(1.dp, OliveHairline)

internal val FitnessCardElevation: CardElevation
    @Composable get() = CardDefaults.cardElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp)

/**
 * Shows daily water intake and opens the water logging controls.
 *
 * @param totalMl Water logged today in milliliters.
 * @param goalMl Daily water goal in milliliters.
 * @param enabled Whether the water controls accept input.
 * @param onAdd Receives the saved intake adjustment and daily goal in milliliters.
 */
@Composable
internal fun WaterTracker(totalMl: Int, goalMl: Int, enabled: Boolean, onAdd: (Int, Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val fraction = (totalMl.toFloat() / goalMl.coerceAtLeast(1)).coerceIn(0f, 1f)
    val description = stringResource(R.string.nutrition_water_progress, totalMl, goalMl)
    TextButton(
        onClick = { open = true },
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 6.dp),
        modifier = Modifier.semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        },
    ) {
        WaterGlass(fraction, Modifier.size(42.dp, 56.dp))
        Column(Modifier.padding(start = 4.dp).clearAndSetSemantics { }) {
            Text(stringResource(R.string.nutrition_water), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.fitness_diary_volume, totalMl), style = MaterialTheme.typography.bodySmall.tabularDigits)
        }
    }
    if (open) WaterLogDialog(totalMl, goalMl, enabled, onDismiss = { open = false }) { amount, goal ->
        onAdd(amount, goal)
        open = false
    }
}

/**
 * Displays the water log dialog overlay.
 *
 * @param enabled Whether the water dialog accepts input.
 * @param onDismiss Runs when the water dialog is closed.
 * @param onSave Runs when the user saves the water entry.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun WaterLogDialog(
    totalMl: Int,
    goalMl: Int,
    enabled: Boolean,
    onDismiss: () -> Unit,
    onSave: (Int, Int) -> Unit,
) {
    var adjustment by rememberSaveable { mutableIntStateOf(0) }
    var customVisible by rememberSaveable { mutableStateOf(false) }
    var customAmount by rememberSaveable { mutableStateOf("") }
    var goal by rememberSaveable { mutableStateOf(goalMl.toString()) }
    val updatedGoal = goal.toIntOrNull()
    val total = (totalMl.toLong() + adjustment).coerceAtLeast(0)
    /**
     * Changes the pending water adjustment within the allowed range and prevents a negative daily total.
     */
    fun adjust(amount: Int) {
        adjustment = (adjustment + amount).coerceIn(-minOf(totalMl, 10_000), 10_000)
    }
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        modifier = Modifier.testTag("fitness_water_sheet"),
    ) {
        Column(Modifier.fillMaxHeight(.86f).imePadding().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
                Text(stringResource(R.string.nutrition_add_water), style = MaterialTheme.typography.titleLarge.balancedHeadline)
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Card(
                    shape = FitnessCardShape,
                    colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = Ink),
                    border = FitnessCardBorder,
                    elevation = FitnessCardElevation,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(stringResource(R.string.fitness_diary_water_total), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.fitness_diary_volume, total), style = MaterialTheme.typography.headlineMedium.tabularDigits)
                        WaterGlass(total.toFloat() / (updatedGoal?.coerceAtLeast(1) ?: goalMl), Modifier.size(60.dp, 80.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalIconButton(onClick = { adjust(-250) }, enabled = enabled && total > 0 && adjustment > -10_000) {
                        Icon(Icons.Outlined.Remove, stringResource(R.string.nutrition_water_minus))
                    }
                    listOf(250, 500, 1000).forEach { amount ->
                        val actionLabel = stringResource(R.string.fitness_diary_add_volume, amount)
                        FilledTonalButton(
                            modifier = Modifier.weight(1f).semantics {
                                contentDescription = actionLabel
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                            onClick = { adjust(amount) },
                            enabled = enabled && adjustment <= 10_000 - amount,
                        ) {
                            Text(stringResource(R.string.fitness_diary_volume, amount), Modifier.clearAndSetSemantics { })
                        }
                    }
                }
                OutlinedButton(onClick = { customVisible = !customVisible }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.fitness_diary_custom_water))
                }
                if (customVisible) {
                    val amount = customAmount.toIntOrNull()
                    OutlinedTextField(
                        customAmount, { customAmount = it.filter(Char::isDigit).take(5) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.nutrition_water_amount)) },
                        suffix = { Text(stringResource(R.string.nutrition_volume_unit)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = oliveTextFieldColors(),
                        trailingIcon = {
                            IconButton(
                                onClick = { amount?.let { adjust(it); customAmount = ""; customVisible = false } },
                                enabled = enabled && amount != null && amount in 1..minOf(10_000, 10_000 - adjustment),
                            ) { Icon(Icons.Outlined.Add, stringResource(R.string.nutrition_add_water)) }
                        },
                    )
                }
                OutlinedTextField(
                    goal, { goal = it.filter(Char::isDigit).take(5) },
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.nutrition_water_goal)) },
                    suffix = { Text(stringResource(R.string.nutrition_volume_unit)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = updatedGoal == null || updatedGoal !in 250..10_000,
                    colors = oliveTextFieldColors(),
                )
            }
            Button(
                onClick = { updatedGoal?.let { onSave(adjustment, it) } },
                enabled = enabled && adjustment != 0 && updatedGoal != null && updatedGoal in 250..10_000,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

/**
 * Draws an animated glass that fills as the user approaches the water goal.
 *
 * @param modifier Modifier applied to the animated glass container.
 */
@Composable
private fun WaterGlass(fraction: Float, modifier: Modifier) {
    val target = (fraction).coerceIn(0f, 1f)
    val fill by animateFloatAsState(target, animationSpec = tween(1000), label = "water_fill")
    val water = oliveReadableTint(OliveTileColor.Teal, ElevatedPaper)
    val glassFill = OliveTrack
    val ripples = rememberInfiniteTransition(label = "water_ripples")
    val phase by ripples.animateFloat(0f, (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing)), label = "water_wave_phase")
    Canvas(modifier) {
        val glass = Path().apply {
            moveTo(size.width * .12f, size.height * .08f); lineTo(size.width * .88f, size.height * .08f)
            lineTo(size.width * .76f, size.height * .92f); lineTo(size.width * .24f, size.height * .92f); close()
        }
        drawPath(glass, glassFill)
        clipPath(glass) {
            if (fill > 0f) {
                val level = size.height * (.92f - .84f * fill)
                val amplitude = minOf(1.8.dp.toPx(), size.height * .84f * fill / 3f)
                /**
                 * Computes wave.
                 */
                fun wave(offset: Float): Path = Path().apply {
                    moveTo(0f, size.height)
                    for (step in 0..32) {
                        val x = size.width * step / 32f
                        val y = level + sin(x / size.width * 2f * PI.toFloat() + phase + offset) * amplitude
                        lineTo(x, y)
                    }
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(wave(PI.toFloat()), water.copy(alpha = .35f))
                drawPath(wave(0f), water.copy(alpha = .85f))
            }
            drawLine(Color.White.copy(alpha = .8f), Offset(size.width * .24f, size.height * .2f),
                Offset(size.width * .29f, size.height * .62f), strokeWidth = 1.5.dp.toPx())
        }
        drawPath(glass, water, style = Stroke(2.dp.toPx()))
    }
}
