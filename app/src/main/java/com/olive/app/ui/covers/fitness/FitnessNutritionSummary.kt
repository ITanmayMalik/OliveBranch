// Shows the calorie, macro and other nutrient totals for today.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.OliveTextButton as TextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*

/**
 * Renders the daily nutrition card composable.
 *
 * @param snapshot Fitness snapshot supplying the nutrition totals.
 */
@Composable
internal fun DailyNutritionCard(snapshot: FitnessSnapshot) {
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        CaloriesOverview(snapshot)
        MacroOverview(snapshot)
    }
}

/**
 * Shows calories logged and progress toward the daily calorie goal.
 *
 * @param snapshot Fitness snapshot supplying the calorie totals.
 */
@Composable
private fun CaloriesOverview(snapshot: FitnessSnapshot) {
    val totals = snapshot.nutrition
    val profile = snapshot.profile
    val caloriesLabel = stringResource(R.string.calories)
    val remaining = (profile.calorieGoal - totals.calories).coerceAtLeast(0f)
    val remainingLabel = stringResource(R.string.fitness_diary_remaining, remaining.displayAmount())
    FitnessFoodCard {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Column(
                Modifier.fillMaxWidth().clearAndSetSemantics {
                    contentDescription = "$caloriesLabel, " +
                        "${totals.calories.displayAmount()} / ${profile.calorieGoal} kcal, $remainingLabel"
                },
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            ) {
                Text(
                    remainingLabel,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.headlineLarge.tabularDigits.balancedHeadline,
                    fontWeight = FontWeight.Bold,
                )
                Text(caloriesLabel, style = MaterialTheme.typography.labelLarge, color = FitnessSubtle)
                Text(totals.calories.displayAmount(), style = MaterialTheme.typography.titleLarge.tabularDigits, fontWeight = FontWeight.Bold)
                Text(
                    stringResource(R.string.calorie_goal) + " · " +
                        stringResource(R.string.fitness_diary_energy, profile.calorieGoal.toString()),
                    style = MaterialTheme.typography.bodySmall.tabularDigits,
                    color = FitnessSubtle,
                )
            }
            val calorieProgress = (totals.calories / profile.calorieGoal.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            LinearProgressIndicator(
                progress = { calorieProgress },
                modifier = Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)
                    .clearAndSetSemantics { },
                trackColor = OliveProgressTrack,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

/**
 * Shows carbohydrates, fat, and protein against their daily goals.
 *
 * @param snapshot Fitness snapshot supplying the macro totals.
 */
@Composable
private fun MacroOverview(snapshot: FitnessSnapshot) {
    val totals = snapshot.nutrition
    val profile = snapshot.profile
    FitnessFoodCard {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            NutritionProgress(stringResource(R.string.carbohydrates), totals.carbohydrateGrams,
                profile.carbohydrateGoal, CarbohydrateGold)
            NutritionProgress(stringResource(R.string.fat), totals.fatGrams, profile.fatGoal, FatPlum)
            NutritionProgress(stringResource(R.string.protein), totals.proteinGrams, profile.proteinGoal,
                ProteinGreen)
        }
    }
}

/**
 * Shows the expandable breakdown of additional nutrients.
 */
@Composable
internal fun OtherNutrients(totals: NutritionTotals) {
    var nutrientsExpanded by rememberSaveable { mutableStateOf(false) }
    FitnessFoodCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            TextButton(onClick = { nutrientsExpanded = !nutrientsExpanded }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.nutrition_other_nutrients), modifier = Modifier.weight(1f))
                Icon(if (nutrientsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            if (nutrientsExpanded) {
                HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                NutritionAmountRow(stringResource(R.string.saturated_fat), totals.saturatedFatGrams, "g")
                NutritionAmountRow(stringResource(R.string.trans_fat), totals.transFatGrams, "g")
                NutritionAmountRow(stringResource(R.string.fiber), totals.fiberGrams, "g")
                NutritionAmountRow(stringResource(R.string.sugar), totals.sugarGrams, "g")
                NutritionAmountRow(stringResource(R.string.sodium), totals.sodiumMilligrams, "mg")
                NutritionAmountRow(stringResource(R.string.cholesterol), totals.cholesterolMilligrams, "mg")
                NutritionAmountRow(stringResource(R.string.potassium), totals.potassiumMilligrams, "mg")
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

/**
 * Shows eaten, target, and remaining calories in one row.
 *
 * @param label Caption for the calorie figure shown in the row.
 */
@Composable
private fun NutritionAmountRow(label: String, value: Float, unit: String) {
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "$label, ${value.displayAmount()} $unit"
        },
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        Text(label, Modifier.weight(1f), color = FitnessSubtle, style = MaterialTheme.typography.bodyMedium)
        Text("${value.displayAmount()} $unit", style = MaterialTheme.typography.bodyMedium.tabularDigits)
    }
}
/**
 * Draws progress toward one calorie or macro goal.
 *
 * @param label Caption naming the goal being tracked.
 * @param modifier Modifier applied to the progress indicator.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NutritionProgress(label: String, value: Float, goal: Int, tint: Color) {
    val progress = (value / goal.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "$label, ${value.displayAmount()} / $goal g"
        },
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                Spacer(Modifier.size(12.dp).background(tint, CircleShape))
                Text(label, style = MaterialTheme.typography.titleSmall)
            }
            Text("${value.displayAmount()} / $goal g", style = MaterialTheme.typography.titleSmall.tabularDigits)
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).clearAndSetSemantics { },
            color = tint,
            trackColor = OliveProgressTrack,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}
