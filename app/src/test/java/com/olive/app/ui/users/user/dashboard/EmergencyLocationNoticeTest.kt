// Checks that a limited emergency location is explained in the private area, with the right Android setting.
package com.olive.app.ui.users.user.dashboard

import android.Manifest
import android.app.Application
import android.content.Intent
import android.location.LocationManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.emergency.PendingEmergency
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.EmergencyStatus
import com.olive.app.ui.users.shared.navigation.LocalSafeSystemLauncher
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class EmergencyLocationNoticeTest {
    @get:Rule
    val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    private val phone get() = shadowOf(app)
    private val location get() = shadowOf(app.getSystemService(LocationManager::class.java))
    private val opened = mutableListOf<Intent>()
    private val asked = mutableListOf<String>()

    private fun show() {
        compose.setContent {
            OliveUiTestHost {
                CompositionLocalProvider(
                    LocalSafeSystemLauncher provides { opened += it; true },
                    LocalLocationPermissionRequest provides {
                        asked += "location"
                        phone.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
                        true
                    },
                    LocalBackgroundLocationPermissionRequest provides {
                        asked += "background"
                        phone.grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                        true
                    },
                ) { Column { EmergencyLocationNotice() } }
            }
        }
    }

    private fun says(text: Int) = compose.onNodeWithText(app.getString(text), substring = true).assertExists()
    private fun fix() = compose.onNodeWithTag("emergency_location_fix").assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()

    @Test
    fun eachLimitIsExplainedWithTheRightSettingUntilNothingIsLimited() {
        location.setLocationEnabled(true)
        show()
        says(R.string.sos_location_not_allowed)
        fix()
        compose.waitForIdle()
        assertEquals(listOf("location"), asked)

        says(R.string.sos_location_approximate)
        fix()
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened.last().action)
        assertEquals("package:${app.packageName}", opened.last().dataString)

        // Changes made outside the app are noticed without leaving the page.
        phone.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        location.setLocationEnabled(false)
        compose.mainClock.advanceTimeBy(6_000)
        says(R.string.sos_location_phone_off)
        fix()
        assertEquals(Settings.ACTION_LOCATION_SOURCE_SETTINGS, opened.last().action)

        location.setLocationEnabled(true)
        compose.mainClock.advanceTimeBy(6_000)
        says(R.string.sos_location_in_use)
        fix()
        compose.waitForIdle()
        assertEquals(listOf("location", "background"), asked)
        compose.onNodeWithTag("emergency_location_limit").assertDoesNotExist()
    }

    @Test
    fun theStatusAfterSendingShowsTheLimitAndSendingStaysPossible() {
        var sends = 0
        phone.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        location.setLocationEnabled(true)
        val waiting = PendingEmergency("id", "owner", System.currentTimeMillis())
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Home).use { handle ->
            compose.setContent {
                OliveUiTestHost {
                    EmergencyStatusSheet(handle.session, EmergencyStatus(waiting), sending = false, onSend = { sends++ }, dismiss = {})
                }
            }
            says(R.string.sos_location_status_approximate)
            compose.onNodeWithTag("emergency_location_limit").assertExists()
            compose.onNodeWithTag("emergency_send_now").assertIsEnabled().performClick()
            assertEquals(1, sends)
        }
    }
}
