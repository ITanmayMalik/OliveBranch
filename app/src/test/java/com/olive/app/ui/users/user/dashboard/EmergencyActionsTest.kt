package com.olive.app.ui.users.user.dashboard

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.google.firebase.auth.FirebaseAuth
import com.olive.app.data.account.UserProfile
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EmergencyActionsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun bothButtonsStartReportBeforeAnyLocationRequest() {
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
            // Stop at the controller's first auth check, before the alert can be sent.
            val auth = mock(FirebaseAuth::class.java)
            mockStatic(FirebaseAuth::class.java).use { firebase ->
                firebase.`when`<FirebaseAuth> { FirebaseAuth.getInstance() }.thenReturn(auth)
                for (menu in listOf(false, true)) {
                    if (menu) compose.onNodeWithTag("support_menu_toggle").performClick()
                    compose.onNodeWithTag("support_emergency").performClick()
                    compose.onNodeWithTag("emergency_open_documents").assertDoesNotExist()
                    compose.onNodeWithTag("emergency_result_ok").performClick()
                    compose.waitForIdle()
                    compose.runOnIdle {
                        assertNotNull(session.documents.state.error)
                        assertEquals(0, requests)
                    }
                }
                verify(auth, times(2)).currentUser
            }
        }
    }
}
