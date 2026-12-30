// The request card in a real session: it shares only after a tap, only with the person who asked, and only for a User.
package com.olive.app.ui.users.shared.messaging

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.Friend
import com.olive.app.data.messaging.isLocationRequest
import com.olive.app.data.messaging.locationRequestBody
import com.olive.app.location.AlwaysLocationSharing
import com.olive.app.location.AlwaysShareRow
import com.olive.app.location.LiveLocationCleanup
import com.olive.app.location.OpenedShare
import com.olive.app.security.EncryptionUtils
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.UiSessionHandle
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.camera.AttachmentPicker
import com.olive.app.ui.users.shared.navigation.SafePage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class LocationRequestWiringUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private val hour = 60 * 60_000L
    private val asker = Friend("friend--owner", "friend", "sam")
    private val other = Friend("other--owner", "other", "alex")

    /** Contact and duration of every share that was opened on the stand-in for the server. */
    private val opened = mutableListOf<Pair<String, Long>>()
    private var follows = 0

    private fun chat(type: String = "DIRECT", vararg people: String = arrayOf("friend", "owner")) = ChatConversation(
        id = "chat", friendshipId = asker.friendshipId, participantIds = people.toList(),
        participantUsernames = people.associateWith { it }, type = type,
    )

    private fun request(id: String = "ask", sender: String = "friend", age: Long = 0L) = ChatMessage(
        id, sender, sender, locationRequestBody("Can you share your location with me?"), System.currentTimeMillis() - age,
    )

    private fun session(role: AccountRole = AccountRole.USER): UiSessionHandle {
        val handle = createUiTestSession(role = role, page = SafePage.Messages, localMode = false)
        runBlocking {
            doAnswer { call ->
                opened += call.getArgument<Friend>(1).uid to call.getArgument<Long>(3)
                val duration = call.getArgument<Long>(3)
                OpenedShare(EncryptionUtils.generateSymmetricKey(), if (duration > 0L) System.currentTimeMillis() + duration else 0L)
            }.`when`(handle.locations).openAlwaysShare(anyString(), any(Friend::class.java) ?: asker, anyString(), anyLong())
        }
        doAnswer { follows++; ChatSubscription { follows-- } }.`when`(handle.locations)
            .observeAlwaysShares(anyString(), any<(List<AlwaysShareRow>) -> Unit>() ?: {})
        handle.session.runtime.state.apply {
            profile = UserProfile(username = "test_user", fullName = "Test User", role = role)
            friends = listOf(other, asker)
            activeConversation = chat()
        }
        return handle
    }

    private fun messagesWaiting(handle: UiSessionHandle) =
        handle.session.runtime.messageOutbox.held("owner").map { it.body } + handle.session.runtime.messageOutbox.all("owner").map { it.id }

    @Before
    fun setUp() {
        // Nobody is signed in at Firebase, so nothing here can reach a server.
        LiveLocationCleanup.signedInUid = { null }
    }

    @After
    fun tearDown() {
        for (name in listOf("olive_location_sharing", "olive_location_requests")) {
            context.getSharedPreferences(name, 0).edit().clear().commit()
        }
    }

    @Test
    fun onlyAnAnswerSharesAndOnlyWithThePersonWhoAsked() = session().use { handle ->
        val state = handle.session.runtime.state
        var message by mutableStateOf(request("one"))
        state.chatMessages = listOf(message)
        compose.setContent {
            OliveUiTestHost(locationGranted = true) {
                Column {
                    FollowSharingForRequests(handle.session, "owner")
                    LocationRequestMessage(message, handle.session, mine = false, inWindow = true)
                }
            }
        }
        // Showing the card and "Not now" share nothing, and "Not now" tells nobody.
        compose.onNodeWithTag("location_request_timed").assertExists()
        compose.runOnIdle { assertEquals(1, follows) }
        compose.onNodeWithTag("location_request_not_now").performClick()
        compose.onNodeWithText(context.getString(R.string.location_request_answered)).assertExists()
        compose.onNodeWithTag("location_request_timed").assertDoesNotExist()
        assertTrue(opened.isEmpty())

        fun askAgain(id: String) = compose.runOnIdle { message = request(id); state.chatMessages = listOf(message) }
        askAgain("two")
        compose.onNodeWithTag("location_request_timed").performClick()
        assertTrue(opened.isEmpty())
        compose.onNodeWithText(context.getString(R.string.location_one_hour)).performScrollTo().performClick()
        compose.waitUntil(5_000) { "friend" in AlwaysLocationSharing.on(context, "owner") }
        compose.waitUntil(5_000) { handle.session.locationMap.always.working == null }
        assertEquals(listOf("friend" to hour), opened)
        assertEquals(setOf("friend"), AlwaysLocationSharing.on(context, "owner").keys)

        // While that share runs, a new request offers no second one.
        askAgain("three")
        compose.onNodeWithText(context.getString(R.string.location_request_already, "sam")).assertExists()
        compose.onNodeWithTag("location_request_always").assertDoesNotExist()

        compose.runOnIdle {
            AlwaysLocationSharing.stop(context, "owner", "friend", AlwaysLocationSharing.on(context, "owner").getValue("friend"))
        }
        askAgain("four")
        compose.onNodeWithTag("location_request_always").performClick()
        assertEquals(1, opened.size)
        compose.onNodeWithTag("location_always_confirm").performClick()
        compose.waitUntil(5_000) { "friend" in AlwaysLocationSharing.on(context, "owner") }
        assertEquals(listOf("friend" to hour, "friend" to 0L), opened)
        assertEquals(setOf("friend"), AlwaysLocationSharing.on(context, "owner").keys)
        assertTrue(messagesWaiting(handle).isEmpty())
    }

    @Test
    fun nothingCanBeSharedFromARequestThatDoesNotCount() = session().use { handle ->
        val state = handle.session.runtime.state
        val valid = request()
        var message by mutableStateOf(valid)
        state.chatMessages = listOf(message)
        compose.setContent {
            OliveUiTestHost(locationGranted = true) {
                Column {
                    FollowSharingForRequests(handle.session, "owner")
                    LocationRequestMessage(message, handle.session, mine = message.senderUid == "owner", inWindow = true)
                }
            }
        }
        val buttons = listOf("timed", "always", "not_now").map { "location_request_$it" }
        fun check(name: String, offered: Boolean, change: () -> Unit) {
            compose.runOnIdle {
                state.accountRole = AccountRole.USER
                state.friends = listOf(other, asker)
                state.activeConversation = chat()
                message = valid
                change()
                state.chatMessages = listOf(message)
            }
            compose.waitForIdle()
            for (tag in buttons) {
                val shown = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
                assertEquals("$name $tag", if (offered) 1 else 0, shown)
            }
            assertEquals(name, if (offered) 1 else 0, follows)
        }
        check("valid", true) {}
        check("own", false) { message = request("own", sender = "owner") }
        check("someone else in the chat", false) { message = request("else", sender = "other") }
        check("not connected", false) { state.friends = listOf(other) }
        check("group", false) { state.activeConversation = chat("GROUP", "friend", "owner", "other") }
        check("support", false) { state.activeConversation = chat("SUPPORT") }
        check("closed", false) { state.activeConversation = chat().copy(closedAt = 1L) }
        check("old", false) { message = request("old", age = 24 * hour) }
        for (role in listOf(AccountRole.SAFE_CONTACT, AccountRole.STAFF, AccountRole.ADMIN)) check(role.name, false) { state.accountRole = role }
        check("valid again", true) {}
        assertTrue(opened.isEmpty())
        assertTrue(messagesWaiting(handle).isEmpty())
    }

    @Test
    fun onlyASafeContactInAChatWithOneConnectedPersonCanAsk() = session(AccountRole.SAFE_CONTACT).use { handle ->
        val state = handle.session.runtime.state
        assertEquals(asker, requestableFriend(handle.session))
        for (role in listOf(AccountRole.USER, AccountRole.STAFF, AccountRole.ADMIN)) {
            state.accountRole = role
            assertNull(role.name, requestableFriend(handle.session))
        }
        state.accountRole = AccountRole.SAFE_CONTACT
        for (wrong in listOf(chat("GROUP", "friend", "owner", "other"), chat("SUPPORT"), chat().copy(closedAt = 1L), null)) {
            state.activeConversation = wrong
            assertNull("${wrong?.type}", requestableFriend(handle.session))
        }
        state.activeConversation = chat()
        state.friends = listOf(other)
        assertNull(requestableFriend(handle.session))
        state.friends = listOf(other, asker)

        // The attachment menu follows the same answer.
        compose.mainClock.autoAdvance = false
        compose.setContent { OliveUiTestHost { AttachmentPicker(handle.session) {} } }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag("attachment_ask_location").assertExists()
        state.accountRole = AccountRole.USER
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithTag("attachment_ask_location").assertDoesNotExist()
    }

    @Test
    fun askingSendsOneRequestOnlyAfterTheQuestion() = session(AccountRole.SAFE_CONTACT).use { handle ->
        compose.setContent { OliveUiTestHost { LocationRequestDialog(handle.session, asker) {} } }
        compose.waitForIdle()
        assertTrue(messagesWaiting(handle).isEmpty())
        compose.onNodeWithTag("location_request_send").performClick()
        // Without the chat's key the message waits in the outbox, where it can be read here.
        compose.waitUntil(5_000) { handle.session.runtime.messageOutbox.held("owner").isNotEmpty() }
        assertTrue(isLocationRequest(handle.session.runtime.messageOutbox.held("owner").single().body))
    }
}
