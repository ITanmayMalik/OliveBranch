// Checks the PIN setup and PIN lock pages: right, wrong, locked, mismatched, and leaving without unlocking.
package com.olive.app.ui.users.shared.auth

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.security.DeviceEnrollment
import com.olive.app.security.PinResult
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import com.olive.app.support.TestAndroidKeyStore
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class AccountPinScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = RuntimeEnvironment.getApplication()
    private val identity = AccountIdentity("owner", "test_user")
    private val profile = UserProfile(username = "test_user", fullName = "Synthetic user", dob = "2000-01-01", role = AccountRole.USER)

    private fun setup(check: (SessionViewModel, () -> Int) -> Unit) {
        createUiTestSession(screen = SessionScreen.DevicePin).use { handle ->
            val session = handle.session
            session.runtime.enrollment = null
            session.runtime.pendingIdentity = identity
            session.runtime.pendingProfile = profile
            var backs = 0
            compose.setContent {
                OliveUiTestHost { if (session.screen == SessionScreen.DevicePin) AppPinSetup(session) { backs++ } }
            }
            check(session) { backs }
        }
    }

    private fun lock(check: (SessionViewModel) -> Unit) = TestAndroidKeyStore.install().use {
        createUiTestSession(screen = SessionScreen.Cover).use { handle ->
            val session = handle.session
            session.runtime.enrollment = session.runtime.store.enroll(identity, profile, "2468")
            session.runtime.pinAuthorizedUid = null
            session.runtime.access.beginDiscreetEntry()
            compose.setContent { OliveUiTestHost { if (session.screen == SessionScreen.Pin) PinPrompt(session) } }
            check(session)
        }
    }

    /** The PIN is checked off the main thread, so its answer has to be let through while waiting. */
    private fun waitFor(done: () -> Boolean) = compose.waitUntil(15_000) {
        ShadowLooper.idleMainLooper()
        done()
    }

    private fun type(tag: String, value: String) = compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    private fun unlock(session: SessionViewModel, pin: String) {
        compose.onNodeWithTag("unlock_pin").performScrollTo().performTextInput(pin)
        tap("unlock_submit")
        waitFor { !session.account.busy }
        compose.waitForIdle()
    }

    private fun entered() = compose.onNodeWithTag("unlock_pin").fetchSemanticsNode()
        .config[SemanticsProperties.StateDescription].substringAfterLast(' ')

    @Test
    fun differentPinsShowTheMistakeAndSaveNothing() = setup { session, _ ->
        type("new_pin", "2468")
        type("confirm_pin", "1357")
        tap("pin_setup_submit")
        compose.onNodeWithTag("confirm_pin_error", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("new_pin_error", useUnmergedTree = true).assertDoesNotExist()
        assertEquals(SessionScreen.DevicePin, session.screen)
        assertNull(session.runtime.enrollment)
        type("confirm_pin", "2468")
        compose.onNodeWithTag("confirm_pin_error", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aPinThatIsTooShortIsRefusedEvenWhenBothFieldsAgree() = setup { session, _ ->
        type("new_pin", "123")
        type("confirm_pin", "123")
        tap("pin_setup_submit")
        compose.onNodeWithTag("new_pin_error", useUnmergedTree = true).assertExists()
        assertNull(session.runtime.enrollment)
    }

    @Test
    fun matchingPinsKeepOnlySixDigitsAndReturnToTheCover() = setup { session, _ ->
        type("new_pin", "12a34-5678")
        type("confirm_pin", "12345678")
        tap("pin_setup_submit")
        waitFor { session.screen == SessionScreen.Cover }
        assertEquals("owner", session.runtime.enrollment?.uid)
        assertEquals(PinResult.Accepted, session.runtime.store.verify("owner", "123456"))
        assertNull(session.profile)
    }

    @Test
    fun backLeavesSetupWithoutSavingAPin() = setup { session, backs ->
        type("new_pin", "2468")
        type("confirm_pin", "2468")
        tap("onboarding_back")
        compose.runOnIdle {
            assertEquals(1, backs())
            assertNull(session.runtime.enrollment)
        }
    }

    @Test
    fun theRightPinOpensThePrivatePart() = lock { session ->
        unlock(session, "2468")
        waitFor { session.screen == SessionScreen.Safe }
        assertEquals("Synthetic user", session.profile?.fullName)
        assertEquals("owner", session.runtime.pinAuthorizedUid)
    }

    @Test
    fun aWrongPinSaysHowManyTriesAreLeftAndEmptiesTheField() = lock { session ->
        unlock(session, "1357")
        assertEquals(SessionScreen.Pin, session.screen)
        assertEquals(
            app.resources.getQuantityString(R.plurals.ui_incorrect_pin_value_attempts_remaining, 4, 4),
            session.account.message,
        )
        assertEquals("0/4", entered())
        assertNull(session.runtime.pinAuthorizedUid)
        assertNull(session.profile)
    }

    @Test
    fun anUnfinishedPinIsNotCountedAsATry() = lock { session ->
        unlock(session, "24")
        assertEquals(app.getString(R.string.enter_your_pin), session.account.message)
        assertEquals("2/4", entered())
        assertTrue(session.runtime.store.attempts("owner").isEmpty())
        unlock(session, "68")
        waitFor { session.screen == SessionScreen.Safe }
    }

    @Test
    fun theFifthWrongPinClosesThePageAndTheRightPinStaysLockedOut() = lock { session ->
        repeat(4) { unlock(session, "1357") }
        assertEquals(SessionScreen.Pin, session.screen)
        compose.onNodeWithTag("unlock_pin").performScrollTo().performTextInput("1357")
        tap("unlock_submit")
        waitFor { session.screen == SessionScreen.Cover }
        compose.runOnIdle { session.runtime.access.beginDiscreetEntry() }
        compose.waitForIdle()
        compose.onNodeWithTag("unlock_pin").performScrollTo().performTextInput("2468")
        tap("unlock_submit")
        waitFor { session.screen == SessionScreen.Cover }
        assertNull(session.runtime.pinAuthorizedUid)
        assertNull(session.profile)
    }

    @Test
    fun backReturnsToTheCoverAndTheOldPageCanNoLongerUnlock() = lock { session ->
        val old = session.pinChallengeVersion
        compose.runOnIdle { session.navigation.back() }
        compose.waitForIdle()
        assertEquals(SessionScreen.Cover, session.screen)
        compose.onNodeWithTag("unlock_pin").assertDoesNotExist()
        compose.runOnIdle {
            session.runtime.access.beginDiscreetEntry()
            session.account.submitPin("2468", old)
            assertEquals(false, session.account.busy)
        }
        assertEquals(SessionScreen.Pin, session.screen)
        assertNull(session.runtime.pinAuthorizedUid)
    }

    @Test
    fun quickExitWhileThePinIsCheckedNeverOpensThePrivatePart() = lock { session ->
        compose.onNodeWithTag("unlock_pin").performScrollTo().performTextInput("2468")
        compose.runOnIdle {
            session.account.submitPin("2468")
            session.navigation.quickExit()
        }
        compose.waitForIdle()
        assertEquals(SessionScreen.Cover, session.screen)
        assertNull(session.runtime.pinAuthorizedUid)
        assertNull(session.profile)
        // The next visit starts with an empty field and still works.
        compose.runOnIdle { session.runtime.access.beginDiscreetEntry() }
        compose.waitForIdle()
        assertEquals("0/4", entered())
        unlock(session, "2468")
        waitFor { session.screen == SessionScreen.Safe }
        assertNotNull(session.profile)
    }

    @Test
    fun aPhoneWithoutLockOrPinExplainsItAndOffersNoField() = lock { session ->
        compose.runOnIdle { session.runtime.enrollment = DeviceEnrollment("owner", "", hasAppPin = false) }
        // The account is not screen state, so opening the entry again shows the change.
        compose.runOnIdle {
            session.navigation.quickExit()
            session.runtime.access.beginDiscreetEntry()
        }
        compose.waitForIdle()
        compose.onNodeWithTag("missing_backup_pin").assertExists()
        compose.onNodeWithTag("unlock_pin").assertDoesNotExist()
    }
}
