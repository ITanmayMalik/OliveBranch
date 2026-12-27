// Trusted contacts: editing keeps sharing choices, removing clears the form, and the list is capped.
package com.olive.app.ui.users.user.account

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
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
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.Friend
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class TrustedContactsEditingUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    private fun show(contacts: List<SafeContact>, block: (SessionViewModel) -> Unit) {
        createUiTestSession(screen = SessionScreen.Safe, page = SafePage.Contacts, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.state.friends = listOf(Friend("pair", "friend-uid", "trusted_friend"))
            session.runtime.state.profile =
                UserProfile(username = "alex_u", fullName = "Alex User", contacts = contacts, role = AccountRole.USER)
            compose.setContent { OliveUiTestHost { ContactEditor(session, session.profile!!) } }
            block(session)
        }
    }

    private fun settle(session: SessionViewModel) {
        compose.waitUntil(5_000) {
            ShadowLooper.idleMainLooper()
            !session.busy
        }
        compose.waitForIdle()
    }

    private fun editFirst() {
        compose.onAllNodesWithText(context.getString(R.string.edit))[0].performScrollTo().performClick()
        compose.waitForIdle()
    }

    private fun typed(tag: String) =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun save(session: SessionViewModel) {
        compose.onNodeWithTag("save_contact").performScrollTo().performClick()
        settle(session)
    }

    @Test
    fun editingKeepsSafeToStayAndTheLinkedAccount() {
        val contact = SafeContact("c-1", "Sam", "780-555-0199", safeToStay = true, linkedUid = "friend-uid")
        show(listOf(contact)) { session ->
            // A linked safe-to-stay person can be found on the map, but has no address to route to.
            compose.onNodeWithTag("contact_map_c-1").assertExists()
            compose.onNodeWithTag("contact_directions_c-1").assertDoesNotExist()
            editFirst()
            compose.onNodeWithTag("contact_relationship").performScrollTo().performTextInput("Sister")
            save(session)

            val saved = session.profile!!.contacts.single()
            assertEquals("c-1", saved.id)
            assertEquals("Sister", saved.relationship)
            assertEquals(true, saved.safeToStay)
            assertEquals("friend-uid", saved.linkedUid)
        }
    }

    @Test
    fun cancellingAnEditLeavesTheContactAloneAndEmptiesTheForm() {
        val contact = SafeContact("c-1", "Sam", "780-555-0199")
        show(listOf(contact)) { session ->
            editFirst()
            compose.onNodeWithTag("contact_name").performScrollTo().performTextReplacement("Someone Else")
            compose.onNodeWithText(context.getString(R.string.cancel_edit)).performScrollTo().performClick()
            compose.waitForIdle()

            assertEquals("", typed("contact_name"))
            assertEquals("", typed("contact_details"))
            assertEquals(listOf(contact), session.profile!!.contacts)
        }
    }

    @Test
    fun removingTheContactBeingEditedClearsTheForm() {
        show(listOf(SafeContact("c-1", "Sam", "780-555-0199"))) { session ->
            editFirst()
            assertEquals("780-555-0199", typed("contact_details"))
            compose.onNodeWithText(context.getString(R.string.remove)).performScrollTo().performClick()
            settle(session)

            assertEquals(emptyList<SafeContact>(), session.profile!!.contacts)
            assertEquals("", typed("contact_details"))
            compose.onNodeWithText(context.getString(R.string.cancel_edit)).assertDoesNotExist()
            compose.onNodeWithTag("contacts_hint").assertExists()
        }
    }

    @Test
    fun aFullListRefusesNewContactsButStillAllowsEdits() {
        val contacts = List(100) { SafeContact("c-$it", "Person $it", "780-555-0100") }
        show(contacts) { session ->
            compose.onNodeWithTag("contact_name").performScrollTo().performTextInput("One Too Many")
            save(session)
            assertEquals(contacts, session.profile!!.contacts)
            assertEquals(context.getString(R.string.you_can_save_up_to_25_contacts), session.message)

            editFirst()
            compose.onNodeWithTag("contact_name").performScrollTo().performTextReplacement("Renamed")
            save(session)
            assertEquals(100, session.profile!!.contacts.size)
            assertEquals("Renamed", session.profile!!.contacts.first().name)
        }
    }
}
