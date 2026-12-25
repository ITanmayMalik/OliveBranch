// Earlier chats stay apart, can be deleted, and are all forgotten together.
package com.olive.app.ui.users.user.helper

import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperTexts
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

class HelperHistoryTest {
    private val engine = HelperEngine(
        topics = emptyList(), hotlines = emptyList(), curated = emptyList(),
        texts = HelperTexts("urgent", "hotlines", "topic", "unknown"),
    )

    private suspend fun HelperConversation.askAndWait(question: String) {
        assertTrue(ask(engine, question, false, "en"))
        withTimeout(5_000) { while (busy) delay(10) }
    }

    @Test
    fun chatsAreKeptApartDeletedAndClearedTogether() = runBlocking<Unit> {
        val chat = HelperConversation(this, mock(HelperModel::class.java))
        chat.newChat()
        assertTrue(chat.chats.isEmpty())

        chat.askAndWait("first question")
        val first = chat.current
        chat.input = "half typed"
        chat.newChat()
        assertTrue(chat.messages.isEmpty())
        assertEquals("", chat.input)

        chat.askAndWait("second question")
        val second = chat.current
        assertEquals(listOf(second, first), chat.chats.map { it.id })
        assertEquals("first question", chat.title(first))

        chat.open(first)
        assertEquals("first question", chat.messages.first().text)
        assertEquals(2, chat.messages.size)
        assertEquals("second question", chat.title(second))

        chat.delete(first)
        assertTrue(chat.messages.isEmpty())
        assertEquals(listOf(second), chat.chats.map { it.id })

        chat.open(second)
        chat.clear()
        assertTrue(chat.messages.isEmpty())
        assertTrue(chat.chats.isEmpty())
        assertEquals("", chat.title(second))
    }
}
