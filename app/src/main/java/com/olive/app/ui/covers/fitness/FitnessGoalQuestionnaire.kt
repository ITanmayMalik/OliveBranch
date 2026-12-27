// Guided questionnaire that works out daily fitness and nutrition goals, one question per screen.
package com.olive.app.ui.covers.fitness

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsBike
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Hiking
import androidx.compose.material.icons.outlined.LunchDining
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.oliveScrollbar
import kotlin.math.roundToInt

/**
 * Guides the user through a 4-step questionnaire to calculate personalized initial fitness and nutrition targets.
 *
 * @param initialInput Previously saved or default questionnaire values for initialization.
 * @param enabled Whether interactive controls on the page are enabled.
 * @param padding Outer scaffold or inset padding applied to this page.
 * @param onSaveGoals Callback invoked when the user confirms and saves the calculated goals.
 * @param onCustomizeGoals Callback invoked when the user saves the calculated goals and opens manual fine-tuning.
 * @param onCancel Callback invoked when the user exits the questionnaire without applying changes.
 */
@Composable
internal fun FitnessGoalQuestionnairePage(
    initialInput: FitnessGoalQuestionnaireInput,
    enabled: Boolean,
    padding: PaddingValues,
    onSaveGoals: (FitnessGoalQuestionnaireInput, FitnessProfile) -> Unit,
    onCustomizeGoals: (FitnessGoalQuestionnaireInput, FitnessProfile) -> Unit,
    onCancel: () -> Unit,
) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var bodyShake by rememberSaveable { mutableIntStateOf(0) }
    var primaryGoalName by rememberSaveable(initialInput) { mutableStateOf(initialInput.primaryGoal.name) }
    var activityLevelName by rememberSaveable(initialInput) { mutableStateOf(initialInput.activityLevel.name) }
    var nutritionStyleName by rememberSaveable(initialInput) { mutableStateOf(initialInput.nutritionStyle.name) }
    var metabolicBasisName by rememberSaveable(initialInput) { mutableStateOf(initialInput.metabolicBasis.name) }
    var ageText by rememberSaveable(initialInput) { mutableStateOf(initialInput.ageYears.toString()) }
    var heightText by rememberSaveable(initialInput) { mutableStateOf(initialInput.heightCm.roundToInt().toString()) }
    var weightText by rememberSaveable(initialInput) { mutableStateOf(initialInput.weightKg.roundToInt().toString()) }

    val primaryGoal = FitnessPrimaryGoal.valueOf(primaryGoalName)
    val activityLevel = FitnessActivityLevel.valueOf(activityLevelName)
    val nutritionStyle = FitnessNutritionStyle.valueOf(nutritionStyleName)
    val metabolicBasis = FitnessMetabolicBasis.valueOf(metabolicBasisName)
    val parsedAge = ageText.toIntOrNull()
    val parsedHeight = heightText.toFloatOrNull()
    val parsedWeight = weightText.toFloatOrNull()

    val currentInput = FitnessGoalQuestionnaireInput(
        primaryGoal = primaryGoal,
        activityLevel = activityLevel,
        nutritionStyle = nutritionStyle,
        ageYears = parsedAge ?: -1,
        heightCm = parsedHeight ?: Float.NaN,
        weightKg = parsedWeight ?: Float.NaN,
        metabolicBasis = metabolicBasis,
    )
    val bodyValid = FitnessGoalCalculator.isValid(currentInput)
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val stepProgress = stringResource(R.string.fitness_questionnaire_step_progress, step + 1, 4)

    val (stepTitle, stepSubtitle) = when (step) {
        0 -> stringResource(R.string.fitness_questionnaire_step_goal_title) to
            stringResource(R.string.fitness_questionnaire_step_goal_subtitle)
        1 -> stringResource(R.string.fitness_questionnaire_step_lifestyle_title) to
            stringResource(R.string.fitness_questionnaire_step_lifestyle_subtitle)
        2 -> stringResource(R.string.fitness_questionnaire_step_body_title) to
            stringResource(R.string.fitness_questionnaire_step_body_subtitle)
        else -> stringResource(R.string.fitness_questionnaire_step_review_title) to
            stringResource(R.string.fitness_questionnaire_step_review_subtitle)
    }

    Column(
        Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(FitSpace.lg),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stepProgress,
                    style = MaterialTheme.typography.labelLarge,
                    color = FitColors.ink,
                    fontWeight = FontWeight.SemiBold,
                )
                QuestionnaireSegments(step)
            }
            IconButton(
                onClick = onCancel,
                enabled = enabled,
                modifier = Modifier.testTag("questionnaire_close"),
            ) {
                Icon(Icons.Outlined.Close, stringResource(R.string.close))
            }
        }

        key(step) {
            val scrollState = rememberScrollState()
            val stepHeadingFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                focusManager.clearFocus(force = true)
                keyboard?.hide()
                scrollState.scrollTo(0)
                withFrameNanos { }
                stepHeadingFocus.requestFocusSafely()
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .fitPageEnter(step)
                    .oliveScrollbar(scrollState)
                    .verticalScroll(scrollState)
                    .semantics { paneTitle = "$stepProgress. $stepTitle" },
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    stepTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = FitColors.ink,
                    modifier = Modifier
                        .testTag("questionnaire_step_title")
                        .focusRequester(stepHeadingFocus)
                        .focusable()
                        .semantics { heading() },
                )
                Text(stepSubtitle, style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)

                when (step) {
                    0 -> Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
                        FitnessPrimaryGoal.entries.forEach { goal ->
                            val (titleRes, descRes) = primaryGoalStrings(goal)
                            val icon = primaryGoalIcon(goal)
                            QuestionnaireOptionCard(
                                title = stringResource(titleRes),
                                description = stringResource(descRes),
                                icon = icon,
                                selected = primaryGoal == goal,
                                enabled = enabled,
                                tag = "questionnaire_goal_${goal.name}",
                                onClick = { primaryGoalName = goal.name },
                            )
                        }
                    }

                    1 -> Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            stringResource(R.string.fitness_questionnaire_activity_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = FitColors.ink,
                        )
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
                            FitnessActivityLevel.entries.forEach { level ->
                                val (titleRes, descRes) = activityLevelStrings(level)
                                val icon = activityLevelIcon(level)
                                QuestionnaireOptionCard(
                                    title = stringResource(titleRes),
                                    description = stringResource(descRes),
                                    icon = icon,
                                        selected = activityLevel == level,
                                    enabled = enabled,
                                    tag = "questionnaire_activity_${level.name}",
                                    onClick = { activityLevelName = level.name },
                                )
                            }
                        }
                        HorizontalDivider(thickness = 0.5.dp, color = FitColors.hairline)
                        Text(
                            stringResource(R.string.fitness_questionnaire_nutrition_label),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = FitColors.ink,
                        )
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
                            FitnessNutritionStyle.entries.forEach { style ->
                                val (titleRes, descRes) = nutritionStyleStrings(style)
                                val icon = nutritionStyleIcon(style)
                                QuestionnaireOptionCard(
                                    title = stringResource(titleRes),
                                    description = stringResource(descRes),
                                    icon = icon,
                                        selected = nutritionStyle == style,
                                    enabled = enabled,
                                    tag = "questionnaire_nutrition_${style.name}",
                                    onClick = { nutritionStyleName = style.name },
                                )
                            }
                        }
                    }

                    2 -> BodyDetailsStep(
                        ageText = ageText,
                        onAgeChange = { ageText = it },
                        ageError = parsedAge == null || parsedAge !in FitnessGoalCalculator.MIN_AGE..FitnessGoalCalculator.MAX_AGE,
                        heightText = heightText,
                        onHeightChange = { heightText = it },
                        heightError = parsedHeight == null || !parsedHeight.isFinite() ||
                            parsedHeight !in FitnessGoalCalculator.MIN_HEIGHT_CM..FitnessGoalCalculator.MAX_HEIGHT_CM,
                        weightText = weightText,
                        onWeightChange = { weightText = it },
                        weightError = parsedWeight == null || !parsedWeight.isFinite() ||
                            parsedWeight !in FitnessGoalCalculator.MIN_WEIGHT_KG..FitnessGoalCalculator.MAX_WEIGHT_KG,
                        metabolicBasis = metabolicBasis,
                        onBasisSelect = { metabolicBasisName = it.name },
                        enabled = enabled,
                        shakeTrigger = bodyShake,
                    )

                    else -> RecommendationReviewStep(
                        recommendation = FitnessGoalCalculator.calculate(currentInput),
                    )
                }
            }
        }

        key(step) {
            if (step < 3) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                    FitTonalButton(
                        onClick = { if (step == 0) onCancel() else step-- },
                        enabled = enabled,
                        modifier = Modifier.weight(1f).testTag("questionnaire_back"),
                    ) { Text(stringResource(R.string.fitness_questionnaire_back)) }
                    FitButton(
                        onClick = {
                            if (step == 2 && !bodyValid) bodyShake += 1
                            else step++
                        },
                        enabled = enabled,
                        modifier = Modifier.weight(1f).testTag("questionnaire_next"),
                    ) { Text(stringResource(R.string.fitness_questionnaire_next)) }
                }
            } else {
                val recommendation = FitnessGoalCalculator.calculate(currentInput)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FitButton(
                        onClick = { onSaveGoals(currentInput, recommendation.profile) },
                        enabled = enabled,
                        modifier = Modifier.fillMaxWidth().testTag("questionnaire_save_goals"),
                    ) { Text(stringResource(R.string.fitness_questionnaire_save_goals)) }
                    val back: @Composable (Modifier) -> Unit = { modifier ->
                        FitTonalButton(
                            onClick = { step-- },
                            enabled = enabled,
                            modifier = modifier.testTag("questionnaire_back"),
                        ) { Text(stringResource(R.string.fitness_questionnaire_back)) }
                    }
                    val customize: @Composable (Modifier) -> Unit = { modifier ->
                        FitTonalButton(
                            onClick = { onCustomizeGoals(currentInput, recommendation.profile) },
                            enabled = enabled,
                            modifier = modifier.testTag("questionnaire_customize_goals"),
                        ) { Text(stringResource(R.string.fitness_questionnaire_customize_goals)) }
                    }
                    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
                        customize(Modifier.fillMaxWidth())
                        back(Modifier.fillMaxWidth())
                    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                        back(Modifier.weight(1f))
                        customize(Modifier.weight(2f))
                    }
                }
            }
        }
    }
}

