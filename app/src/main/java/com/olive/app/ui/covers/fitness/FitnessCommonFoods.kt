// Everyday foods built into the app, and the matching that puts foods already on the phone into search results.
package com.olive.app.ui.covers.fitness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringArrayResource
import com.olive.app.R
import java.text.Normalizer
import java.util.Locale

/** Typical values for 100 g of one everyday food, with the weight of a usual portion. */
private class CommonFoodFacts(
    val id: String,
    val portionGrams: Int,
    val calories: Float,
    val protein: Float,
    val carbohydrate: Float,
    val fat: Float,
    val fiber: Float,
    val sugar: Float,
    val sodiumMg: Float,
)

/** Same order as the fitness_v4_common_foods names in every language. */
private val commonFoodFacts = listOf(
    CommonFoodFacts("pizza", 107, 266f, 11.4f, 33.3f, 9.7f, 2.3f, 3.6f, 598f),
    CommonFoodFacts("burger", 100, 264f, 13f, 30.3f, 10.1f, 1.3f, 5f, 480f),
    CommonFoodFacts("fries", 117, 312f, 3.4f, 41.4f, 14.7f, 3.8f, 0.3f, 210f),
    CommonFoodFacts("chicken", 120, 165f, 31f, 0f, 3.6f, 0f, 0f, 74f),
    CommonFoodFacts("beef", 85, 250f, 25.9f, 0f, 15.4f, 0f, 0f, 72f),
    CommonFoodFacts("salmon", 100, 206f, 22.1f, 0f, 12.4f, 0f, 0f, 61f),
    CommonFoodFacts("tuna", 85, 116f, 25.5f, 0f, 0.8f, 0f, 0f, 247f),
    CommonFoodFacts("egg", 50, 155f, 12.6f, 1.1f, 10.6f, 0f, 1.1f, 124f),
    CommonFoodFacts("rice", 158, 130f, 2.7f, 28.2f, 0.3f, 0.4f, 0.1f, 1f),
    CommonFoodFacts("brown_rice", 195, 123f, 2.7f, 25.6f, 1f, 1.6f, 0.2f, 4f),
    CommonFoodFacts("pasta", 140, 158f, 5.8f, 30.9f, 0.9f, 1.8f, 0.6f, 1f),
    CommonFoodFacts("bread", 28, 265f, 9f, 49f, 3.2f, 2.7f, 5f, 491f),
    CommonFoodFacts("wheat_bread", 28, 247f, 13f, 41f, 3.4f, 7f, 6f, 455f),
    CommonFoodFacts("oatmeal", 234, 71f, 2.5f, 12f, 1.5f, 1.7f, 0.3f, 4f),
    CommonFoodFacts("potato", 150, 87f, 1.9f, 20.1f, 0.1f, 1.8f, 0.9f, 4f),
    CommonFoodFacts("banana", 118, 89f, 1.1f, 22.8f, 0.3f, 2.6f, 12.2f, 1f),
    CommonFoodFacts("apple", 182, 52f, 0.3f, 13.8f, 0.2f, 2.4f, 10.4f, 1f),
    CommonFoodFacts("orange", 131, 47f, 0.9f, 11.8f, 0.1f, 2.4f, 9.4f, 0f),
    CommonFoodFacts("strawberry", 152, 32f, 0.7f, 7.7f, 0.3f, 2f, 4.9f, 1f),
    CommonFoodFacts("grapes", 151, 69f, 0.7f, 18.1f, 0.2f, 0.9f, 15.5f, 2f),
    CommonFoodFacts("avocado", 100, 160f, 2f, 8.5f, 14.7f, 6.7f, 0.7f, 7f),
    CommonFoodFacts("tomato", 123, 18f, 0.9f, 3.9f, 0.2f, 1.2f, 2.6f, 5f),
    CommonFoodFacts("carrot", 61, 41f, 0.9f, 9.6f, 0.2f, 2.8f, 4.7f, 69f),
    CommonFoodFacts("broccoli", 156, 35f, 2.4f, 7.2f, 0.4f, 3.3f, 1.4f, 41f),
    CommonFoodFacts("cucumber", 104, 15f, 0.7f, 3.6f, 0.1f, 0.5f, 1.7f, 2f),
    CommonFoodFacts("lettuce", 72, 15f, 1.4f, 2.9f, 0.2f, 1.3f, 0.8f, 28f),
    CommonFoodFacts("milk", 244, 50f, 3.3f, 4.8f, 2f, 0f, 5.1f, 47f),
    CommonFoodFacts("yogurt", 170, 61f, 3.5f, 4.7f, 3.3f, 0f, 4.7f, 46f),
    CommonFoodFacts("cheese", 28, 403f, 24.9f, 1.3f, 33.1f, 0f, 0.5f, 621f),
    CommonFoodFacts("butter", 14, 717f, 0.9f, 0.1f, 81.1f, 0f, 0.1f, 643f),
    CommonFoodFacts("peanut_butter", 32, 588f, 25.1f, 19.6f, 50.4f, 6f, 9.2f, 426f),
    CommonFoodFacts("almonds", 28, 579f, 21.2f, 21.6f, 49.9f, 12.5f, 4.4f, 1f),
    CommonFoodFacts("lentils", 198, 116f, 9f, 20.1f, 0.4f, 7.9f, 1.8f, 2f),
    CommonFoodFacts("beans", 177, 127f, 8.7f, 22.8f, 0.5f, 6.4f, 0.3f, 1f),
    CommonFoodFacts("chickpeas", 164, 164f, 8.9f, 27.4f, 2.6f, 7.6f, 4.8f, 7f),
    CommonFoodFacts("tofu", 126, 144f, 17.3f, 2.8f, 8.7f, 2.3f, 0.6f, 14f),
    CommonFoodFacts("coffee", 240, 1f, 0.1f, 0f, 0f, 0f, 0f, 2f),
    CommonFoodFacts("orange_juice", 248, 45f, 0.7f, 10.4f, 0.2f, 0.2f, 8.4f, 1f),
    CommonFoodFacts("cola", 355, 42f, 0f, 10.6f, 0f, 0f, 10.6f, 4f),
    CommonFoodFacts("chocolate", 40, 535f, 7.7f, 59.4f, 29.7f, 3.4f, 51.5f, 79f),
    CommonFoodFacts("ice_cream", 66, 207f, 3.5f, 23.6f, 11f, 0.7f, 21.2f, 80f),
    CommonFoodFacts("croissant", 57, 406f, 8.2f, 45.8f, 21f, 2.6f, 11.3f, 384f),
)

