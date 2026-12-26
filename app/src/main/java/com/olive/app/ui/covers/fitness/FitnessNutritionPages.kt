// Shows nutrition totals, logged meals, and food search.
package com.olive.app.ui.covers.fitness

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCard as Card
import com.olive.app.ui.shared.OliveFilledTonalButton as FilledTonalButton
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import kotlin.time.Duration.Companion.milliseconds

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.BakeryDining
import androidx.compose.material.icons.outlined.FreeBreakfast
import androidx.compose.material.icons.outlined.LunchDining
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*

/**
 * Shows today's calorie and macro totals with meal logging.
 *
 * @param snapshot Fitness snapshot with today's meals and nutrition totals.
 * @param enabled Whether the meal controls accept input.
 * @param onAddFood Called when add food is triggered.
 * @param onRemoveFood Called when remove food is triggered.
 * @param onAddWater Called when add water is triggered.
 * @param onUpdateFood Called when update food is triggered.
 * @param onOpenLibrary Called when open library is triggered.
 * @param onLogMeal Called when log meal is triggered.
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
) {
    val savedFoods = preloadedSavedFoods ?: rememberSavedFoods(library)
    var editingEntry by remember { mutableStateOf<FoodLogEntry?>(null) }
    var editDetails by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(padding).oliveScrollbar(listState)
            .testTag("fitness_today"),
        state = listState,
        contentPadding = PaddingValues(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    stringResource(R.string.nutrition),
                    style = MaterialTheme.typography.headlineSmall.balancedHeadline,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.today), color = FitnessSubtle)
            }
        }
        item { FitnessFoodActions(snapshot, enabled, onAddFood, onAddWater) }
        item { DailyNutritionCard(snapshot) }
        item { Text(stringResource(R.string.meals), style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() }) }
        MealType.entries.forEach { meal ->
            val entries = snapshot.foodsToday.filter { it.meal == meal }
            item {
                FitnessFoodCard {
                    MealHeader(meal, entries, enabled) { onLogMeal(meal) }
                    entries.forEach { entry ->
                        key(entry.logId) {
                            HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
                            LoggedFoodRow(entry, enabled, onEdit = { editingEntry = entry; editDetails = false },
                                onRemove = { onRemoveFood(entry.logId) })
                        }
                    }
                }
            }
        }
        if (library != null) item {
            FitnessFoodCard {
                listOf(
                    FoodLibrarySection.Recent to Icons.Outlined.History,
                    FoodLibrarySection.Saved to Icons.Outlined.Bookmark,
                ).forEach { (section, icon) ->
                    OliveRow(
                        stringResource(section.label),
                        icon = icon,
                        enabled = enabled,
                        divider = section == FoodLibrarySection.Recent,
                        onClick = { onOpenLibrary(section) },
                    )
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

/**
 * Renders the meal header composable.
 *
 * @param enabled Whether the log meal action accepts input.
 * @param onLog Called when log is triggered.
 */
@Composable
private fun MealHeader(meal: MealType, entries: List<FoodLogEntry>, enabled: Boolean, onLog: () -> Unit) {
    val label = meal.localizedName()
    val icon = meal.icon
    val tint = when (meal) {
        MealType.BREAKFAST -> OliveTileColor.Honey
        MealType.LUNCH -> OliveTileColor.Leaf
        MealType.DINNER -> OliveTileColor.Plum
        MealType.SNACK -> OliveTileColor.Rose
    }
    val calories = entries.sumOf { (it.food.calories * it.servings).toDouble() }.toFloat()
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val action = stringResource(R.string.fitness_diary_log_meal, label)
    val log: @Composable (Modifier) -> Unit = { modifier ->
        FilledTonalButton(onClick = onLog, enabled = enabled, modifier = modifier
            .heightIn(min = 48.dp).testTag("fitness_log_${meal.name}")
            .semantics { contentDescription = action }) {
            Text(stringResource(R.string.fitness_diary_log), Modifier.clearAndSetSemantics { })
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(icon, tint, 44.dp)
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                if (entries.isNotEmpty()) Text(
                    stringResource(R.string.fitness_diary_energy, calories.displayAmount()),
                    style = MaterialTheme.typography.bodySmall.tabularDigits, color = FitnessSubtle,
                )
            }
            if (!large) log(Modifier)
        }
        if (large) log(Modifier.fillMaxWidth())
    }
}

