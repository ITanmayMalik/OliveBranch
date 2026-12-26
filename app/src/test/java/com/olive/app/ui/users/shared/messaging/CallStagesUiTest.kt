// Verifies the words for every call step, and that Quick Exit, Accept, Decline and End stay apart.
package com.olive.app.ui.users.shared.messaging

import android.app.Application
import android.content.Context
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.olive.app.R
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipCallStatus
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipant
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.support.OliveUiTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class CallStagesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val outgoing = call(callerId = "me")
    private val incoming = call(callerId = "sam")

    @Before
    fun startWithMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    @Test
    fun phaseOnlyClaimsWhatTheStateKnows() {
        val waiting = VoipSessionState.Active(outgoing, microphoneMuted = false)
        assertEquals(CallPhase.Calling, callPhase(VoipSessionState.Connecting(outgoing), "me"))
        assertEquals(CallPhase.Connecting, callPhase(VoipSessionState.Connecting(incoming), "me"))
        assertEquals(CallPhase.Calling, callPhase(waiting, "me"))
        assertEquals(CallPhase.Connecting, callPhase(waiting, "me", call("me", VoipParticipantStatus.ACCEPTED)))
        assertEquals(CallPhase.Declined, callPhase(waiting, "me", call("me", VoipParticipantStatus.DECLINED)))
        assertEquals(
            CallPhase.Calling,
            callPhase(waiting, "me", call("me", VoipParticipantStatus.DECLINED).copy(callId = "another")),
        )
        assertEquals(CallPhase.Connected, callPhase(waiting.copy(remoteParticipantCount = 1), "me"))
        assertEquals(CallPhase.Alone, callPhase(waiting.copy(connectedAtElapsedRealtime = 1L), "me"))
        assertEquals(CallPhase.Ending, callPhase(VoipSessionState.Leaving(outgoing), "me"))
        assertEquals(CallPhase.Failed, callPhase(VoipSessionState.Error(outgoing, "Lost"), "me"))
    }

    @Test
    fun everyStepOfAnOutgoingCallHasItsOwnWords() {
        var state by mutableStateOf<VoipSessionState>(VoipSessionState.Connecting(outgoing))
        var latest by mutableStateOf<VoipCall?>(null)
        compose.setContent {
            OliveUiTestHost {
                ActiveCallDialog(
                    state, currentUid = "me", onMute = {}, onSpeaker = {}, onFinish = {}, onMinimize = {},
                    onQuickExit = {}, onCamera = {}, latestCall = latest,
                )
            }
        }
        assertStatus(R.string.ui_calling, context.getString(R.string.calls2_waiting_answer, "Sam"))
        compose.onNodeWithTag("mute_voice_call").assertIsDisplayed().assertIsNotEnabled()

        val waiting = VoipSessionState.Active(outgoing, microphoneMuted = false)
        compose.runOnUiThread { state = waiting }
        assertStatus(R.string.ui_calling, context.getString(R.string.calls2_waiting_answer, "Sam"))
        listOf("mute_voice_call", "speaker_voice_call", "camera_video_call", "finish_voice_call").forEach {
            compose.onNodeWithTag(it).assertIsDisplayed().assertIsEnabled()
        }

        compose.runOnUiThread { state = waiting.copy(call = outgoing.copy(undeliveredInviteeIds = listOf("sam"))) }
        assertStatus(R.string.ui_calling, context.getString(R.string.calls2_may_not_ring))

        compose.runOnUiThread { latest = call("me", VoipParticipantStatus.DECLINED) }
        assertStatus(R.string.ui_call_declined, context.getString(R.string.calls2_declined_detail))

        compose.runOnUiThread { state = waiting.copy(remoteParticipantCount = 1) }
        assertStatus(R.string.calls2_connected, "00:00")

        compose.runOnUiThread { state = VoipSessionState.Error(outgoing, "Room disconnected") }
        assertStatus(
            R.string.calls2_failed,
            ApplicationProvider.getApplicationContext<Application>().getString(R.string.fb_errchat_call_dropped),
        )
    }

    @Test
    fun onlyTheStatusIsAnnouncedAndNeverTheTimer() {
        showActive(VoipSessionState.Active(outgoing, microphoneMuted = false, remoteParticipantCount = 1))
        compose.onNodeWithTag("call_status").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        compose.onNodeWithTag("call_detail").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun answersAreFarApartAndQuickExitIsInTheTopEndCorner() {
        showIncoming()
        assertAnswersApart(rowGap = 100f)
    }

    @Test
    @Config(qualifiers = "w320dp-h568dp")
    fun answersFitAndStayApartOnASmallPhone() {
        showIncoming()
        assertAnswersApart(rowGap = 60f)
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun answersFitAndStayApartInLandscape() {
        showIncoming()
        assertAnswersApart(rowGap = 100f)
    }

    @Test
    fun endIsFarFromQuickExit() {
        showActive(VoipSessionState.Active(outgoing, microphoneMuted = false, remoteParticipantCount = 1))
        assertApart("finish_voice_call", "call_quick_exit", 40f)
        assertTopEndCorner(below = "finish_voice_call")
        assertTrue("Minimize and Quick Exit stay apart", gapBetween("minimize_voice_call", "call_quick_exit") >= 12f)
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land")
    fun endIsFarFromQuickExitInLandscape() {
        showActive(VoipSessionState.Active(outgoing, microphoneMuted = false, remoteParticipantCount = 1))
        compose.onNodeWithTag("call_status").assertIsDisplayed()
        compose.onNodeWithTag("mute_voice_call").assertIsDisplayed()
        assertApart("finish_voice_call", "call_quick_exit", 40f)
        assertTopEndCorner(below = "finish_voice_call")
        assertTrue("Status stays clear of Quick Exit", bounds("call_status").right <= bounds("call_quick_exit").left)
        assertTrue("Minimize and Quick Exit stay apart", gapBetween("minimize_voice_call", "call_quick_exit") >= 12f)
    }

    @Test
    fun missedCallSaysNoAnswerAndHangingUpSaysNothingMore() {
        var state by mutableStateOf<VoipSessionState>(VoipSessionState.Active(outgoing, microphoneMuted = false))
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OliveUiTestHost {
                CallOutcomeDialog(
                    state, listOf(outgoing.copy(status = VoipCallStatus.MISSED)), currentUid = "me",
                    minimized = false, onQuickExit = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithTag("call_status").assertDoesNotExist()
        compose.runOnUiThread { state = VoipSessionState.Idle }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("call_status").assertTextEquals(context.getString(R.string.calls2_no_answer))
        compose.onNodeWithTag("close_call_outcome").performClick()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        compose.onNodeWithTag("call_status").assertDoesNotExist()

        compose.runOnUiThread { state = VoipSessionState.Active(outgoing, microphoneMuted = false) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        compose.runOnUiThread { state = VoipSessionState.Leaving(outgoing) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        compose.runOnUiThread { state = VoipSessionState.Idle }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(600)
        compose.onNodeWithTag("call_status").assertDoesNotExist()
    }

    @Test
    fun incomingCallWorksWithReducedMotion() {
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        showIncoming()
        compose.onNodeWithTag("call_status").assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.call_incoming_video))
    }

    @Test
    fun whiteTextIsReadableOnTheWholeStage() {
        listOf(CallPalette.Background, CallPalette.Surface, CallPalette.Bottom).forEach { green ->
            assertTrue("White on $green", contrast(Color.White, green) >= 4.5f)
        }
    }

    private fun showIncoming() = compose.setContent {
        OliveUiTestHost {
            IncomingCallDialog(
                VoipInvitation("call", "sam", "Sam", VoipParticipantStatus.PENDING, media = VoipMedia.VIDEO),
                onAccept = {}, onDecline = {}, onQuickExit = {}, onAcceptAudioOnly = {},
            )
        }
    }

    private fun showActive(state: VoipSessionState) = compose.setContent {
        OliveUiTestHost {
            ActiveCallDialog(
                state, currentUid = "me", onMute = {}, onSpeaker = {}, onFinish = {}, onMinimize = {},
                onQuickExit = {}, onCamera = {},
            )
        }
    }

    private fun assertStatus(@StringRes status: Int, detail: String) {
        compose.waitForIdle()
        compose.onNodeWithTag("call_status").assertTextEquals(context.getString(status))
        compose.onNodeWithTag("call_detail").assertTextEquals(detail)
    }

    private fun assertAnswersApart(rowGap: Float) {
        listOf("decline_voice_call", "accept_voice_call", "accept_audio_only_call", "call_quick_exit").forEach {
            compose.onNodeWithTag(it).assertIsDisplayed()
        }
        assertApart("decline_voice_call", "accept_voice_call", rowGap)
        assertApart("accept_voice_call", "call_quick_exit", 40f)
        assertApart("decline_voice_call", "call_quick_exit", 40f)
        val exit = bounds("call_quick_exit")
        assertTrue("Quick Exit is at the end", exit.left > bounds("decline_voice_call").right)
        assertTopEndCorner()
        assertTrue("Quick Exit is above Accept", exit.bottom <= bounds("accept_voice_call").top)
    }

    /**
     * Quick Exit must sit in the top end corner: near the top edge of the page, above the given control,
     * and toward the end edge, so it is further along than that control.
     */
    private fun assertTopEndCorner(below: String = "accept_voice_call") {
        val exit = bounds("call_quick_exit")
        val other = bounds(below)
        assertTrue("Quick Exit is at the top: ${exit.top}", exit.top <= 24.dp)
        assertTrue("Quick Exit is above $below", exit.top < other.top)
        assertTrue("Quick Exit is at the end of $below", exit.left > other.left)
    }

    /** Checks the empty space between two buttons, sideways or up and down, whichever is larger. */
    private fun assertApart(first: String, second: String, minimum: Float) {
        assertTrue("$first and $second: ${gapBetween(first, second)}", gapBetween(first, second) >= minimum)
    }

    /** The empty space between two nodes, sideways or up and down, whichever is larger, in dp. */
    private fun gapBetween(first: String, second: String): Float {
        val a = bounds(first)
        val b = bounds(second)
        val sideways = maxOf((b.left - a.right).value, (a.left - b.right).value)
        val upright = maxOf((b.top - a.bottom).value, (a.top - b.bottom).value)
        return maxOf(sideways, upright)
    }

    private fun bounds(tag: String): DpRect = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    private fun contrast(light: Color, dark: Color): Float = (light.luminance() + .05f) / (dark.luminance() + .05f)

    private fun call(callerId: String, other: VoipParticipantStatus = VoipParticipantStatus.PENDING) = VoipCall(
        callId = "call",
        name = "Sam",
        callerId = callerId,
        participants = listOf(VoipParticipant("me", VoipParticipantStatus.ACCEPTED), VoipParticipant("sam", other)),
        callerName = if (callerId == "sam") "Sam" else "Me",
    )
}
