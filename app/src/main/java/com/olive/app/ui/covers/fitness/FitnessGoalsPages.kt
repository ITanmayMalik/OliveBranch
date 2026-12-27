// Configures activity and nutrition goals directly or through a guided questionnaire.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.BakeryDining
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.LunchDining
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Terrain
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.oliveErrorShake
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.shared.rememberFieldErrorShakeTrigger
import kotlin.math.roundToInt

/** One goal row: its label, current text, change handler, icon, colour, step size and the values that can be saved. */
private class GoalSpec(
    val label: String,
    val value: String,
    val onChange: (String) -> Unit,
    val icon: ImageVector,
    val tone: FitTone,
    val step: Int,
    val range: IntRange,
)

/**
 * Goals page: a questionnaire entry card, then white cards for fitness and nutrition goals with
 * hairline-separated rows. Save is pinned at the bottom, above the keyboard.
 *
 * @param profile Profile whose goals and body metrics prefill the form.
 * @param enabled Whether the goal fields accept input.
 * @param onSave Receives the edited goals when the user saves them.
 * @param onOpenQuestionnaire Callback invoked to start or rerun the guided goal setup questionnaire.
 */
@Composable
internal fun FitnessGoalsPage(
    profile: FitnessProfile,
    enabled: Boolean,
    padding: PaddingValues,
    onSave: (FitnessProfile) -> Unit,
    onOpenQuestionnaire: () -> Unit = {},
) {
    val headingFocus = remember { FocusRequester() }
    var weight by remember(profile) { mutableStateOf(profile.weightKg.roundToInt().toString()) }
    var height by remember(profile) { mutableStateOf(profile.heightCm.roundToInt().toString()) }
    var steps by remember(profile) { mutableStateOf(profile.stepGoal.toString()) }
    var calories by remember(profile) { mutableStateOf(profile.calorieGoal.toString()) }
    var protein by remember(profile) { mutableStateOf(profile.proteinGoal.toString()) }
    var carbohydrates by remember(profile) { mutableStateOf(profile.carbohydrateGoal.toString()) }
    var fat by remember(profile) { mutableStateOf(profile.fatGoal.toString()) }
    var waterGoal by remember(profile) { mutableStateOf(profile.waterGoalMl.toString()) }
    // Move TalkBack to the first group heading after the submenu opens.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        headingFocus.requestFocusSafely()
    }
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val listState = rememberLazyListState()
    val fitnessGoals = listOf(
        GoalSpec(stringResource(R.string.weight_kg), weight, { weight = it }, Icons.Outlined.Balance, FitTone.Slate, 1, 30..300),
        GoalSpec(stringResource(R.string.height_cm), height, { height = it }, Icons.Outlined.Terrain, FitTone.Slate, 1, 100..230),
        GoalSpec(
            stringResource(R.string.daily_step_goal), steps, { steps = it },
            Icons.AutoMirrored.Outlined.DirectionsWalk, FitTone.Ember, 500, 500..100_000,
        ),
    )
    val nutritionGoals = listOf(
        GoalSpec(
            stringResource(R.string.calorie_goal), calories, { calories = it },
            Icons.Outlined.LocalFireDepartment, FitTone.Leaf, 50, 500..10_000,
        ),
        GoalSpec(
            stringResource(R.string.protein_goal), protein, { protein = it },
            Icons.Outlined.Restaurant, FitTone.Slate, 5, 10..1_000,
        ),
        GoalSpec(
            stringResource(R.string.carbohydrate_goal), carbohydrates, { carbohydrates = it },
            Icons.Outlined.BakeryDining, FitTone.Slate, 5, 10..2_000,
        ),
        GoalSpec(
            stringResource(R.string.fat_goal), fat, { fat = it },
            Icons.Outlined.LunchDining, FitTone.Slate, 5, 10..1_000,
        ),
        GoalSpec(
            stringResource(R.string.daily_water_goal_ml), waterGoal, { waterGoal = it },
            Icons.Outlined.LocalDrink, FitTone.Water, 250, 250..10_000,
        ),
    )
    Column(Modifier.fillMaxSize().padding(padding)) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().oliveScrollbar(listState),
            state = listState,
            contentPadding = PaddingValues(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            item { QuestionnaireEntryCard(enabled, onOpenQuestionnaire) }
            item {
                GoalGroupCard(R.string.fitness_questionnaire_fitness_section, headingFocus, fitnessGoals, enabled, large)
            }
            item {
                GoalGroupCard(R.string.fitness_questionnaire_nutrition_section, null, nutritionGoals, enabled, large)
            }
        }
        // Save is outside the list, so it never scrolls away and stays above the keyboard.
        Box(
            Modifier.fillMaxWidth().background(FitColors.page).imePadding()
                .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        ) {
            FitButton(
                onClick = {
                    onSave(
                        FitnessProfile(
                            weightKg = weight.toFloatOrNull() ?: profile.weightKg,
                            heightCm = height.toFloatOrNull() ?: profile.heightCm,
                            stepGoal = steps.toIntOrNull() ?: profile.stepGoal,
                            calorieGoal = calories.toIntOrNull() ?: profile.calorieGoal,
                            proteinGoal = protein.toIntOrNull() ?: profile.proteinGoal,
                            carbohydrateGoal = carbohydrates.toIntOrNull() ?: profile.carbohydrateGoal,
                            fatGoal = fat.toIntOrNull() ?: profile.fatGoal,
                            waterGoalMl = waterGoal.toIntOrNull() ?: profile.waterGoalMl,
                        ),
                    )
                },
                enabled = enabled,
                tone = FitTone.Leaf,
                modifier = Modifier.fillMaxWidth().testTag("save_fitness_goals"),
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

/**
 * Entry card that opens the guided questionnaire.
 *
 * @param enabled Whether the card accepts taps.
 * @param onOpen Opens the questionnaire.
 */
@Composable
private fun QuestionnaireEntryCard(enabled: Boolean, onOpen: () -> Unit) {
    FitCard(
        modifier = Modifier.fillMaxWidth().testTag("open_goal_questionnaire"),
        onClick = onOpen,
        enabled = enabled,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            FitIconBadge(Icons.Outlined.Flag, FitTone.Leaf, size = 44.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                Text(
                    stringResource(R.string.fitness_questionnaire_recalculate_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = FitColors.ink,
                )
                Text(
                    stringResource(R.string.fitness_questionnaire_recalculate_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = FitColors.subtle,
                )
            }
        }
    }
}

/**
 * A white card for one group of goals. Its rows are separated by hairlines.
 *
 * @param title Caption resource of the group.
 * @param focus Receives focus when the page opens, so TalkBack starts at the goals. Null for no focus.
 * @param goals Rows of the group.
 * @param enabled Whether the fields and buttons accept input.
 * @param large Whether large text is on, which stacks each row's buttons under its field.
 */
@Composable
private fun GoalGroupCard(
    title: Int,
    focus: FocusRequester?,
    goals: List<GoalSpec>,
    enabled: Boolean,
    large: Boolean,
) {
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.xs) {
        val headingModifier = if (focus != null) Modifier.focusRequester(focus).focusable() else Modifier
        Text(
            stringResource(title),
            headingModifier.semantics { heading() },
            color = FitColors.subtle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        goals.forEachIndexed { index, goal ->
            if (index > 0) HorizontalDivider(thickness = 1.dp, color = FitColors.hairline)
            GoalRow(goal, enabled, large)
        }
    }
}

/**
 * One goal row: a pale icon square, a compact rounded number field, and round minus and plus buttons.
 * At large text the buttons move under the field.
 *
 * @param goal The goal this row edits.
 * @param enabled Whether the row accepts input.
 * @param large Whether large text is on.
 */
@Composable
private fun GoalRow(goal: GoalSpec, enabled: Boolean, large: Boolean) {
    val minus: @Composable () -> Unit = {
        GoalStepButton(
            icon = Icons.Outlined.Remove,
            description = stringResource(R.string.fitheart_decrease, goal.label),
            tone = goal.tone,
            enabled = enabled,
            onClick = { goal.onChange(steppedGoal(goal.value, -goal.step, goal.range)) },
        )
    }
    val plus: @Composable () -> Unit = {
        GoalStepButton(
            icon = Icons.Outlined.Add,
            description = stringResource(R.string.fitheart_increase, goal.label),
            tone = goal.tone,
            enabled = enabled,
            onClick = { goal.onChange(steppedGoal(goal.value, goal.step, goal.range)) },
        )
    }
    if (large) {
        Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                FitIconBadge(goal.icon, goal.tone, size = 40.dp)
                GoalField(goal.value, goal.onChange, goal.label, enabled, modifier = Modifier.weight(1f), shape = FIELD_SHAPE)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                minus()
                Spacer(Modifier.width(FitSpace.sm))
                plus()
            }
        }
    } else {
        Row(
            Modifier.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
        ) {
            FitIconBadge(goal.icon, goal.tone, size = 40.dp)
            minus()
            GoalField(goal.value, goal.onChange, goal.label, enabled, modifier = Modifier.weight(1f), shape = FIELD_SHAPE)
            plus()
        }
    }
}

/** Corner shape of the compact number fields on the goals page. */
private val FIELD_SHAPE = RoundedCornerShape(16.dp)

/**
 * Round button that changes a goal by one step. Its touch target is 48dp.
 *
 * @param icon Plus or minus glyph.
 * @param description Spoken name of the action, including the goal.
 * @param tone Colour of the glyph.
 * @param enabled Whether the button accepts taps.
 * @param onClick Runs on each tap.
 */
@Composable
private fun GoalStepButton(
    icon: ImageVector,
    description: String,
    tone: FitTone,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(FitColors.cardAlt)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (enabled) tone.solid else FitColors.subtle)
    }
}