/**
 * Four segments across the top: the segments up to the current step are filled. Decorative, the step text says it.
 *
 * @param step Index of the current step, from 0 to 3.
 */
@Composable
private fun QuestionnaireSegments(step: Int) {
    val filled = FitTone.Leaf.vivid
    val empty = FitColors.track
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
    ) {
        repeat(4) { index ->
            Box(
                Modifier.weight(1f).height(8.dp).clip(CircleShape)
                    .background(if (index <= step) filled else empty),
            )
        }
    }
}

/**
 * Renders the age, height, weight, and metabolic basis inputs step of the fitness goal wizard.
 *
 * @param ageText The age currently entered in the form.
 * @param onAgeChange Receives changes to the age text.
 * @param ageError The validation error for the age field, if any.
 * @param heightText The height currently entered in the form.
 * @param onHeightChange Receives changes to the height text.
 * @param heightError The validation error for the height field, if any.
 * @param weightText The weight currently entered in the form.
 * @param onWeightChange Receives changes to the weight text.
 * @param weightError The validation error for the weight field, if any.
 * @param metabolicBasis The selected equation basis for estimating energy needs.
 * @param onBasisSelect Receives the selected basis for the calorie estimate.
 * @param enabled Whether the body detail fields accept input.
 * @param shakeTrigger The counter whose change starts the field's error animation.
 */
