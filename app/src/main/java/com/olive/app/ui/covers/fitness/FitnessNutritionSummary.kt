// The food diary's summary in the Rings look: calorie donut by meal, macro bars, water and other nutrients.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The calorie card: a donut split by meal with the eaten calories in its middle, and the calories left
 * beside it. A colour key for the meals sits underneath.
 *
 * @param snapshot Fitness snapshot supplying the calorie totals and each meal's foods.
 */
@Composable
internal fun CaloriesHero(snapshot: FitnessSnapshot) {
    val totals = snapshot.nutrition
    val profile = snapshot.profile
    val caloriesLabel = stringResource(R.string.calories)
    val eaten = totals.calories
    val remaining = (profile.calorieGoal - eaten).coerceAtLeast(0f)
    val remainingText = remaining.displayAmount()
    val summary = "$caloriesLabel, ${eaten.displayAmount()} / ${profile.calorieGoal} kcal, " +
        stringResource(R.string.fitness_diary_remaining, remainingText)
    // Each meal takes its share of the goal. Past the goal, the ring is full and the shares are scaled to fit it.
    val denominator = maxOf(profile.calorieGoal.toFloat(), eaten, 1f)
    val segments = ArrayList<Pair<Float, Color>>()
    for (meal in MealType.entries) {
        val kcal = snapshot.foodsToday.filter { it.meal == meal }.sumOf { (it.food.calories * it.servings).toDouble() }.toFloat()
        segments += (kcal / denominator) to meal.tone.vivid
    }
    val track = FitColors.track
    FitCard(padding = FitSpace.lg, spacing = FitSpace.lg) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.lg, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(FitSpace.lg)) {
            CalorieRing(segments, track, summary, Modifier.size(150.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        eaten.displayAmount(),
                        style = MaterialTheme.typography.titleLarge.tabularDigits,
                        fontWeight = FontWeight.ExtraBold,
                        color = FitColors.ink,
                        maxLines = 1,
                    )
                    Text(stringResource(R.string.fitfood_eaten), style = MaterialTheme.typography.labelMedium, color = FitColors.subtle)
                }
            }
            Column(Modifier.weight(1f).widthIn(min = 160.dp)) {
                Text(
                    stringResource(R.string.fitfood_calories_left),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = FitColors.subtle,
                )
                Text(
                    remainingText,
                    style = MaterialTheme.typography.headlineLarge.tabularDigits,
                    fontWeight = FontWeight.ExtraBold,
                    color = FitTone.Leaf.solid,
                    maxLines = 1,
                )
                Text(
                    stringResource(R.string.fitfood_of_goal, profile.calorieGoal),
                    style = MaterialTheme.typography.bodyMedium,
                    color = FitColors.subtle,
                )
            }
        }
        MealKey()
        MacroBars(snapshot)
    }
}

/** The colour of each meal in the donut, two to a row, with its name. */
@Composable
private fun MealKey() {
    MealType.entries.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
            pair.forEach { meal ->
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
                ) {
                    Spacer(Modifier.size(12.dp).background(meal.tone.vivid, CircleShape))
                    Text(meal.localizedName(), style = MaterialTheme.typography.bodyMedium, color = FitColors.ink)
                }
            }
        }
    }
}

/**
 * One thick donut split into arcs, one per segment, on a track. The first segment starts at the top.
 * The arcs are the only part described as the summary; the text placed in the middle stays readable on its own.
 *
 * @param segments Share of the ring for each arc, with its colour. The shares add up to at most one.
 * @param track Colour of the part of the ring nothing has filled.
 * @param description What the ring says for screen readers.
 * @param content Placed in the middle of the ring.
 */
@Composable
private fun CalorieRing(
    segments: List<Pair<Float, Color>>,
    track: Color,
    description: String,
    modifier: Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val reveal = rememberFitProgress(1f)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { contentDescription = description }) {
            val stroke = 16.dp.toPx()
            val inset = stroke / 2f
            val arc = Size(size.width - inset * 2f, size.height - inset * 2f)
            val corner = Offset(inset, inset)
            drawArc(track, 0f, 360f, false, corner, arc, style = Stroke(stroke))
            var start = -90f
            segments.forEach { (share, color) ->
                val sweep = 360f * share * reveal.value
                if (sweep > 0f) drawArc(color, start, sweep, false, corner, arc, style = Stroke(stroke))
                start += sweep
            }
        }
        content()
    }
}

