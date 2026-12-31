package com.olive.app.ui.users.user.dashboard

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EmergencyActionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bothButtonsSayTheAlertWasNotSentWithoutAskingForLocation() {
        createUiTestSession().use { handle ->
            val session = handle.session
            session.runtime.state.profile = UserProfile("test_user", "Test User", "", "", "2000-01-01", "English", "", "", "")
            var requests = 0
            val denied: suspend () -> Boolean = {
                requests++
                false
            }
            compose.setContent {
                OliveUiTestHost {
                    CompositionLocalProvider(
                        LocalLocationPermissionRequest provides denied,
                        LocalEmergencyLocationPermissionRequest provides denied,
                    ) {
                        PrivateFrame(session, exit = {}) {}
                    }
                }
            }
            // This session has no online account, so nothing can be saved or sent.
            for (menu in listOf(false, true)) {
                if (menu) compose.onNodeWithTag("support_menu_toggle").performClick()
                compose.onNodeWithTag("support_emergency").performClick()
                compose.onNodeWithTag("emergency_open_documents").assertDoesNotExist()
                val notSent = RuntimeEnvironment.getApplication().getString(R.string.emergency_status_not_sent)
                compose.onNodeWithTag("emergency_alert_status").assertTextEquals(notSent)
                compose.onNodeWithTag("emergency_no_services").assertExists()
                compose.onNodeWithTag("emergency_result_ok").performScrollTo().performClick()
                compose.waitForIdle()
                compose.runOnIdle {
                    assertEquals(0, requests)
                }
            }
        }
    }
}