@Composable
private fun BodyDetailsStep(
    ageText: String,
    onAgeChange: (String) -> Unit,
    ageError: Boolean,
    heightText: String,
    onHeightChange: (String) -> Unit,
    heightError: Boolean,
    weightText: String,
    onWeightChange: (String) -> Unit,
    weightError: Boolean,
    metabolicBasis: FitnessMetabolicBasis,
    onBasisSelect: (FitnessMetabolicBasis) -> Unit,
    enabled: Boolean,
    shakeTrigger: Int = 0,
) {
    GoalField(
        value = ageText,
        onChange = onAgeChange,
        label = stringResource(R.string.fitness_questionnaire_age),
        enabled = enabled,
        isError = ageError,
        supportingText = if (ageError) stringResource(R.string.fitness_questionnaire_age_error) else null,
        shakeTrigger = shakeTrigger,
        modifier = Modifier.fillMaxWidth().testTag("questionnaire_age"),
    )
    GoalField(
        value = heightText,
        onChange = onHeightChange,
        label = stringResource(R.string.height_cm),
        enabled = enabled,
        isError = heightError,
        supportingText = if (heightError) stringResource(R.string.fitness_questionnaire_height_error) else null,
        shakeTrigger = shakeTrigger,
        modifier = Modifier.fillMaxWidth().testTag("questionnaire_height"),
    )
    GoalField(
        value = weightText,
        onChange = onWeightChange,
        label = stringResource(R.string.weight_kg),
        enabled = enabled,
        isError = weightError,
        supportingText = if (weightError) stringResource(R.string.fitness_questionnaire_weight_error) else null,
        shakeTrigger = shakeTrigger,
        modifier = Modifier.fillMaxWidth().testTag("questionnaire_weight"),
    )
    Text(
        stringResource(R.string.fitness_questionnaire_formula_label),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = FitColors.ink,
    )
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.sm) {
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FitnessMetabolicBasis.entries.forEach { basis ->
                val labelRes = when (basis) {
                    FitnessMetabolicBasis.FEMALE -> R.string.fitness_questionnaire_formula_female
                    FitnessMetabolicBasis.MALE -> R.string.fitness_questionnaire_formula_male
                    FitnessMetabolicBasis.NEUTRAL -> R.string.fitness_questionnaire_formula_neutral
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).selectable(
                        selected = metabolicBasis == basis,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onBasisSelect(basis) },
                    ).heightIn(min = 48.dp).padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm)
                        .testTag("questionnaire_basis_${basis.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    androidx.compose.material3.RadioButton(selected = metabolicBasis == basis, onClick = null, enabled = enabled)
                    Text(stringResource(labelRes), style = MaterialTheme.typography.bodyLarge, color = FitColors.ink)
                }
            }
        }
    }
    Text(
        stringResource(R.string.fitness_questionnaire_privacy_note),
        style = MaterialTheme.typography.bodySmall,
        color = FitColors.subtle,
    )
}

