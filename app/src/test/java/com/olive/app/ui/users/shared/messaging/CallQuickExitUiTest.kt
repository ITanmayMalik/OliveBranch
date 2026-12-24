// Verifies Quick Exit stays reachable from incoming, active and minimized calls, and that calls can be refused or ended at 200% text.
package com.olive.app.ui.users.shared.messaging

import android.app.Application
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipant
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipSessionController
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.OliveRoot
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionCalls
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private val ringing = VoipInvitation(
    callId = "call-1",
    callerId = "friend",
    name = "Alex",
    status = VoipParticipantStatus.PENDING,
    media = VoipMedia.VIDEO,
)

private val connected = VoipSessionState.Active(
    call = VoipCall(
        callId = "call-1",
        name = "Alex",
        callerId = "friend",
        participants = listOf(
            VoipParticipant("owner", VoipParticipantStatus.ACCEPTED),
            VoipParticipant("friend", VoipParticipantStatus.ACCEPTED),
        ),
    ),
    microphoneMuted = false,
)

/** Puts the session's call controller into a state without a real LiveKit room. */
@Suppress("UNCHECKED_CAST")
private fun SessionCalls.forceState(state: VoipSessionState) {
    val controller = SessionCalls::class.java.getDeclaredField("controller")
        .apply { isAccessible = true }.get(this)
    val flow = VoipSessionController::class.java.getDeclaredField("mutableState")
        .apply { isAccessible = true }.get(controller) as MutableStateFlow<VoipSessionState>
    flow.value = state
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class CallQuickExitUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun incomingCallOffersQuickExit() {
        var exits = 0
        compose.setContent {
            OliveUiTestHost {
                IncomingCallDialog(ringing, onAccept = {}, onDecline = {}, onQuickExit = { exits++ })
            }
        }
        compose.onNodeWithTag("call_quick_exit").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun activeCallOffersQuickExit() {
        var exits = 0
        compose.setContent {
            OliveUiTestHost {
                ActiveCallDialog(
                    state = connected,
                    currentUid = "owner",
                    onMute = {},
                    onSpeaker = {},
                    onFinish = {},
                    onMinimize = {},
                    onQuickExit = { exits++ },
                )
            }
        }
        compose.onNodeWithTag("call_quick_exit").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun minimizedCallLeavesQuickExitOnTheSafePageAndItStillExits() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Home).use { handle ->
            handle.session.calls.forceState(connected)
            compose.setContent { OliveUiTestHost { OliveRoot(handle.session, closeApp = {}) } }
            compose.mainClock.advanceTimeBy(1_000)

            compose.onNodeWithTag("minimize_voice_call").performClick()
            compose.mainClock.advanceTimeBy(1_000)
            compose.onNodeWithTag("minimized_voice_call").assertIsDisplayed()

            compose.onNodeWithTag("quick_exit").assertIsDisplayed().performClick()
            compose.mainClock.advanceTimeBy(1_000)
            compose.runOnIdle { assertEquals(SessionScreen.Cover, handle.session.screen) }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class CallLargeTextUiTest {
    // The font scale must be set before the compose rule starts its activity, so the call dialogs inherit it.
    @get:Rule(order = 0)
    val largeText = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(2f)
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun incomingCallCanBeDeclinedAtDoubleTextSize() {
        var declined = 0
        var scale = 0f
        compose.setContent {
            scale = LocalDensity.current.fontScale
            OliveUiTestHost {
                IncomingCallDialog(ringing, onAccept = {}, onDecline = { declined++ }, onQuickExit = {})
            }
        }
        compose.onNodeWithTag("decline_voice_call").assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(2f, scale)
            assertEquals(1, declined)
        }
    }

    @Test
    fun activeCallCanBeEndedAtDoubleTextSize() {
        var ended = 0
        var scale = 0f
        compose.setContent {
            scale = LocalDensity.current.fontScale
            OliveUiTestHost {
                ActiveCallDialog(
                    state = connected,
                    currentUid = "owner",
                    onMute = {},
                    onSpeaker = {},
                    onFinish = { ended++ },
                    onMinimize = {},
                    onQuickExit = {},
                )
            }
        }
        compose.onNodeWithTag("finish_voice_call").assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(2f, scale)
            assertEquals(1, ended)
        }
    }
}
