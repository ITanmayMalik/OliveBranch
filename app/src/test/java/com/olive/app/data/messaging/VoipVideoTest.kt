package com.olive.app.data.messaging

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoipVideoTest {
    private val bodies = mutableListOf<String>()

    @Test
    fun callerKeepsVideoWhenAnOlderServerDoesNotReturnMedia() = runBlocking {
        val call = manager(media = null).startCall("Sam", "a", listOf("b"), "Ana", "chat", "test-call-key", VoipMedia.VIDEO)

        assertEquals(VoipMedia.VIDEO, call.media)
        assertEquals("video", JSONObject(bodies.single()).getString("media"))
    }

    @Test
    fun receiverTreatsMissingOrUnknownMediaAsAudio() = runBlocking {
        assertEquals(VoipMedia.AUDIO, manager(media = null).acceptCall("call", "b").media)
        assertEquals(VoipMedia.AUDIO, VoipMedia.parse("hologram"))
        assertEquals(VoipMedia.VIDEO, manager(media = "video").acceptCall("call", "b").media)
    }

    @Test
    fun videoStartsOnTheSpeakerUnlessAHeadsetIsConnected() = runBlocking {
        val open = FakeVideoSession()
        val first = VoipSessionController(manager("video"), open, TestCallKeys()) { 1L }
        first.startAndJoin("Sam", "a", listOf("b"), "Ana", "chat", VoipMedia.VIDEO)
        assertTrue((first.state.value as VoipSessionState.Active).speakerEnabled)

        val headset = FakeVideoSession(headset = true)
        val second = VoipSessionController(manager("video"), headset, TestCallKeys()) { 1L }
        second.startAndJoin("Sam", "a", listOf("b"), "Ana", "chat", VoipMedia.VIDEO)
        assertFalse((second.state.value as VoipSessionState.Active).speakerEnabled)
    }

    @Test
    fun answeringAVideoCallWithAudioStaysPrivateWithTheCameraOff() = runBlocking {
        val session = FakeVideoSession()
        val controller = VoipSessionController(manager("video"), session, TestCallKeys()) { 1L }
        controller.acceptAndJoin("call", "b")

        val active = controller.state.value as VoipSessionState.Active
        assertFalse(active.speakerEnabled)
        assertFalse(active.video.cameraEnabled)
        assertTrue(session.cameraChanges.isEmpty())
    }

    @Test
    fun cameraFailureKeepsTheCallConnected() = runBlocking {
        val session = FakeVideoSession()
        val controller = VoipSessionController(manager(null), session, TestCallKeys()) { 1L }
        controller.acceptAndJoin("call", "b")
        controller.setCameraEnabled(true)
        assertTrue((controller.state.value as VoipSessionState.Active).video.cameraEnabled)

        session.cameraFailure = IllegalStateException("Camera in use")
        assertThrows(IllegalStateException::class.java) { runBlocking { controller.flipCamera() } }
        assertTrue(controller.state.value is VoipSessionState.Active)

        controller.endCall()
        controller.setCameraEnabled(false)
        assertThrows(IllegalStateException::class.java) { runBlocking { controller.setCameraEnabled(true) } }
        assertEquals(listOf(true), session.cameraChanges)
    }

    private fun manager(media: String?): VoipManager {
        val call = JSONObject(
            """{"callId":"call","name":"Sam","callerId":"a","callKey":"test-call-key","participants":[{"userId":"b","status":"accepted"}]}"""
        ).apply { if (media != null) put("media", media) }.toString()
        val token = """{"serverUrl":"wss://voice.example.test","token":"fixture","roomName":"room"}"""
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            request.body?.let { body -> bodies += Buffer().also(body::writeTo).readUtf8() }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body((if (request.url.encodedPath == "/calls/token") token else call)
                    .toResponseBody("application/json".toMediaType()))
                .build()
        }.build()
        return VoipManager("https://voip.test", client, bearerTokenProvider = { "token" })
    }

    private class FakeVideoSession(private val headset: Boolean = false) : VoipAudioSession {
        val cameraChanges = mutableListOf<Boolean>()
        var cameraFailure: Exception? = null
        private var video: (VoipVideoState) -> Unit = {}

        override fun setOnDisconnected(listener: (String?) -> Unit) = Unit
        override fun setOnParticipantCountChanged(listener: (Int) -> Unit) = Unit
        override suspend fun connect(details: LiveKitConnectionDetails, key: String) = Unit
        override suspend fun setMicrophoneMuted(muted: Boolean) = Unit
        override suspend fun setSpeakerEnabled(enabled: Boolean) = Unit
        override suspend fun disconnect() = Unit
        override fun hasHeadset() = headset
        override fun setOnVideoChanged(listener: (VoipVideoState) -> Unit) {
            video = listener
        }
        override suspend fun setCameraEnabled(enabled: Boolean) {
            cameraFailure?.let { throw it }
            cameraChanges += enabled
            video(VoipVideoState(cameraEnabled = enabled))
        }
        override suspend fun flipCamera() {
            cameraFailure?.let { throw it }
        }
    }
}
