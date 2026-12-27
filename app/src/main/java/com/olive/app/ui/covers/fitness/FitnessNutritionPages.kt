// The food page for today in the Rings look: add and scan, calorie card, water, then meals.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.oliveFilterChipBorder
import com.olive.app.ui.shared.oliveFilterChipColors
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BakeryDining
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FreeBreakfast
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LunchDining
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * The food page for today. Add food and scan a barcode sit at the top, then the calorie card,
 * macros, water, the meals and the library shortcuts.
 *
 * @param snapshot Fitness snapshot with today's meals and nutrition totals.
 * @param enabled Whether the controls accept input.
 * @param onAddFood Opens the food search for a new food.
 * @param onRemoveFood Removes the food with this log id.
 * @param onAddWater Adds water in millilitres and passes the daily goal.
 * @param onUpdateFood Saves an edited diary entry.
 * @param library Saved and recent food library, or null when it is not available.
 * @param onOpenLibrary Opens the food search on one library section.
 * @param onLogMeal Opens the food search for one meal.
 * @param onScanFood Opens the food search in barcode mode.
 */
@Composable
internal fun TodayPage(
    snapshot: FitnessSnapshot,
    enabled: Boolean,
    padding: PaddingValues,
    onAddFood: () -> Unit,
    onRemoveFood: (String) -> Unit,
    onAddWater: (Int, Int) -> Unit,
    onUpdateFood: (FoodLogEntry) -> Unit = {},
    library: FitnessFoodLibrary? = null,
    onOpenLibrary: (FoodLibrarySection) -> Unit = {},
    onLogMeal: (MealType) -> Unit = { onAddFood() },
    listState: LazyListState = rememberLazyListState(),
    preloadedSavedFoods: List<SavedFood>? = null,
    onScanFood: () -> Unit = onAddFood,
) {
    val savedFoods = preloadedSavedFoods ?: rememberSavedFoods(library)
    var editingEntry by remember { mutableStateOf<FoodLogEntry?>(null) }
    var editDetails by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding).oliveScrollbar(listState).testTag("fitness_today"),
        state = listState,
        contentPadding = PaddingValues(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(FitSpace.md),
    ) {
        item { QuickActions(enabled, onAddFood, onScanFood) }
        item { CaloriesHero(snapshot) }
        item { WaterCard(snapshot, enabled, onAddWater) }
        item { FitSectionHeader(stringResource(R.string.meals), Modifier.padding(top = FitSpace.sm)) }
        item {
            FitCard(padding = 0.dp, spacing = 0.dp) {
                MealType.entries.forEachIndexed { index, meal ->
                    if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = FitColors.hairline)
                    MealBlock(
                        meal = meal,
                        entries = snapshot.foodsToday.filter { it.meal == meal },
                        enabled = enabled,
                        onLog = { onLogMeal(meal) },
                        onEdit = { entry -> editingEntry = entry; editDetails = false },
                        onRemove = onRemoveFood,
                    )
                }
            }
        }
        if (library != null) item {
            FitCard(padding = 0.dp, spacing = 0.dp) {
                listOf(
                    FoodLibrarySection.Recent to Icons.Outlined.History,
                    FoodLibrarySection.Saved to Icons.Outlined.Bookmark,
                ).forEachIndexed { index, (section, icon) ->
                    if (index > 0) HorizontalDivider(thickness = 0.5.dp, color = FitColors.hairline)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp)
                            .clickable(enabled = enabled, role = Role.Button) { onOpenLibrary(section) }
                            .padding(horizontal = FitSpace.lg, vertical = FitSpace.sm),
                        horizontalArrangement = Arrangement.spacedBy(FitSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FitIconBadge(icon, if (section == FoodLibrarySection.Recent) FitTone.Leaf else FitTone.Slate, size = 40.dp)
                        Text(stringResource(section.label), Modifier.weight(1f), color = FitColors.ink, style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = FitColors.subtle)
                    }
                }
            }
        }
        item { OtherNutrients(snapshot.nutrition) }
        item { ProviderAttribution() }
    }
    editingEntry?.let { entry ->
        if (editDetails) ManualFoodEntryDialog(onDismiss = { editDetails = false },
            onContinue = { editingEntry = entry.copy(food = it); editDetails = false }, initialFood = entry.food)
        else AddFoodDialog(food = entry.food, onDismiss = { editingEntry = null },
            onAdd = { food, servings, meal ->
                onUpdateFood(entry.copy(food = food.copy(servingOptions = emptyList()), servings = servings, meal = meal))
                editingEntry = null
            }, initialServings = entry.servings, initialMeal = entry.meal,
            editing = true, onEditFood = { editDetails = true },
            isSaved = savedFoods.any { it.id == entry.food.id },
            onToggleSaved = library?.let { { saved: Boolean -> it.setSaved(entry.food, saved) } })
    }
}

/** The colour that marks one meal everywhere on the page. */
internal val MealType.tone: FitTone
    get() = when (this) {
        MealType.BREAKFAST -> FitTone.Ember
        MealType.LUNCH -> FitTone.Leaf
        MealType.DINNER -> FitTone.Slate
        MealType.SNACK -> FitTone.Water
    }

/**
 * One meal inside the meals card: its icon, name, the foods logged to it, its calories and a round add button.
 * The logged foods sit under the row with their edit and remove actions.
 *
 * @param enabled Whether the add button and the food rows accept input.
 * @param onLog Opens the food search for this meal.
 * @param onEdit Opens the editor for one logged food.
 * @param onRemove Removes the food with this log id.
 */
