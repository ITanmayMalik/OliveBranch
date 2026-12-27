// Add or edit one food's portion and meal: live calories in big figures, a serving stepper and the meal choice.
package com.olive.app.ui.covers.fitness

import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.oliveTextFieldColors
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width

/**
 * Adds a food to a meal, or edits a logged one. It is a full-height page: the header names the food,
 * the middle holds the total, the portion and the meal, and the main button stays above the keyboard.
 *
 * @param onDismiss Runs when the page is closed without saving.
 * @param onAdd Called with the food, its servings and the chosen meal.
 * @param editing Whether this edits a logged food, which changes the main button's words.
 * @param onEditFood Opens the detailed editor for this food. Null hides the edit button.
 * @param isSaved Whether this food is in the saved list.
 * @param onToggleSaved Saves or unsaves this food. Null hides the bookmark.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddFoodDialog(
    food: NutritionFood,
    onDismiss: () -> Unit,
    onAdd: (NutritionFood, Float, MealType) -> Unit,
    initialServings: Float = 1f,
    initialMeal: MealType = MealType.BREAKFAST,
    editing: Boolean = false,
    onEditFood: (() -> Unit)? = null,
    isSaved: Boolean = false,
    onToggleSaved: ((Boolean) -> Unit)? = null,
) {
    var servings by remember { mutableStateOf(initialServings.editableAmount()) }
    var choice by remember(food.id) { mutableStateOf(food) }
    var servingMenu by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    var customUnit by remember { mutableStateOf(servingUnits(food).firstOrNull() ?: "serving") }
    val portion = if (custom) customFoodPortion(food, servings, customUnit)
        else parseServingAmount(servings)?.let { FoodPortion(choice, it) }
    var meal by remember { mutableStateOf(initialMeal) }
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = FitColors.page, contentColor = FitColors.ink) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = FitSpace.sm, vertical = FitSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.close))
                    }
                    Column(Modifier.weight(1f).padding(horizontal = FitSpace.xs)) {
                        Text(
                            food.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = FitColors.ink,
                            maxLines = 2,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (food.brand.isNotBlank()) Text(food.brand, style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)
                    }
                    onToggleSaved?.let { toggle -> FoodBookmark(isSaved) { toggle(!isSaved) } }
                    onEditFood?.let { edit ->
                        IconButton(onClick = edit, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.Edit, stringResource(R.string.nutrition_edit_details))
                        }
                    }
                }
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = FitSpace.lg),
                    verticalArrangement = Arrangement.spacedBy(FitSpace.md),
                ) {
                    val eaten = portion?.servings ?: 0f
                    FitCard(padding = FitSpace.lg) {
                        Text(stringResource(R.string.fitfood_total), style = MaterialTheme.typography.labelLarge, color = FitColors.ink)
                        Text(
                            stringResource(R.string.fitness_diary_energy, ((portion?.food?.calories ?: 0f) * eaten).displayAmount()),
                            style = MaterialTheme.typography.headlineLarge.tabularDigits,
                            fontWeight = FontWeight.Bold,
                            color = FitColors.ink,
                            maxLines = 1,
                        )
                        Text(
                            stringResource(
                                R.string.fitness_portion_macros,
                                ((portion?.food?.proteinGrams ?: 0f) * eaten).displayAmount(),
                                ((portion?.food?.carbohydrateGrams ?: 0f) * eaten).displayAmount(),
                                ((portion?.food?.fatGrams ?: 0f) * eaten).displayAmount(),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = FitColors.ink,
                        )
                    }
                    FitCard(padding = FitSpace.lg, spacing = FitSpace.md) {
                        Text(stringResource(R.string.fitfood_portion), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = FitColors.ink)
                        if (food.servingOptions.isNotEmpty() || food.servingDescription.isNotBlank()) {
                            Box {
                                OutlinedButton(onClick = { servingMenu = true }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (custom) stringResource(R.string.nutrition_custom_portion) else choice.servingDescription)
                                }
                                DropdownMenu(expanded = servingMenu, onDismissRequest = { servingMenu = false }) {
                                    food.servingOptions.ifEmpty { listOf(food) }.forEach { option ->
                                        DropdownMenuItem(text = { Text(option.servingDescription) }, onClick = {
                                            choice = option
                                            custom = false
                                            servings = "1"
                                            servingMenu = false
                                        })
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(R.string.nutrition_custom_portion)) }, onClick = {
                                        custom = true; servings = ""; servingMenu = false
                                    })
                                }
                            }
                        }
                        if (custom) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                            (servingUnits(food) + "serving").forEach { unit ->
                                FitnessChoiceChip(
                                    if (unit == "serving") stringResource(R.string.servings) else unit,
                                    selected = customUnit == unit,
                                    onClick = { customUnit = unit },
                                )
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                            if (!custom) ServingStep(Icons.Outlined.Remove, stringResource(R.string.fitfood_serving_less)) {
                                servings = steppedServings(servings, -0.5f)
                            }
                            OutlinedTextField(
                                value = servings,
                                onValueChange = { value -> servings = value.take(12) },
                                label = { Text(if (custom) stringResource(R.string.nutrition_amount) + " ($customUnit)" else stringResource(R.string.servings)) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                colors = oliveTextFieldColors(),
                                modifier = Modifier.weight(1f),
                            )
                            if (!custom) ServingStep(Icons.Outlined.Add, stringResource(R.string.fitfood_serving_more)) {
                                servings = steppedServings(servings, 0.5f)
                            }
                        }
                    }
                    FitCard(padding = FitSpace.lg, spacing = FitSpace.md) {
                        Text(stringResource(R.string.fitfood_meal), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold, color = FitColors.ink)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(FitSpace.sm),
                            verticalArrangement = Arrangement.spacedBy(FitSpace.sm),
                        ) {
                            MealType.entries.forEach { option ->
                                FitnessChoiceChip(
                                    option.localizedName(),
                                    selected = meal == option,
                                    onClick = { meal = option },
                                    icon = option.icon,
                                )
                            }
                        }
                    }
                }
                // The main button sits below the scrolling part, so it is always in reach and clears the keyboard.
                Column(Modifier.fillMaxWidth().padding(FitSpace.lg).imePadding().navigationBarsPadding()) {
                    FitButton(
                        onClick = { portion?.let { onAdd(it.food, it.servings, meal) } },
                        enabled = portion != null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(if (editing) R.string.save else R.string.add_food)) }
                }
            }
        }
    }
}

/**
 * A round step button beside the servings field. Its label says which way it moves the amount.
 *
 * @param label Spoken name of the button.
 * @param onStep Called on each tap.
 */
@Composable
private fun ServingStep(icon: ImageVector, label: String, onStep: () -> Unit) {
    Surface(
        onClick = onStep,
        shape = CircleShape,
        color = FitTone.Leaf.soft,
        contentColor = FitTone.Leaf.solid,
        modifier = Modifier.size(48.dp).semantics { contentDescription = label },
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, null)
        }
    }
}

/**
 * Moves a servings amount by one step, never below zero, and writes it the way the field shows it.
 *
 * @param value The amount as typed, or blank.
 * @param delta How far to move it.
 */
private fun steppedServings(value: String, delta: Float): String {
    val current = parseServingAmount(value) ?: 0f
    return (current + delta).coerceAtLeast(0f).editableAmount()
}

/** The amount as text for the field, exact to four decimals so an edit never rounds what was typed. */
private fun Float.editableAmount(): String =
    java.math.BigDecimal(toString()).setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
