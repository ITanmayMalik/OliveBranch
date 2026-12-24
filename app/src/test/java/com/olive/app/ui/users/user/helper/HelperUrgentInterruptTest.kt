// An urgent message must be answered even while a model reply is being written.
package com.olive.app.ui.users.user.helper

import com.olive.app.data.helper.HelperChat
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperModelEnvironment
import com.olive.app.data.helper.HelperModelResponse
import com.olive.app.data.helper.HelperModelState
import com.olive.app.data.helper.HelperRuntime
import com.olive.app.data.helper.HelperTexts
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HelperUrgentInterruptTest {
    @get:Rule val folder = TemporaryFolder()

    private val data = "model".toByteArray()
    private val tokens = Channel<String>(Channel.UNLIMITED)

    private val chat = object : HelperChat {
        override fun send(prompt: String): Flow<String> = tokens.receiveAsFlow()
        override fun cancel() = Unit
        override fun close() = Unit
    }

    private fun model() = HelperModel(
        HelperModelEnvironment(
            supported = true,
            modelDir = File(folder.root, "model"),
            cacheDir = File(folder.root, "cache"),
            source = { HelperModelResponse(200, null, data.size.toLong(), data.inputStream()) },
            sha256 = MessageDigest.getInstance("SHA-256").digest(data)
                .joinToString("") { "%02x".format(it.toInt() and 255) },
            expectedBytes = data.size.toLong(),
            usableSpace = { Long.MAX_VALUE },
            networkAllowed = { true },
            loader = { _, _ ->
                object : HelperRuntime {
                    override fun open(systemInstruction: String) = chat
                    override fun close() = Unit
                }
            },
        ),
    )

    @Test
    fun urgentMessageStopsTheReplyAndLateWordsAreNeverAdded() = runBlocking<Unit> {
        val model = model()
        model.download(allowMetered = false)
        withTimeout(5_000) { model.state.first { it == HelperModelState.Ready } }
        val engine = HelperEngine(
            topics = emptyList(), hotlines = emptyList(), curated = emptyList(),
            texts = HelperTexts("urgent", "hotlines", "topic", "unknown"),
        )
        val conversation = HelperConversation(this, model)

        assertTrue(conversation.ask(engine, "How do notes work?", true, "en"))
        tokens.send("Open the notes page. ")
        withTimeout(5_000) { while (conversation.messages.lastOrNull()?.modelText.isNullOrEmpty()) delay(10) }
        assertFalse(conversation.ask(engine, "And the map?", true, "en"))
        val shown = conversation.messages.last().modelText

        assertTrue(conversation.ask(engine, "he is here", true, "en"))
        tokens.send("Late words. ")
        tokens.close()
        withTimeout(5_000) { while (conversation.busy) delay(10) }
        delay(100)

        assertEquals(4, conversation.messages.size)
        assertEquals(shown, conversation.messages[1].modelText)
        assertTrue(conversation.messages[1].done)
        assertTrue(conversation.messages.last().answer?.urgent == true)
        assertTrue(conversation.messages.last().done)
        model.close()
    }
}
