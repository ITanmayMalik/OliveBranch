// Checks that the fake call page rings or waits only when it can, and says exactly why when it cannot.
package com.olive.app.ui.users.user.fakecall

import android.app.AlarmManager
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.telecom.TelecomManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.R
import com.olive.app.data.fakecall.FakeCallFailure
import com.olive.app.data.fakecall.FakeCallScheduler
import com.olive.app.data.fakecall.FakeCallStore
import com.olive.app.data.fakecall.FakeCallTelecom
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.LocalSafeSystemLauncher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

// Android 14, because the test phone cannot list calling accounts the way Android 15 does.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34], qualifiers = "w412dp-h915dp")
class FakeCallScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = RuntimeEnvironment.getApplication()
    private val telecom get() = shadowOf(app.getSystemService(TelecomManager::class.java))
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    /** Calls that would ring. The page also adds silent checks of the calling account. */
    private val rung get() = telecom.allIncomingCalls.filter { !it.extras.getBoolean(FakeCallTelecom.EXTRA_CHECK) }

    @Before
    fun phoneWithCalling() {
        shadowOf(app.packageManager).setSystemFeature("android.software.telecom", true)
        telecom.setDefaultDialerPackage("com.android.dialer")
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After
    fun clear() {
        FakeCallScheduler.cancel(app)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
    }

    private fun show(accountOn: Boolean = true, open: (Intent) -> Boolean = { true }, check: () -> Unit) {
        if (accountOn) FakeCallStore.saveRegistered(app)
        createUiTestSession().use { handle ->
            compose.setContent {
                OliveUiTestHost { CompositionLocalProvider(LocalSafeSystemLauncher provides open) { FakeCallScreen(handle.session) } }
            }
            compose.waitForIdle()
            check()
        }
    }

    private fun tap(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
    private fun type(tag: String, value: String) = compose.onNodeWithTag(tag).performScrollTo().performTextReplacement(value)
    private fun text(id: Int) = app.getString(id, FakeCallTelecom.accountLabel(app))
    private fun exists(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
    private fun missing(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).assertDoesNotExist()

    @Test
    fun ringNowRingsWithTheCleanedNumberAndClearsTheLastFailure() = show {
        compose.runOnIdle { FakeCallStore.saveFailure(app, FakeCallFailure.OnAnotherCall) }
        exists("fake_call_last_failure")
        type("fake_call_number", "(780) 555-0123")
        type("fake_call_name", " Mom ")
        tap("fake_call_start")
        compose.waitForIdle()
        val extras = rung.single().extras
        @Suppress("DEPRECATION")
        val address = extras.getParcelable<Uri>(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS)
        assertEquals("tel:7805550123", address.toString())
        assertEquals("Mom", extras.getString(FakeCallTelecom.EXTRA_NAME))
        assertNull(FakeCallStore.pending(app))
        missing("fake_call_problem")
        missing("fake_call_last_failure")
    }

    @Test
    fun aLaterCallWaitsAndCanBeCancelled() = show {
        type("fake_call_number", "7805550123")
        tap("fake_call_when_HalfMinute")
        val before = System.currentTimeMillis()
        tap("fake_call_start")
        compose.waitForIdle()
        val pending = checkNotNull(FakeCallStore.pending(app))
        assertEquals("7805550123", pending.number)
        assertTrue(pending.ringAt - before in 30_000L..45_000L)
        assertEquals(pending.ringAt, alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(rung.isEmpty())
        exists("fake_call_pending")
        missing("fake_call_start")
        tap("fake_call_cancel")
        compose.waitForIdle()
        assertNull(FakeCallStore.pending(app))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        exists("fake_call_start")
    }

    @Test
    fun emptyAndEmergencyNumbersNeverRing() = show {
        tap("fake_call_start")
        exists("fake_call_number_error")
        type("fake_call_number", "911")
        missing("fake_call_number_error")
        tap("fake_call_start")
        compose.onNodeWithTag("fake_call_number_error", useUnmergedTree = true)
            .assertTextEquals(text(R.string.fb_fakecall_error_emergency))
        tap("fake_call_when_HalfMinute")
        tap("fake_call_start")
        compose.waitForIdle()
        assertTrue(rung.isEmpty())
        assertNull(FakeCallStore.pending(app))
    }

    @Test
    fun aCallingAccountThatIsOffIsExplainedAndNothingIsSet() = show(accountOn = false) {
        exists("fake_call_setup")
        type("fake_call_number", "7805550123")
        tap("fake_call_when_HalfMinute")
        tap("fake_call_start")
        compose.onNodeWithTag("fake_call_problem").assertTextEquals(text(R.string.fb_fakecall_error_not_enabled))
        assertNull(FakeCallStore.pending(app))
        assertTrue(rung.isEmpty())
    }

    @Test
    fun setupTriesTheSecondSettingsPageBeforeItGivesUp() {
        val tried = mutableListOf<Intent>()
        var available = 2
        show(accountOn = false, open = { tried += it; tried.size == available }) {
            tap("fake_call_open_accounts")
            compose.runOnIdle {
                assertEquals(2, tried.size)
                assertEquals(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS, tried.last().action)
                assertTrue(FakeCallStore.registered(app))
                tried.clear()
                available = -1
            }
            missing("fake_call_problem")
            tap("fake_call_open_accounts")
            compose.onNodeWithTag("fake_call_problem").assertTextEquals(text(R.string.fb_fakecall_error_accounts_page))
        }
    }

    @Test
    fun aPhoneWithoutAPhoneAppSaysSoAndDoesNotRing() {
        telecom.setDefaultDialerPackage(null)
        show {
            exists("fake_call_unavailable")
            type("fake_call_number", "7805550123")
            tap("fake_call_start")
            compose.onNodeWithTag("fake_call_problem").assertTextEquals(text(R.string.fb_fakecall_error_no_phone_app))
            assertTrue(rung.isEmpty())
        }
    }

    @Test
    fun theExactAlarmNoticeAppearsOnlyForALaterCall() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        show {
            missing("fake_call_exact")
            tap("fake_call_when_OneMinute")
            exists("fake_call_exact")
            tap("fake_call_when_Now")
            missing("fake_call_exact")
        }
    }
}