/**
 * Shows the suggested goals before saving: three concentric rings for protein, carbohydrate and fat,
 * with their grams beside them, then the goal rows.
 *
 * @param recommendation The calorie and activity recommendation prepared for the user.
 */
@Composable
private fun RecommendationReviewStep(recommendation: FitnessGoalRecommendation) {
    val profile = recommendation.profile
    // Calories per gram: protein and carbohydrate 4, fat 9. Each ring shows that macro's share of the calories.
    val proteinKcal = profile.proteinGoal * 4f
    val carbKcal = profile.carbohydrateGoal * 4f
    val fatKcal = profile.fatGoal * 9f
    val totalKcal = proteinKcal + carbKcal + fatKcal
    val shares = if (totalKcal > 0f) {
        listOf(proteinKcal / totalKcal, carbKcal / totalKcal, fatKcal / totalKcal)
    } else listOf(0f, 0f, 0f)
    val ringColors = listOf(FitTone.Ember.vivid, FitTone.Leaf.vivid, FitTone.Water.vivid)
    val ringTracks = listOf(FitTone.Ember.ringTrack, FitTone.Leaf.ringTrack, FitTone.Water.ringTrack)
    val macroLabels = listOf(R.string.protein, R.string.carbohydrates, R.string.fat)
    val macroGrams = listOf(profile.proteinGoal, profile.carbohydrateGoal, profile.fatGoal)
    val gramUnit = stringResource(R.string.fitness_grams_unit)
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        Text(
            stringResource(R.string.fitheart_macro_split),
            Modifier.semantics { heading() },
            color = FitColors.subtle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitRings(
                progress = shares,
                colors = ringColors,
                tracks = ringTracks,
                modifier = Modifier.size(150.dp),
                stroke = 14.dp,
                gap = 4.dp,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FitNumber(profile.calorieGoal, style = MaterialTheme.typography.titleLarge, color = FitColors.ink)
                    Text(
                        stringResource(R.string.fitness_kilocalories_unit),
                        color = FitColors.subtle,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                macroLabels.forEachIndexed { index, label ->
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(ringColors[index]))
                            Text(stringResource(label), color = FitColors.subtle, style = MaterialTheme.typography.labelLarge)
                        }
                        Text(
                            "${macroGrams[index]} $gramUnit",
                            color = FitColors.ink,
                            style = MaterialTheme.typography.titleLarge.tabularDigits,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        Text(
                            stringResource(
                                R.string.fitheart_macro_percent,
                                (shares[index] * 100).roundToInt(),
                            ),
                            color = FitColors.subtle,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        Text(
            stringResource(R.string.fitness_questionnaire_fitness_section),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = FitColors.subtle,
        )
        ReviewMetricRow(
            label = stringResource(R.string.daily_step_goal),
            value = "${profile.stepGoal} ${stringResource(R.string.fitness_steps_unit)}",
        )
        HorizontalDivider(thickness = 1.dp, color = FitColors.hairline)
        ReviewMetricRow(
            label = stringResource(R.string.daily_water_goal_ml),
            value = stringResource(R.string.fitness_diary_volume, profile.waterGoalMl),
        )
    }
    FitCard(Modifier.fillMaxWidth(), padding = FitSpace.lg, spacing = FitSpace.md) {
        Text(
            stringResource(R.string.fitness_questionnaire_nutrition_section),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = FitColors.subtle,
        )
        ReviewMetricRow(
            label = stringResource(R.string.calorie_goal),
            value = "${profile.calorieGoal} ${stringResource(R.string.fitness_kilocalories_unit)}",
        )
        HorizontalDivider(thickness = 1.dp, color = FitColors.hairline)
        ReviewMetricRow(
            label = stringResource(R.string.protein),
            value = "${profile.proteinGoal} ${stringResource(R.string.fitness_grams_unit)}",
        )
        HorizontalDivider(thickness = 1.dp, color = FitColors.hairline)
        ReviewMetricRow(
            label = stringResource(R.string.carbohydrates),
            value = "${profile.carbohydrateGoal} ${stringResource(R.string.fitness_grams_unit)}",
        )
        HorizontalDivider(thickness = 1.dp, color = FitColors.hairline)
        ReviewMetricRow(
            label = stringResource(R.string.fat),
            value = "${profile.fatGoal} ${stringResource(R.string.fitness_grams_unit)}",
        )
    }
    Text(
        stringResource(R.string.fitness_questionnaire_maintenance_note, recommendation.estimatedMaintenanceCalories),
        style = MaterialTheme.typography.bodySmall,
        color = FitColors.subtle,
    )
    Text(
        stringResource(R.string.fitness_questionnaire_estimate_disclaimer),
        style = MaterialTheme.typography.bodySmall,
        color = FitColors.subtle,
    )
}

/**
 * Displays a single label-and-value row in the goal recommendation summary.
 *
 * @param label Caption shown on the left side of the row.
 * @param value The formatted result to display beside the metric label.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReviewMetricRow(label: String, value: String) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = FitColors.ink)
        Text(value, style = MaterialTheme.typography.titleMedium.tabularDigits, fontWeight = FontWeight.Bold, color = FitColors.ink)
    }
}

/**
 * A big white answer card. The selected card gets a 2dp green edge, and a solid green check.
 *
 * @param title Heading text of the option card.
 * @param description Supporting text displayed with the option.
 * @param icon Icon shown in the pale green square.
 * @param selected Whether this option is the current choice.
 * @param enabled Whether the option can be selected.
 * @param tag Test tag applied to the option card.
 * @param onClick Runs when the user selects the option card.
 */
@Composable
private fun QuestionnaireOptionCard(
    title: String,
    description: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .testTag(tag),
        shape = FitShape.card,
        color = FitColors.card,
        contentColor = FitColors.ink,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) FitTone.Leaf.fill else FitColors.hairline),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(FitSpace.lg),
            horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FitIconBadge(icon, FitTone.Leaf, size = 52.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = FitColors.ink)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)
            }
            if (selected) {
                Icon(Icons.Filled.CheckCircle, null, Modifier.size(28.dp), tint = FitTone.Leaf.fill)
            } else {
                Icon(Icons.Outlined.RadioButtonUnchecked, null, Modifier.size(28.dp), tint = FitColors.subtle)
            }
        }
    }
}

