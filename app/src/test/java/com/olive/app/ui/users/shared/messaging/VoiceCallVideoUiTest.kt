package com.olive.app.ui.users.shared.messaging

import android.app.Application
import android.content.Context
import android.view.View
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import com.olive.app.data.messaging.VoipCall
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipRemoteParticipant
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.VoipVideoFeed
import com.olive.app.data.messaging.VoipVideoState
import com.olive.app.data.messaging.VoipVideoView
import com.olive.app.support.OliveUiTestHost
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class VoiceCallVideoUiTest {
    @get:Rule
    val compose = createComposeRule()
    private val call = VoipCall("call", "Sam", "me", emptyList(), media = VoipMedia.VIDEO)

    @Test
    fun incomingVideoCallOffersVideoAndAudioOnly() {
        val answers = mutableListOf<String>()
        compose.setContent {
            OliveUiTestHost {
                IncomingCallDialog(
                    VoipInvitation("call", "sam", "Sam", VoipParticipantStatus.PENDING, media = VoipMedia.VIDEO),
                    onAccept = { answers += "video" }, onDecline = { answers += "decline" }, onQuickExit = {},
                    onAcceptAudioOnly = { answers += "audio" },
                )
            }
        }
        listOf("accept_voice_call", "accept_audio_only_call", "decline_voice_call").forEach {
            compose.onNodeWithTag(it).assertIsDisplayed().performClick()
        }
        assertEquals(listOf("video", "audio", "decline"), answers)
    }

    @Test
    fun everyPictureIsClosedOnceWhenItsCameraOrTheScreenGoesAway() {
        val mine = FakeFeed()
        val theirs = FakeFeed()
        val changes = mutableListOf<String>()
        var video by mutableStateOf(
            VoipVideoState(true, true, true, mine, listOf(VoipRemoteParticipant("sam", theirs))),
        )
        var shown by mutableStateOf(true)
        compose.setContent {
            OliveUiTestHost {
                if (shown) ActiveCallDialog(
                    VoipSessionState.Active(call, false, remoteParticipantCount = 1, video = video),
                    currentUid = "me", onMute = {}, onSpeaker = {}, onFinish = {}, onMinimize = {},
                    onQuickExit = {}, onCamera = { changes += "camera $it" }, onFlipCamera = { changes += "flip" },
                )
            }
        }
        compose.onNodeWithTag("self_video_call").assertIsDisplayed()
        compose.onNodeWithTag("flip_camera_video_call").performClick()
        compose.onNodeWithTag("camera_video_call").performClick()
        assertEquals(listOf("flip", "camera false"), changes)
        assertEquals(1, mine.opened)

        compose.runOnUiThread { video = video.copy(cameraEnabled = false, local = null) }
        compose.waitForIdle()
        assertEquals(1, mine.closed)
        assertEquals(0, theirs.closed)

        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        assertEquals(1, theirs.opened)
        assertEquals(1, theirs.closed)
    }

    @Test
    fun previewGlidesToTheNearestCorner() {
        val area = IntSize(300, 600)
        val child = IntSize(100, 100)
        assertEquals(Offset(0f, 0f), nearestCorner(Offset(90f, 200f), area, child))
        assertEquals(Offset(200f, 500f), nearestCorner(Offset(150f, 400f), area, child))
    }

    private class FakeFeed : VoipVideoFeed {
        var opened = 0
        var closed = 0
        override fun open(context: Context): VoipVideoView {
            opened++
            return object : VoipVideoView {
                override val view = View(context)
                override fun setMirrored(mirrored: Boolean) = Unit
                override fun close() {
                    closed++
                }
            }
        }
    }
}