/** A cover card surface matching the other fitness pages. */
@Composable
internal fun FitnessFoodCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = FitnessCardShape,
        colors = CardDefaults.cardColors(containerColor = ElevatedPaper, contentColor = Ink),
        border = FitnessCardBorder,
        elevation = FitnessCardElevation,
    ) { Column(Modifier.fillMaxWidth(), content = content) }
}

/** Keeps the add food action and water glass together, stacking them for large text. */
@Composable
private fun FitnessFoodActions(
    snapshot: FitnessSnapshot,
    enabled: Boolean,
    onAddFood: () -> Unit,
    onAddWater: (Int, Int) -> Unit,
) {
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val add: @Composable (Modifier) -> Unit = { modifier ->
        Button(onClick = onAddFood, enabled = enabled, modifier = modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(OliveSpace.sm))
            Text(stringResource(R.string.add_food))
        }
    }
    val water: @Composable () -> Unit = {
        WaterTracker(snapshot.waterTodayMl, snapshot.profile.waterGoalMl, enabled, onAddWater)
    }
    if (large) Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        add(Modifier.fillMaxWidth())
        water()
    } else Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        add(Modifier)
        water()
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
 * One choice of a few. The selected choice is solid green with a check, so it never relies on colour alone.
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
    FilterChip(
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
 * Shows one diary food with nutrients and a remove action.
 *
 * @param enabled Whether the remove action accepts input.
 * @param onEdit Called when edit is triggered.
 * @param onRemove Runs when the user removes this food from the diary.
 */
@Composable
private fun LoggedFoodRow(entry: FoodLogEntry, enabled: Boolean, onEdit: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = OliveSpace.lg, top = OliveSpace.sm, end = OliveSpace.xs, bottom = OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).clearAndSetSemantics {
            contentDescription = "${entry.food.name}. ${entry.servings.displayAmount()} × " +
                "${entry.food.servingDescription}. " +
                "${(entry.food.calories * entry.servings).displayAmount()} kcal"
        }) {
            Text(entry.food.name, fontWeight = FontWeight.SemiBold)
            Text(
                "${entry.servings.displayAmount()} × ${entry.food.servingDescription} · " +
                        "${(entry.food.calories * entry.servings).displayAmount()} kcal",
                color = FitnessSubtle,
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
/**
 * Searches nutrition providers and lets the user add a food result.
 *
 * @param enabled Whether the search results accept input.
 * @param onFoodAdded Called when food added is triggered.
 */
@Composable
internal fun FoodSearchPage(
    enabled: Boolean,
    padding: PaddingValues,
    onFoodAdded: (NutritionFood, Float, MealType, String) -> Unit,
    foodSource: FoodNutritionDataSource? = null,
    library: FitnessFoodLibrary? = null,
    initialSection: FoodLibrarySection = FoodLibrarySection.Search,
    recentFoods: List<FoodLogEntry> = emptyList(),
    initialMeal: MealType? = null,
    preloadedSavedFoods: List<SavedFood>? = null,
) {
    val repository = remember(foodSource) { foodSource ?: FoodNutritionRepository() }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf(FoodSearchResult()) }
    var searched by remember { mutableStateOf(false) }
    var selectedFood by remember { mutableStateOf<NutritionFood?>(null) }
    var previousEntry by remember { mutableStateOf<FoodLogEntry?>(null) }
    var section by rememberSaveable(initialSection) { mutableStateOf(initialSection) }
    val savedFoods = preloadedSavedFoods ?: rememberSavedFoods(library)
    var searches by remember(library) { mutableStateOf(library?.searches().orEmpty()) }
    var suggestions by remember { mutableStateOf(emptyList<String>()) }
    var manualEntry by rememberSaveable { mutableStateOf(false) }
    var barcodeMode by rememberSaveable { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var scanFailed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val camera = rememberNutritionCamera(onPhoto = { bytes ->
        scanning = true
        scanFailed = false
        searched = false
        query = ""
        result = FoodSearchResult()
        try {
            val code = readBarcodePhoto(context, bytes)
            if (code == null) scanFailed = true else {
                query = code
                searched = false
                result = FoodSearchResult()
            }
        } finally { scanning = false }
    }, onError = { scanning = false; scanFailed = true })
    var page by remember { mutableIntStateOf(0) }
    val commonFoods = rememberCommonFoods()
    val canSearch = enabled && !loading && !scanning &&
        if (barcodeMode) query.length in listOf(8, 12, 13) else query.trim().length >= 2
    // Foods already on the phone join the online results, so a search helps without an account.
    val foods = if (!searched) emptyList() else remember(query, barcodeMode, result, recentFoods, savedFoods, commonFoods) {
        val known = recentFoods.map(FoodLogEntry::food) + savedFoods.mapNotNull(SavedFood::food)
        mergeFoodResults(query, barcodeMode, result, known, commonFoods)
    }
    /**
     * Runs a food search, or loads the next page of results when more is true.
     */
    fun search(more: Boolean = false) {
        if (loading) return
        loading = true
        suggestions = emptyList()
        searched = true
        val nextPage = if (more) page + 1 else 0
        val request = RecentFoodSearch(query, barcodeMode)
        if (!more && library != null) {
            library.recordSearch(request)
            searches = library.searches()
        }
        scope.launch {
            try {
                val incoming = if (request.barcode) repository.lookupBarcode(request.query)
                    else repository.search(request.query, nextPage)
                result = if (more) incoming.copy(
                    foods = (result.foods + incoming.foods).distinctBy { it.id },
                    hasMore = if (incoming.providerFailures < 2) incoming.hasMore else result.hasMore,
                ) else incoming
                // Retain the previous page on a failed load so the same page can be retried.
                if (incoming.providerFailures < 2) page = nextPage
            } finally {
                loading = false
            }
        }
    }
    LaunchedEffect(query, barcodeMode, loading, searched, enabled, section) {
        suggestions = emptyList()
        if (section != FoodLibrarySection.Search || !enabled || barcodeMode || loading || searched ||
            query.trim().length < 2) return@LaunchedEffect
        kotlinx.coroutines.delay(450.milliseconds)
        suggestions = try {
            repository.suggestions(query)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            emptyList<String>()
        }.ifEmpty {
            commonFoods.filter { matchesFoodQuery(query, it.searchText) }.map { it.food.name }.take(4)
        }
    }
    val headingFocus = rememberEntryFocus(Unit)

    Column(
        Modifier.fillMaxSize().padding(padding).padding(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                initialMeal?.let { stringResource(R.string.fitness_diary_log_meal, it.localizedName()) }
                    ?: stringResource(R.string.find_food),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (section == FoodLibrarySection.Search) FitnessOverflowMenu(
                enabled = enabled && !loading && !scanning,
                modifier = Modifier.testTag("nutrition_food_more").then(
                    if (library == null) Modifier.focusProperties { canFocus = true }.focusRequester(headingFocus) else Modifier),
            ) { close ->
                DropdownMenuItem(
                    text = { Text(stringResource(if (barcodeMode) R.string.search_foods else R.string.nutrition_barcode)) },
                    leadingIcon = { Icon(if (barcodeMode) Icons.Outlined.Search else Icons.Outlined.PhotoCamera, null) },
                    onClick = {
                        close()
                        scanFailed = false; barcodeMode = !barcodeMode; query = ""; searched = false; result = FoodSearchResult()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.nutrition_manual)) },
                    leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                    onClick = { close(); manualEntry = true },
                    modifier = Modifier.testTag("nutrition_manual_entry"),
                )
            }
        }
        if (library != null) Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FoodLibrarySection.entries.forEach { option ->
                FitnessChoiceChip(stringResource(option.label), section == option, onClick = { section = option },
                    modifier = Modifier.testTag("food_library_${option.name}").semantics { role = Role.Tab }
                        .focusProperties { canFocus = true }.then(
                        if (option == FoodLibrarySection.Search) Modifier.focusRequester(headingFocus) else Modifier),
                    enabled = enabled && !loading && !scanning)
            }
        }
        val listState = key(section) {
            androidx.compose.foundation.lazy.rememberLazyListState()
        }
        LazyColumn(
            modifier = Modifier.weight(1f).oliveScrollbar(listState),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            // The search controls scroll with the results so large text never squeezes the list away.
            if (section == FoodLibrarySection.Search) item(key = "fitness_food_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = if (barcodeMode) it.filter(Char::isDigit).take(14) else it.take(80)
                            searched = false
                            result = FoodSearchResult()
                        },
                        label = { Text(stringResource(if (barcodeMode) R.string.nutrition_barcode else R.string.search_foods)) },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (barcodeMode) KeyboardType.Number else KeyboardType.Text,
                            imeAction = ImeAction.Search,
                        ),
                        keyboardActions = KeyboardActions(onSearch = { if (canSearch) search() }),
                        trailingIcon = {
                            Row {
                                if (barcodeMode) IconButton(onClick = camera, enabled = enabled && !loading && !scanning) {
                                    Icon(Icons.Outlined.PhotoCamera, stringResource(R.string.nutrition_scan_barcode))
                                }
                                IconButton(onClick = { search() }, enabled = canSearch) {
                                    Icon(Icons.Outlined.Search, stringResource(R.string.search))
                                }
                            }
                        },
                        singleLine = true,
                        enabled = enabled && !loading && !scanning,
                        colors = oliveTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("fitness_food_search"),
                    )
                    if (suggestions.isNotEmpty() && !loading) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            suggestions.forEach { suggestion ->
                                SuggestionChip(
                                    onClick = { query = suggestion; search() }, label = { Text(suggestion) })
                            }
                        }
                    }
                    if (scanFailed) FitnessFoodNotice(R.string.nutrition_barcode_failed, problem = true)
                    if (loading || scanning) {
                        LoadingSkeleton(SkeletonLayout.FoodResults)
                    } else if (searched && foods.isEmpty()) {
                        NoFoodFound(
                            if (result.providerFailures >= 2) R.string.fitness_v4_search_down else R.string.fitness_v4_no_match,
                            enabled,
                        ) { manualEntry = true }
                    }
                }
            }
            if (section == FoodLibrarySection.Recent) {
                recentFoodItems(recentFoods, searches, enabled, onFood = { entry ->
                    previousEntry = entry
                    selectedFood = entry.food
                }, onSearch = { request ->
                    section = FoodLibrarySection.Search
                    scanFailed = false
                    barcodeMode = request.barcode
                    query = request.query
                    search()
                })
            }
            if (section == FoodLibrarySection.Saved) {
                savedFoodItems(savedFoods, repository, enabled, onFood = { selectedFood = it },
                    onRemove = { library?.remove(it) })
            }
            if (section != FoodLibrarySection.Search) return@LazyColumn
            items(if (loading || scanning) emptyList() else foods, key = NutritionFood::id) { food ->
                FoodSearchResultCard(food, enabled && !loading) { selectedFood = food }
            }
            if (!loading && result.hasMore) {
                item {
                    OutlinedButton(onClick = { search(more = true) }, enabled = enabled,
                        modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.nutrition_more)) }
                }
            }
        }
        ProviderAttribution()
    }

    if (manualEntry) ManualFoodEntryDialog(
        onDismiss = { manualEntry = false },
        onContinue = { food -> manualEntry = false; selectedFood = food },
    )
    selectedFood?.let { food ->
        val logId = rememberSaveable(food.id) { java.util.UUID.randomUUID().toString() }
        AddFoodDialog(
            food = food,
            onDismiss = { selectedFood = null; previousEntry = null },
            onAdd = { choice, servings, meal ->
                selectedFood = null
                previousEntry = null
                onFoodAdded(choice.copy(servingOptions = emptyList()), servings, meal, logId)
            },
            initialServings = previousEntry?.servings ?: 1f,
            initialMeal = initialMeal ?: previousEntry?.meal ?: MealType.BREAKFAST,
            isSaved = savedFoods.any { it.id == food.id },
            onToggleSaved = library?.let { { saved: Boolean -> it.setSaved(food, saved) } },
        )
    }
}