/**
 * Returns the icon for a primary fitness [goal] option.
 *
 * @param goal The option being drawn.
 */
private fun primaryGoalIcon(goal: FitnessPrimaryGoal): ImageVector = when (goal) {
    FitnessPrimaryGoal.LOSE_WEIGHT -> Icons.AutoMirrored.Outlined.TrendingDown
    FitnessPrimaryGoal.MAINTAIN -> Icons.Outlined.Balance
    FitnessPrimaryGoal.BUILD_MUSCLE -> Icons.AutoMirrored.Outlined.TrendingUp
    FitnessPrimaryGoal.IMPROVE_FITNESS -> Icons.AutoMirrored.Outlined.DirectionsRun
}

/**
 * Returns the icon for an activity [level] option.
 *
 * @param level The option being drawn.
 */
private fun activityLevelIcon(level: FitnessActivityLevel): ImageVector = when (level) {
    FitnessActivityLevel.SEDENTARY -> Icons.Outlined.Bedtime
    FitnessActivityLevel.LIGHTLY_ACTIVE -> Icons.AutoMirrored.Outlined.DirectionsWalk
    FitnessActivityLevel.MODERATELY_ACTIVE -> Icons.AutoMirrored.Outlined.DirectionsBike
    FitnessActivityLevel.VERY_ACTIVE -> Icons.Outlined.Hiking
}

