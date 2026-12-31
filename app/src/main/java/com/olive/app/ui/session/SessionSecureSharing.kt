// Controls who can receive shared safety items.
package com.olive.app.ui.session

import com.olive.app.data.errors.errorWithReason
import com.olive.app.data.errors.errorReasonRes
import com.google.firebase.firestore.ListenerRegistration
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.Friend
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.users.user.location.LocationMapConfiguration
import com.olive.app.ui.users.user.location.LocationMapController
import com.olive.app.security.KeyManager
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.PublicKey
import java.io.File
import com.olive.app.data.media.PendingVoiceMessage
import com.olive.app.ui.users.user.documents.MediaTransferController
import androidx.compose.runtime.*
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.MessageDeliveryStatus
import com.olive.app.data.messaging.MessageSendWorker
import com.olive.app.data.messaging.OutgoingAttachment
import com.olive.app.data.messaging.isDurableChatAttachment
import com.olive.app.data.messaging.outgoingRoomKey
import com.olive.app.data.messaging.prepareOutgoingMessage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope


private const val NO_RECIPIENT = "Recipient unavailable"
private const val NO_PUBLIC_KEY = "Recipient has no public key"

/** Coordinates encrypted conversations and private entry sharing without exposing keys to UI code. */
internal class SessionSecureSharing(private val runtime: SessionRuntime) {
    private var sharedEntriesSubscription: ListenerRegistration? = null
    private var sharedEntriesOwner: Pair<String, Long>? = null
    private var lastSyncedSharedSignature: String? = null
    /**
     * Keeps the saved room key name in one place for the signed in session.
     *
     * @param conversation Conversation whose room key name is saved.
     */
    suspend fun roomKey(conversation: ChatConversation): javax.crypto.SecretKey {
        with(runtime) {
            val device = enrollment ?: error("No active account")
            val repository = messagingRepository ?: error("Messaging unavailable")
            val secure = secureChatRepository ?: error("Secure messaging unavailable")
            messaging.registerMessagingIdentity(AccountIdentity(device.uid, state.coverUsername))
            val prepared = if (conversation.type == "SUPPORT") {
                val names = repository.prepareTicketParticipantNames(conversation.id)
                val updatedIds = if (device.uid in names && names.size >= 2) {
                    names.keys.toList()
                } else {
                    conversation.participantIds
                }
                conversation.copy(participantIds = updatedIds, participantUsernames = names)
            } else conversation
            // Enrollment also replaces keys retained by members removed before this release.
            repository.prepareChatKeyChange(prepared.id)
            // Use the fallback when room key is unavailable.
            try {
                val peers = coroutineScope {
                    prepared.participantIds.filter { it != device.uid }.map { uid ->
                        async {
                            val username = prepared.participantUsernames[uid] ?: error("Conversation participant unavailable")
                            repository.searchUsers(username, device.uid).firstOrNull { it.uid == uid }
                                ?: error("Every participant needs to open the updated app before secure messages can be sent.")
                        }
                    }.awaitAll()
                }
                require(peers.all { it.publicKey.isNotBlank() }) {
                    "Every participant needs to open the updated app before secure messages can be sent."
                }
                val keys: Map<String, PublicKey> = withContext(Dispatchers.Default) {
                    buildMap {
                        put(device.uid, KeyManager.getOrCreatePublicKey())
                        peers.forEach { put(it.uid, KeyManager.decodePublicKey(it.publicKey)) }
                    }
                }
                return secure.ensureRoomKey(prepared, device.uid, keys)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (keySharingFailure: Exception) {
                // Existing members can still read history while a newly added member finishes key setup.
                return secure.existingRoomKey(conversation.id, device.uid) ?: throw keySharingFailure
            }
        }
    }

    /**
     * Recovers an authorized room key from the account's recovery keyset after verifying an
     * account wrapped copy exists, then re-wraps it for the current device.
     *
     * @param conversation Chat whose room key is recovered.
     * @return Symmetric room key authorized to decrypt the chat.
     */
    internal suspend fun recoverRoomKey(conversation: ChatConversation): javax.crypto.SecretKey {
        with(runtime) {
            val device = enrollment ?: error("No active account")
            val secure = secureChatRepository ?: error("Secure messaging unavailable")
            if (!secure.hasAccountRoomKey(conversation.id, device.uid)) {
                error("Account room key unavailable")
            }
            val keyset = settings.unlockAccountKeysetForMedia(device.uid)
            val recovered = secure.existingRoomKey(conversation.id, device.uid, keyset)
                ?: error("Account room key unavailable")
            val prepared = if (conversation.type == "SUPPORT") {
                runCatching {
                    val repository = messagingRepository ?: return@runCatching conversation
                    conversation.copy(participantUsernames = repository.prepareTicketParticipantNames(conversation.id))
                }.onFailure { if (it is CancellationException) throw it }
                    .getOrDefault(conversation)
            } else conversation
            try {
                messaging.registerMessagingIdentity(AccountIdentity(device.uid, state.coverUsername))
                secure.persistCurrentDeviceRoomKey(prepared, device.uid, recovered)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Current session can open cleanly while device-key persistence retries later.
            }
            // Rewrap for other registered devices on a best-effort basis.
            try {
                secure.shareWithRegisteredDevices(prepared, recovered)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Recovery can open this session even if durable device approval must retry later.
            }
            return recovered
        }
    }

    /**
     * Shares the selected item for session secure sharing.
     */
    fun share(entry: PrivateEntry) {
        with(runtime) {
            with(state) {
                val conversation = activeConversation ?: return
                val device = enrollment ?: return
                val documents = secureDocumentRepository ?: return
                val chat = secureChatRepository ?: return
                val repository = messagingRepository ?: return
                if (messagingBusy) return
                val token = epoch
                messagingBusy = true
                message = null
                scope.launch {
                    // Turn an unexpected share failure into a readable message.
                    try {
                        val prepared = if (conversation.type == "SUPPORT") {
                            conversation.copy(participantUsernames = repository.prepareTicketParticipantNames(conversation.id))
                        } else conversation
                        val peers = coroutineScope {
                            prepared.participantIds.filter { it != device.uid }.map { uid ->
                                async {
                                    val name = prepared.participantUsernames[uid]
                                        ?: error(NO_RECIPIENT)
                                    repository.searchUsers(name, device.uid).firstOrNull { it.uid == uid }
                                        ?: error(NO_RECIPIENT)
                                }
                            }.awaitAll()
                        }
                        check(peers.all { it.publicKey.isNotBlank() }) { NO_PUBLIC_KEY }
                        val recipients = withContext(Dispatchers.Default) {
                            buildMap {
                                put(device.uid, KeyManager.getOrCreatePublicKey())
                                peers.forEach { put(it.uid, KeyManager.decodePublicKey(it.publicKey)) }
                            }
                        }
                        var grant: ((com.google.firebase.firestore.Transaction, String) -> Unit)? = null
                        documents.saveMultiRecipientEntry(
                            entry,
                            device.uid,
                            recipients, deferShare = { grant = it },
                        )
                        val recipientNames = peers.associate {
                            it.uid to (prepared.participantUsernames[it.uid] ?: it.username)
                        }
                        val prefix =
                            if (entry.kind == PrivateEntryKind.Incident) "SHARED_INCIDENT" else "SHARED_NOTE"
                        chat.send(
                            conversation.id, AccountIdentity(device.uid, coverUsername),
                            "$prefix:${entry.id}:${
                                entry.title.ifBlank {
                                    runtime.application.getString(
                                        R.string.untitled_note
                                    )
                                }
                            }",
                            roomKey(conversation), grant,
                        )
                        shareEntryAttachments(entry, device.uid, recipientNames)
                        if (epoch == token) message =
                            runtime.application.getString(R.string.private_entry_shared)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) { // Hide encryption details and say only why sharing stopped.
                        if (epoch == token) message = entryShareFailure(error)
                    } finally {
                        if (epoch == token) messagingBusy = false
                    }
                }
            }
        }
    }

