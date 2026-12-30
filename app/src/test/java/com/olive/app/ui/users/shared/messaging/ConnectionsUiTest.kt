package com.olive.app.ui.users.shared.messaging

import android.app.Application
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.*
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.ConnectionRequest
import com.olive.app.ui.session.ConnectionResult
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ConnectionsUiTest {
    @get:Rule
    val compose = createComposeRule()
    private val bob = ConnectionPerson("bob", "bob_b")
    private val request = ConnectionRequest(bob, block = true)

    private fun says(part: String) = compose.onNodeWithText(part, substring = true).assertExists()

    @Test
    fun theQuestionListsWhatEndsAndWarnsCalmly() {
        compose.setContent { OliveUiTestHost { ConnectionQuestion(request, AccountRole.USER, false, false, {}, {}) } }
        listOf(
            "Live location", "private chat and calls", "safety plans", "Notes, photos", "Check-in timer", "invite codes",
            "SOS keeps working", "they may notice", "fear them",
        ).forEach(::says)
        compose.onNodeWithTag("connection_confirm").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("connection_unfinished").assertDoesNotExist()
    }

    @Test
    fun aSafeContactIsNotToldAboutSosAndAFailureIsPlain() {
        compose.setContent { OliveUiTestHost { ConnectionQuestion(request, AccountRole.SAFE_CONTACT, false, true, {}, {}) } }
        compose.onNodeWithText("SOS", substring = true).assertDoesNotExist()
        says("This is not finished")
        says("Try again")
    }

    @Test
    fun nothingCanBePressedTwiceWhileItWorks() {
        compose.setContent { OliveUiTestHost { ConnectionQuestion(request, AccountRole.USER, true, false, {}, {}) } }
        compose.onNodeWithTag("connection_confirm").assertIsNotEnabled()
        compose.onNodeWithTag("connection_cancel").assertIsNotEnabled()
    }

    @Test
    fun quickExitWorksOverTheQuestionEvenWhileItWorks() {
        var left = 0
        compose.setContent {
            OliveUiTestHost {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.olive.app.ui.users.shared.navigation.LocalQuickExit provides { left++ },
                ) { ConnectionQuestion(request, AccountRole.USER, true, false, {}, {}) }
            }
        }
        compose.onNodeWithTag("sheet_quick_exit").performClick()
        compose.runOnIdle { assertEquals(1, left) }
    }

    @Test
    fun theResultNamesGroupsAndTheStoppedTimer() {
        val end = ConnectionEnd(listOf(listOf("bob_b", "cy")), CheckInAfterRemoval.NOBODY_LEFT)
        compose.setContent { OliveUiTestHost { ConnectionDone(ConnectionResult(request, end)) {} } }
        says("bob_b, cy")
        says("To leave a group")
        compose.onNodeWithTag("connection_done_checkin").assertExists()
    }

    @Test
    fun theContactMenuLeadsToTheQuestionButNotOverACover() {
        createUiTestSession(screen = SessionScreen.Cover, localMode = false).use { handle ->
            val session = handle.session
            val state = session.runtime.connections
            compose.setContent { OliveUiTestHost { ConnectionDialogs(session) } }
            compose.waitForIdle()
            compose.runOnIdle { state.choosing = bob }
            compose.onNodeWithTag("connection_remove").assertDoesNotExist()
            compose.runOnIdle {
                session.runtime.pinAuthorizedUid = "owner"
                session.runtime.pinAuthorizedEpoch = session.runtime.epoch
                session.runtime.state.screen = SessionScreen.Safe
            }
            compose.waitForIdle()
            compose.onNodeWithTag("connection_remove").assertHeightIsAtLeast(48.dp).performClick()
            compose.waitForIdle()
            assertEquals(ConnectionRequest(bob, block = false), state.asking)
            compose.onNodeWithTag("connection_confirm").assertExists()
        }
    }

    @Test
    fun aFailedLoadIsNotAnEmptyList() {
        var chosen: ConnectionPerson? = null
        compose.setContent { OliveUiTestHost { BlockedPeopleList(listOf(bob), true, true, {}, { chosen = it }) } }
        compose.onNodeWithText("You have not blocked anyone.").assertDoesNotExist()
        compose.onNodeWithTag("blocked_retry").assertExists()
        compose.onNodeWithTag("unblock_bob").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(bob, chosen)
    }

    @Test
    fun onlyAPrivateChatOffersRemoval() {
        fun chat(type: String, vararg ids: String) = ChatConversation(
            id = "c", friendshipId = "c", type = type, participantIds = ids.toList(), participantUsernames = mapOf("bob" to "bob_b"),
        )
        assertEquals(bob, connectionOther(chat("DIRECT", "owner", "bob"), "owner"))
        assertNull(connectionOther(chat("GROUP", "owner", "bob"), "owner"))
        assertNull(connectionOther(chat("SUPPORT", "owner", "bob"), "owner"))
    }
}
