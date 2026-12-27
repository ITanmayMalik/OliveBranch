// Walks through the Zen cover's own features: mood, guided sessions, evening page, journal and reset.
package com.olive.app.ui.covers.zen

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ZenPagesUiTest {
    @get:Rule
    val compose = createComposeRule()
    private var interactive by mutableStateOf(true)

    private fun show(check: (SessionViewModel) -> Unit) {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, localMode = true).use { handle ->
            handle.session.runtime.state.coverType = CoverType.ZEN
            compose.setContent { OliveUiTestHost(privateDesign = false) { ZenCover(handle.session, interactive) } }
            check(handle.session)
        }
    }

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    @Test
    fun moodIsKeptAndShownInProgress() = show {
        compose.onNodeWithTag("zen_mood_suggestion").assertDoesNotExist()
        tap("zen_mood_good")
        compose.onNodeWithTag("zen_mood_good").assertIsSelected()
        compose.onNodeWithTag("zen_mood_suggestion").assertExists()
        compose.onNodeWithTag("zen_tab_progress").performClick()
        compose.onNodeWithTag("zen_mood_history").performScrollTo()
        compose.onNodeWithText(text(R.string.zen_mood_empty)).assertDoesNotExist()
    }

    @Test
    fun guidedSessionFillsTheScreenPausesWhenHiddenAndCloses() = show {
        // The shelf sits further down the page, and scrolling to a card only moves the shelf sideways.
        compose.onNodeWithTag("zen_posters").performScrollTo()
        tap("zen_poster_body")
        compose.onNodeWithTag("zen_navigation").assertDoesNotExist()
        compose.onNodeWithTag("zen_guide_step").assertTextEquals(text(R.string.zen_guide_body_1))
        tap("zen_guide_next")
        compose.onNodeWithTag("zen_guide_step").assertTextEquals(text(R.string.zen_guide_body_2))
        compose.runOnIdle { interactive = false }
        compose.waitForIdle()
        compose.onNodeWithTag("zen_guide_next").assertIsNotEnabled()
        compose.runOnIdle { interactive = true }
        compose.waitForIdle()
        // Coming back never restarts a session by itself.
        compose.onNodeWithText(text(R.string.home_breathing_resume)).assertExists()
        repeat(4) { tap("zen_guide_next") }
        compose.onNodeWithTag("zen_guide_step").assertTextEquals(text(R.string.zen_session_complete))
        tap("zen_guide_close")
        compose.onNodeWithTag("zen_navigation").assertExists()
        compose.onNodeWithTag("zen_guide_step").assertDoesNotExist()
    }

    @Test
    fun eveningPageKeepsHabitsAndOpensAPractice() = show {
        tap("zen_sleep_open")
        tap("zen_habit_1")
        compose.onNodeWithTag("zen_habit_1").assertIsOn()
        compose.onNodeWithTag("zen_habit_0").assertIsOff()
        compose.onNodeWithTag("zen_session_close").performClick()
        tap("zen_sleep_open")
        compose.onNodeWithTag("zen_habit_1").assertIsOn()
        tap("zen_evening_breathe_deep")
        compose.onNodeWithTag("zen_pattern_deep").assertIsSelected()
    }

    @Test
    fun journalSavesDeletesAndUndoes() = show {
        compose.onNodeWithTag("zen_tab_journal").performClick()
        compose.onNodeWithTag("zen_journal_save").assertIsNotEnabled()
        compose.onNodeWithTag("zen_journal_field").performTextReplacement("Fresh bread")
        tap("zen_journal_save")
        compose.onNodeWithText("Fresh bread").assertExists()
        tap("zen_journal_delete")
        compose.onNodeWithText("Fresh bread").assertDoesNotExist()
        tap("zen_journal_undo")
        compose.onNodeWithText("Fresh bread").assertExists()
    }

    @Test
    fun favouriteJoinsTheListOnHome() = show {
        compose.onNodeWithTag("zen_search").performScrollTo().performTextReplacement("4-7-8")
        tap("zen_favourite_breathe_deep")
        compose.onNodeWithTag("zen_search").performTextReplacement("")
        compose.onNodeWithTag("zen_practice_breathe_deep").assertExists()
    }

    @Test
    fun coverResetLeavesASessionAndForgetsTheDraft() = show { session ->
        tap("zen_practice_grounding")
        compose.onNodeWithTag("zen_grounding_step").assertExists()
        compose.runOnIdle { session.runtime.navigation.quickExit() }
        compose.onNodeWithTag("zen_grounding_step").assertDoesNotExist()
        compose.onNodeWithTag("zen_navigation").assertExists()
        compose.onNodeWithTag("zen_tab_journal").performClick()
        compose.onNodeWithTag("zen_journal_field").performTextReplacement("Unsaved")
        compose.runOnIdle { session.runtime.navigation.quickExit() }
        compose.onNodeWithTag("zen_journal_field")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("")))
    }
}