/** The goal after one step, kept inside the values that can be saved. */
private fun steppedGoal(value: String, delta: Int, range: IntRange): String =
    ((value.toIntOrNull() ?: 0) + delta).coerceIn(range).toString()

/**
 * Draws a numeric goal field for the fitness cover. Only digits are kept, up to six of them.
 *
 * @param onChange Receives the new text whenever the field value changes.
 * @param label Caption identifying the field.
 * @param enabled Whether the field accepts input.
 * @param isError Whether validation flagged this value as invalid.
 * @param supportingText Optional helper or error caption shown beneath the field.
 * @param modifier Compose modifier applied to the field.
 * @param shakeTrigger The counter whose change starts the field's error animation.
 * @param shape Corner shape of the field.
 */
@Composable
internal fun GoalField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    enabled: Boolean,
    isError: Boolean = false,
    supportingText: String? = null,
    shakeTrigger: Int = 0,
    modifier: Modifier = Modifier.fillMaxWidth(),
    shape: Shape = OutlinedTextFieldDefaults.shape,
) {
    val effectiveShake = rememberFieldErrorShakeTrigger(
        if (isError) (supportingText ?: label) else null,
        shakeTrigger,
    )
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(6)) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        enabled = enabled,
        isError = isError,
        supportingText = supportingText?.let { message -> { Text(message) } },
        colors = oliveTextFieldColors(),
        shape = shape,
        modifier = modifier.oliveErrorShake(effectiveShake),
    )
}
