package com.olive.app.ui.covers.fitness

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.security.DeviceEnrollment
import com.olive.app.security.InputPolicy
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The private phrase typed into Olive Fitness opens private entry and is never sent to a food source or saved. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class FitnessTriggerSearchTest {
    @get:Rule
    val compose = createComposeRule()

    private val phrase = "moon garden"
    private val context: Context get() = RuntimeEnvironment.getApplication()

    private class RecordingSource : FoodNutritionDataSource {
        val sent = mutableListOf<String>()
        override suspend fun search(query: String, page: Int) = FoodSearchResult().also { sent += query }
        override suspend fun lookupBarcode(barcode: String) = FoodSearchResult().also { sent += barcode }
    }

    private fun show(source: RecordingSource, library: FitnessFoodLibrary, startWithBarcode: Boolean = false,
        check: suspend (String) -> Boolean) = compose.setContent {
        OliveUiTestHost(privateDesign = false) {
            CompositionLocalProvider(LocalCoverTextCheck provides check) {
                FoodSearchPage(true, PaddingValues(0.dp), { _, _, _, _ -> }, source, library,
                    startWithBarcode = startWithBarcode)
            }
        }
    }

    @Test
    fun typingAloneSendsNothingHoweverLongThePause() {
        val source = RecordingSource()
        show(source, FitnessFoodLibrary(fitnessPreferences(context, "typing"))) { it == phrase }
        for (part in listOf("mo", "moon", "moon gar", phrase)) {
            compose.onNodeWithTag("fitness_food_search").performTextReplacement(part)
            compose.mainClock.advanceTimeBy(5_000)
            compose.waitForIdle()
        }
        assertEquals(emptyList<String>(), source.sent)
    }

    @Test
    fun submittedPhraseIsNeitherSentNorSavedButAnOrdinarySearchStillWorks() {
        val source = RecordingSource()
        val preferences = fitnessPreferences(context, "submit")
        val library = FitnessFoodLibrary(preferences)
        show(source, library) { it == phrase }
        val field = compose.onNodeWithTag("fitness_food_search")
        field.performTextReplacement(phrase)
        field.performImeAction()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), source.sent)
        assertFalse(preferences.all.values.any { "moon" in it.toString() })
        field.assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))

        field.performTextReplacement("oatmeal")
        field.performImeAction()
        compose.waitForIdle()
        assertEquals(listOf("oatmeal"), source.sent)
        assertEquals(listOf("oatmeal"), library.searches().map { it.query })
    }

    @Test
    fun barcodeThatIsThePhraseIsNotSent() {
        val source = RecordingSource()
        show(source, FitnessFoodLibrary(fitnessPreferences(context, "barcode")), startWithBarcode = true) { it == "12345678" }
        val field = compose.onNodeWithTag("fitness_food_search")
        field.performTextReplacement("12345678")
        field.performImeAction()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), source.sent)
    }

    @Test
    fun manualFoodNamedWithThePhraseIsNotKept() {
        var created: NutritionFood? = null
        var dismissed = 0
        compose.setContent {
            OliveUiTestHost(privateDesign = false) {
                CompositionLocalProvider(LocalCoverTextCheck provides { it == phrase }) {
                    ManualFoodEntryDialog(onDismiss = { dismissed++ }, onContinue = { created = it })
                }
            }
        }
        compose.onNodeWithTag("manual_food_name").performScrollTo().performTextInput(phrase)
        compose.onNodeWithTag("manual_food_serving").performScrollTo().performTextInput("1 bowl")
        for (field in listOf("CALORIES", "PROTEIN", "CARBS", "FAT")) {
            compose.onNodeWithTag("manual_$field").performScrollTo().performTextInput("1")
        }
        compose.onNodeWithTag("manual_food_continue").performClick()
        compose.waitForIdle()
        assertNull(created)
        assertEquals(1, dismissed)
    }

    @Test
    fun searchesSavedBeforeTheCheckExistedAreDeleted() {
        val preferences = fitnessPreferences(context, "upgrade")
        preferences.edit { putString("recent_food_searches", "[{\"query\":\"moon garden\",\"barcode\":false}]") }
        assertTrue(FitnessFoodLibrary(preferences).searches().isEmpty())
        assertFalse(preferences.contains("recent_food_searches"))
    }

    @Test
    fun theRealCoverOpensThePinScreen() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.state.coverType = CoverType.FITNESS
            session.runtime.enrollment = DeviceEnrollment("owner", InputPolicy.triggerHash(phrase), AccountRole.USER)
            compose.setContent { OliveUiTestHost(privateDesign = false) { FitnessCover(session) } }
            compose.waitForIdle()
            openFoodSearch()
            val field = compose.onNodeWithTag("fitness_food_search")
            field.performTextReplacement(phrase)
            compose.waitForIdle()
            assertEquals(SessionScreen.Cover, session.screen)
            field.performImeAction()
            compose.waitUntil(30_000) { session.screen == SessionScreen.Pin }
        }
    }

    private fun openFoodSearch() {
        compose.onNodeWithContentDescription(context.getString(R.string.fitring_food)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(context.getString(R.string.add_food)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText(context.getString(R.string.add_food))[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("fitness_food_search").fetchSemanticsNodes().isNotEmpty() }
    }
}