/** A built-in food and the words that find it. */
internal data class CommonFood(val food: NutritionFood, val searchText: String)

/**
 * Pairs the translated names with their nutrition values.
 *
 * @param names Translated entries, each a name followed by extra search words separated by "|".
 */
internal fun commonFoods(names: List<String>): List<CommonFood> = commonFoodFacts.zip(names) { facts, entry ->
    val name = entry.substringBefore('|')
    val portion = facts.serving(name, facts.portionGrams)
    val options = listOf(portion, facts.serving(name, 100)).distinctBy(NutritionFood::id)
    CommonFood(portion.copy(servingOptions = options), entry)
}

/** Scales the values for 100 g to a serving of [grams]. */
private fun CommonFoodFacts.serving(name: String, grams: Int): NutritionFood {
    val scale = grams / 100f
    return NutritionFood(
        id = "common:$id:$grams",
        name = name,
        brand = "",
        servingDescription = "$grams g",
        calories = calories * scale,
        proteinGrams = protein * scale,
        carbohydrateGrams = carbohydrate * scale,
        fatGrams = fat * scale,
        source = FoodDataSource.MANUAL,
        fiberGrams = fiber * scale,
        sugarGrams = sugar * scale,
        sodiumMilligrams = sodiumMg * scale,
    )
}

/** Built-in foods named in the current app language. */
@Composable
internal fun rememberCommonFoods(): List<CommonFood> {
    val names = stringArrayResource(R.array.fitness_v4_common_foods).toList()
    return remember(names) { commonFoods(names) }
}

/**
 * Puts foods already on the phone ahead of online results, so a search helps without an account or a connection.
 * Built-in foods join in only when an online source could not answer or found nothing.
 *
 * @param query Search text, or the barcode digits when [barcode] is true.
 * @param online Result from the online food sources.
 * @param known Recent and saved foods.
 * @param common Built-in everyday foods.
 */
internal fun mergeFoodResults(
    query: String,
    barcode: Boolean,
    online: FoodSearchResult,
    known: List<NutritionFood>,
    common: List<CommonFood>,
): List<NutritionFood> {
    if (barcode) {
        val code = query.trimStart('0')
        val matches = known.filter { code.isNotEmpty() && it.barcode.trimStart('0') == code }
        return (matches + online.foods).distinctBy(NutritionFood::id)
    }
    val fromPhone = known.filter { matchesFoodQuery(query, "${it.name} ${it.brand}") }.take(5)
    val builtIn = if (online.providerFailures > 0 || online.foods.isEmpty()) {
        common.filter { matchesFoodQuery(query, it.searchText) }.map(CommonFood::food)
    } else emptyList()
    return (fromPhone + builtIn + online.foods).distinctBy(NutritionFood::id)
}

/** True when every word of [query] appears in [text], ignoring case, accents and a plural "s". */
internal fun matchesFoodQuery(query: String, text: String): Boolean {
    val haystack = text.searchable()
    val words = query.searchable().split(' ', ',').filter(String::isNotBlank)
    return words.isNotEmpty() && words.all { word ->
        word in haystack || (word.length > 3 && word.endsWith('s') && word.dropLast(1) in haystack)
    }
}

/** Lower-case text without Latin accents or joined letters. */
private fun String.searchable(): String = Normalizer.normalize(trim(), Normalizer.Form.NFD)
    .replace(Regex("[\\u0300-\\u036f]"), "")
    .lowercase(Locale.ROOT)
    .replace("\u0153", "oe")
