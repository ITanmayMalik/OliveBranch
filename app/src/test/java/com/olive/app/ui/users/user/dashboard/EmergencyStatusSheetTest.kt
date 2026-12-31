package com.olive.app.ui.users.user.dashboard

import android.Manifest
import android.app.Application
import android.location.LocationManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.emergency.EmergencyLocationState
import com.olive.app.data.emergency.PendingEmergency
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.EmergencyReportState
import com.olive.app.ui.session.EmergencyStatus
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
class EmergencyStatusSheetTest {
    @get:Rule
    val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()

    @Test
    fun alertLocationAndPdfAreReportedSeparately() {
        val sent = PendingEmergency("id", "owner", System.currentTimeMillis(), confirmed = true, adminCount = 2)
        var status by mutableStateOf(EmergencyStatus(sent, report = EmergencyReportState.FAILED))
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Home).use { handle ->
            compose.setContent {
                OliveUiTestHost { EmergencyStatusSheet(handle.session, status, sending = false, onSend = {}, dismiss = {}) }
            }
            fun line(tag: String, text: Int) = compose.onNodeWithTag(tag).assertTextEquals(app.getString(text))
            line("emergency_alert_status", R.string.emergency_status_sent_admins)
            line("emergency_pdf_status", R.string.emergency_status_pdf_failed)
            line("emergency_location_status", R.string.emergency_status_location_not_allowed)
            line("emergency_no_services", R.string.emergency_status_no_services)
            compose.onNodeWithTag("emergency_send_now").assertDoesNotExist()

            status = status.copy(alert = sent.copy(adminCount = 0))
            line("emergency_alert_status", R.string.emergency_status_nobody)
            status = status.copy(alert = sent.copy(adminCount = null))
            line("emergency_alert_status", R.string.emergency_status_sent_unknown)
            status = EmergencyStatus(sent.copy(confirmed = false, adminCount = null, maybeArrived = true))
            line("emergency_alert_status", R.string.emergency_status_unconfirmed)
            compose.onNodeWithTag("emergency_send_now").assertExists()
        }
    }

    @Test
    fun theLocationLineNamesWhyNothingIsShared() {
        val phone = shadowOf(app)
        val manager = shadowOf(app.getSystemService(LocationManager::class.java))
        assertEquals(EmergencyLocationState.NOT_ALLOWED, EmergencyLocationState.of(app))
        phone.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        val active = app.getSharedPreferences("olive_admin_location", 0)
        active.edit().putBoolean("active", true).commit()
        // The service may run, but it gets no precise position, so "keeps trying" would be a false hope.
        assertEquals(EmergencyLocationState.APPROXIMATE, EmergencyLocationState.of(app))
        active.edit().clear().commit()
        phone.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        assertEquals(EmergencyLocationState.ONLY_IN_USE, EmergencyLocationState.of(app))
        phone.grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        manager.setLocationEnabled(false)
        assertEquals(EmergencyLocationState.PHONE_OFF, EmergencyLocationState.of(app))
        manager.setLocationEnabled(true)
        assertEquals(EmergencyLocationState.NOT_RUNNING, EmergencyLocationState.of(app))
        app.getSharedPreferences("olive_admin_location", 0).edit().putBoolean("active", true).commit()
        // The service runs, but the server has not accepted a position yet.
        assertEquals(EmergencyLocationState.TRYING, EmergencyLocationState.of(app))
        assertEquals(EmergencyLocationState.ON, EmergencyLocationState.of(app, accepted = true))
        // An alert sent from the open app or a cover does share, but Android can end it.
        phone.denyPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        assertEquals(EmergencyLocationState.ON_LIMITED, EmergencyLocationState.of(app, accepted = true))
    }
}
