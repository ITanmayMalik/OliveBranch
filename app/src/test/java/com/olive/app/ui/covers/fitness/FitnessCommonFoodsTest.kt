package com.olive.app.ui.covers.fitness

import android.app.Application
import com.olive.app.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FitnessCommonFoodsTest {
    private fun names() = RuntimeEnvironment.getApplication().resources
        .getStringArray(R.array.fitness_v4_common_foods).toList()

    private val online = NutritionFood("off:1", "Frozen pizza", "Fixture", "100 g", 250f, 10f, 30f, 9f,
        FoodDataSource.OPEN_FOOD_FACTS, barcode = "0012345")

    @Test fun everyLanguageNamesEveryBuiltInFood() {
        val expected = commonFoods(names()).map { it.food.id }
        assertEquals(names().size, expected.size)
        for (language in listOf("ar", "es", "fr", "zh-rCN")) {
            RuntimeEnvironment.setQualifiers(language)
            assertEquals(language, expected, commonFoods(names()).map { it.food.id })
            assertEquals(language, expected.size, names().size)
            assertTrue(language, commonFoods(names()).none { it.food.name.isBlank() })
        }
    }

    @Test fun searchIgnoresCaseAccentsAndPlurals() {
        assertTrue(matchesFoodQuery("  PIZZAS ", "Pizza, cheese"))
        assertTrue(matchesFoodQuery("oeuf", "\u0152uf dur"))
        assertTrue(matchesFoodQuery("salmon", "Salm\u00f3n cocido"))
        assertFalse(matchesFoodQuery("oats autocomplete", "Oatmeal, cooked|oats"))
        assertFalse(matchesFoodQuery(" ", "Pizza"))
    }

    @Test fun builtInFoodsFillInOnlyWhenOnlineSourcesCannotAnswer() {
        val common = commonFoods(names())
        val healthy = mergeFoodResults("pizza", false, FoodSearchResult(listOf(online)), emptyList(), common)
        assertEquals(listOf("off:1"), healthy.map { it.id })
        val signedOut = FoodSearchResult(listOf(online), providerFailures = 1, needsSignIn = true)
        assertEquals(listOf("common:pizza:107", "off:1"),
            mergeFoodResults("pizza", false, signedOut, emptyList(), common).map { it.id })
        val pizza = common.first().food
        assertEquals(266f * 1.07f, pizza.calories, 0.01f)
        assertEquals(listOf("107 g", "100 g"), pizza.servingOptions.map { it.servingDescription })
    }

    @Test fun recentAndSavedFoodsComeFirstAndBarcodesMatchExactly() {
        val merged = mergeFoodResults("pizza", false, FoodSearchResult(listOf(online)), listOf(online, online), emptyList())
        assertEquals(1, merged.size)
        assertEquals(listOf(online), mergeFoodResults("12345", true, FoodSearchResult(providerFailures = 2), listOf(online), emptyList()))
        assertTrue(mergeFoodResults("99999", true, FoodSearchResult(), listOf(online), commonFoods(names())).isEmpty())
    }
}