/**
 * Returns the icon for a nutrition [style] option.
 *
 * @param style The option being drawn.
 */
private fun nutritionStyleIcon(style: FitnessNutritionStyle): ImageVector = when (style) {
    FitnessNutritionStyle.BALANCED -> Icons.Outlined.Spa
    FitnessNutritionStyle.HIGH_PROTEIN -> Icons.Outlined.Restaurant
    FitnessNutritionStyle.LOWER_CARB -> Icons.Outlined.LunchDining
}

/**
 * Returns the title and description string resources for a primary fitness [goal].
 *
 * @param goal The selected primary fitness goal.
 * @return Resource IDs for the goal title and description, in that order.
 */
private fun primaryGoalStrings(goal: FitnessPrimaryGoal): Pair<Int, Int> = when (goal) {
    FitnessPrimaryGoal.LOSE_WEIGHT ->
        R.string.fitness_questionnaire_goal_lose to R.string.fitness_questionnaire_goal_lose_desc
    FitnessPrimaryGoal.MAINTAIN ->
        R.string.fitness_questionnaire_goal_maintain to R.string.fitness_questionnaire_goal_maintain_desc
    FitnessPrimaryGoal.BUILD_MUSCLE ->
        R.string.fitness_questionnaire_goal_muscle to R.string.fitness_questionnaire_goal_muscle_desc
    FitnessPrimaryGoal.IMPROVE_FITNESS ->
        R.string.fitness_questionnaire_goal_fitness to R.string.fitness_questionnaire_goal_fitness_desc
}

/**
 * Returns the title and description string resources for an activity [level].
 *
 * @param level The selected activity level.
 * @return Resource IDs for the activity level title and description, in that order.
 */
private fun activityLevelStrings(level: FitnessActivityLevel): Pair<Int, Int> = when (level) {
    FitnessActivityLevel.SEDENTARY ->
        R.string.fitness_questionnaire_activity_sedentary to R.string.fitness_questionnaire_activity_sedentary_desc
    FitnessActivityLevel.LIGHTLY_ACTIVE ->
        R.string.fitness_questionnaire_activity_light to R.string.fitness_questionnaire_activity_light_desc
    FitnessActivityLevel.MODERATELY_ACTIVE ->
        R.string.fitness_questionnaire_activity_moderate to R.string.fitness_questionnaire_activity_moderate_desc
    FitnessActivityLevel.VERY_ACTIVE ->
        R.string.fitness_questionnaire_activity_very to R.string.fitness_questionnaire_activity_very_desc
}

/**
 * Returns the title and description string resources for a nutrition [style].
 *
 * @param style The selected nutrition style.
 * @return Resource IDs for the nutrition style title and description, in that order.
 */
private fun nutritionStyleStrings(style: FitnessNutritionStyle): Pair<Int, Int> = when (style) {
    FitnessNutritionStyle.BALANCED ->
        R.string.fitness_questionnaire_nutrition_balanced to R.string.fitness_questionnaire_nutrition_balanced_desc
    FitnessNutritionStyle.HIGH_PROTEIN ->
        R.string.fitness_questionnaire_nutrition_high_protein to R.string.fitness_questionnaire_nutrition_high_protein_desc
    FitnessNutritionStyle.LOWER_CARB ->
        R.string.fitness_questionnaire_nutrition_lower_carb to R.string.fitness_questionnaire_nutrition_lower_carb_desc
}
