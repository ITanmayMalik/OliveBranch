package com.olive.app.ui.users.shared.messaging

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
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
class StaffWaitNoticeTest {
    @get:Rule
    val compose = createComposeRule()

    private val ticket = ChatConversation(
        "ticket", "", listOf("owner", "staff"), emptyMap(), type = "SUPPORT", ownerUid = "owner", staffUid = "staff",
        createdAt = 100L, updatedAt = 900L,
    )

    @Test
    fun theWaitStartsAtTheFirstMessageNobodyAnswered() {
        assertEquals(100L, unansweredSince(ticket, emptyList()))
        assertEquals(400L, unansweredSince(ticket, listOf("owner" to 200L, "staff" to 300L, "owner" to 400L, "friend" to 500L)))
        assertEquals(0L, unansweredSince(ticket, listOf("owner" to 200L, "staff" to 300L)))
        assertEquals(
            350L, unansweredSince(ticket.copy(staffClockedOutAt = 350L), listOf("owner" to 200L, "staff" to 300L)),
        )
        assertEquals(0L, unansweredSince(ticket.copy(lastMessageId = "loading"), emptyList()))
        assertEquals(0L, unansweredSince(ticket.copy(closedAt = 1L), emptyList()))
        assertEquals(0L, unansweredSince(ticket.copy(type = "GROUP"), listOf("owner" to 200L)))
    }

    @Test
    fun aLongWaitShowsLinesOfTheOwnProvinceAndOnlyOpensTheDialer() {
        createUiTestSession().use { handle ->
            val session = handle.session
            session.runtime.state.profile = UserProfile(address = DeliveryAddress(province = "Alberta", country = "Canada"))
            compose.setContent { OliveUiTestHost { StaffWaitNotice(session, since = 1L) } }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithTag("staff_wait_line").fetchSemanticsNodes().size == 2
            }
            compose.onNodeWithText("We do not know how long it will take", substring = true).assertExists()
            compose.onNodeWithText("call 911", substring = true).assertExists()
            compose.onAllNodesWithTag("staff_wait_line").onFirst().assertHeightIsAtLeast(48.dp).performClick()
            compose.waitForIdle()
            val opened = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
            assertEquals(Intent.ACTION_DIAL, opened.action)
            compose.onNodeWithTag("staff_wait_hotlines").performClick()
            compose.runOnIdle { assertEquals(SafePage.Hotlines, session.page) }
        }
    }

    @Test
    fun aShortWaitShowsNothingAndASafeContactGetsAGeneralNumber() {
        createUiTestSession(role = AccountRole.SAFE_CONTACT).use { handle ->
            val since = androidx.compose.runtime.mutableLongStateOf(System.currentTimeMillis())
            compose.mainClock.autoAdvance = false
            compose.setContent { OliveUiTestHost { StaffWaitNotice(handle.session, since.longValue) } }
            compose.onAllNodesWithTag("staff_wait_notice").assertCountEquals(0)
            compose.mainClock.autoAdvance = true
            compose.runOnUiThread { since.longValue = 1L }
            compose.onNodeWithText("211 Canada").assertExists()
            compose.onAllNodesWithTag("staff_wait_hotlines").assertCountEquals(0)
        }
    }
}
