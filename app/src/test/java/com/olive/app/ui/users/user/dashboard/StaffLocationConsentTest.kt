// The question comes once, both answers are equal, and the emergency button and Quick Exit stay reachable.
package com.olive.app.ui.users.user.dashboard

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.database.DatabaseReference
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.location.LiveLocationCleanup
import com.olive.app.location.StaffLocationChoice
import com.olive.app.location.StaffLocationSharing
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.UiSessionHandle
import com.olive.app.support.createUiTestSession
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class StaffLocationConsentTest {
    @get:Rule
    val compose = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication()
    @Volatile
    private var answer: () -> Task<Void> = { Tasks.forResult(null) }
    private var permissionRequests = 0
    private val state get() = StaffLocationSharing.state(app, "owner")

    @Before
    fun connect() {
        val reference = mock(DatabaseReference::class.java, Answer { call ->
            when (call.method.name) {
                "child" -> call.mock
                "setValue", "updateChildren" -> answer()
                else -> RETURNS_DEFAULTS.answer(call)
            }
        })
        StaffLocationSharing.root = { reference }
        LiveLocationCleanup.signedInUid = { "owner" }
    }

    @After
    fun forget() {
        LiveLocationCleanup.signedInUid = { null }
        StaffLocationSharing.root = { com.olive.app.data.location.LocationDatabase.instance().reference }
        app.getSharedPreferences("olive_staff_location", 0).edit().clear().commit()
    }

    private fun show(role: AccountRole = AccountRole.USER, settings: Boolean = false, test: (UiSessionHandle) -> Unit) =
        createUiTestSession(role = role, localMode = false).use { handle ->
            handle.session.runtime.state.profile =
                UserProfile("test_user", "Test User", "", "", "2000-01-01", "English", "", "", "")
            val request: suspend () -> Boolean = { permissionRequests++; true }
            compose.setContent {
                OliveUiTestHost {
                    CompositionLocalProvider(LocalBackgroundLocationPermissionRequest provides request) {
                        if (settings) androidx.compose.foundation.layout.Column { StaffLocationSetting(handle.session) }
                        else PrivateFrame(handle.session, exit = {}) {
                            StaffLocationQuestion(handle.session) { Text("Home", Modifier.testTag("home")) }
                        }
                    }
                }
            }
            test(handle)
        }

    private fun waitFor(tag: String) = compose.waitUntil(5_000) {
        compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun theQuestionWaitsForTheServerThenNotNowBringsHomeBackForGood() {
        show {
            compose.onNodeWithTag("home").assertExists()
            compose.runOnIdle { StaffLocationSharing.consentSeen(app, "owner", agreed = false) }
            waitFor("staff_location_question")
            for (text in listOf(R.string.staff_location_who, R.string.staff_location_when, R.string.staff_location_emergency,
                R.string.staff_location_off_how)) compose.onNodeWithText(app.getString(text)).assertExists()
            compose.onNodeWithTag("home").assertDoesNotExist()
            compose.onNodeWithTag("support_emergency").assertExists()
            compose.onNodeWithTag("quick_exit").assertExists()
            compose.onNodeWithTag("staff_location_not_now").performScrollTo().performClick()
            waitFor("home")
            assertEquals(StaffLocationChoice.OFF, state.choice)
            compose.runOnIdle { StaffLocationSharing.consentSeen(app, "owner", agreed = false) }
            compose.onNodeWithTag("staff_location_question").assertDoesNotExist()
            assertEquals(0, permissionRequests)
        }
    }

    @Test
    fun anEmergencyIsNeverCoveredByTheQuestion() {
        StaffLocationSharing.consentSeen(app, "owner", agreed = false)
        show {
            waitFor("staff_location_question")
            compose.runOnIdle { StaffLocationSharing.emergencyPressed(app, "owner") }
            waitFor("home")
        }
    }

    @Test
    fun otherRolesAreNeverAsked() {
        StaffLocationSharing.consentSeen(app, "owner", agreed = false)
        show(role = AccountRole.SAFE_CONTACT) {
            compose.onNodeWithTag("home").assertExists()
            compose.onNodeWithTag("staff_location_question").assertDoesNotExist()
        }
    }

    @Test
    fun aFailedAnswerIsSaidAndOnlyASavedOneAsksForLocationAllTheTime() {
        StaffLocationSharing.consentSeen(app, "owner", agreed = false)
        show {
            waitFor("staff_location_question")
            answer = { Tasks.forException(java.io.IOException("Permission denied")) }
            compose.onNodeWithTag("staff_location_agree").performScrollTo().performClick()
            waitFor("staff_location_result")
            compose.waitUntil(5_000) { state.choice == StaffLocationChoice.OFF }
            compose.onNodeWithTag("staff_location_result")
                .assertTextEquals(app.getString(R.string.staff_location_not_saved))
            compose.onNodeWithTag("background_location_continue").assertDoesNotExist()
            answer = { Tasks.forResult(null) }
            compose.onNodeWithTag("staff_location_agree").performScrollTo().performClick()
            waitFor("background_location_continue")
            assertEquals(StaffLocationChoice.ON, state.choice)
            compose.onNodeWithTag("home").assertExists()
            assertEquals(0, permissionRequests)
            compose.onNodeWithTag("background_location_continue").performClick()
            compose.waitForIdle()
            assertEquals(1, permissionRequests)
        }
    }

    @Test
    fun theSwitchTurnsOffAtOnceAndSaysThatItIsNotConfirmed() {
        StaffLocationSharing.consentSeen(app, "owner", agreed = true)
        answer = { Tasks.forException(java.io.IOException("offline")) }
        show(settings = true) {
            compose.onNodeWithTag("staff_location_switch").assertIsOn().performClick()
            compose.waitUntil(5_000) { state.choice == StaffLocationChoice.REMOVING }
            compose.waitForIdle()
            compose.onNodeWithTag("staff_location_switch").assertIsOff()
            compose.onNodeWithText(app.getString(R.string.staff_location_setting_removing)).assertExists()
            // Turning it on again shows the whole question first.
            compose.onNodeWithTag("staff_location_switch").performClick()
            waitFor("staff_location_agree")
            compose.onNodeWithText(app.getString(R.string.staff_location_when)).assertExists()
            assertEquals(StaffLocationChoice.REMOVING, state.choice)
        }
    }
}
