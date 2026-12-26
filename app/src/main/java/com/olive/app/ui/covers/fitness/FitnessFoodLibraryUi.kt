// Recent and saved foods for the find-food page, and the bookmark that saves a food.
package com.olive.app.ui.covers.fitness

import com.olive.app.R
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.SkeletonLayout
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/** The three sections of the find-food page. */
internal enum class FoodLibrarySection(val label: Int) {
    Search(R.string.search),
    Recent(R.string.nutrition_recent_foods),
    Saved(R.string.nutrition_saved_foods),
}

/**
 * Keeps saved foods in Compose state and observes changes from the food library.
 */
@Composable
internal fun rememberSavedFoods(library: FitnessFoodLibrary?): List<SavedFood> {
    var saved by remember(library) { mutableStateOf(library?.savedFoods().orEmpty()) }
    DisposableEffect(library) {
        val observer = library?.observeSavedFoods(emitInitial = false) { saved = it }
        onDispose { observer?.close() }
    }
    return saved
}

/**
 * A bookmark that shows whether a food is saved and lets the user toggle it.
 *
 * @param enabled Whether the save toggle accepts input.
 * @param onToggle Called when toggle is triggered.
 */
@Composable
internal fun FoodBookmark(saved: Boolean, enabled: Boolean = true, onToggle: () -> Unit) {
    IconButton(onClick = onToggle, enabled = enabled, modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
        Icon(
            if (saved) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
            stringResource(if (saved) R.string.nutrition_unsave_food else R.string.nutrition_save_food),
        )
    }
}

/**
 * Adds recent search shortcuts and previously logged foods to the list.
 *
 * @receiver The lazy list scope that receives the item definitions.
 * @param enabled Whether the shortcut rows accept input.
 * @param onFood Receives the food chosen from a shortcut or recent entry.
 * @param onSearch Called when search is triggered.
 */
internal fun LazyListScope.recentFoodItems(
    foods: List<FoodLogEntry>,
    searches: List<RecentFoodSearch>,
    enabled: Boolean,
    onFood: (FoodLogEntry) -> Unit,
    onSearch: (RecentFoodSearch) -> Unit,
) {
    if (searches.isNotEmpty()) item {
        Column(verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            Text(stringResource(R.string.nutrition_recent_searches), style = MaterialTheme.typography.titleSmall,
                color = FitColors.ink, modifier = Modifier.semantics { heading() })
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                searches.forEach { search ->
                    SuggestionChip(onClick = { onSearch(search) }, enabled = enabled, label = { Text(search.query) })
                }
            }
        }
    }
    if (foods.isEmpty()) item { OliveNotice(stringResource(R.string.nutrition_no_recent_foods)) }
    items(foods, key = { it.food.id }) { entry ->
        FoodLibraryRow(entry.food, enabled, onOpen = { onFood(entry) })
    }
}

/**
 * Adds saved foods or an empty-state message to the list.
 *
 * @receiver The lazy list scope that receives the item definitions.
 * @param enabled Whether the saved food rows accept input.
 * @param onFood Receives the saved food chosen by the user.
 * @param onRemove Runs when the user removes a saved food.
 */
internal fun LazyListScope.savedFoodItems(
    foods: List<SavedFood>,
    repository: FoodNutritionDataSource,
    enabled: Boolean,
    onFood: (NutritionFood) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (foods.isEmpty()) item { OliveNotice(stringResource(R.string.nutrition_no_saved_foods)) }
    items(foods, key = SavedFood::id) { saved ->
        SavedFoodRow(saved, repository, enabled, onFood, onRemove)
    }
}

/**
 * Renders one saved food, loading its details first when they are not on the phone yet.
 *
 * @param enabled Whether the row accepts input.
 * @param onFood Receives the food when this row is chosen.
 * @param onRemove Runs when the user removes this saved food.
 */
@Composable
private fun SavedFoodRow(
    saved: SavedFood,
    repository: FoodNutritionDataSource,
    enabled: Boolean,
    onFood: (NutritionFood) -> Unit,
    onRemove: (String) -> Unit,
) {
    var retry by remember { mutableIntStateOf(0) }
    val food = saved.food
    if (food != null) {
        FoodLibraryRow(food, enabled, onOpen = { onFood(food) }, onRemove = { onRemove(saved.id) })
        return
    }
    val result by produceState<Result<NutritionFood>?>(null, saved.id, repository, retry) {
        value = null
        value = try {
            Result.success(checkNotNull(repository.foodById(saved.id)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    val loaded = result?.getOrNull()
    when {
        loaded != null -> FoodLibraryRow(loaded, enabled, onOpen = { onFood(loaded) }, onRemove = { onRemove(saved.id) })
        result == null -> LoadingSkeleton(SkeletonLayout.FoodResults, Modifier.fillMaxWidth())
        else -> FitCard(padding = FitSpace.lg) {
            Text(stringResource(R.string.nutrition_saved_unavailable), color = FitColors.ink)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { retry++ }, enabled = enabled) { Text(stringResource(R.string.retry)) }
                FoodBookmark(true, enabled) { onRemove(saved.id) }
            }
        }
    }
}

/**
 * One saved or recent food as a card. Tapping the card opens it; the menu beside it removes a saved food.
 *
 * @param enabled Whether the row accepts input.
 * @param onOpen Runs when the user opens this library food.
 * @param onRemove Runs when the user removes this library food. Null hides the menu.
 */
@Composable
private fun FoodLibraryRow(food: NutritionFood, enabled: Boolean, onOpen: () -> Unit, onRemove: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        FitCard(Modifier.weight(1f), onClick = onOpen, enabled = enabled, padding = FitSpace.lg) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                    Text(food.name, style = MaterialTheme.typography.titleMedium, color = FitColors.ink)
                    Text(
                        listOf(food.brand, food.servingDescription, "${food.calories.displayAmount()} kcal")
                            .filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = FitColors.subtle,
                    )
                }
                FitnessAddMark()
            }
        }
        if (onRemove != null) FitnessOverflowMenu(enabled) { close ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.nutrition_unsave_food)) },
                leadingIcon = { Icon(Icons.Outlined.Bookmark, null) },
                onClick = { close(); onRemove() },
            )
        }
    }
}
