package com.olive.app.ui.users.user.account

import android.app.Application
import android.app.KeyguardManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.Friend
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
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
class UserSettingsAndSecurityDeepActionsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun settingsEditorExercisesValidationErrorsTogglesAndTabs() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Settings, localMode = true).use { handle ->
            val session = handle.session
            val profile = UserProfile(
                username = "alex_u",
                fullName = "Alex User",
                dob = "1995-05-05",
                email = "alex@example.com",
                address = DeliveryAddress(line1 = "101 Jasper Ave", city = "Edmonton", province = "AB", postalCode = "T5J 1N8"),
                role = AccountRole.USER,
            )
            session.runtime.state.profile = profile

            compose.setContent {
                OliveUiTestHost {
                    SettingsEditor(session, profile)
                }
            }
            compose.waitForIdle()

            // Save valid profile
            compose.onNodeWithTag("save_settings").performScrollTo().performClick()
            // The password fields stay disabled until the save has finished.
            compose.waitUntil(5_000) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                !session.busy
            }
            compose.waitForIdle()

            // Switch to Password tab and exercise validation error shakes on change_password and change_trigger
            compose.onNodeWithTag("settings_tab_password").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("current_password").performScrollTo().performTextReplacement("cur")
            compose.onNodeWithTag("new_password").performScrollTo().performTextReplacement("short")
            compose.onNodeWithTag("change_password").performScrollTo().performClick()
            compose.waitForIdle()

            compose.onNodeWithTag("settings_trigger_phone_only").performScrollTo().assertExists()
            compose.onNodeWithTag("settings_trigger").performScrollTo().performTextReplacement("ab")
            compose.onNodeWithTag("change_trigger").performScrollTo().performClick()
            compose.waitForIdle()

            // Switch to Privacy tab and toggle recent_file_caching
            compose.onNodeWithTag("settings_tab_privacy").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("recent_file_caching").performScrollTo().performClick()
            compose.waitForIdle()

            // Switch to Permissions tab
            compose.onNodeWithTag("settings_tab_permissions").performClick()
            compose.waitForIdle()
        }
    }

    @Test
    fun contactEditorAndSafeEntrySettingsCoverAddEditRemoveAndTriggerSetup() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Contacts, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.state.friends = listOf(Friend("fr-1", "friend-uid-1", "trusted_friend"))
            val contact = SafeContact("c-1", "Sam Helper", "780-555-0199", safeToStay = false, linkedUid = "", relationship = "Sister")
            val profile = UserProfile(
                username = "alex_u",
                fullName = "Alex User",
                dob = "1995-05-05",
                address = DeliveryAddress(city = "Edmonton"),
                contacts = listOf(contact),
                role = AccountRole.USER,
            )
            session.runtime.state.profile = profile

            compose.setContent {
                OliveUiTestHost {
                    ContactEditor(session, profile)
                }
            }
            compose.waitForIdle()

            fun waitUntilNotBusy() {
                compose.waitUntil(5_000) {
                    org.robolectric.shadows.ShadowLooper.idleMainLooper()
                    !session.busy
                }
                compose.waitForIdle()
            }

            // The safe-to-stay badge beside the name is also its switch
            compose.onNodeWithTag("safe_to_stay_c-1").performScrollTo().assertIsOff().performClick()
            waitUntilNotBusy()
            assertEquals(true, session.profile!!.contacts.single().safeToStay)

            // Validation failure on empty form, then on details that are neither a phone number nor an email
            val saved = session.profile!!.contacts.size
            compose.onNodeWithTag("save_contact").performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(saved, session.profile!!.contacts.size)
            compose.onNodeWithTag("contact_details").performScrollTo().performTextReplacement("sam@")
            compose.onNodeWithTag("save_contact").performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(saved, session.profile!!.contacts.size)

            // Any single field is enough
            compose.onNodeWithTag("contact_details").performScrollTo().performTextReplacement("780-555-0123")
            compose.onNodeWithTag("save_contact").performScrollTo().performClick()
            waitUntilNotBusy()
            assertEquals("780-555-0123", session.profile!!.contacts.last().details)

            // Fill form and add contact
            compose.onNodeWithTag("contact_name").performScrollTo().performTextReplacement("Pat Helper")
            compose.onNodeWithTag("contact_details").performScrollTo().performTextReplacement("pat@example.com")
            compose.onNodeWithTag("contact_relationship").performScrollTo().performTextReplacement("Friend")
            compose.onNodeWithTag("save_contact").performScrollTo().performClick()
            waitUntilNotBusy()

            // Edit and cancel edit, then remove
            compose.onAllNodesWithText(context.getString(R.string.edit))[0].performScrollTo().performClick()
            compose.waitForIdle()
            compose.onNodeWithText(context.getString(R.string.cancel_edit)).performScrollTo().performClick()
            compose.waitForIdle()
            compose.onAllNodesWithText(context.getString(R.string.remove))[0].performScrollTo().performClick()
            waitUntilNotBusy()
        }
    }

    @Test
    fun editingAContactKeepsItsNameAndAcceptsDetailsSavedEarlier() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Contacts, localMode = true).use { handle ->
            val session = handle.session
            val profile = UserProfile(
                username = "alex_u",
                fullName = "Alex User",
                dob = "1995-05-05",
                address = DeliveryAddress(city = "Edmonton"),
                contacts = listOf(SafeContact("c-1", "Mom", "front desk", safeToStay = false, linkedUid = "", relationship = "Mom")),
                role = AccountRole.USER,
            )
            session.runtime.state.profile = profile
            compose.setContent { OliveUiTestHost { ContactEditor(session, session.profile!!) } }

            fun editAndSave(change: () -> Unit) {
                compose.onAllNodesWithText(context.getString(R.string.edit))[0].performScrollTo().performClick()
                compose.waitForIdle()
                change()
                compose.onNodeWithTag("save_contact").performScrollTo().performClick()
                compose.waitUntil(5_000) {
                    org.robolectric.shadows.ShadowLooper.idleMainLooper()
                    !session.busy
                }
                compose.waitForIdle()
            }
            editAndSave { }
            assertEquals("Mom", session.profile!!.contacts.single().name)
            editAndSave { compose.onNodeWithTag("contact_relationship").performScrollTo().performTextReplacement("Mother") }
            val saved = session.profile!!.contacts.single()
            assertEquals(listOf("Mom", "Mother", "front desk"), listOf(saved.name, saved.relationship, saved.details))
        }
    }

    @Test
    fun anAddressAloneSavesAContactThatCanBeOpenedOnTheMap() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Contacts, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.state.profile = UserProfile(username = "alex_u", fullName = "Alex User", role = AccountRole.USER)
            compose.setContent { OliveUiTestHost { ContactEditor(session, session.profile!!) } }

            compose.onNodeWithTag("contact_address").performScrollTo().performTextInput("100 Main St")
            compose.onNodeWithTag("save_contact").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                !session.busy
            }
            compose.waitForIdle()
            val saved = session.profile!!.contacts.single()
            assertEquals(listOf("100 Main St", "100 Main St", ""), listOf(saved.name, saved.address, saved.details))

            compose.onNodeWithTag("contact_directions_${saved.id}").performScrollTo().performClick()
            compose.waitForIdle()
            val request = session.locationMap.takeContactPlace()!!
            assertEquals("100 Main St", request.address)
            assertEquals(true, request.directions)
            assertEquals(null, session.locationMap.takeContactPlace())
        }
    }

    @Test
    fun missingAppPinIsOfferedAsASecondEntryMethod() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.enrollment = com.olive.app.security.DeviceEnrollment(
                "second-entry", "", AccountRole.USER, com.olive.app.security.SafeEntryMethod.DEVICE_LOCK, false,
            )
            var opened = 0
            compose.setContent {
                OliveUiTestHost {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SafeEntryMethodSettings(session) { opened++ }
                    }
                }
            }
            compose.onNodeWithTag("entry_use_pin").assertDoesNotExist()
            compose.onNodeWithTag("entry_add_pin").performScrollTo().performClick()
            compose.runOnIdle { org.junit.Assert.assertEquals(1, opened) }
        }
    }

    @Test
    fun safeEntryMethodAndTriggerSetupCoverSelectionsAndValidation() {
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        shadowOf(keyguard).setIsDeviceSecure(true)
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, localMode = true).use { handle ->
            val session = handle.session
            var showTrigger by mutableStateOf(false)
            compose.setContent {
                OliveUiTestHost {
                    if (!showTrigger) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            SafeEntryMethodSettings(session)
                        }
                    } else {
                        TriggerSetup(session)
                    }
                }
            }
            compose.waitForIdle()
            compose.onNodeWithTag("entry_use_device").performScrollTo()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithTag("entry_use_device").performClick()
            compose.mainClock.advanceTimeBy(250)
            showTrigger = true
            compose.mainClock.advanceTimeBy(250)
            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("trigger_setup_submit").performScrollTo().performClick()
            compose.waitForIdle()
        }
    }
}
