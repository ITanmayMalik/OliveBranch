// Find food: search, recent and saved foods, a barcode mode, and add-your-own. Results are cards with their calories big.
package com.olive.app.ui.covers.fitness

import com.olive.app.R
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveScrollbar
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.rememberEntryFocus
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Searches nutrition providers and lets the user add a food result.
 *
 * @param enabled Whether the search results accept input.
 * @param onFoodAdded Called with the chosen food, its servings, meal and log id.
 * @param startWithBarcode Opens the page in barcode mode, so the scan tile is ready at once.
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
    startWithBarcode: Boolean = false,
) {
    val repository = remember(foodSource) { foodSource ?: FoodNutritionRepository() }
    val scope = rememberCoroutineScope()
    // Kept in memory only, like every other cover, because the text may be the private phrase.
    var query by remember { mutableStateOf("") }
    val checkCoverText = LocalCoverTextCheck.current
    val keyboard = LocalSoftwareKeyboardController.current
    var loading by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf(FoodSearchResult()) }
    var searched by remember { mutableStateOf(false) }
    var selectedFood by remember { mutableStateOf<NutritionFood?>(null) }
    var previousEntry by remember { mutableStateOf<FoodLogEntry?>(null) }
    var section by rememberSaveable(initialSection) { mutableStateOf(initialSection) }
    val savedFoods = preloadedSavedFoods ?: rememberSavedFoods(library)
    var searches by remember(library) { mutableStateOf(library?.searches().orEmpty()) }
    var manualEntry by rememberSaveable { mutableStateOf(false) }
    var barcodeMode by rememberSaveable { mutableStateOf(startWithBarcode) }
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
    // Unfinished text never leaves the phone: part of the private phrase looks like any other half-typed word.
    val suggestions = if (section != FoodLibrarySection.Search || !enabled || barcodeMode || loading || searched) emptyList()
        else remember(query, recentFoods, savedFoods, commonFoods) {
            localFoodSuggestions(query, recentFoods.map(FoodLogEntry::food) + savedFoods.mapNotNull(SavedFood::food), commonFoods)
        }
    /**
     * Runs a food search, or loads the next page of results when more is true. The text is checked for the private
     * phrase first, so the phrase opens private entry and is never sent or saved.
     */
    fun search(more: Boolean = false) {
        if (loading) return
        loading = true
        keyboard?.hide()
        val nextPage = if (more) page + 1 else 0
        val request = RecentFoodSearch(query, barcodeMode)
        scope.launch {
            try {
                if (!more && checkCoverText(request.query)) {
                    query = ""
                    searched = false
                    result = FoodSearchResult()
                    return@launch
                }
                searched = true
                if (!more && library != null) {
                    library.recordSearch(request)
                    searches = library.searches()
                }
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
    val headingFocus = rememberEntryFocus(Unit)
    val sections = FoodLibrarySection.entries
    val busy = !enabled || loading || scanning

    Column(
        Modifier.fillMaxSize().padding(padding).padding(FitSpace.lg),
        verticalArrangement = Arrangement.spacedBy(FitSpace.md),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
            if (library != null) FitSlidingTabs(
                tabs = sections.map {
                    FitTab(
                        stringResource(it.label), tag = "food_library_${it.name}", asText = true,
                        focus = headingFocus.takeIf { _ -> it == FoodLibrarySection.Search },
                    )
                },
                selected = sections.indexOf(section),
                enabled = !busy,
                modifier = Modifier.weight(1f),
                onSelect = { section = sections[it] },
            ) else Spacer(Modifier.weight(1f))
            if (section == FoodLibrarySection.Search) FitnessOverflowMenu(
                enabled = !busy,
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
        val listState = key(section) { rememberLazyListState() }
        LazyColumn(
            modifier = Modifier.weight(1f).oliveScrollbar(listState),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(FitSpace.sm),
        ) {
            // The search controls scroll with the results so large text never squeezes the list away.
            if (section == FoodLibrarySection.Search) item(key = "fitness_food_controls") {
                Column(verticalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                    initialMeal?.let { meal ->
                        FitChip(stringResource(R.string.fitness_diary_log_meal, meal.localizedName()), meal.tone)
                    }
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
                            IconButton(onClick = { search() }, enabled = canSearch) {
                                Icon(Icons.Outlined.Search, stringResource(R.string.search))
                            }
                        },
                        singleLine = true,
                        enabled = !busy,
                        shape = FitShape.card,
                        colors = oliveTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("fitness_food_search"),
                    )
                    FitTileRow(barcodeMode, enabled && !busy, camera, onAddYourself = { manualEntry = true })
                    if (suggestions.isNotEmpty() && !loading) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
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
                FoodSearchResultCard(
                    food = food,
                    enabled = enabled && !loading,
                    library = library,
                    isSaved = savedFoods.any { it.id == food.id },
                ) { selectedFood = food }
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
 * Checks submitted cover text for the private phrase. True means private entry opened, so the text must be dropped.
 * [FitnessCover] provides the real check. Previews without a session have no phrase to protect.
 */
internal val LocalCoverTextCheck = staticCompositionLocalOf<suspend (String) -> Boolean> { { false } }

/** Completes a food name from foods already on the phone: the person's own first, then the built-in list. */
internal fun localFoodSuggestions(query: String, known: List<NutritionFood>, commonFoods: List<CommonFood>): List<String> {
    if (query.trim().length < 2) return emptyList()
    val own = known.filter { matchesFoodQuery(query, "${it.name} ${it.brand}") }.map(NutritionFood::name)
    val builtIn = commonFoods.filter { matchesFoodQuery(query, it.searchText) }.map { it.food.name }
    return (own + builtIn).distinct().take(4)
}

/**
 * The tiles under the search field. Scan appears only in barcode mode; add-your-own is always there.
 *
 * @param onAddYourself Opens the manual food form.
 */
@Composable
private fun FitTileRow(barcodeMode: Boolean, enabled: Boolean, onScan: () -> Unit, onAddYourself: () -> Unit) {
    val scanLabel = stringResource(R.string.nutrition_scan_barcode)
    val large = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val scan: @Composable (Modifier) -> Unit = { modifier ->
        FitCard(
            modifier.semantics { contentDescription = scanLabel },
            onClick = onScan, enabled = enabled, padding = FitSpace.lg,
        ) {
            FitIconBadge(Icons.Outlined.PhotoCamera, FitTone.Slate, size = 44.dp)
            Text(scanLabel, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = FitColors.ink)
        }
    }
    val addOwn: @Composable (Modifier) -> Unit = { modifier ->
        FitCard(modifier, onClick = onAddYourself, enabled = enabled, padding = FitSpace.lg) {
            FitIconBadge(Icons.Outlined.Add, FitTone.Leaf, size = 44.dp)
            Text(stringResource(R.string.fitness_v4_add_yourself), style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold, color = FitColors.ink)
        }
    }
    if (barcodeMode && !large) Row(horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        scan(Modifier.weight(1f))
        addOwn(Modifier.weight(1f))
    } else if (barcodeMode) Column(verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        scan(Modifier.fillMaxWidth())
        addOwn(Modifier.fillMaxWidth())
    } else addOwn(Modifier.fillMaxWidth())
}

/**
 * One search result as a card: name, calories big, macros as small coloured chips, a bookmark and a round add mark.
 * Tapping the card chooses the food.
 *
 * @param enabled Whether the card and bookmark accept input.
 * @param library Food library for the bookmark, or null to hide it.
 * @param isSaved Whether the food is already saved.
 * @param onAdd Called when the food is chosen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodSearchResultCard(
    food: NutritionFood,
    enabled: Boolean,
    library: FitnessFoodLibrary?,
    isSaved: Boolean,
    onAdd: () -> Unit,
) {
    val description = buildString {
        append(food.name)
        if (food.brand.isNotBlank()) append(". ${food.brand}")
        append(". ${food.servingDescription}. ${food.calories.displayAmount()} kcal. ")
        append("${stringResource(R.string.protein)} ${food.proteinGrams.displayAmount()} g. ")
        append("${stringResource(R.string.carbohydrates)} ${food.carbohydrateGrams.displayAmount()} g. ")
        append("${stringResource(R.string.fat)} ${food.fatGrams.displayAmount()} g. ")
        append(stringResource(R.string.add_to_diary))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
        FitCard(
            Modifier.weight(1f).clickable(enabled = enabled, onClick = onAdd)
                .clearAndSetSemantics {
                    contentDescription = description
                    role = Role.Button
                    onClick {
                        onAdd()
                        true
                    }
                },
            padding = FitSpace.lg,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FitSpace.md)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                    Text(food.name, style = MaterialTheme.typography.titleMedium, color = FitColors.ink)
                    val meta = listOf(food.brand, food.servingDescription).filter(String::isNotBlank).joinToString(" · ")
                    if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = FitColors.subtle)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(FitSpace.xs), verticalArrangement = Arrangement.spacedBy(FitSpace.xs)) {
                        FitChip("${stringResource(R.string.protein)} ${food.proteinGrams.displayAmount()} g", FitTone.Leaf)
                        FitChip("${stringResource(R.string.fitness_carbs)} ${food.carbohydrateGrams.displayAmount()} g", FitTone.Ember)
                        FitChip("${stringResource(R.string.fat)} ${food.fatGrams.displayAmount()} g", FitTone.Slate)
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(FitSpace.sm)) {
                    Text(
                        food.calories.displayAmount(),
                        style = MaterialTheme.typography.headlineSmall.tabularDigits,
                        fontWeight = FontWeight.Bold,
                        color = FitColors.ink,
                    )
                    Text(stringResource(R.string.fitfood_kcal), style = MaterialTheme.typography.labelMedium, color = FitColors.subtle)
                    FitnessAddMark()
                }
            }
        }
        if (library != null) FoodBookmark(isSaved, enabled) { library.setSaved(food, !isSaved) }
    }
}

/** The round add mark on a result or library card. Decorative: the whole card is the button. */
@Composable
internal fun FitnessAddMark() {
    Box(Modifier.size(40.dp).background(FitTone.Leaf.fill, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.Add, null, Modifier.size(22.dp), tint = FitTone.Leaf.onFill)
    }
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

/** A short search message; real failures use the error colour. */
@Composable
private fun FitnessFoodNotice(message: Int, problem: Boolean = false) {
    OliveNotice(
        stringResource(message),
        icon = if (problem) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
        tint = if (problem) MaterialTheme.colorScheme.error else FitTone.Leaf.solid,
    )
}

/**
 * One plain sentence and a way forward when a search has nothing to show.
 *
 * @param onAddManually Opens manual food entry.
 */
@Composable
private fun NoFoodFound(message: Int, enabled: Boolean, onAddManually: () -> Unit) {
    FitCard(padding = FitSpace.xl) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(FitSpace.md),
        ) {
            FitIconBadge(Icons.Outlined.SearchOff, FitTone.Leaf, size = 56.dp)
            Text(
                stringResource(message),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = FitColors.ink,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
            )
            FitButton(onClick = onAddManually, enabled = enabled, modifier = Modifier.testTag("fitness_add_yourself")) {
                Icon(Icons.Outlined.Add, null)
                Spacer(Modifier.width(FitSpace.sm))
                Text(stringResource(R.string.fitness_v4_add_yourself))
            }
        }
    }
}
