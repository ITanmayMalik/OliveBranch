// Saves a typed message at once, and sends it as soon as its chat has a key.
package com.olive.app.ui.session

import com.olive.app.data.errors.errorWithReason
import android.util.Log
import com.google.firebase.firestore.FirebaseFirestoreException
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.HeldMessage
import com.olive.app.data.messaging.MessageDeliveryStatus
import com.olive.app.data.messaging.MessageSendWorker
import com.olive.app.data.messaging.prepareOutgoingMessage
import com.olive.app.data.messaging.sanitizedMessageBody
import java.util.UUID
import javax.crypto.SecretKey
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val KEY_ATTEMPTS = 3

/**
 * Nothing is ever sent without the chat's key. A message typed before the key arrives is kept in the
 * locked outbox vault, shown as queued, and encrypted in the order it was typed.
 *
 * @param opening The job opening the current chat, so its key is not fetched twice.
 * @param publish Redraws the open chat's messages. The key is the one just used, for a chat that has none open.
 */
internal class SessionHeldSends(
    private val runtime: SessionRuntime,
    private val opening: () -> Job?,
    private val publish: suspend (conversationId: String, key: SecretKey?) -> Unit,
) {
    // Keeps one chat's messages in the order they were typed.
    private val order = mutableMapOf<String, Mutex>()
    private val draining = mutableMapOf<String, Job>()
    private val saving = mutableSetOf<String>()
    private val failed = mutableMapOf<String, MessageDeliveryStatus>()

    private fun lock(conversationId: String) = order.getOrPut(conversationId) { Mutex() }

    private fun openKey(conversationId: String): SecretKey? =
        runtime.activeRoomKey.takeIf { runtime.state.activeConversation?.id == conversationId }

    private suspend fun waiting(uid: String, conversationId: String): List<HeldMessage> =
        withContext(Dispatchers.IO) { runtime.messageOutbox.held(uid) }.filter { it.conversationId == conversationId }

    /** The open chat's waiting messages, as bubbles. */
    suspend fun messages(conversationId: String, uid: String): List<ChatMessage> =
        waiting(uid, conversationId).map {
            ChatMessage(
                id = it.id,
                senderUid = uid,
                senderUsername = runtime.state.coverUsername,
                body = it.body,
                sentAt = it.createdAt,
                deliveryStatus = failed[it.id] ?: MessageDeliveryStatus.QUEUED,
            )
        }

    /** Redraws only when something is waiting, so opening an ordinary chat does no extra work. */
    fun show(conversationId: String) {
        val uid = runtime.enrollment?.uid ?: return
        runtime.scope.launch { if (waiting(uid, conversationId).isNotEmpty()) publish(conversationId, null) }
    }

    fun send(text: String, onSent: () -> Unit) {
        val state = runtime.state
        runtime.secureChatRepository ?: return
        val device = runtime.enrollment ?: return
        val conversation = state.activeConversation ?: return
        val id = conversation.id
        // A second tap while the first is still being saved would send the same words twice.
        if (conversation.closedAt != 0L || !saving.add(id)) return
        val session = runtime.epoch
        state.message = null
        runtime.scope.launch {
            try {
                lock(id).withLock {
                    val key = openKey(id)
                    if (key != null && waiting(device.uid, id).isEmpty()) {
                        queue(device.uid, state.coverUsername, id, text, key, UUID.randomUUID().toString(), System.currentTimeMillis())
                    } else {
                        val message = HeldMessage(
                            UUID.randomUUID().toString(), id, sanitizedMessageBody(text), System.currentTimeMillis(),
                        )
                        withContext(Dispatchers.IO) { runtime.messageOutbox.hold(device.uid, message) }
                    }
                }
                if (runtime.epoch == session && state.activeConversation?.id == id) {
                    onSent()
                    publish(id, null)
                }
                flush(id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.e("OliveMessaging", "Encrypted message send failed", failure)
                if (runtime.epoch == session) report(failure)
            } finally {
                saving.remove(id)
            }
        }
    }

    private suspend fun queue(
        uid: String, username: String, conversationId: String, text: String, key: SecretKey, id: String, at: Long,
    ) {
        val outgoing = withContext(Dispatchers.Default) {
            prepareOutgoingMessage(conversationId, AccountIdentity(uid, username), text, key, id, at)
        }
        val queued = withContext(Dispatchers.IO) { runtime.messageOutbox.write(outgoing) }
        MessageSendWorker.enqueue(runtime.application, queued)
    }

    /** Picks up anything left from earlier, for example after the app was closed or a staff member joined. */
    fun flush(conversations: List<ChatConversation>) {
        val uid = runtime.enrollment?.uid ?: return
        runtime.scope.launch {
            val ids = runCatching {
                withContext(Dispatchers.IO) { runtime.messageOutbox.held(uid) }
            }.getOrDefault(emptyList()).mapTo(mutableSetOf(), HeldMessage::conversationId)
            conversations.filter { it.id in ids }.forEach { flush(it.id) }
        }
    }

    fun flush(conversationId: String) {
        if (draining[conversationId]?.isActive == true) return
        draining[conversationId] = runtime.scope.launch {
            try {
                drain(conversationId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("OliveMessaging", "Waiting messages stay queued", failure)
            }
        }
    }

    private suspend fun drain(conversationId: String) {
        val uid = runtime.enrollment?.uid ?: return
        val session = runtime.epoch
        fun current() = runtime.epoch == session && runtime.enrollment?.uid == uid
        while (current()) {
            val next = waiting(uid, conversationId).firstOrNull() ?: return
            // A failed message holds back the ones typed after it until it is retried or discarded.
            if (failed[next.id] != null) return
            val state = runtime.state
            val conversation = state.activeConversation?.takeIf { it.id == conversationId }
                ?: state.conversations.firstOrNull { it.id == conversationId } ?: return
            if (conversation.closedAt != 0L) {
                failed[next.id] = MessageDeliveryStatus.FAILED_PERMANENT
                publish(conversationId, null)
                return
            }
            // A ticket still waiting for staff has nobody to share a key with yet.
            if (conversation.type == "SUPPORT" && conversation.participantIds.size < 2) return
            val key = try {
                roomKey(conversation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (!current()) return
                failed[next.id] = MessageDeliveryStatus.FAILED_RETRYABLE
                report(failure)
                publish(conversationId, null)
                return
            }
            if (!current()) return
            lock(conversationId).withLock {
                // Discarded while the key was loading, or already queued before the app last closed.
                if (waiting(uid, conversationId).none { it.id == next.id }) return@withLock
                if (withContext(Dispatchers.IO) { runtime.messageOutbox.get(next.id) } == null) {
                    queue(uid, state.coverUsername, conversationId, next.body, key, next.id, next.createdAt)
                }
                withContext(Dispatchers.IO) { runtime.messageOutbox.release(uid, next.id) }
            }
            publish(conversationId, key)
        }
    }

    private suspend fun roomKey(conversation: ChatConversation): SecretKey {
        if (runtime.state.activeConversation?.id == conversation.id) opening()?.join()
        var attempt = 1
        while (true) {
            openKey(conversation.id)?.let { return it }
            try {
                return runtime.secureSharing.roomKey(conversation)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (attempt >= KEY_ATTEMPTS) throw failure
                delay((attempt++ * 2_000).milliseconds)
            }
        }
    }

    private fun report(failure: Exception) {
        val denied = failure is FirebaseFirestoreException &&
            failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        runtime.state.message = if (denied) runtime.application.getString(R.string.messaging_send_denied)
        else runtime.application.errorWithReason(R.string.fb_errchat_send, failure)
    }

    /** Tries a waiting message again. False when the id belongs to the ordinary outbox. */
    suspend fun retry(id: String): Boolean {
        val uid = runtime.enrollment?.uid ?: return false
        val message = withContext(Dispatchers.IO) { runtime.messageOutbox.held(uid) }.firstOrNull { it.id == id }
            ?: return false
        failed.remove(id)
        publish(message.conversationId, null)
        flush(message.conversationId)
        return true
    }

    /** Throws away a waiting message. False when the id is not a waiting one, or it has just been queued to send. */
    suspend fun discard(id: String): Boolean {
        val uid = runtime.enrollment?.uid ?: return false
        val message = withContext(Dispatchers.IO) { runtime.messageOutbox.held(uid) }.firstOrNull { it.id == id }
            ?: return false
        // The same lock is held while a waiting message moves to the outbox.
        val discarded = lock(message.conversationId).withLock {
            withContext(Dispatchers.IO) {
                val outbox = runtime.messageOutbox
                val waiting = outbox.held(uid).any { it.id == id }
                if (waiting) outbox.release(uid, id)
                waiting && outbox.get(id) == null
            }
        }
        failed.remove(id)
        if (!discarded) return false
        publish(message.conversationId, null)
        flush(message.conversationId)
        return true
    }
}