    /**
     * Shares the selected item for session secure sharing.
     *
     * @param document Safety document to share.
     */
    fun share(document: SafetyDocument) {
        with(runtime) {
            with(state) {
                val conversation = activeConversation ?: return
                val device = enrollment ?: return
                safetyDocumentRepository ?: return
                // A chat that is still opening does not block a file the person has already chosen.
                if ((messagingBusy && !conversationActions.isOpeningChat) ||
                    !isDurableChatAttachment(document, device.uid)) return
                val token = epoch
                messagingBusy = true
                message = null
                scope.launch {
                    // Turn an unexpected share failure into a readable message.
                    try {
                        val key = outgoingRoomKey(activeRoomKey) { roomKey(conversation) }
                        val outgoing = prepareOutgoingMessage(
                            conversation.id, AccountIdentity(device.uid, coverUsername),
                            "SHARED_MEDIA:${document.id}:${document.name}", key
                        ).copy(attachment = OutgoingAttachment(mediaId = document.id))
                        val queued = withContext(Dispatchers.IO) { messageOutbox.write(outgoing) }
                        MessageSendWorker.enqueue(application, queued)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        if (epoch == token) message =
                            application.errorWithReason(R.string.fb_errchat_share_file, error)
                    } finally {
                        if (epoch == token && !conversationActions.isOpeningChat) messagingBusy = false
                    }
                }
            }
        }
    }

