// Opens and closes direct and support chats.
package com.olive.app.ui.session

import com.olive.app.data.errors.errorWithReason
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.R
import android.util.Log
import androidx.core.content.edit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.data.network.hasValidatedInternetConnection
import kotlinx.coroutines.delay
import com.olive.app.security.EncryptionUtils
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.UNCONFIRMED_DEVICE
import com.olive.app.data.messaging.keepsEarlierKeys
import com.olive.app.data.messaging.ChatCacheException
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.SecureChatRepository
import com.olive.app.data.messaging.DirectoryUser
import com.olive.app.data.messaging.MessageDeliveryStatus
import com.olive.app.data.messaging.MessageSendWorker
import com.olive.app.data.messaging.OutgoingMessage
import com.olive.app.data.messaging.UnsentDeleteResult
import com.olive.app.data.messaging.canDiscardFailedMessage
import com.olive.app.data.messaging.canManuallyRetryMessage
import com.olive.app.data.messaging.deleteUnsent
import com.olive.app.data.messaging.atGeneration
import com.olive.app.data.messaging.withRoomKey
import com.olive.app.data.messaging.HistoryRoomKey
import com.olive.app.data.messaging.chatGeneration
import com.olive.app.data.messaging.restoreChatKey
import com.olive.app.security.KeyManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import javax.crypto.SecretKey


