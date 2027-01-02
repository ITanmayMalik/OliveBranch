package com.olive.app.data.messaging

import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import com.olive.app.support.FirestoreTestDriver
import com.olive.app.support.TestAndroidKeyStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChatKeyHistoryTest {
    @Test
    fun onlyAChangeThatLosesOrReplacesAKeyIsUnexpected() {
        val first = EncryptionUtils.generateSymmetricKey()
        val old = restoreChatKey(first, 0, "")
        assertTrue(keepsEarlierKeys(old, restoreChatKey(first, 0, "")))
        assertTrue(keepsEarlierKeys(old, changeChatKey(old, 1)))
        assertFalse(keepsEarlierKeys(old, restoreChatKey(EncryptionUtils.generateSymmetricKey(), 0, "")))
        assertFalse(keepsEarlierKeys(old, changeChatKeyFrom(emptyMap(), 1)))
    }

    @Test fun successiveChangesKeepEarlierMessagesAndExcludeTheFormerKey() {
        val old = EncryptionUtils.generateSymmetricKey()
        val earlier = EncryptionUtils.encryptText("Earlier message", old)
        val first = changeChatKey(old, 1)
        val later = EncryptionUtils.encryptText("After removal", first)
        assertFalse(old.encoded.contentEquals(first.encoded))
        assertEquals("Earlier message", EncryptionUtils.decryptText(earlier, first.atGeneration(0)))
        assertThrows(Exception::class.java) { EncryptionUtils.decryptText(later, old) }
        val second = changeChatKey(first, 3)
        val reopened = restoreChatKey(second, 3, second.encryptedHistory)
        assertEquals("Earlier message", EncryptionUtils.decryptText(earlier, reopened.atGeneration(0)))
        assertEquals("After removal", EncryptionUtils.decryptText(later, reopened.atGeneration(1)))
        assertThrows(IllegalStateException::class.java) { reopened.atGeneration(2) }
        assertThrows(Exception::class.java) { restoreChatKey(old, 3, second.encryptedHistory) }
        val reaction = "3:" + EncryptionUtils.encryptText("heart", second)
        assertEquals("heart", decryptChatReaction(reaction, reopened, 0))
        assertThrows(Exception::class.java) { decryptChatReaction(reaction, old, 0) }
    }

    @Test fun pendingServerGenerationRotatesAndReopeningUsesTheSameHistory() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            val transport = FirestoreTestDriver()
            val repository = SecureChatRepository(transport.db) { }
            val chat = ChatConversation("chat", "pair", listOf("owner", "friend"), mapOf("owner" to "owner_name", "friend" to "friend_name"))
            val own = KeyManager.getOrCreatePublicKey()
            val keys = mapOf("owner" to own, "friend" to own)
            transport.records["conversations/chat"] = mapOf("participantIds" to chat.participantIds)
            val old = repository.ensureRoomKey(chat, "owner", keys)
            val text = EncryptionUtils.encryptText("History", old)
            transport.records["conversations/chat/messages/m1"] = mapOf("ciphertext" to text)
            transport.records["conversations/chat"] = transport.records.getValue("conversations/chat") + mapOf("keyGeneration" to 1L, "lastMessageId" to "m1")
            val fresh = repository.ensureRoomKey(chat, "owner", keys)
            assertEquals(1L, fresh.chatGeneration)
            assertEquals(1L, transport.records.getValue("conversations/chat")["roomKeyGeneration"])
            assertFalse(old.encoded.contentEquals(fresh.encoded))
            val reopened = repository.existingRoomKey("chat", "owner")!!
            assertEquals(listOf("History"), repository.decryptMessages(listOf(EncryptedChatMessage("m1", "owner", "owner_name", text, 1)), reopened).map { it.body })
            val again = repository.ensureRoomKey(chat, "owner", keys)
            assertArrayEquals(fresh.encoded, again.encoded)
            assertEquals(1L, prepareOutgoingMessage("chat", com.olive.app.data.account.AccountIdentity("owner", "owner_name"), "New", again).keyGeneration)
        }
    }
    @Test fun queuedCiphertextIsRefreshedOnlyAfterTheServerConfirmsAbsence() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            val transport = FirestoreTestDriver()
            val repository = SecureChatRepository(transport.db) { }
            val chat = ChatConversation("chat", "pair", listOf("owner", "friend"), emptyMap())
            val own = KeyManager.getOrCreatePublicKey()
            val keys = mapOf("owner" to own, "friend" to own)
            transport.records["conversations/chat"] = mapOf("participantIds" to chat.participantIds)
            val old = repository.ensureRoomKey(chat, "owner", keys)
            val outgoing = prepareOutgoingMessage("chat", com.olive.app.data.account.AccountIdentity("owner", "owner_name"), "Queued", old, "stable-id", 123)
            transport.records["conversations/chat"] = transport.records.getValue("conversations/chat") + ("keyGeneration" to 1L)
            // Without a completed change nothing is re-encrypted, and the old key is refused even if it is sent directly.
            assertThrows(IllegalStateException::class.java) { runBlocking { repository.refreshOutgoing(outgoing) { } } }
            val stale = assertThrows(IllegalStateException::class.java) { runBlocking { repository.deliver(outgoing) } }
            assertFalse(messageDeliveryFailure(stale).permanent)
            assertFalse("conversations/chat/messages/stable-id" in transport.records)
            val refreshed = repository.refreshOutgoing(outgoing) { repository.ensureRoomKey(chat, "owner", keys) }
            val current = repository.existingRoomKey("chat", "owner")!!
            assertFalse(old.encoded.contentEquals(current.encoded))
            assertEquals(outgoing.id, refreshed.id)
            assertEquals(outgoing.clientSentAt, refreshed.clientSentAt)
            assertEquals(1L, refreshed.keyGeneration)
            assertEquals("Queued", EncryptionUtils.decryptText(refreshed.ciphertext, current))
            transport.records["conversations/chat/messages/stable-id"] = mapOf("senderUid" to "owner", "ciphertext" to outgoing.ciphertext, "clientSentAt" to 123L)
            assertEquals(outgoing, repository.refreshOutgoing(outgoing) { fail("An accepted message needs no key change") })
        }
    }

    @Test fun aPendingChangeIsNotCompletedForAClosedChatOrByADeviceWithoutTheKey() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            val transport = FirestoreTestDriver()
            val repository = SecureChatRepository(transport.db) { }
            val outgoing = prepareOutgoingMessage("chat", com.olive.app.data.account.AccountIdentity("owner", "owner_name"),
                "Queued", EncryptionUtils.generateSymmetricKey(), "stable-id", 123)
            val pending = mapOf("participantIds" to listOf("owner", "friend"), "keyGeneration" to 1L)
            fun refresh() = assertThrows(IllegalStateException::class.java) {
                runBlocking { repository.refreshOutgoing(outgoing) { throw AssertionError("The change must not start") } }
            }
            transport.records["conversations/chat"] = pending
            assertFalse(messageDeliveryFailure(refresh()).permanent)
            transport.records["conversations/chat"] = pending + ("closedAt" to 5L)
            assertTrue(messageDeliveryFailure(refresh()).permanent)
        }
    }

    @Test fun androidReadsTheSharedWebCryptoFormatFixture() {
        val text = checkNotNull(javaClass.classLoader?.getResourceAsStream("chat-key-history-v1.json")).bufferedReader().use { it.readText() }
        val fixture = org.json.JSONObject(text)
        val raw = java.util.Base64.getDecoder().decode(fixture.getString("currentKey"))
        val key = restoreChatKey(javax.crypto.spec.SecretKeySpec(raw, "AES"), 1, fixture.getString("keyHistory"))
        assertEquals("Earlier fixture", EncryptionUtils.decryptText(fixture.getString("earlierMessage"), key.atGeneration(0)))
        assertEquals("Current fixture", EncryptionUtils.decryptText(fixture.getString("currentMessage"), key))
    }

    @Test fun activationPublishesAccountRecoveryForTheFreshKeyInTheSameTransaction() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            val transport = FirestoreTestDriver()
            val repository = SecureChatRepository(transport.db) { }
            val recovery = com.olive.app.security.AccountRecoveryKey.generate()
            val enrolled = com.olive.app.security.AccountKeysetEnvelope.create("owner", recovery)
            val keyset = enrolled.unlock("owner", recovery)
            transport.records["accountKeyDirectories/owner"] = mapOf("ownerUid" to "owner", "keyId" to enrolled.keyId, "epoch" to enrolled.epoch,
                "algorithm" to "RSA-OAEP-256", "publicKey" to java.util.Base64.getEncoder().encodeToString(keyset.publicKey.encoded))
            val chat = ChatConversation("chat", "pair", listOf("owner", "friend"), emptyMap())
            transport.records["conversations/chat"] = mapOf("participantIds" to chat.participantIds)
            val own = KeyManager.getOrCreatePublicKey()
            val keys = mapOf("owner" to own, "friend" to own)
            val old = repository.ensureRoomKey(chat, "owner", keys)
            val earlier = EncryptionUtils.encryptText("Recover earlier", old)
            transport.records["conversations/chat"] = transport.records.getValue("conversations/chat") + ("keyGeneration" to 1L)
            val fresh = repository.ensureRoomKey(chat, "owner", keys)
            assertEquals(1L, transport.records.getValue("conversations/chat")["accountRoomKeyGeneration"])
            // Retain only the durable account envelope and its encrypted history, as on a replacement phone.
            transport.records["conversations/chat"] = transport.records.getValue("conversations/chat") - setOf("roomKeys", "participantPublicKeys")
            val recovered = repository.existingRoomKey("chat", "owner", keyset)!!
            assertArrayEquals(fresh.encoded, recovered.encoded)
            assertEquals("Recover earlier", EncryptionUtils.decryptText(earlier, recovered.atGeneration(0)))
        }
    }

}