    var preparingVoiceConversationId by mutableStateOf<String?>(null)
        private set

    /**
     * Sends voice.
     *
     * @param file Local audio file to send as a voice message.
     * @return True when the voice message was sent.
     */
    fun sendVoice(file: File, metadata: String, transfers: MediaTransferController): Boolean = with(runtime) {
        with(state) {
            val conversation = activeConversation ?: return false
            val device = enrollment ?: return false
            if (preparingVoiceConversationId != null || conversation.closedAt != 0L ||
                conversation.participantIds.size < 2
            ) return false
            val token = epoch
            val identity = AccountIdentity(device.uid, coverUsername)
            val openedKey = activeRoomKey
            preparingVoiceConversationId = conversation.id
            message = null
            scope.launch {
                try {
                    val key = outgoingRoomKey(openedKey) { roomKey(conversation) }
                    check(enrollment?.uid == identity.uid)
                    val wrappedKey = withContext(Dispatchers.IO) {
                        KeyManager.wrapKey(key, KeyManager.getOrCreatePublicKey())
                    }
                    transfers.queueVoiceMessage(file, identity, PendingVoiceMessage(
                        conversation.id, identity.username, wrappedKey, metadata,
                    ))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    if (epoch == token && activeConversation?.id == conversation.id) {
                        message = application.errorWithReason(R.string.fb_errchat_voice_send, error)
                    }
                } finally {
                    file.delete()
                    preparingVoiceConversationId = null
                }
            }
            true
        }
    }

    /**
     * Sends safety plan for session secure sharing.
     */
    fun shareSafetyPlan() {
        with(runtime) {
            with(state) {
                val conversation = activeConversation ?: return
                val device = enrollment ?: return
                val chat = secureChatRepository ?: return
                if (accountRole != AccountRole.USER || messagingBusy ||
                    conversation.type != "SUPPORT") return
                val token = epoch
                messagingBusy = true
                message = null
                scope.launch {
                    // Use the fallback when share safety plan is unavailable.
                    try {
                        chat.send(
                            conversation.id,
                            AccountIdentity(device.uid, coverUsername),
                            "SHARED_SAFETY_PLAN:${device.uid}:Safety plan",
                            roomKey(conversation),
                        )
                        if (epoch == token) message = runtime.application.getString(R.string.safety_plan_shared_in_chat)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) { // Leave the safety plan unchanged and say why it was not shared.
                        if (epoch == token) message =
                            application.errorWithReason(R.string.fb_errchat_safety_plan, error)
                    } finally {
                        if (epoch == token) messagingBusy = false
                    }
                }
            }
        }
    }

    /**
     * Session secure sharing. Sends live location.
     *
     * @param durationMillis How long the live location is shared, in milliseconds.
     * @param requestPermission Requests location permission before sharing starts.
     */
    fun shareLiveLocation(
        durationMillis: Long,
        controller: LocationMapController,
        requestPermission: suspend () -> Boolean
    ) {
        with(runtime) {
            with(state) {
                val conversation = activeConversation ?: return
                val device = enrollment ?: return
                val profile = profile ?: return
                if (profile.role != AccountRole.USER || messagingBusy) return
                val peerUid = conversation.participantIds.firstOrNull { it != device.uid } ?: return
                val friend = friends.firstOrNull { it.uid == peerUid } ?: return
                val configuration = LocationMapConfiguration(
                    AccountIdentity(device.uid, coverUsername),
                    profile,
                    listOf(friend),
                    localMode,
                    application.getString(R.string.you),
                    application.getString(R.string.your_saved_location)
                )
                controller.startSharingWith(
                    configuration,
                    listOf(friend),
                    durationMillis,
                    requestPermission,
                    application.getString(R.string.location_permission_required),
                    application.getString(R.string.location_start_failed),
                    onError = { message = it },
                    onStarted = { expiresAt ->
                        // Posts a normal encrypted timeline item after location sharing has actually started.
                        conversationActions.sendMessage("SHARED_LOCATION:$expiresAt")
                    },
                )
            }
        }
    }

