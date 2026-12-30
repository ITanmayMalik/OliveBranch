package com.olive.app.data.messaging

import com.olive.app.data.account.AccountIdentity
import com.olive.app.security.KeyManager
import com.olive.app.support.FirestoreTestDriver
import com.olive.app.support.TestAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Item 26: missing server maps must not replace a surviving device key. */
@RunWith(RobolectricTestRunner::class)
class KeyLossReproTest {
    @Test
    fun clearedRoomKeysReuseTheSurvivingKeyAndKeepHistoryReadable() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            val transport = FirestoreTestDriver()
            val repository = SecureChatRepository(transport.db) { }
            val chat = ChatConversation("chat", "pair", listOf("owner", "staff"),
                mapOf("owner" to "owner_fixture", "staff" to "staff_fixture"))
            val own = KeyManager.getOrCreatePublicKey()
            val encoded = java.util.Base64.getEncoder().encodeToString(own.encoded)
            for (uid in listOf("owner", "staff")) transport.records["messageDirectory/${uid}_fixture/devices/${KeyManager.deviceId()}"] =
                mapOf("uid" to uid, "deviceId" to KeyManager.deviceId(), "publicKey" to encoded, "mgf1Digest" to "SHA-1")
            transport.records["conversations/chat"] = mapOf("participantIds" to chat.participantIds)
            val keys = mapOf("owner" to own, "staff" to own)
            val old = repository.ensureRoomKey(chat, "owner", keys)
            val sent = prepareOutgoingMessage("chat", AccountIdentity("owner", "owner_fixture"), "Earlier words", old, id = "m1", now = 1)
            repository.deliver(sent)
            val deviceKeyBefore = transport.records.filterKeys { "/deviceKeys/" in it }
            assertEquals(2, deviceKeyBefore.size)

            // Simulate key maps cleared by the older server.
            transport.records["conversations/chat"] = transport.records.getValue("conversations/chat") -
                setOf("roomKeys", "participantPublicKeys", "accountRoomKeys")
            // This phone still holds the old key.
            assertArrayEquals(old.encoded, repository.existingRoomKey("chat", "owner")!!.encoded)
            val next = repository.ensureRoomKey(chat, "owner", keys)
            assertArrayEquals(old.encoded, next.encoded)
            // Every device copy still unwraps to the established key.
            for ((path, record) in transport.records.filterKeys { "/deviceKeys/" in it }) {
                assertArrayEquals(path, next.encoded, KeyManager.unwrapKey(record["wrappedKey"] as String).encoded)
            }
            val row = EncryptedChatMessage("m1", "owner", "owner_fixture", sent.ciphertext, 1)
            val shown = runCatching { repository.decryptMessages(listOf(row), next) }
            assertEquals(listOf("Earlier words"), shown.getOrThrow().map { it.body })
        }
    }
    @Test
    fun missingKeysWithoutASurvivingCopyNeverReplaceHistory() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            for (indicator in listOf("message", "metadata")) {
                val transport = FirestoreTestDriver()
                val repository = SecureChatRepository(transport.db) { }
                val chat = ChatConversation("chat", "pair", listOf("owner", "staff"), emptyMap())
                val data = mapOf<String, Any>("participantIds" to chat.participantIds) +
                    if (indicator == "metadata") mapOf("lastMessageId" to "m1") else emptyMap()
                transport.records["conversations/chat"] = data
                if (indicator == "message") transport.records["conversations/chat/messages/m1"] = mapOf("ciphertext" to "existing")
                val before = transport.records.toMap()
                val own = KeyManager.getOrCreatePublicKey()
                assertThrows(IllegalStateException::class.java) {
                    runBlocking { repository.ensureRoomKey(chat, "owner", mapOf("owner" to own, "staff" to own)) }
                }
                assertEquals(before, transport.records)
            }
        }
    }

}