/**
 * Fitness cover shows this food search result card view so the user can view its details and use its actions.
 *
 * @param enabled Whether the add action accepts input.
 * @param onAdd Called when add is triggered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodSearchResultCard(food: NutritionFood, enabled: Boolean, onAdd: () -> Unit) {
    val description = buildString {
        append(food.name)
        if (food.brand.isNotBlank()) append(". ${food.brand}")
        append(". ${food.servingDescription}. ${food.calories.displayAmount()} kcal. ")
        append("${stringResource(R.string.protein)} ${food.proteinGrams.displayAmount()} g. ")
        append("${stringResource(R.string.carbohydrates)} ${food.carbohydrateGrams.displayAmount()} g. ")
        append("${stringResource(R.string.fat)} ${food.fatGrams.displayAmount()} g. ")
        append(stringResource(R.string.add_to_diary))
    }
    FitnessFoodCard(
        Modifier.clickable(enabled = enabled, onClick = onAdd)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                onClick {
                    onAdd()
                    true
                }
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(food.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    listOf(food.brand, food.servingDescription, "${food.calories.displayAmount()} kcal")
                        .filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = FitnessSubtle,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    MacroAmount(stringResource(R.string.protein), food.proteinGrams, ProteinGreen)
                    MacroAmount(stringResource(R.string.fitness_carbs), food.carbohydrateGrams, CarbohydrateGold)
                    MacroAmount(stringResource(R.string.fat), food.fatGrams, FatPlum)
                }
            }
            FitnessAddMark()
        }
    }
}

/** The one primary action of a food row. The whole row is the button, so this is only its picture. */
@Composable
internal fun FitnessAddMark() {
    OliveIconBadge(Icons.Outlined.Add, OliveTileColor.Leaf, 40.dp)
}

