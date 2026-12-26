package com.olive.app.ui.users.user.checkin

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.olive.app.R
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.Friend
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CheckInScreenTest {
    @get:Rule val compose = createComposeRule()
    private val ana = Friend("ana--owner", "ana", "ana")
    private val ben = Friend("ben--owner", "ben", "ben")
    private fun chat(friend: Friend, lastMessageId: String) = ChatConversation(
        friend.friendshipId, friend.friendshipId, listOf(friend.uid, "owner"), emptyMap(), lastMessageId = lastMessageId,
    )

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        OliveUiTestHost { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
    }

    @Test
    fun onlyPeopleWithAStartedChatCanBeChosen() {
        val people = checkInPeople(listOf(ben, ana), listOf(chat(ana, "m1"), chat(ben, "")))
        assertEquals(listOf("ana", "ben"), people.map { it.friend.uid })
        assertEquals(listOf(true, false), people.map { it.ready })
    }

    @Test
    fun startNeedsSomeoneToAlertAndSendsExactlyWhatWasChosen() {
        var request: CheckInRequest? = null
        var problem: String? = null
        val people = checkInPeople(listOf(ana, ben), listOf(chat(ana, "m1")))
        show { CheckInSetup(people, false, false, { "$it" }, { problem = it }, {}, { request = it }) }
        compose.onNodeWithTag("check_in_start").performScrollTo().performClick()
        compose.runOnIdle {
            assertNull(request)
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.fb_checkin_error_nobody), problem)
        }
        compose.onNodeWithTag("check_in_person_ben").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("check_in_person_ana").performScrollTo().performClick()
        compose.onNodeWithTag("check_in_minutes_120").performScrollTo().performClick()
        compose.onNodeWithTag("check_in_note").performScrollTo().performTextInput("Walking home")
        compose.onNodeWithTag("check_in_start").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(CheckInRequest(120, listOf(ana), "Walking home", place = false, liveMap = false), request) }
    }

    @Test
    fun runningTimerSaysWhenTheAnswerHasNotReachedTheServer() {
        val taps = mutableListOf<String>()
        show {
            CheckInRunning("21:00", Long.MAX_VALUE, "ana", confirmed = false, ending = true, busy = false,
                { taps += "ok" }, { taps += "more" }, { taps += "cancel" })
        }
        compose.onNodeWithTag("check_in_ending").performScrollTo().assertIsDisplayed()
        listOf("check_in_ok", "check_in_extend", "check_in_cancel").forEach {
            compose.onNodeWithTag(it).performScrollTo().performClick()
        }
        compose.runOnIdle { assertEquals(listOf("ok", "more", "cancel"), taps) }
    }

    @Test
    fun sentAlertNamesWhoWasMissedAndOffersToTellTheOthers() {
        var told = false
        show { CheckInSent("ana", "ben", false, { told = true }, {}) }
        compose.onNodeWithTag("check_in_missed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("check_in_tell_ok").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(told) }
    }

    @Test
    fun withoutAnOnlineAccountThePageSaysWhy() {
        createUiTestSession(page = SafePage.CheckIn).use { handle ->
            compose.setContent { OliveUiTestHost { CheckInScreen(handle.session) } }
            compose.onNodeWithTag("check_in_unavailable").assertIsDisplayed()
        }
    }
}
