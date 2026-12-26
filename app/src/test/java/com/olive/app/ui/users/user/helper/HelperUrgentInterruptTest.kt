// An urgent message must be answered even while a model reply is being written, and buttons match the words shown.
package com.olive.app.ui.users.user.helper

import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.data.helper.HelperAction
import com.olive.app.data.helper.HelperAssistant
import com.olive.app.data.helper.HelperChat
import com.olive.app.data.helper.HelperContextSource
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperModelEnvironment
import com.olive.app.data.helper.HelperModelResponse
import com.olive.app.data.helper.HelperModelState
import com.olive.app.data.helper.HelperRuntime
import com.olive.app.data.helper.HelperStrings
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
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

    /** Asks for a packing list, which the model answers with [words], or with nothing at all. */
    private suspend fun kotlinx.coroutines.CoroutineScope.packingList(words: String?): HelperMessage {
        val model = model()
        model.download(allowMetered = false)
        withTimeout(5_000) { model.state.first { it == HelperModelState.Ready } }
        val engine = HelperEngine(
            topics = emptyList(), hotlines = emptyList(), curated = emptyList(),
            texts = HelperTexts("urgent", "hotlines", "topic", "unknown"),
        )
        val strings = HelperStrings { id, values -> RuntimeEnvironment.getApplication().getString(id, *values) }
        val source = HelperContextSource(
            role = AccountRole.USER, enrolledRole = AccountRole.USER, signedInUid = "owner", username = "fixture",
            profile = UserProfile(username = "fixture"),
        )
        val conversation = HelperConversation(this, model)
        words?.let { tokens.send(it) }
        tokens.close()
        assertTrue(
            conversation.ask(engine, "Make a packing list", true, "en", HelperTurn(HelperAssistant(engine, AccountRole.USER, strings), { source })),
        )
        withTimeout(5_000) { while (conversation.busy) delay(10) }
        model.close()
        return conversation.messages.last()
    }

    @Test
    fun aListByTheModelNeverCarriesTheButtonOfTheFixedList() = runBlocking<Unit> {
        val message = packingList("Socks and a warm coat. ")
        assertEquals("Socks and a warm coat.", message.modelText)
        assertTrue(message.reply!!.actions.isEmpty())
    }

    @Test
    fun theFixedListKeepsItsButtonWhenTheModelWritesNothing() = runBlocking<Unit> {
        val message = packingList(null)
        assertEquals(null, message.modelText)
        assertEquals(message.answer!!.text, message.text)
        assertTrue(message.reply!!.actions.single() is HelperAction.SaveNote)
    }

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