    /**
     * Opens the requested item for session secure sharing.
     *
     * @param entryId Identifier of the private entry to open.
     */
    fun open(entryId: String) {
        with(runtime) {
            with(state) {
                val uid = enrollment?.uid ?: return
                val repository = secureDocumentRepository ?: return
                if (busy) return
                val token = epoch
                busy = true
                message = null
                viewedSharedEntry = null
                val wasListed = sharedPrivateEntries.any { it.entry.id == entryId }
                scope.launch {
                    // Turn an unexpected open failure into a readable message.
                    try {
                        val entry = repository.loadAndDecryptEntry(
                            entryId,
                            uid,
                            runtime.settings::unlockAccountKeysetForMedia,
                        )
                        // Access may have been removed while the entry was being decrypted.
                        val removed = wasListed && sharedPrivateEntries.none { it.entry.id == entryId }
                        if (epoch == token && !removed) viewedSharedEntry = entry
                    } catch (error: CancellationException) {
                        throw error
                    } catch (failure: Exception) { // Keep the encrypted entry closed and say why it could not open.
                        if (epoch == token) message = runtime.application.getString(
                            R.string.err_open_shared_entry,
                            runtime.application.getString(errorReasonRes(failure)),
                        )
                    } finally {
                        if (epoch == token) busy = false
                    }
                }
            }
        }
    }

    /**
     * Removes if shared from the signed in session.
     *
     * @param message Message whose shared copy is removed.
     * @param conversation Chat that the shared copy belongs to.
     */
    suspend fun revokeIfShared(
        message: ChatMessage,
        conversation: ChatConversation,
        currentUid: String
    ) {
        val parts = message.body.split(":", limit = 3)
        if (parts.firstOrNull() == "SHARED_MEDIA") {
            val entryId = parts.getOrNull(1) ?: return
            conversation.participantIds.filter { it != currentUid }.forEach { recipient ->
                runtime.safetyDocumentRepository?.revokeAccess(
                    entryId, currentUid, recipient, "${conversation.id}~${message.id}",
                )
            }
            return
        }
        if (parts.firstOrNull() !in setOf("SHARED_NOTE", "SHARED_INCIDENT")) return
        val entryId = parts.getOrNull(1) ?: return
        if (runtime.secureDocumentRepository?.trackedNote(currentUid, "${conversation.id}~${message.id}") == true) return
        conversation.participantIds.filter { it != currentUid }.forEach { recipient ->
            runtime.secureDocumentRepository?.revokeAccessToEntry(entryId, recipient)
        }
    }

    /**
     * Session secure sharing. Closes the active feature.
     */
    fun close() {
        runtime.state.viewedSharedEntry = null
    }

    /**
     * Observes private entries shared with the signed in user or safe contact and tracks recipients of owned notes.
     */
    fun observeSharedEntries() {
        with(runtime) {
            if (localMode) return
            val uid = enrollment?.uid ?: return
            if (state.screen != SessionScreen.Safe ||
                state.accountRole !in setOf(AccountRole.USER, AccountRole.SAFE_CONTACT)
            ) return
            val sessionKey = uid to epoch
            if (sharedEntriesOwner == sessionKey && sharedEntriesSubscription != null) return
            sharedEntriesSubscription?.remove()
            sharedEntriesOwner = sessionKey
            sharedEntriesSubscription = secureDocumentRepository?.observeUserSharedEntries(
                currentUid = uid,
                onUpdate = { snapshot ->
                    if (enrollment?.uid == uid && epoch == sessionKey.second && state.screen == SessionScreen.Safe) {
                        // Close an open entry once it leaves the list, meaning access was removed. An entry
                        // that was never listed (nothing loaded yet) stays open.
                        val openId = state.viewedSharedEntry?.id
                        if (openId != null && state.sharedPrivateEntries.any { it.entry.id == openId } &&
                            snapshot.sharedWithMe.none { it.entry.id == openId }
                        ) state.viewedSharedEntry = null
                        state.sharedPrivateEntries = snapshot.sharedWithMe
                        state.sharedEntryRecipients = snapshot.ownedSharedRecipients
                    }
                },
            )
        }
    }