/**
 * A three-dot button that keeps secondary actions out of the way.
 *
 * @param items Menu entries; each calls the given function to close the menu.
 */
@Composable
internal fun FitnessOverflowMenu(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    items: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled, modifier = modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.fitness_food_more))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { items { open = false } }
    }
}

/** One macro with its colour dot, name and grams. */
@Composable
private fun MacroAmount(label: String, grams: Float, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Spacer(Modifier.size(10.dp).background(color, CircleShape))
        Text("$label ${grams.displayAmount()} g", style = MaterialTheme.typography.bodySmall.tabularDigits)
    }
}

/**
 * One plain sentence and a way forward when a search has nothing to show.
 *
 * @param onAddManually Opens manual food entry.
 */
@Composable
private fun NoFoodFound(message: Int, enabled: Boolean, onAddManually: () -> Unit) {
    FitnessFoodCard {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveIconBadge(Icons.Outlined.SearchOff, OliveTileColor.Sky, 48.dp)
            Text(
                stringResource(message),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onAddManually, enabled = enabled, modifier = Modifier.testTag("fitness_add_yourself")) {
                Icon(Icons.Outlined.Add, null)
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(R.string.fitness_v4_add_yourself))
            }
        }
    }
}

/** A short search message; real failures use the error colour. */
@Composable
private fun FitnessFoodNotice(message: Int, problem: Boolean = false) {
    OliveNotice(
        stringResource(message),
        icon = if (problem) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
        tint = if (problem) MaterialTheme.colorScheme.error else OliveTileColor.Leaf,
    )
}

/**
 * Shows the required FatSecret and Open Food Facts credits.
 */
@Composable
private fun ProviderAttribution() {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.fatsecret_attribution), style = MaterialTheme.typography.labelSmall, color = FitnessSubtle)
        Text(stringResource(R.string.open_food_facts_attribution), style = MaterialTheme.typography.labelSmall, color = FitnessSubtle)
    }
}