/** Protein, carbohydrate and fat, each as a bar against its daily goal. */
@Composable
private fun MacroBars(snapshot: FitnessSnapshot) {
    val totals = snapshot.nutrition
    val profile = snapshot.profile
    Column(verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
        NutritionProgress(stringResource(R.string.protein), totals.proteinGrams, profile.proteinGoal, FitTone.Leaf)
        NutritionProgress(stringResource(R.string.carbohydrates), totals.carbohydrateGrams, profile.carbohydrateGoal, FitTone.Water)
        NutritionProgress(stringResource(R.string.fat), totals.fatGrams, profile.fatGoal, FitTone.Ember)
    }
}

/**
 * Today's water: the total against the goal, which opens the custom amounts, and two quick buttons.
 *
 * @param enabled Whether the buttons accept input.
 * @param onAddWater Receives the amount in millilitres and the daily goal.
 */
@Composable
internal fun WaterCard(snapshot: FitnessSnapshot, enabled: Boolean, onAddWater: (Int, Int) -> Unit) {
    val goal = snapshot.profile.waterGoalMl
    val quick: @Composable (Modifier) -> Unit = { modifier ->
        listOf(250, 500).forEach { amount ->
            FitButton(
                onClick = { onAddWater(amount, goal) }, enabled = enabled, tone = FitTone.Water, modifier = modifier,
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) { Text("+$amount", fontWeight = FontWeight.Bold) }
        }
    }
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    FitCard(padding = FitSpace.md) {
        if (large) {
            WaterTracker(snapshot.waterTodayMl, goal, enabled, onAddWater)
            Row(horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) { quick(Modifier.weight(1f)) }
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Box(Modifier.weight(1f)) { WaterTracker(snapshot.waterTodayMl, goal, enabled, onAddWater) }
            quick(Modifier)
        }
    }
}

/**
 * Shows the expandable breakdown of additional nutrients.
 *
 * @param totals Nutrient totals for today.
 */
@Composable
internal fun OtherNutrients(totals: NutritionTotals) {
    var nutrientsExpanded by rememberSaveable { mutableStateOf(false) }
    FitCard(padding = FitSpace.sm) {
        TextButton(onClick = { nutrientsExpanded = !nutrientsExpanded }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.nutrition_other_nutrients), modifier = Modifier.weight(1f), color = FitColors.ink)
            Icon(if (nutrientsExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
        }
        if (nutrientsExpanded) {
            HorizontalDivider(thickness = 0.5.dp, color = FitColors.hairline)
            NutritionAmountRow(stringResource(R.string.saturated_fat), totals.saturatedFatGrams, "g")
            NutritionAmountRow(stringResource(R.string.trans_fat), totals.transFatGrams, "g")
            NutritionAmountRow(stringResource(R.string.fiber), totals.fiberGrams, "g")
            NutritionAmountRow(stringResource(R.string.sugar), totals.sugarGrams, "g")
            NutritionAmountRow(stringResource(R.string.sodium), totals.sodiumMilligrams, "mg")
            NutritionAmountRow(stringResource(R.string.cholesterol), totals.cholesterolMilligrams, "mg")
            NutritionAmountRow(stringResource(R.string.potassium), totals.potassiumMilligrams, "mg")
        }
    }
}

/**
 * One nutrient name with its amount, read out as one phrase.
 *
 * @param label Name of the nutrient.
 */
@Composable
private fun NutritionAmountRow(label: String, value: Float, unit: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = FitSpace.xs).clearAndSetSemantics {
            contentDescription = "$label, ${value.displayAmount()} $unit"
        },
        horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
    ) {
        Text(label, Modifier.weight(1f), color = FitColors.subtle, style = MaterialTheme.typography.bodyMedium)
        Text("${value.displayAmount()} $unit", color = FitColors.ink, style = MaterialTheme.typography.bodyMedium.tabularDigits)
    }
}

/**
 * Progress toward one macro goal: its name, the amount against the goal, and a bar.
 *
 * @param label Caption naming the goal being tracked.
 * @param tone Colour of the bar.
 */
@Composable
private fun NutritionProgress(label: String, value: Float, goal: Int, tone: FitTone) {
    val progress = (value / goal.coerceAtLeast(1)).coerceIn(0f, 1f)
    Column(
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "$label, ${value.displayAmount()} / $goal g"
        },
        verticalArrangement = Arrangement.spacedBy(FitSpace.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = FitColors.ink)
            Text(
                stringResource(R.string.fitfood_of, value.displayAmount(), "$goal g"),
                style = MaterialTheme.typography.titleSmall.tabularDigits,
                color = FitColors.subtle,
            )
        }
        FitProgressBar(progress, tone = tone, thickness = 10.dp)
    }
}