@Composable
private fun MealBlock(
    meal: MealType,
    entries: List<FoodLogEntry>,
    enabled: Boolean,
    onLog: () -> Unit,
    onEdit: (FoodLogEntry) -> Unit,
    onRemove: (String) -> Unit,
) {
    val tone = meal.tone
    val label = meal.localizedName()
    val calories = entries.sumOf { (it.food.calories * it.servings).toDouble() }.toFloat()
    val action = stringResource(R.string.fitness_diary_log_meal, label)
    Column(Modifier.fillMaxWidth().padding(horizontal = FitSpace.lg, vertical = FitSpace.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
            FitIconBadge(meal.icon, tone, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = FitColors.ink,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    if (entries.isEmpty()) stringResource(R.string.no_food_logged)
                    else entries.joinToString { it.food.name },
                    style = MaterialTheme.typography.bodySmall,
                    color = FitColors.subtle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entries.isNotEmpty()) Text(
                stringResource(R.string.fitness_diary_energy, calories.displayAmount()),
                style = MaterialTheme.typography.titleSmall.tabularDigits,
                fontWeight = FontWeight.ExtraBold,
                color = FitColors.ink,
            )
            Surface(
                onClick = onLog,
                enabled = enabled,
                shape = CircleShape,
                color = FitTone.Leaf.fill,
                contentColor = FitTone.Leaf.onFill,
                modifier = Modifier.size(48.dp).testTag("fitness_log_${meal.name}").semantics { contentDescription = action },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Add, null)
                }
            }
        }
        entries.forEach { entry ->
            key(entry.logId) {
                HorizontalDivider(Modifier.padding(top = FitSpace.sm), thickness = 0.5.dp, color = FitColors.hairline)
                LoggedFoodRow(entry, enabled, onEdit = { onEdit(entry) }, onRemove = { onRemove(entry.logId) })
            }
        }
    }
}

/**
 * Add food and scan a barcode, side by side. They stack for large text.
 *
 * @param onAdd Opens the food search.
 * @param onScan Opens the food search in barcode mode.
 */
@Composable
private fun QuickActions(enabled: Boolean, onAdd: () -> Unit, onScan: () -> Unit) {
    val add: @Composable (Modifier) -> Unit = { modifier ->
        FitButton(onClick = onAdd, enabled = enabled, modifier = modifier) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(FitSpace.sm))
            Text(stringResource(R.string.add_food))
        }
    }
    val scan: @Composable (Modifier) -> Unit = { modifier ->
        FitTonalButton(onClick = onScan, enabled = enabled, modifier = modifier.heightIn(min = 52.dp)) {
            Icon(Icons.Outlined.PhotoCamera, null)
            Spacer(Modifier.width(FitSpace.sm))
            Text(stringResource(R.string.nutrition_scan_barcode))
        }
    }
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) Column(verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        add(Modifier.fillMaxWidth())
        scan(Modifier.fillMaxWidth())
    } else Row(horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        add(Modifier.weight(1f))
        scan(Modifier.weight(1f))
    }
}

/** Icon shown beside each meal name. */
internal val MealType.icon: ImageVector
    get() = when (this) {
        MealType.BREAKFAST -> Icons.Outlined.FreeBreakfast
        MealType.LUNCH -> Icons.Outlined.LunchDining
        MealType.DINNER -> Icons.Outlined.Restaurant
        MealType.SNACK -> Icons.Outlined.BakeryDining
    }

/**
 * One choice of a few as a chip. The selected choice is solid with a check, so it never relies on colour alone.
 *
 * @param icon Icon shown while the choice is not selected.
 */
@Composable
internal fun FitnessChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val shown = if (selected) Icons.Outlined.Check else icon
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        leadingIcon = shown?.let { image -> { Icon(image, null, Modifier.size(20.dp)) } },
        shape = OlivePill,
        colors = oliveFilterChipColors(),
        border = oliveFilterChipBorder(selected),
    )
}

/**
 * Looks up the localized display name for a meal type.
 *
 * @receiver The meal category to localize.
 */
@Composable
internal fun MealType.localizedName(): String = stringResource(when (this) {
    MealType.BREAKFAST -> R.string.fitness_diary_breakfast
    MealType.LUNCH -> R.string.fitness_diary_lunch
    MealType.DINNER -> R.string.fitness_diary_dinner
    MealType.SNACK -> R.string.fitness_diary_snacks
})

/**
 * Shows one diary food with its amount and calories, plus edit and remove actions.
 *
 * @param enabled Whether the edit and remove actions accept input.
 * @param onEdit Called when edit is triggered.
 * @param onRemove Runs when the user removes this food from the diary.
 */
@Composable
private fun LoggedFoodRow(entry: FoodLogEntry, enabled: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = FitSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clearAndSetSemantics {
            contentDescription = "${entry.food.name}. ${entry.servings.displayAmount()} × " +
                "${entry.food.servingDescription}. " +
                "${(entry.food.calories * entry.servings).displayAmount()} kcal"
        }) {
            Text(entry.food.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = FitColors.ink)
            Text(
                "${entry.servings.displayAmount()} × ${entry.food.servingDescription} · " +
                    "${(entry.food.calories * entry.servings).displayAmount()} kcal",
                style = MaterialTheme.typography.bodySmall,
                color = FitColors.subtle,
            )
        }
        IconButton(onClick = onEdit, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.Outlined.Edit, stringResource(R.string.nutrition_edit_food))
        }
        IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.Outlined.Delete, stringResource(R.string.remove))
        }
    }
}

/** Shows where the nutrition numbers come from. Required credits for the food providers. */
@Composable
internal fun ProviderAttribution() {
    Column(verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
        Text(stringResource(R.string.fatsecret_attribution), style = MaterialTheme.typography.labelSmall, color = FitColors.subtle)
        Text(stringResource(R.string.open_food_facts_attribution), style = MaterialTheme.typography.labelSmall, color = FitColors.subtle)
    }
}