    /**
     * Stops the live shared-notes listener and resets conversation share-sync state.
     */
    fun stopSharedEntriesObservation() {
        sharedEntriesSubscription?.remove()
        sharedEntriesSubscription = null
        sharedEntriesOwner = null
        lastSyncedSharedSignature = null
    }

    /**
     * Shares or revokes a private note directly with selected accepted friends from the Notes screen.
     *
     * @param entry Private note to share or revoke.
     * @param selectedFriends Accepted friends who receive the note.
     * @param onComplete Runs when the share or revoke finishes.
     */
    fun shareWithFriends(
        entry: PrivateEntry,
        selectedFriends: List<Friend>,
        onComplete: () -> Unit = {},
    ) {
        with(runtime) {
            with(state) {
                if (localMode || busy || selectedFriends.size > 10) return
                val device = enrollment ?: return
                val documents = secureDocumentRepository ?: return
                val repository = messagingRepository ?: return
                val token = epoch
                val removesReader = (sharedEntryRecipients[entry.id].orEmpty() - selectedFriends.map { it.uid }.toSet())
                    .any { it != device.uid }
                busy = true
                message = null
                scope.launch {
                    try {
                        messaging.registerMessagingIdentity(AccountIdentity(device.uid, coverUsername))
                        if (selectedFriends.isEmpty()) {
                            withContext(Dispatchers.IO) {
                                documents.revokeAllRecipients(entry.id, device.uid)
                            }
                        } else {
                            val peers = coroutineScope {
                                selectedFriends.filter { it.uid != device.uid }.map { friend ->
                                    async {
                                        repository.searchUsers(friend.username, device.uid)
                                            .firstOrNull { it.uid == friend.uid }
                                            ?: error("Recipient unavailable")
                                    }
                                }.awaitAll()
                            }
                            require(peers.all { it.publicKey.isNotBlank() })
                            val recipients = withContext(Dispatchers.Default) {
                                buildMap {
                                    put(device.uid, KeyManager.getOrCreatePublicKey())
                                    peers.forEach { put(it.uid, KeyManager.decodePublicKey(it.publicKey)) }
                                }
                            }
                            withContext(Dispatchers.IO) {
                                documents.updateMultiRecipientEntry(entry, device.uid, recipients, directSelection = true)
                            }
                            val recipientNames = selectedFriends
                                .filter { it.uid != device.uid && it.username.isNotBlank() }
                                .associate { it.uid to it.username }
                            shareEntryAttachments(entry, device.uid, recipientNames)
                        }
                        if (epoch == token) {
                            sharedEntryRecipients = if (selectedFriends.isEmpty()) {
                                sharedEntryRecipients - entry.id
                            } else {
                                sharedEntryRecipients + (entry.id to selectedFriends.map { it.uid }.distinct())
                            }
                            message = application.getString(
                                if (selectedFriends.isEmpty()) R.string.safety_sharing_saved
                                else R.string.private_entry_shared
                            )
                            onComplete()
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        if (epoch == token) {
                            message = if (removesReader || selectedFriends.isEmpty()) {
                                application.errorWithReason(R.string.share_access_not_removed, error)
                            } else entryShareFailure(error)
                        }
                    } finally {
                        if (epoch == token) busy = false
                    }
                }
            }
        }
    }

    /** Removes every reader of a note moved to the trash, and says so when they may still be able to open it. */
    fun revokeTrashedEntry(entryId: String, uid: String) = with(runtime) {
        val token = epoch
        val wasShared = state.sharedEntryRecipients[entryId].orEmpty().any { it != uid }
        scope.launch {
            try {
                withContext(Dispatchers.IO) { secureDocumentRepository?.revokeAllRecipients(entryId, uid) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                // Wait for the trash result, so its message does not cover this one.
                while (epoch == token && state.busy) delay(50.milliseconds)
                if (wasShared && epoch == token) {
                    state.message = application.errorWithReason(R.string.share_access_not_removed, failure)
                }
            }
        }
    }

    /** Names the known reasons a private entry cannot be shared. */
    private fun entryShareFailure(error: Exception): String = when (error.message) {
        NO_RECIPIENT -> runtime.application.getString(R.string.fb_errchat_share_no_user)
        NO_PUBLIC_KEY -> runtime.application.getString(R.string.fb_errchat_share_no_keys)
        else -> runtime.application.errorWithReason(R.string.fb_errchat_share_entry, error)
    }

    /**
     * Clears the cached conversation share signature so newly registered devices or participants receive keys.
     */
    fun invalidateConversationSharedSync() {
        lastSyncedSharedSignature = null
    }

    /**
     * Ensures authorized chat recipients have wrapped AES key access for every attachment on [entry].
     *
     * @param entry Private entry whose attachments are being shared in chat.
     * @param callerUid Firebase UID of the member initiating the share.
     * @param recipientUsernames Map of recipient Firebase UIDs to lowercase usernames.
     */
    private suspend fun shareEntryAttachments(
        entry: PrivateEntry,
        callerUid: String,
        recipientUsernames: Map<String, String>,
    ) {
        val attachmentIds = entry.attachmentIds.filter(String::isNotBlank).distinct()
        if (attachmentIds.isEmpty() || recipientUsernames.isEmpty()) return
        val docs = runtime.safetyDocumentRepository ?: return
        withContext(Dispatchers.IO) {
            for (attachmentId in attachmentIds) {
                try {
                    docs.ensureChatMediaAccess(attachmentId, callerUid, recipientUsernames, entry.id)
                    docs.keepForNote(attachmentId, callerUid, recipientUsernames.keys, entry.id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }
    }

    /**
     * Re-syncs content and newly attached documents when a previously shared note is edited.
     *
     * @param entry Updated [PrivateEntry] to re-broadcast to authorized recipients.
     */
    internal fun syncEditedSharedEntry(entry: PrivateEntry) {
        with(runtime) {
            if (localMode || entry.deletedAt != null) return
            val device = enrollment ?: return
            val documents = secureDocumentRepository ?: return
            val repository = messagingRepository ?: return
            val recipientUids = state.sharedEntryRecipients[entry.id].orEmpty()
                .filter { it != device.uid }
                .distinct()
            if (recipientUids.isEmpty()) return
            val token = epoch
            scope.launch {
                try {
                    val matchedFriends = state.friends.filter { it.uid in recipientUids }
                    if (matchedFriends.isEmpty() || epoch != token) return@launch
                    val peers = coroutineScope {
                        matchedFriends.map { friend ->
                            async {
                                repository.searchUsers(friend.username, device.uid)
                                    .firstOrNull { it.uid == friend.uid }
                            }
                        }.awaitAll().filterNotNull()
                    }
                    val recipients = withContext(Dispatchers.Default) {
                        buildMap {
                            put(device.uid, KeyManager.getOrCreatePublicKey())
                            peers.filter { it.publicKey.isNotBlank() }.forEach {
                                put(it.uid, KeyManager.decodePublicKey(it.publicKey))
                            }
                        }
                    }
                    if (recipients.size > 1) {
                        withContext(Dispatchers.IO) {
                            documents.updateMultiRecipientEntry(entry, device.uid, recipients)
                        }
                        shareEntryAttachments(
                            entry,
                            device.uid,
                            matchedFriends.associate { it.uid to it.username },
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }
    }

    /**
     * Ensures that newly added conversation participants (such as an escalated Admin or added friend) receive
     * wrapped keys for previously shared notes, incidents, and documents in the active conversation.
     *
     * @param conversation Chat whose participants need wrapped keys.
     * @param messages Loaded messages scanned for shared files and notes.
     */
    fun syncSharedItemsForConversation(
        conversation: ChatConversation,
        messages: List<ChatMessage>,
    ) {
        with(runtime) {
            if (localMode || conversation.closedAt != 0L || conversation.participantIds.size < 2) return
            val device = enrollment ?: return
            val repository = messagingRepository ?: return
            val otherUids = conversation.participantIds.filter { it != device.uid }
            if (otherUids.isEmpty()) return
            // A message still waiting to be sent has shared nothing yet. Granting its file here would
            // make that access look separate from the message, and unsending would leave it in place.
            val shares = messages.asSequence()
                .filter { !it.unsent && it.deliveryStatus == MessageDeliveryStatus.SENT }
                .mapNotNull { msg ->
                    val parts = msg.body.split(":", limit = 3)
                    val kind = parts.firstOrNull().orEmpty()
                    val id = parts.getOrNull(1).orEmpty()
                    if (id.isNotBlank() && kind in setOf(
                            "SHARED_NOTE", "SHARED_INCIDENT", "SHARED_MEDIA", "SHARED_VOICE",
                        )) {
                        kind to id
                    } else null
                }
                .distinct()
                .toList()
            if (shares.isEmpty()) return
            val signature = "${conversation.id}|${otherUids.sorted().joinToString(",")}|" +
                shares.joinToString(",") { "${it.first}:${it.second}" }
            if (signature == lastSyncedSharedSignature) return
            val token = epoch
            scope.launch {
                try {
                    val usernames = if (conversation.type == "SUPPORT") {
                        conversation.participantUsernames +
                            runCatching { repository.prepareTicketParticipantNames(conversation.id) }
                                .getOrDefault(emptyMap())
                    } else conversation.participantUsernames
                    val noteIds = shares
                        .filter { it.first in setOf("SHARED_NOTE", "SHARED_INCIDENT") }
                        .map { it.second }.distinct()
                    val noteAttachments = mutableListOf<Pair<String, String>>() // Note ID to file ID.
                    var allParticipantsResolved = true
                    if (noteIds.isNotEmpty() && secureDocumentRepository != null) {
                        val resolvedKeys = mutableMapOf<String, PublicKey>()
                        for (uid in otherUids) {
                            val username = usernames[uid]?.takeIf(String::isNotBlank)
                            val peer = username?.let {
                                runCatching {
                                    repository.searchUsers(it, device.uid).firstOrNull { u -> u.uid == uid }
                                }.getOrNull()
                            }
                            val key = peer?.publicKey?.takeIf(String::isNotBlank)?.let {
                                runCatching { KeyManager.decodePublicKey(it) }.getOrNull()
                            }
                            if (key != null) resolvedKeys[uid] = key else allParticipantsResolved = false
                        }
                        if (resolvedKeys.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                for (entryId in noteIds) {
                                    runCatching {
                                        secureDocumentRepository?.ensureRecipientsHaveAccess(
                                            entryId, device.uid, resolvedKeys, conversation.id,
                                        )
                                    }
                                    val entry = state.privateEntries.firstOrNull { it.id == entryId }
                                        ?: state.sharedPrivateEntries.firstOrNull { it.entry.id == entryId }?.entry
                                        ?: runCatching {
                                            secureDocumentRepository?.loadAndDecryptEntry(entryId, device.uid)
                                        }.getOrNull()
                                    if (entry != null) {
                                        noteAttachments += entry.attachmentIds.filter(String::isNotBlank).map { entryId to it }
                                    }
                                }
                            }
                        }
                    }
                    val mediaIds = shares
                        .filter { it.first in setOf("SHARED_MEDIA", "SHARED_VOICE") }
                        .map { it.second }.distinct()
                    if ((mediaIds.isNotEmpty() || noteAttachments.isNotEmpty()) && safetyDocumentRepository != null) {
                        val recipientNames = buildMap {
                            for (uid in otherUids) {
                                val username = usernames[uid]?.takeIf(String::isNotBlank)
                                if (username != null) put(uid, username) else allParticipantsResolved = false
                            }
                        }
                        if (recipientNames.isNotEmpty()) {
                            withContext(Dispatchers.IO) {
                                for (mediaId in mediaIds) {
                                    runCatching {
                                        safetyDocumentRepository?.ensureChatMediaAccess(
                                            mediaId, device.uid, recipientNames,
                                        )
                                    }
                                }
                                for ((noteId, mediaId) in noteAttachments.distinct()) {
                                    runCatching {
                                        safetyDocumentRepository?.ensureChatMediaAccess(
                                            mediaId, device.uid, recipientNames, noteId,
                                        )
                                        safetyDocumentRepository?.keepForNote(
                                            mediaId, device.uid, recipientNames.keys, noteId,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (allParticipantsResolved && epoch == token) {
                        lastSyncedSharedSignature = signature
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }
    }
}
