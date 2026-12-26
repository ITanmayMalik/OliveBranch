// Saved chats survive leaving the helper, coming back carries on the latest one, and deleting reaches the account copy.
package com.olive.app.ui.users.user.helper

import com.olive.app.data.helper.HELPER_CHAT_LIMIT
import com.olive.app.data.helper.HelperChatRecord
import com.olive.app.data.helper.HelperChatRemote
import com.olive.app.data.helper.HelperChatVault
import com.olive.app.data.helper.HelperEngine
import com.olive.app.data.helper.HelperModel
import com.olive.app.data.helper.HelperSavedMessage
import com.olive.app.data.helper.HelperTexts
import com.olive.app.data.helper.SyncedHelperChats
import com.olive.app.security.JsonVault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HelperSavedChatsTest {
    private val engine = HelperEngine(
        topics = emptyList(), hotlines = emptyList(), curated = emptyList(),
        texts = HelperTexts("urgent", "hotlines", "topic", "unknown"),
    )

    private class MemoryVault : JsonVault {
        private var json = "{}"
        override fun read() = JSONObject(json)
        override fun update(change: (JSONObject) -> Unit) {
            json = read().also(change).toString()
        }
        override fun clear() {
            json = "{}"
        }
    }

    private class MemoryRemote : HelperChatRemote {
        val chats = mutableMapOf<String, HelperChatRecord>()
        var offline = false
        private fun reach() = check(!offline)
        override suspend fun list(uid: String): Map<String, Long> {
            reach()
            return chats.mapValues { it.value.updatedAt }
        }
        override suspend fun fetch(uid: String, id: String): HelperChatRecord {
            reach()
            return chats.getValue(id)
        }
        override suspend fun upload(uid: String, record: HelperChatRecord) {
            reach()
            chats[record.id] = record
        }
        override suspend fun delete(uid: String, id: String) {
            reach()
            chats.remove(id)
        }
    }

    private val remote = MemoryRemote()
    private val phone = HelperChatVault(MemoryVault())

    private fun CoroutineScope.library(vault: HelperChatVault = phone, uid: String = "owner") =
        SyncedHelperChats(uid, vault, remote, this, Dispatchers.Unconfined)

    private fun CoroutineScope.visit(vault: HelperChatVault = phone) =
        HelperConversation(this, mock(HelperModel::class.java), library(vault))

    private suspend fun HelperConversation.askAndWait(question: String) {
        assertTrue(ask(engine, question, false, "en"))
        withTimeout(5_000) { while (busy) delay(10) }
    }

    @Test
    fun aChatIsSavedReloadedAndCarriedOn() = runBlocking<Unit> {
        val first = visit()
        assertTrue(library().load().isEmpty())
        first.askAndWait("packing list")
        val id = first.current

        val second = visit()
        second.showSaved(library().load())
        assertTrue(second.messages.isEmpty())
        assertNotEquals(id, second.current)
        assertEquals("packing list", second.title(id))
        second.open(id)
        assertEquals(listOf("packing list", "unknown"), second.messages.map { it.text })
        // Coming back carries on the latest chat, unless the person has started a new one.
        val third = visit()
        third.showSaved(library().load())
        third.resume()
        assertEquals(id, third.current)
        assertEquals(listOf("packing list", "unknown"), third.messages.map { it.text })
        third.newChat()
        third.resume()
        assertTrue(third.messages.isEmpty())
        assertNotEquals(id, third.current)
        assertEquals(1, library().load().size)
        assertEquals(listOf(id), remote.chats.keys.toList())
        assertTrue(library(uid = "someone_else").load().isEmpty())
    }

    @Test
    fun clearingEmptiesMemoryButKeepsTheSavedCopy() = runBlocking<Unit> {
        val chat = visit()
        chat.askAndWait("packing list")
        val asked = chat.generation

        chat.clear()
        chat.showSaved(library().load(), asked)

        assertTrue(chat.messages.isEmpty())
        assertTrue(chat.chats.isEmpty())
        assertEquals(1, library().load().size)
        assertEquals(1, remote.chats.size)
    }

    @Test
    fun deletingOneOrAllReachesTheAccountCopyEvenAfterBeingOffline() = runBlocking<Unit> {
        val chat = visit()
        chat.askAndWait("first")
        val first = chat.current
        chat.newChat()
        chat.askAndWait("second")

        remote.offline = true
        chat.delete(first)
        assertEquals(listOf("second"), library().load().map { it.title })
        assertEquals(2, remote.chats.size)

        remote.offline = false
        assertEquals(listOf("second"), library().refresh().map { it.title })
        assertEquals(listOf("second"), remote.chats.values.map { it.title })

        chat.deleteAll()
        assertTrue(chat.messages.isEmpty())
        assertTrue(chat.chats.isEmpty())
        assertTrue(library().refresh().isEmpty())
        assertTrue(remote.chats.isEmpty())
    }

    @Test
    fun anotherPhoneGetsChatsAndTheirDeletion() = runBlocking<Unit> {
        val chat = visit()
        chat.askAndWait("shared between phones")
        val other = HelperChatVault(MemoryVault())

        assertEquals(listOf("shared between phones"), library(other).refresh().map { it.title })
        chat.delete(chat.current)
        assertTrue(library(other).refresh().isEmpty())
    }

    @Test
    fun anOlderCopyNeverReplacesANewerOrDeletedOne() = runBlocking<Unit> {
        fun chat(id: String, at: Long, title: String) =
            HelperChatRecord(id, 1L, at, title, listOf(HelperSavedMessage(true, title)))
        val here = library()
        here.save(chat("kept", 1L, "first"))
        here.save(chat("gone", 1L, "gone"))
        remote.offline = true
        here.save(chat("kept", 2L, "older edit"))
        here.save(chat("gone", 2L, "edit of a deleted chat"))
        remote.offline = false
        remote.chats["kept"] = chat("kept", 3L, "newer from another phone")
        remote.chats.remove("gone")

        assertEquals(listOf("newer from another phone"), here.refresh().map { it.title })
        assertEquals(listOf("newer from another phone"), remote.chats.values.map { it.title })
    }

    @Test
    fun onlyTheLatestChatsAreKept() = runBlocking<Unit> {
        val library = library()
        repeat(HELPER_CHAT_LIMIT + 2) {
            library.save(HelperChatRecord("chat$it", it.toLong(), it.toLong(), "q$it", listOf(HelperSavedMessage(true, "q$it"))))
        }
        val kept = library.load()
        assertEquals(HELPER_CHAT_LIMIT, kept.size)
        assertEquals("q${HELPER_CHAT_LIMIT + 1}", kept.first().title)
        assertEquals("q2", kept.last().title)
        assertEquals(HELPER_CHAT_LIMIT, remote.chats.size)
    }
}
