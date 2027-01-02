// Deletes a message that has not been sent, without racing a send that is under way.
package com.olive.app.data.messaging

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Longer than the server can go on working on a request after this phone has given up on it. */
internal const val SEND_SETTLE_MS = 120_000L

private val deliveryLocks = ConcurrentHashMap<Pair<String, String>, Mutex>()

/** Held while a message of this chat is being sent, and while one is being deleted. */
internal fun deliveryLock(ownerUid: String, conversationId: String): Mutex =
    deliveryLocks.getOrPut(ownerUid to conversationId) { Mutex() }

internal enum class UnsentDeleteResult { DELETED, ALREADY_SENT, MAYBE_SENT }

/**
 * Runs one upload to its end even when the worker is stopped, and records when it ran. From then on the message
 * may have reached the server, so a delete has to ask the server first.
 */
internal suspend fun recordingAttempt(
    store: MessageOutboxStore,
    message: OutgoingMessage,
    now: () -> Long = System::currentTimeMillis,
    send: suspend (OutgoingMessage) -> Unit,
) = withContext(NonCancellable) {
    val started = store.updateIfPresent(message.id) { it.copy(lastAttemptAt = now()) } ?: return@withContext
    try {
        send(started)
    } finally {
        store.updateIfPresent(message.id) { it.copy(lastAttemptAt = now()) }
    }
}

/**
 * Deletes a queued, retrying or refused message. It is kept when it is being sent, or when it may have been sent.
 *
 * @param isOnServer Asks the server whether the message arrived. It must fail rather than answer from a cache.
 */
internal suspend fun deleteUnsent(
    store: MessageOutboxStore,
    ownerUid: String,
    id: String,
    now: () -> Long = System::currentTimeMillis,
    isOnServer: suspend (OutgoingMessage) -> Boolean,
): UnsentDeleteResult {
    val conversationId = store.get(id)?.takeIf { it.ownerUid == ownerUid }?.conversationId
        ?: return UnsentDeleteResult.MAYBE_SENT
    val lock = deliveryLock(ownerUid, conversationId)
    if (!lock.tryLock()) return UnsentDeleteResult.MAYBE_SENT
    try {
        val message = store.get(id) ?: return UnsentDeleteResult.MAYBE_SENT
        if (message.status == MessageDeliveryStatus.SENT) return UnsentDeleteResult.ALREADY_SENT
        if (!canDiscardFailedMessage(message.status)) return UnsentDeleteResult.MAYBE_SENT
        if (message.status != MessageDeliveryStatus.FAILED_PERMANENT && message.lastAttemptAt > 0) {
            val arrived = try {
                isOnServer(message)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                return UnsentDeleteResult.MAYBE_SENT
            }
            if (arrived) {
                store.updateIfPresent(id) { it.copy(status = MessageDeliveryStatus.SENT, failureCode = null) }
                return UnsentDeleteResult.ALREADY_SENT
            }
            // The server may still be working on a request whose answer never came back.
            if (abs(now() - message.lastAttemptAt) < SEND_SETTLE_MS) return UnsentDeleteResult.MAYBE_SENT
        }
        store.remove(ownerUid, id)
        return UnsentDeleteResult.DELETED
    } finally {
        lock.unlock()
    }
}