// Owns conversation selection, messages and read markers.
internal class SessionConversations(
    private val runtime: SessionRuntime,
    private val archiveWriter: suspend (uid: String, id: String, closed: Boolean, archived: Boolean) -> Unit =
        { uid, id, closed, archived ->
            if (closed) runtime.store.setClosedConversationRestored(uid, id, !archived)
            else runtime.store.setConversationArchived(uid, id, archived)
        },
) {
    private data class ArchivePreference(val uid: String, val id: String, val closed: Boolean)
    private class ArchiveRequest(val archived: Boolean, val epoch: Long, val onSaved: () -> Unit)
    private class ArchiveWrites(var latest: ArchiveRequest) {
        val queued = ArrayDeque<ArchiveRequest>().apply { addLast(latest) }
    }

    private val pendingArchiveWrites = mutableMapOf<ArchivePreference, ArchiveWrites>()
    private val held = SessionHeldSends(runtime, { openingChat }) { conversationId, key ->
        val uid = runtime.enrollment?.uid
        if (uid != null) publishMessages(conversationId, uid, runtime.activeRoomKey ?: key, null, runtime.epoch)
    }
    private var keySubscription: ChatSubscription? = null
    private val observedKeys = mutableMapOf<String, String>()
    private var keyParticipants = emptyMap<String, String>()
    private var keyVersion = 0
    private var openingChat: Job? = null
    private val sharingKeys = mutableSetOf<String>()
    private var messageLoadTimeout: Job? = null
    var loadingConversation by mutableStateOf(false)
        private set

    /**
     * Cancels the loading timeout and clears the conversation's loading indicator.
     */
    private fun finishLoadingConversation() {
        messageLoadTimeout?.cancel()
        messageLoadTimeout = null
        loadingConversation = false
    }
    /**
     * Opens a direct, group, or support chat for a signed in participant and starts loading its encrypted history.
     *
     * @param conversation The chat to open, including its current participants and ticket details.
     * @param preserveMessages Keeps existing messages and the room key when reopening the same chat.
     */
    fun openConversation(conversation: ChatConversation, preserveMessages: Boolean = false) {
        with(runtime) {
            val uid = enrollment?.uid ?: return
            val canOpen = (state.screen == SessionScreen.Safe && state.page == SafePage.Messages) ||
                (state.screen == SessionScreen.Portal && state.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN))
            if (!canOpen || uid !in conversation.participantIds) return

            openingChat?.cancel()
            messageSubscription?.close()
            messageSubscription = null
            messageOutboxObservation?.cancel()
            messageOutboxObservation = null

            val sameConversation = state.activeConversation?.id == conversation.id
            if (!sameConversation || keyParticipants != conversation.participantUsernames) {
                observeConversationKeys(conversation, uid)
            }
            val resetMessages = !preserveMessages || !sameConversation
            if (resetMessages) {
                finishLoadingConversation()
                state.chatMessages = emptyList()
                remoteChatMessages = emptyList()
                activeRoomKey = null
            }
            if (!sameConversation) {
                state.chatKeyWarning = false
                state.chatDeviceWarning = false
            }
            state.activeConversation = conversation
            state.message = null
            conversationActions.markConversationRead(conversation)

            if (secureChatRepository == null || (conversation.type == "SUPPORT" && conversation.participantIds.size < 2)) {
                activeRoomKey = null
                state.messagingBusy = false
                held.show(conversation.id)
                return
            }
            val token = epoch
            val initialKeyVersion = keyVersion
            state.messagingBusy = true
            // A chat with nothing in it yet opens at once, with no loading placeholder.
            if (resetMessages && conversation.lastMessageId.isNotBlank()) {
                startConversationLoadingTimeout(conversation.id, token)
            }
            if (resetMessages) held.show(conversation.id)
            openingChat = scope.launch { loadConversation(conversation, uid, token, initialKeyVersion) }
        }
    }

    /**
     * Watches room-key changes and shares an available room key with newly registered participant devices.
     *
     * @param conversation The conversation whose keys and participant devices are watched.
     * @param uid The account opening the conversation.
     */
    private fun observeConversationKeys(conversation: ChatConversation, uid: String) {
        with(runtime) {
            with(state) {
                val observationEpoch = epoch
                keySubscription?.close()
                observedKeys.clear()
                keyParticipants = conversation.participantUsernames
                keyVersion = 0
                val unconfirmedMembers = mutableSetOf<String>()
                secureChatRepository?.onDamagedKeys = { id ->
                    if (epoch == observationEpoch && activeConversation?.id == id) chatKeyWarning = true
                }
                keySubscription = secureChatRepository?.observeKeyChanges(
                    conversation,
                    uid,
                    onKey = keyChanged@{ path, fingerprint ->
                        if (epoch != observationEpoch || enrollment?.uid != uid) return@keyChanged
                        val selected = activeConversation?.takeIf { it.id == conversation.id } ?: return@keyChanged
                        val previous = observedKeys.put(path, fingerprint)
                        if (fingerprint.isBlank()) return@keyChanged
                        val isInitialDirectorySnapshot = previous == null && path.contains("messageDirectory/")
                        if (!isInitialDirectorySnapshot && previous != fingerprint) {
                            keyVersion++
                            if (activeRoomKey == null && !messagingBusy) openConversation(selected)
                        }
                    },
                    onDevices = devicesChanged@{ path, fingerprint ->
                        if (epoch != observationEpoch || enrollment?.uid != uid ||
                            activeConversation?.id != conversation.id ||
                            observedKeys.put(path, fingerprint) == fingerprint
                        ) return@devicesChanged
                        if (UNCONFIRMED_DEVICE in fingerprint) unconfirmedMembers += path else unconfirmedMembers -= path
                        chatDeviceWarning = unconfirmedMembers.isNotEmpty()
                        val availableKey = activeRoomKey ?: return@devicesChanged
                        scope.launch {
                            try {
                                if (epoch == observationEpoch && enrollment?.uid == uid &&
                                    activeConversation?.id == conversation.id &&
                                    activeConversation?.participantIds == conversation.participantIds
                                ) {
                                    secureChatRepository?.shareWithRegisteredDevices(conversation, availableKey)
                                    secureSharing.invalidateConversationSharedSync()
                                    secureSharing.syncSharedItemsForConversation(conversation, state.chatMessages)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                // The next directory update or conversation open retries device approval.
                            }
                        }
                    },
                )
            }
        }
    }

    /**
     * Starts the loading indicator and reports a timeout when the selected chat has no messages to show.
     *
     * @param conversationId The chat that is loading.
     * @param token Session epoch captured when the chat load started.
     */
    private fun startConversationLoadingTimeout(conversationId: String, token: Long) {
        loadingConversation = true
        messageLoadTimeout = runtime.scope.launch {
            delay(20_000.milliseconds)
            if (isCurrentConversation(conversationId, token) && loadingConversation) {
                loadingConversation = false
                if (runtime.state.chatMessages.isEmpty()) {
                    runtime.state.message = runtime.application.getString(R.string.fb_errchat_open_chat_slow)
                }
            }
        }
    }

    /**
     * Shows any verified cached messages, opens the room key, and starts observing live messages.
     *
     * @param conversation The chat being opened.
     * @param uid The account opening the chat.
     * @param token Session epoch that must still match when the chat finishes loading.
     * @param initialKeyVersion The observed key version before loading started.
     */
    private suspend fun loadConversation(conversation: ChatConversation, uid: String, token: Long, initialKeyVersion: Int) {
        with(runtime) {
            with(state) {
                try {
                    val secure = checkNotNull(secureChatRepository)
                    val cached = withContext(Dispatchers.IO) { runCatching { readCachedAccess(uid, conversation.id) }.getOrNull() }
                    if (cached != null && isCurrentConversation(conversation.id, token)) {
                        val cachedKey = runCatching { restoreChatKey(KeyManager.unwrapKey(cached.wrappedRoomKey), cached.conversation.roomKeyGeneration, cached.conversation.keyHistory) }.getOrNull()
                        if (cachedKey != null) {
                            val messages = withContext(Dispatchers.Default) { secure.decryptMessages(cached.messages, cachedKey) }
                            if (isCurrentConversation(conversation.id, token)) {
                                remoteChatMessages = messages
                                activeRoomKey = cachedKey
                                loadingConversation = false
                                publishMessages(conversation.id, uid, cachedKey, null, token)
                            }
                        }
                    }

                    val key = openRoomKey(secure, conversation, uid, token, cached != null)
                    if (!isCurrentConversation(conversation.id, token)) return
                    // Compared with the key this device last used. A warning only, never a block.
                    if (cached != null && cached.messages.isNotEmpty() && runCatching {
                            !keepsEarlierKeys(restoreChatKey(KeyManager.unwrapKey(cached.wrappedRoomKey),
                                cached.conversation.roomKeyGeneration, cached.conversation.keyHistory), key)
                        }.getOrDefault(false)
                    ) chatKeyWarning = true
                    activeRoomKey = key
                    startMessageObservation(conversation, uid, key, token)
                    publishMessages(conversation.id, uid, key, null, token)
                    held.flush(conversation.id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("OliveMessaging", "Unable to open encrypted conversation ${conversation.id}", failure)
                    if (isCurrentConversation(conversation.id, token)) {
                        finishLoadingConversation()
                        activeRoomKey = null
                        remoteChatMessages = emptyList()
                        chatMessages = emptyList()
                        held.show(conversation.id)
                    }
                    if (epoch == token) message = if (failure.message.orEmpty().contains("room key unavailable", ignoreCase = true)) {
                        application.getString(R.string.fb_errchat_no_key)
                    } else application.errorWithReason(R.string.fb_errchat_open_chat, failure)
                } finally {
                    if (isCurrentConversation(conversation.id, token) &&
                        kotlinx.coroutines.currentCoroutineContext()[Job]?.isCancelled != true
                    ) {
                        messagingBusy = false
                        val updated = activeConversation
                        if (messageSubscription == null && updated?.id == conversation.id &&
                            (updated.updatedAt != conversation.updatedAt ||
                                (activeRoomKey == null && keyVersion != initialKeyVersion))
                        ) {
                            openConversation(updated)
                        }
                    }
                }
            }
        }
    }

    /**
     * Requests the online room key and falls back to cached access or account recovery when allowed.
     *
     * @param secure The repository that reads and decrypts encrypted chat data.
     * @param conversation The chat whose key is needed.
     * @param uid The account opening the chat.
     * @param token Session epoch captured when the key request started.
     * @param hasCachedAccess Whether the device already holds a cached access record for the chat.
     * @return The key that can decrypt the chat's messages.
     */
    private suspend fun openRoomKey(
        secure: SecureChatRepository,
        conversation: ChatConversation,
        uid: String,
        token: Long,
        hasCachedAccess: Boolean,
    ): SecretKey = with(runtime) {
        try {
            withTimeoutOrNull(if (hasCachedAccess) 3_000.milliseconds else 15_000.milliseconds) {
                val onlineKey = secureSharing.roomKey(conversation)
                val wrapped = secure.wrappedRoomKey(conversation.id, uid)
                    ?: error("Wrapped room key unavailable")
                saveCachedAccess(uid, conversation, wrapped, onlineKey)
                onlineKey
            } ?: run {
                // The short cached-open limit can cut off sharing the key with a new member, so finish it separately.
                if (hasCachedAccess) scope.launch { shareRoomKeyWithMembers(conversation.id) }
                error("Online room key timed out")
            }
        } catch (onlineFailure: Exception) {
            if (onlineFailure is CancellationException) throw onlineFailure
            if (isAccessDenied(onlineFailure)) {
                withContext(Dispatchers.IO) { chatCache.remove(uid, conversation.id) }
                throw onlineFailure
            }
            try {
                val cached = withContext(Dispatchers.IO) { readCachedAccess(uid, conversation.id) }
                val offlineKey = restoreChatKey(KeyManager.unwrapKey(cached.wrappedRoomKey), cached.conversation.roomKeyGeneration, cached.conversation.keyHistory)
                val messages = withContext(Dispatchers.Default) { secure.decryptMessages(cached.messages, offlineKey) }
                if (isCurrentConversation(conversation.id, token)) remoteChatMessages = messages
                offlineKey
            } catch (cacheFailure: Exception) {
                if (cacheFailure is CancellationException) throw cacheFailure
                val recoveredKey = secureSharing.recoverRoomKey(conversation)
                val wrapped = runCatching { secure.wrappedRoomKey(conversation.id, uid) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                wrapped?.let { saveCachedAccess(uid, conversation, it, recoveredKey) }
                recoveredKey
            }
        }
    }

    /**
     * Checks whether the server refused this account. Ticket keys are prepared by a callable, so a removed
     * member can be refused there before Firestore is read.
     *
     * @param failure The exception raised while requesting the room key.
     * @return True when cached access must be removed instead of used.
     */
    private fun isAccessDenied(failure: Exception): Boolean =
        (failure is FirebaseFirestoreException &&
            failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) ||
            (failure is FirebaseFunctionsException &&
                failure.code == FirebaseFunctionsException.Code.PERMISSION_DENIED)

    /**
     * Wraps the existing room key for the chat's current members without needing the chat to be open.
     *
     * Retries briefly because a new member's directory entry can still be settling on the server.
     *
     * @param conversationId The chat whose membership changed on the server.
     * @return True once the server holds a wrapped key for every current member.
     */
    suspend fun shareRoomKeyWithMembers(conversationId: String): Boolean {
        val uid = runtime.enrollment?.uid ?: return false
        val messaging = runtime.messagingRepository ?: return false
        val secure = runtime.secureChatRepository ?: return false
        val token = runtime.epoch
        if (!sharingKeys.add(conversationId)) return false
        try {
            for (attempt in 1..KEY_SHARE_ATTEMPTS) {
                if (runtime.epoch != token || runtime.enrollment?.uid != uid) return false
                try {
                    var member = true
                    val shared = withTimeoutOrNull(30_000.milliseconds) {
                        val latest = messaging.getConversation(conversationId)
                        // The session or membership can end while the server read is in flight.
                        if (latest == null || uid !in latest.participantIds || latest.participantIds.size < 2 ||
                            runtime.epoch != token || runtime.enrollment?.uid != uid
                        ) {
                            member = false
                            return@withTimeoutOrNull false
                        }
                        runtime.secureSharing.roomKey(latest)
                        secure.readyRoomKey(latest, uid) != null
                    }
                    if (!member) return false
                    if (shared == true) return true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w("OliveMessaging", "Room key sharing will be retried", failure)
                }
                if (attempt < KEY_SHARE_ATTEMPTS) delay((attempt * 2_000).milliseconds)
            }
            return false
        } finally {
            sharingKeys.remove(conversationId)
        }
    }

    /**
     * Checks whether an asynchronous result still belongs to the selected chat and signed in session.
     *
     * @param conversationId The chat that started the operation.
     * @param token The session epoch captured at the start.
     * @return True when the same chat is still selected in the same session.
     */
    private fun isCurrentConversation(conversationId: String, token: Long): Boolean =
        runtime.epoch == token && runtime.state.activeConversation?.id == conversationId

    /**
     * Reads cached chat access for the current device. Call from the IO dispatcher.
     *
     * @param uid The account that owns the cache record.
     * @param conversationId The chat to read.
     * @return The device's cached chat access, including any encrypted messages.
     */
    private fun readCachedAccess(uid: String, conversationId: String) =
        runtime.chatCache.open(uid, conversationId, KeyManager.deviceId(), System.currentTimeMillis())

    /**
     * Stores the wrapped room key and chat metadata for later offline access.
     *
     * @param uid The account that owns the cache record.
     * @param conversation The chat metadata to cache.
     * @param wrapped The room key wrapped for this device.
     */
    private suspend fun saveCachedAccess(uid: String, conversation: ChatConversation, wrapped: String, key: SecretKey? = null) {
        withContext(Dispatchers.IO) {
            runtime.chatCache.saveAccess(uid, if (key == null) conversation else conversation.copy(
                keyGeneration = key.chatGeneration, roomKeyGeneration = key.chatGeneration,
                keyHistory = (key as? HistoryRoomKey)?.encryptedHistory.orEmpty(),
            ), wrapped, KeyManager.deviceId(), System.currentTimeMillis())
        }
    }

    /**
     * Cancels the pending open and stops listening for the current chat's key and device changes.
     */
    fun stopKeyObservation() {
        finishLoadingConversation()
        openingChat?.cancel()
        openingChat = null
        keySubscription?.close()
        keySubscription = null
        keyParticipants = emptyMap()
        observedKeys.clear()
    }

    /**
     * Closes the active chat, stops its listeners, and clears its messages and room key from the session.
     */
    fun closeConversation() {
        stopKeyObservation()
        with(runtime) {
            with(state) {
                messageSubscription?.close()
                messageSubscription = null
                messageOutboxObservation?.cancel()
                messageOutboxObservation = null
                activeConversation = null
                activeRoomKey = null
                chatMessages = emptyList()
                remoteChatMessages = emptyList()
                chatKeyWarning = false
                chatDeviceWarning = false
                messagingBusy = false
                message = null
            }
        }
    }

    /**
     * Saves a message for the active chat and clears the composer at once. With the chat's key ready it is
     * encrypted into the outbox straight away. Otherwise it waits, visibly queued, until the key arrives.
     *
     * @param text The message text from the composer.
     * @param onSent Runs once the message is safely saved, if the same account and chat are still active.
     */
    fun sendMessage(text: String, onSent: () -> Unit = {}) = held.send(text, onSent)

    /** Sends anything still waiting for a key in these chats. */
    fun flushHeld(conversations: List<ChatConversation>) = held.flush(conversations)

    /** True while a chat is still being opened. */
    val isOpeningChat: Boolean get() = openingChat?.isActive == true

    /**
     * Retries a message if it is eligible for retry and is first in the signed in account's chat outbox.
     *
     * @param chat The visible message whose delivery should be retried.
     */
    fun retryMessage(chat: ChatMessage) {
        if (!canManuallyRetryMessage(chat.deliveryStatus)) return
        val uid = runtime.enrollment?.uid ?: return
        runtime.scope.launch {
            if (held.retry(chat.id)) return@launch
            val outgoing = withContext(Dispatchers.IO) {
                runtime.messageOutbox.get(chat.id)?.takeIf { candidate ->
                    candidate.ownerUid == uid &&
                            runtime.messageOutbox.head(uid, candidate.conversationId)?.id == candidate.id
                }?.let {
                    runtime.messageOutbox.update(it.id) { current ->
                        // The button may be out of date. A message that is being sent is left alone.
                        if (!canManuallyRetryMessage(current.status)) current else current.copy(
                            status = MessageDeliveryStatus.QUEUED,
                            attemptCount = 0,
                            failureCode = null,
                        )
                    }
                }
            }?.takeIf { it.status == MessageDeliveryStatus.QUEUED } ?: return@launch
            MessageSendWorker.retryNow(runtime.application, outgoing)
        }
    }

    /**
     * Deletes an unsent message and sends the ones after it. One that was sent, or may have been, is kept and the
     * sender is told.
     *
     * @param chat The queued, retrying or failed message selected for deletion.
     */
    fun discardFailedMessage(chat: ChatMessage) {
        if (!canDiscardFailedMessage(chat.deliveryStatus)) return
        val uid = runtime.enrollment?.uid ?: return
        runtime.scope.launch {
            if (held.discard(chat.id)) return@launch
            val (result, next) = withContext(Dispatchers.IO) {
                val outbox = runtime.messageOutbox
                val message = outbox.get(chat.id)?.takeIf { it.ownerUid == uid } ?: return@withContext null
                val first = outbox.head(uid, message.conversationId)?.id == message.id
                val result = deleteUnsent(outbox, uid, message.id) {
                    checkNotNull(runtime.secureChatRepository).isStored(it)
                }
                result to outbox.head(uid, message.conversationId)
                    ?.takeIf { first && result != UnsentDeleteResult.MAYBE_SENT }
            } ?: return@launch
            // The deleted message may have been waiting for its next attempt, so the following one starts now.
            next?.let { MessageSendWorker.retryNow(runtime.application, it) }
            if (runtime.enrollment?.uid != uid) return@launch
            when (result) {
                UnsentDeleteResult.DELETED -> Unit
                UnsentDeleteResult.ALREADY_SENT ->
                    runtime.state.message = runtime.application.getString(R.string.fb_errchat_delete_already_sent)
                UnsentDeleteResult.MAYBE_SENT ->
                    runtime.state.message = runtime.application.getString(R.string.fb_errchat_delete_maybe_sent)
            }
        }
    }

    /**
     * Revokes any attachment access granted through a sent message and requests that the message be unsent.
     *
     * @param chat The sent message in the active chat.
     */
    fun unsendMessage(chat: ChatMessage) {
        with(runtime) {
            with(state) {
                val conversation = activeConversation ?: return
                if (chat.deliveryStatus != MessageDeliveryStatus.SENT) return
                val sharesItem = chat.body.substringBefore(":") in setOf("SHARED_MEDIA", "SHARED_NOTE", "SHARED_INCIDENT")
                messaging.runMessagingAction(
                    runtime.application.getString(
                        if (sharesItem) R.string.share_access_not_removed else R.string.fb_errchat_unsend,
                    ),
                ) { _, device, _ ->
                    secureSharing.revokeIfShared(chat, conversation, device.uid)
                    checkNotNull(secureChatRepository) {
                        runtime.application.getString(R.string.secure_messaging_unavailable)
                    }
                        .unsend(conversation.id, chat, device.uid)
                }
            }
        }
    }

    /**
     * Merges server messages with locally queued messages and removes acknowledged outbox entries.
     *
     * @param conversationId The chat whose timeline is being updated.
     * @param ownerUid The signed in account that owns the outbox.
     * @param roomKey The encryption key used to read pending messages, or null before the chat has one.
     * @param suppliedOutgoing The current outbox snapshot, or null to read it from storage.
     * @param token The session version used to ignore results from an earlier sign in.
     */
    private suspend fun publishMessages(
        conversationId: String,
        ownerUid: String,
        roomKey: javax.crypto.SecretKey?,
        suppliedOutgoing: List<OutgoingMessage>?,
        token: Long,
    ) {
        val outgoing = suppliedOutgoing ?: withContext(Dispatchers.IO) {
            runtime.messageOutbox.all(ownerUid)
        }
        if (runtime.epoch != token || runtime.state.activeConversation?.id != conversationId) return
        val remote = runtime.remoteChatMessages
        val remoteIds = remote.mapTo(mutableSetOf(), ChatMessage::id)
        withContext(Dispatchers.IO) {
            outgoing.filter { it.status == MessageDeliveryStatus.SENT && it.id in remoteIds }
                .forEach { runtime.messageOutbox.remove(ownerUid, it.id) }
        }
        val waiting = held.messages(conversationId, ownerUid)
        val local = withContext(Dispatchers.Default) {
            if (roomKey == null) emptyList() else outgoing.asSequence().filter {
                it.conversationId == conversationId && it.id !in remoteIds
            }.mapNotNull { pending ->
                runCatching {
                    ChatMessage(
                        id = pending.id,
                        senderUid = pending.ownerUid,
                        senderUsername = pending.senderUsername,
                        body = EncryptionUtils.decryptText(pending.ciphertext, roomKey.atGeneration(pending.keyGeneration)),
                        sentAt = pending.clientSentAt,
                        deliveryStatus = pending.status,
                        deliveryFailureCode = pending.failureCode,
                    )
                }.getOrNull()
            }.toList()
        }
        if (runtime.epoch == token && runtime.state.activeConversation?.id == conversationId) {
            runtime.state.chatMessages = (remote + local + waiting)
                .distinctBy(ChatMessage::id)
                .sortedWith(compareBy(ChatMessage::sentAt, ChatMessage::id))
            runtime.state.activeConversation?.takeIf { it.id == conversationId && roomKey != null }?.let { active ->
                runtime.secureSharing.syncSharedItemsForConversation(active, runtime.state.chatMessages)
            }
        }
    }

    /**
     * Listens to server messages and the device outbox so the timeline updates while the chat stays open.
     *
     * @param conversation The chat whose messages should be observed.
     * @param ownerUid The signed in account that owns the outbox.
     * @param roomKey The encryption key used to read messages.
     * @param token The session version captured when the chat was opened.
     */
    private fun startMessageObservation(
        conversation: ChatConversation,
        ownerUid: String,
        roomKey: javax.crypto.SecretKey,
        token: Long,
    ) {
        with(runtime) {
            val secure = secureChatRepository ?: return
            MessageSendWorker.enqueuePending(application, ownerUid)
            messageOutboxObservation?.cancel()
            messageOutboxObservation = scope.launch {
                messageOutbox.observe(ownerUid).collect { outgoing ->
                    publishMessages(conversation.id, ownerUid, roomKey, outgoing, token)
                }
            }
            messageSubscription?.close()
            messageSubscription = secure.observeMessages(
                conversation.id,
                roomKey,
                { rows ->
                    if (epoch == token && state.activeConversation?.id == conversation.id) {
                        remoteChatMessages = rows
                        scope.launch {
                            publishMessages(conversation.id, ownerUid, roomKey, null, token)
                            if (epoch == token && state.activeConversation?.id == conversation.id &&
                                !hasValidatedInternetConnection(application)) finishLoadingConversation()
                        }
                    }
                },
                { _ ->
                    if (epoch == token && state.activeConversation?.id == conversation.id) finishLoadingConversation()
                    if (epoch == token && remoteChatMessages.isEmpty()) {
                        state.message = application.errorWithReason(
                            R.string.fb_errchat_load_chat, secure.lastListenerError,
                        )
                    }
                },
                { encrypted ->
                    scope.launch {
                        if (epoch == token && state.activeConversation?.id == conversation.id) {
                            publishMessages(conversation.id, ownerUid, roomKey, null, token)
                            if (epoch == token && state.activeConversation?.id == conversation.id) finishLoadingConversation()
                        }
                        try {
                            val wrapped = secure.wrappedRoomKey(conversation.id, ownerUid)
                                ?: throw ChatCacheException("Wrapped room key unavailable")
                            val confirmedKey = secure.existingRoomKey(conversation.id, ownerUid) ?: error("Conversation key unavailable")
                            check(KeyManager.unwrapKey(wrapped).encoded.contentEquals(confirmedKey.encoded))
                            withContext(Dispatchers.IO) {
                                chatCache.saveAccess(
                                    ownerUid,
                                    (state.activeConversation?.takeIf { it.id == conversation.id }
                                        ?: conversation).withRoomKey(confirmedKey),
                                    wrapped,
                                    KeyManager.deviceId(),
                                    System.currentTimeMillis(),
                                    requireIndexed = true,
                                )
                                chatCache.saveMessages(
                                    ownerUid,
                                    conversation.id,
                                    encrypted,
                                    System.currentTimeMillis(),
                                )
                            }
                            if (epoch == token && state.activeConversation?.id == conversation.id &&
                                activeRoomKey?.encoded?.let(confirmedKey.encoded::contentEquals) != true
                            ) {
                                activeRoomKey = confirmedKey
                                startMessageObservation(conversation, ownerUid, confirmedKey, token)
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            // A transient revalidation failure never extends the offline lease.
                        }
                    }
                },
            )
        }
    }

    /**
     * Saves the signed in account's archive or restore preference for one chat on this device.
     *
     * @param conversation The chat to move between the active and archived lists.
     * @param archived True to archive the chat, or false to restore it to the active list.
     * @param onSaved Runs after the device saves the requested state for the active account.
     */
    fun setArchived(conversation: ChatConversation, archived: Boolean, onSaved: () -> Unit = {}) {
        with(runtime) {
            val uid = enrollment?.uid ?: return
            if (uid !in conversation.participantIds) return
            val id = conversation.id
            val closed = conversation.closedAt > 0L
            val wasArchived = if (closed) id !in state.restoredClosedConversationIds
                else id in state.archivedConversationIds
            if (wasArchived == archived) return
            val operation = ArchivePreference(uid, id, closed)
            val request = ArchiveRequest(archived, epoch, onSaved)
            /**
             * Updates local state to reflect archived visibility.
             *
             * @param value Whether archived conversations should be shown.
             */
            fun showArchived(value: Boolean) {
                if (closed) {
                    val restored = state.restoredClosedConversationIds
                    state.restoredClosedConversationIds = if (value) restored - id else restored + id
                } else {
                    val archivedIds = state.archivedConversationIds
                    state.archivedConversationIds = if (value) archivedIds + id else archivedIds - id
                }
            }
            showArchived(archived)
            val running = pendingArchiveWrites[operation]
            if (running != null) {
                running.latest = request
                running.queued.addLast(request)
                return
            }
            val writes = ArchiveWrites(request)
            pendingArchiveWrites[operation] = writes

            fun isCurrent(write: ArchiveRequest): Boolean =
                writes.latest === write && epoch == write.epoch && enrollment?.uid == uid

            scope.launch {
                var confirmed: Boolean? = null
                try {
                    while (true) {
                        val write = writes.queued.removeFirstOrNull() ?: break
                        val saved = try {
                            withContext(Dispatchers.IO) { archiveWriter(uid, id, closed, write.archived) }
                            confirmed = write.archived
                            true
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        }
                        if (!isCurrent(write)) continue
                        if (saved) {
                            write.onSaved()
                        } else {
                            val durable = confirmed ?: try {
                                withContext(Dispatchers.IO) {
                                    if (closed) id !in store.restoredClosedConversationIds(uid)
                                    else id in store.archivedConversationIds(uid)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                wasArchived
                            }
                            if (isCurrent(write)) {
                                showArchived(durable)
                                state.message = application.getString(R.string.fb_errchat_archive)
                            }
                        }
                    }
                } finally {
                    pendingArchiveWrites.remove(operation)
                }
            }
        }
    }

    /**
     * Saves one private note about a contact for the signed in account on this device.
     *
     * @param target The contact the note is about.
     * @param text The replacement note body. A blank body removes the saved note.
     * @param onSaved Runs after the saved notes are loaded into the same active account's session.
     */
    fun savePrivateNote(target: DirectoryUser, text: String, onSaved: () -> Unit = {}) {
        with(runtime) {
            val uid = enrollment?.uid ?: return
            if (target.uid == uid || text.length > 20_000 || state.messagingBusy) return
            val organizationAccount = state.profile?.role in setOf(AccountRole.STAFF, AccountRole.ADMIN)
            if (!organizationAccount && state.friends.none { it.uid == target.uid }) {
                state.message = runtime.application.getString(R.string.private_note_friends_only)
                return
            }
            val noteEpoch = epoch
            state.messagingBusy = true
            scope.launch {
                // Replace only this owner's note for this person.
                try {
                    val notes = withContext(Dispatchers.IO) {
                        store.savePrivateContactNote(uid, target.uid, target.username, text)
                        store.privateContactNotes(uid)
                    }
                    if (enrollment?.uid == uid && epoch == noteEpoch) {
                        state.privateContactNotes = notes
                        onSaved()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (enrollment?.uid == uid && epoch == noteEpoch) state.message =
                        application.errorWithReason(R.string.fb_errchat_note, error)
                } finally {
                    if (enrollment?.uid == uid && epoch == noteEpoch) state.messagingBusy = false
                }
            }
        }
    }

    /**
     * Builds the device preference key for an account's read marker in a chat.
     *
     * @param uid The account that owns the read marker.
     * @param conversationId The chat the read marker belongs to.
     * @return The preference key used to store the last read message ID.
     */
    fun readMessageKey(uid: String, conversationId: String) = "read_message_${uid}_$conversationId"

    /**
     * Records the chat's latest message as read for the signed in account.
     *
     * @param conversation The chat and its latest known message ID.
     */
    fun markConversationRead(conversation: ChatConversation) {
        with(runtime) {
            with(state) {
                val uid = enrollment?.uid ?: return
                // Nobody can read a message behind the app lock.
                if (conversation.lastMessageId.isBlank() || screen == SessionScreen.Locked) return
                val key = conversationActions.readMessageKey(uid, conversation.id)
                if (messageReadState.getString(key, null) == conversation.lastMessageId) return
                messageReadState.edit { putString(key, conversation.lastMessageId) }
                readMessageVersion++
            }
        }
    }

    private companion object {
        const val KEY_SHARE_ATTEMPTS = 4
    }
}
