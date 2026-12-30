// Checks what the app lock page shows and hides for Safe Contacts, Staff and Admins.
package com.olive.app.ui.users.shared.auth

import android.app.Application
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.support.TestAndroidKeyStore
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.OliveRoot
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.callWithoutNames
import com.olive.app.ui.users.shared.navigation.shouldShowCallOverlay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class AppLockScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = RuntimeEnvironment.getApplication()

    private fun locked(role: AccountRole, pin: String?, check: (SessionViewModel) -> Unit) = TestAndroidKeyStore.install().use {
        createUiTestSession(role = role, fullName = "Private Name").use { handle ->
            val session = handle.session
            with(session.runtime) {
                store.enrollWithoutPin(
                    AccountIdentity("owner", "test_user"),
                    UserProfile(username = "test_user", fullName = "Private Name", dob = "2000-01-01", role = role),
                )
                if (pin != null) store.saveAppLock("owner", pin, null)
                enrollment = store.current()
                pinAuthorizedUid = null
                state.screen = SessionScreen.Portal
            }
            compose.mainClock.autoAdvance = false
            compose.setContent { OliveRoot(session, locationPermissionVersion = 0, closeApp = {}) }
            compose.mainClock.advanceTimeBy(500)
            check(session)
        }
    }

    private fun waitFor(check: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000L
        while (!check() && System.nanoTime() < end) {
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeBy(50)
            Thread.sleep(5)
        }
        assertTrue(check())
    }

    @Test
    fun aLockedAdminSeesOnlyThePinPageUntilItIsOpened() = locked(AccountRole.ADMIN, "4826") { session ->
        compose.onNodeWithText(app.getString(R.string.admin_panel)).assertDoesNotExist()
        compose.onNodeWithText("Private Name", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("app_lock_sign_out").performScrollTo().assertHasClickAction()
        compose.onNodeWithTag("app_lock_admin_warning").assertExists()
        session.appLock.submitPin("4826")
        waitFor { session.screen == SessionScreen.Portal }
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("app_lock_sign_out").assertDoesNotExist()
    }

    @Test
    fun anAccountWithoutALockIsAskedForThePasswordAndNotForANewPin() = locked(AccountRole.STAFF, null) { session ->
        compose.onNodeWithTag("app_lock_password").assertExists()
        compose.onNodeWithTag("app_lock_new_pin").assertDoesNotExist()
        compose.onNodeWithText(app.getString(R.string.staff_panel)).assertDoesNotExist()
        compose.runOnUiThread { session.appLock.allowSetup("owner") }
        waitFor { compose.onAllNodesWithTag("app_lock_new_pin").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("app_lock_new_pin").performTextInput("4826")
        compose.onNodeWithTag("app_lock_confirm_pin").performTextInput("4826")
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithTag("app_lock_save_pin").performScrollTo().performClick()
        waitFor { session.screen == SessionScreen.Portal }
    }

    @Test
    fun aCallOverTheLockShowsNoName() {
        assertTrue(shouldShowCallOverlay(SessionScreen.Locked, AccountRole.SAFE_CONTACT))
        assertFalse(shouldShowCallOverlay(SessionScreen.Locked, AccountRole.ADMIN))
        assertFalse(shouldShowCallOverlay(SessionScreen.Locked, AccountRole.USER))
        assertFalse(shouldShowCallOverlay(SessionScreen.Cover, AccountRole.SAFE_CONTACT))
        val call = VoipCall("call-1", "Private Name", "caller-1", emptyList(), callerName = "Private Name")
        for (state in listOf(
            VoipSessionState.Connecting(call), VoipSessionState.Active(call, microphoneMuted = true),
            VoipSessionState.Leaving(call), VoipSessionState.Error(call, "failed"), VoipSessionState.Idle,
        )) assertFalse(callWithoutNames(state).toString().contains("Private Name"))
    }
}
