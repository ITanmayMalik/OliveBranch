package com.olive.app.ui.covers.fitness

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FitnessCoverAndCoachUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun appContext(): Context = RuntimeEnvironment.getApplication()

    @Test
    fun fitnessCoverNavigatesTabsAndOpensSettings() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, localMode = true).use { handle ->
            val context = appContext()
            compose.setContent {
                OliveUiTestHost(privateDesign = false) {
                    FitnessCover(handle.session, interactive = true)
                }
            }
            compose.mainClock.advanceTimeBy(300)
            compose.waitForIdle()

            for (tabRes in listOf(R.string.activity, R.string.fitness_vitals, R.string.fitring_food, R.string.today)) {
                compose.onNodeWithContentDescription(context.getString(tabRes)).performClick()
                compose.mainClock.advanceTimeBy(300)
            }

            compose.onNodeWithTag("fitness_account_settings").performClick()
            compose.mainClock.advanceTimeBy(200)
            compose.onNodeWithContentDescription(context.getString(R.string.back)).performClick()
            compose.mainClock.advanceTimeBy(200)
            compose.onNodeWithTag("fitness_page_title").assertExists()
        }
    }

    @Test
    fun fitnessGoalsAndQuestionnairePagesSaveAndNavigateAllSteps() {
        val context = appContext()
        var savedProfile: FitnessProfile? = null
        var openedQuestionnaire = false

        compose.setContent {
            OliveUiTestHost(privateDesign = false) {
                FitnessGoalsPage(
                    profile = FitnessProfile(),
                    enabled = true,
                    padding = PaddingValues(0.dp),
                    onSave = { savedProfile = it },
                    onOpenQuestionnaire = { openedQuestionnaire = true },
                )
            }
        }
        compose.onNodeWithTag("open_goal_questionnaire").performClick()
        assertTrue(openedQuestionnaire)
        compose.onNodeWithTag("save_fitness_goals").performClick()
        assertEquals(8000, savedProfile?.stepGoal)
    }

    @Test
    fun fitnessGoalQuestionnaireWalksThroughAllFourStepsAndSaves() {
        val context = appContext()
        var finalizedProfile: FitnessProfile? = null
        compose.setContent {
            OliveUiTestHost(privateDesign = false) {
                FitnessGoalQuestionnairePage(
                    initialInput = FitnessGoalQuestionnaireInput(),
                    enabled = true,
                    padding = PaddingValues(0.dp),
                    onSaveGoals = { _, profile -> finalizedProfile = profile },
                    onCustomizeGoals = { _, _ -> },
                    onCancel = {},
                )
            }
        }
        // Step 0 -> Step 1 -> Step 2 -> Step 3 -> Confirm.
        compose.onNodeWithTag("questionnaire_goal_LOSE_WEIGHT").performClick()
        compose.onNodeWithTag("questionnaire_next").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("questionnaire_next").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("questionnaire_basis_NEUTRAL").performScrollTo().performClick()
        compose.onNodeWithTag("questionnaire_next").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("questionnaire_save_goals").performClick()
        assertTrue(finalizedProfile != null)
    }

    @Test
    fun coverPersistsGuidedGoalsAndThenSavesAManualStepGoal() {
        val uid = "fitness-goals-screen-test"
        val context = appContext()
        val store = FitnessStore(context, uid)
        val initial = store.savedQuestionnaireInput()
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, uid = uid).use { handle ->
            compose.setContent {
                OliveUiTestHost(privateDesign = false) {
                    FitnessCover(handle.session, interactive = true)
                }
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("fitness_start_questionnaire").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithTag("fitness_start_questionnaire").performClick()
            repeat(3) { compose.onNodeWithTag("questionnaire_next").performClick() }
            compose.onNodeWithTag("questionnaire_save_goals").performClick()

            compose.waitUntil(10_000) { !store.shouldPromptGoalQuestionnaire() }
            assertEquals(FitnessGoalCalculator.calculate(initial).profile, store.snapshot().profile)
            compose.onNode(hasScrollToIndexAction())
                .performScrollToNode(hasText(context.getString(R.string.edit_fitness_goals)))
            compose.onNodeWithText(context.getString(R.string.edit_fitness_goals)).performClick()

            val stepField = hasSetTextAction() and hasText(context.getString(R.string.daily_step_goal))
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(stepField)
            compose.onNode(stepField).performTextReplacement("7350")
            compose.onNodeWithTag("save_fitness_goals").performClick()

            compose.waitUntil(10_000) { FitnessStore(context, uid).snapshot().profile.stepGoal == 7350 }
            assertEquals(7350, store.snapshot().profile.stepGoal)
            compose.onNodeWithTag("fitness_goal_setup_card").assertDoesNotExist()
        }
    }
}
