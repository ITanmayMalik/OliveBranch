// Tests the Zen cover: private entry, guest use, reset, and pausing behind private screens.
package com.olive.app

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModelProvider
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.security.DeviceEnrollment
import com.olive.app.security.InputPolicy
import com.olive.app.ui.covers.zen.ZenCover
import com.olive.app.ui.covers.zen.ZenStore
import com.olive.app.ui.shared.OliveCoverDesign
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

private fun emptyText() = SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString(""))

/** Runs the whole app, so the real PIN screen and enrollment are used. */
class ZenCoverUiTest : OliveUiTestBase() {
    private fun openZen(): SessionViewModel {
        val session = ViewModelProvider(compose.activity)[SessionViewModel::class.java]
        compose.runOnIdle { session.runtime.state.coverType = CoverType.ZEN }
        waitFor("zen_today")
        return session
    }

    @Test
    fun matchingPhraseOpensThePinAndANearMissStaysAnOrdinarySearch() {
        register(username = "zen_search_tester")
        val session = openZen()
        fill("zen_search", "moon gardens")
        compose.onNodeWithTag("zen_search").performImeAction()
        compose.runOnIdle { assertFalse(session.account.interceptSearch("moon gardens")) }
        compose.waitForIdle()
        assertEquals(SessionScreen.Cover, session.screen)
        compose.onNodeWithTag("unlock_pin").assertDoesNotExist()
        compose.onNodeWithTag("zen_search").assertTextContains("moon gardens")
        compose.onNodeWithTag("zen_search_empty").assertExists()
        val stored = ZenStore(compose.activity, requireNotNull(session.coverAccountId)).preferences.all.toString()
        assertFalse(stored.contains("moon"))

        fill("zen_search", "moon garden")
        compose.onNodeWithTag("zen_search").performImeAction()
        waitFor("unlock_pin")
        compose.runOnIdle { session.runtime.navigation.quickExit() }
        waitFor("zen_today")
        compose.onNodeWithTag("zen_search").assert(emptyText())
    }

    @Test
    fun oliveDoubleTapInSettingsOpensThePin() {
        register(username = "zen_olive_tester")
        openZen()
        openCoverSettings()
        waitFor("discreet_cover_olive")
        compose.onNodeWithTag("discreet_cover_olive").performScrollTo().performTouchInput { doubleClick() }
        waitFor("unlock_pin")
        enterPin("123456")
        waitFor("safe_home_content")
    }

    @Test
    fun guestCanUseEveryPageWithoutAnAccount() {
        waitCover()
        val session = openZen()
        assertNull(session.coverAccountId)
        for (page in listOf("breathe", "timer", "journal", "progress", "today")) {
            click("zen_tab_$page")
            waitFor("zen_$page")
        }
        compose.onNodeWithTag("zen_reflection").assertExists()
        assertEquals(SessionScreen.Cover, session.screen)
    }
}

/** Draws only the cover, so its clock and its place in front can be controlled. */
class ZenCoverStateUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var interactive by mutableStateOf(true)

    private fun show(): SessionViewModel {
        lateinit var session: SessionViewModel
        compose.activityRule.scenario.onActivity { session = ViewModelProvider(it)[SessionViewModel::class.java] }
        compose.waitUntil(10_000) { session.screen != SessionScreen.Loading }
        compose.runOnIdle { session.runtime.state.screen = SessionScreen.Cover }
        compose.setContent { OliveCoverDesign { ZenCover(session, interactive) } }
        return session
    }

    private fun phase(id: Int) = compose.onNodeWithTag("zen_breathing_phase")
        .assertTextEquals(compose.activity.getString(id))

    /** Presses start while the test owns the clock, so the session cannot run ahead. */
    private fun startBreathing() {
        compose.onNodeWithTag("zen_tab_breathe").performClick()
        compose.onNodeWithTag("zen_breathing_toggle").performScrollTo()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("zen_breathing_toggle").performClick()
        compose.mainClock.advanceTimeBy(1_500)
        phase(R.string.home_breathe_in)
    }

    @Test
    fun matchingPhraseClearsTheFieldEvenBeforeTheCoverIsHidden() {
        val session = show()
        compose.runOnIdle {
            session.runtime.enrollment =
                DeviceEnrollment("zen-fixture", InputPolicy.triggerHash("moon garden"), AccountRole.USER)
        }
        compose.onNodeWithTag("zen_search").performScrollTo().performTextReplacement("moon garden")
        compose.onNodeWithTag("zen_search").performImeAction()
        compose.waitUntil(30_000) { session.screen == SessionScreen.Pin }
        compose.waitForIdle()
        compose.onNodeWithTag("zen_search").assert(emptyText())
    }

    @Test
    fun coverResetLeavesSettingsClearsTheSearchAndEndsTheSession() {
        val session = show()
        // The guest login page is the signed-out one, whatever an earlier run left on this device.
        compose.runOnIdle { session.runtime.enrollment = null }
        compose.onNodeWithTag("zen_search").performScrollTo().performTextReplacement("box")
        compose.onNodeWithTag("zen_practice_breathe_box").assertExists()
        compose.onNodeWithTag("zen_account_settings").performClick()
        compose.onNodeWithTag("cover_guest_panel").assertExists()
        compose.runOnIdle { session.runtime.navigation.quickExit() }
        compose.onNodeWithTag("cover_guest_panel").assertDoesNotExist()
        compose.onNodeWithTag("zen_search").assert(emptyText())

        startBreathing()
        compose.runOnUiThread { session.runtime.navigation.quickExit() }
        compose.mainClock.advanceTimeBy(500)
        phase(R.string.zen_ready)
    }

    @Test
    fun runningSessionTakesTheWholeScreenAndCanBeLeft() {
        show()
        startBreathing()
        compose.onNodeWithTag("zen_navigation").assertDoesNotExist()
        compose.onNodeWithTag("zen_account_settings").assertDoesNotExist()
        compose.onNodeWithTag("zen_session_close").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("zen_navigation").assertExists()
        compose.onNodeWithTag("zen_session_close").assertDoesNotExist()
        phase(R.string.zen_ready)

        compose.mainClock.autoAdvance = true
        compose.onNodeWithTag("zen_tab_timer").performClick()
        compose.onNodeWithTag("zen_scene_rain").performScrollTo().performClick()
        compose.onNodeWithTag("zen_scene_rain").assertIsSelected()
        compose.onNodeWithTag("zen_timer_toggle").performScrollTo()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("zen_timer_toggle").performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("zen_navigation").assertDoesNotExist()
        compose.onNodeWithTag("zen_timer_time").assertExists()
        compose.onNodeWithTag("zen_timer_end").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("zen_navigation").assertExists()
        compose.onNodeWithTag("zen_timer_status").assertTextEquals(compose.activity.getString(R.string.zen_ready))
    }

    @Test
    fun hiddenCoverPausesTheSessionAndStopsCountingTime() {
        val session = show()
        val store = ZenStore(compose.activity, session.coverAccountId ?: "guest")
        startBreathing()
        compose.runOnUiThread { interactive = false }
        compose.mainClock.advanceTimeBy(200)
        phase(R.string.home_breathing_paused)
        compose.onNodeWithTag("zen_breathing_toggle").assertIsNotEnabled()
        val today = LocalDate.now()
        val counted = store.secondsOn(today)
        compose.mainClock.advanceTimeBy(60_000)
        assertEquals(counted, store.secondsOn(today))
        compose.runOnUiThread { interactive = true }
        compose.mainClock.advanceTimeBy(200)
        // Coming back never restarts a session by itself.
        phase(R.string.home_breathing_paused)
    }
}
