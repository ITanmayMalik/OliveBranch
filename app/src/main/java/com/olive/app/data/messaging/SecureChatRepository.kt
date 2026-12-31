// Stores encrypted chats between allowed participants.
package com.olive.app.data.messaging

import com.olive.app.data.network.cloudStringMap
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import com.olive.app.security.AccountKeysetWrappedKey
import com.olive.app.security.UnlockedAccountKeyset
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.SecretKey
import android.content.Context
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.functions.FirebaseFunctions
import javax.crypto.spec.SecretKeySpec
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.security.EncryptedVault
import com.olive.app.security.child
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/** Stores message bodies with a per-conversation AES key wrapped for each participant. */
class SecureChatRepository(
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val currentUid: () -> String? = { runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() },
    private val authorizePeer: suspend (String) -> Unit = ::authorizeMessagingPeer,
) {
    /** Why the newest message listener stopped, so the screen can say what is wrong. */
    var lastListenerError: Throwable? = null
        private set

    internal val accountAccessRecovery = ChatAccountAccessRecovery(firestore)

    /** Asks the server to start a new key change for a chat whose keys are damaged. */
    internal var requestKeyRestore: suspend (String, Long) -> Unit = { conversationId, generation ->
        FirebaseFunctions.getInstance("northamerica-northeast1").getHttpsCallable("conversationRestoreChatKey")
            .call(mapOf("conversationId" to conversationId, "generation" to generation)).await()
    }

    /**
     * Starts observing key changes.
     *
     * @param conversation Conversation whose member keys and devices are watched.
     * @param uid Account whose device key is watched.
     * @param onKey Callback invoked with the document path and key fingerprint when a key changes.
     * @param onDevices Callback invoked with the user document path and active device key fingerprint.
     * @param fingerprint Callback invoked with the latest combined conversation key fingerprint string.
     * @return Chat subscription that removes all key listeners when closed.
     */
    internal fun observeKeyChanges(
        conversation: ChatConversation,
        uid: String,
        onKey: (path: String, fingerprint: String) -> Unit,
        onDevices: (path: String, fingerprint: String) -> Unit,
    ): ChatSubscription {
        val members = conversation.participantUsernames.values.distinct().map {
            firestore.collection("messageDirectory").document(it.trim().lowercase())
        }
        val localKey = firestore.collection("conversations").document(conversation.id)
            .collection("deviceKeys").document("$uid--${KeyManager.deviceId()}")
        val keyListeners = (listOf(localKey) + members).map { document ->
            document.addSnapshotListener { snapshot, failure ->
                if (failure != null || snapshot == null) return@addSnapshotListener
                val key = snapshot.getString("wrappedKey") ?: snapshot.getString("publicKey") ?: ""
                onKey(document.path, key)
            }
        }
        val deviceListeners = members.map { member ->
            val devices = member.collection("devices")
            devices.addSnapshotListener { snapshot, failure ->
                if (failure != null || snapshot == null) return@addSnapshotListener
                val fingerprint = snapshot.documents.joinToString("|") {
                    "${it.id}:${it.getString("publicKey")}:${it.getString("mgf1Digest")}"
                }
                onDevices(devices.path, fingerprint)
            }
        }
        return ChatSubscription { (keyListeners + deviceListeners).forEach { it.remove() } }
    }

    /**
     * Reads established keys directly after confirming current membership on the server.
     *
     * @param conversation Conversation whose room key is unwrapped.
     * @param uid Account whose room key envelope is unwrapped.
     */
    internal suspend fun readyRoomKey(conversation: ChatConversation, uid: String): KeyManager.UnwrappedKeyEnvelope? {
        val snapshot = firestore.collection("conversations").document(conversation.id).get(Source.SERVER).await()
        val participants = (snapshot.get("participantIds") as? List<*>)?.toSet() ?: return null
        if (uid !in participants || participants != conversation.participantIds.toSet()) return null
        val generation = snapshot.getLong("roomKeyGeneration") ?: 0L
        if (generation != (snapshot.getLong("keyGeneration") ?: 0L)) return null
        val roomKeys = snapshot.roomKeys().orEmpty()
        if (roomKeys.keys != participants || snapshot.participantPublicKeys()?.keys != participants) return null
        val accountEnvelope = roomKeys[uid] ?: return null
        val accountKey = withContext(Dispatchers.Default) {
            runCatching {
                KeyManager.unwrapFirstWithEnvelope(listOf(accountEnvelope)).let {
                    it.copy(secretKey = restoreChatKey(it.secretKey, generation, snapshot.getString("keyHistory").orEmpty()))
                }
            }.getOrNull()
        }
        if (accountKey != null) return accountKey
        val device = snapshot.reference.collection("deviceKeys")
            .document("$uid--${KeyManager.deviceId()}").get(Source.SERVER).await()
        if ((device.getLong("keyGeneration") ?: 0L) != generation) return null
        val deviceEnvelope = device.getString("wrappedKey") ?: return null
        return withContext(Dispatchers.Default) {
            runCatching { KeyManager.unwrapFirstWithEnvelope(listOf(deviceEnvelope)) }.getOrNull()?.let {
                it.copy(secretKey = restoreChatKey(it.secretKey, generation, snapshot.getString("keyHistory").orEmpty()))
            }
        }
    }

    /**
     * Opens the copy of an existing room key that was encrypted for this account.
     *
     * @param conversationId Conversation whose room key is opened.
     * @param accountKeyset Unlocked account keyset when available for account wrapped keys.
     */
    internal suspend fun existingRoomKey(
        conversationId: String,
        currentUid: String,
        accountKeyset: UnlockedAccountKeyset? = null,
    ): SecretKey? {
        return roomKeyAccess(conversationId, currentUid, accountKeyset = accountKeyset)?.secretKey
    }

    /**
     * Reports whether [conversationId] currently stores an account-recovery room key for [currentUid].
     *
     * @param conversationId Conversation whose account room-key copy is checked.
     * @param currentUid Current user ID checked against participants and `accountRoomKeys`.
     * @return True when an account wrapped room key copy exists for [currentUid].
     */
    internal suspend fun hasAccountRoomKey(conversationId: String, currentUid: String): Boolean {
        val ref = firestore.collection("conversations").document(conversationId)
        val snapshot = runCatching { ref.get(Source.SERVER).await() }
            .recoverCatching { failure ->
                if (failure is CancellationException) throw failure
                if (failure is FirebaseFirestoreException && failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
                ref.get(Source.DEFAULT).await()
            }
            .getOrElse { failure ->
                if (failure is CancellationException) throw failure
                return false
            }
        val participants = (snapshot.get("participantIds") as? List<*>).orEmpty()
        return currentUid in participants && snapshot.accountRoomKeys()[currentUid] != null &&
            (snapshot.getLong("accountRoomKeyGeneration") ?: 0L) == (snapshot.getLong("roomKeyGeneration") ?: 0L)
    }

    /**
     * Wraps [roomKey] for only the signed in device using its verified directory registration and persists `deviceKeys`.
     *
     * @param conversation Conversation metadata including participants and usernames.
     * @param currentUid Signed in user ID owning this device envelope.
     * @param roomKey Decrypted symmetric room key to wrap for the current device.
     * @return Persisted wrapped key Base64 string, or `null` if this device is not registered.
     */
    internal suspend fun persistCurrentDeviceRoomKey(
        conversation: ChatConversation,
        currentUid: String,
        roomKey: SecretKey,
    ): String? {
        val username = conversation.participantUsernames[currentUid]?.trim()?.lowercase()?.takeIf(String::isNotBlank) ?: return null
        val localKey = withContext(Dispatchers.Default) { KeyManager.getOrCreatePublicKey() }
        val encoded = Base64.getEncoder().encodeToString(localKey.encoded)
        val deviceId = withContext(Dispatchers.Default) { KeyManager.deviceId(localKey) }
        val device = firestore.collection("messageDirectory").document(username).collection("devices").document(deviceId).get(Source.SERVER).await()
        if (!device.exists() || device.getString("uid") != currentUid || device.getString("deviceId") != deviceId || device.getString("publicKey") != encoded) {
            return null
        }
        val digest = if (device.getString("mgf1Digest") == "SHA-256") MGF1ParameterSpec.SHA256 else MGF1ParameterSpec.SHA1
        val wrapped = withContext(Dispatchers.Default) { KeyManager.wrapKey(roomKey, localKey, digest) }
        firestore.collection("conversations").document(conversation.id).collection("deviceKeys").document("$currentUid--$deviceId")
            .set(mapOf("uid" to currentUid, "deviceId" to deviceId, "publicKey" to encoded, "wrappedKey" to wrapped, "keyGeneration" to roomKey.chatGeneration, "updatedAt" to FieldValue.serverTimestamp()))
            .await()
        return wrapped
    }

    /**
     * Returns a verified envelope for protected offline retention.
     *
     * @param conversationId Conversation whose wrapped room key is returned.
     */
    suspend fun wrappedRoomKey(conversationId: String, currentUid: String): String? {
        return roomKeyAccess(conversationId, currentUid, Source.SERVER)?.wrappedKeyBase64
    }

    /**
     * Tries the device envelope first, then the same account's recovery envelope.
     *
     * @param conversationId Conversation whose room key is needed.
     * @param source Where the conversation and device key are read from.
     * @param accountKeyset The unlocked account keyset used to unwrap the content key.
     */
    private suspend fun roomKeyAccess(
        conversationId: String,
        currentUid: String,
        source: Source = Source.DEFAULT,
        accountKeyset: UnlockedAccountKeyset? = null,
    ): KeyManager.UnwrappedKeyEnvelope? {
        val snapshot = firestore.collection("conversations").document(conversationId).get(source).await()
        if (currentUid !in (snapshot.get("participantIds") as? List<*>).orEmpty()) return null
        val deviceId = KeyManager.deviceId()
        val generation = snapshot.getLong("roomKeyGeneration") ?: 0L
        val device = snapshot.reference.collection("deviceKeys").document("$currentUid--$deviceId").get(source).await()
        val current = openCurrentKey(snapshot, device, currentUid, accountKeyset) ?: return null
        return KeyManager.UnwrappedKeyEnvelope(
            current.wrappedKeyBase64,
            restoreChatKey(current.secretKey, generation, snapshot.getString("keyHistory").orEmpty()),
        )
    }

    /**
     * Opens the current key without its history. Any member can write a well formed junk copy, so a copy is checked
     * against the history bundle, or before the first change against the newest messages, before it is trusted.
     */
    private suspend fun openCurrentKey(
        snapshot: DocumentSnapshot, device: DocumentSnapshot, currentUid: String, accountKeyset: UnlockedAccountKeyset?,
    ): KeyManager.UnwrappedKeyEnvelope? {
        val generation = snapshot.getLong("roomKeyGeneration") ?: 0L
        val history = snapshot.getString("keyHistory").orEmpty()
        fun unwrap(wrapped: String) = runCatching { KeyManager.unwrapFirstWithEnvelope(listOf(wrapped)) }.getOrNull()
        val deviceWrapped = device.getString("wrappedKey").takeIf { (device.getLong("keyGeneration") ?: 0L) == generation }
        val deviceCopy = deviceWrapped?.let(::unwrap)
        val roomCopy = snapshot.roomKeys().orEmpty()[currentUid]?.let(::unwrap)
        val accountCopy = accountKeyset?.takeIf { (snapshot.getLong("accountRoomKeyGeneration") ?: 0L) == generation }
            ?.let { keyset ->
                snapshot.accountRoomKeys()[currentUid]?.let { wrapper -> runCatching { wrapper.unwrap(keyset) }.getOrNull() }
            }?.let { KeyManager.UnwrappedKeyEnvelope("", it) }
        fun same(a: KeyManager.UnwrappedKeyEnvelope?, b: KeyManager.UnwrappedKeyEnvelope?) =
            a != null && b != null && a.secretKey.encoded.contentEquals(b.secretKey.encoded)
        val samples = if (history.isBlank() && deviceCopy != null && !same(deviceCopy, roomCopy)) {
            runCatching {
                snapshot.reference.collection("messages").orderBy("sentAt").limitToLast(5).get().await().documents
                    .filter { it.getBoolean("deleted") != true && (it.getLong("keyGeneration") ?: 0L) == generation }
                    .mapNotNull { it.getString("ciphertext") }
            }.getOrDefault(emptyList())
        } else emptyList()
        fun proves(copy: KeyManager.UnwrappedKeyEnvelope) =
            if (history.isNotBlank()) runCatching { restoreChatKey(copy.secretKey, generation, history) }.isSuccess
            else samples.isEmpty() || samples.any { runCatching { EncryptionUtils.decryptText(it, copy.secretKey) }.isSuccess }
        // Without a history bundle the chat's own envelope is trusted ahead of the device copy.
        val order = if (history.isBlank()) listOf(roomCopy, deviceCopy, accountCopy) else listOf(deviceCopy, roomCopy, accountCopy)
        val proven = order.filterNotNull().firstOrNull(::proves)
        val verified = if (same(deviceCopy, proven)) deviceCopy else proven
        // Nobody else may overwrite this copy, so remove a bad one and let a member send a new one.
        val bad = deviceWrapped != null && (deviceCopy == null ||
            (if (verified != null) !same(deviceCopy, verified) else history.isNotBlank()))
        // Not awaited: offline, the delete stays queued.
        if (bad) runCatching { device.reference.delete() }
        // An unproven device copy is never trusted. The chat's own envelopes still are when the history itself is bad.
        return verified ?: roomCopy ?: accountCopy
    }

    /** Earlier keys that the server kept, and whether the copy made for this device is junk. */
    private class KeyRepair(
        val generation: Long, val current: SecretKey?, val known: Map<Long, SecretKey>, val brokenCopy: Boolean,
    ) {
        /** Every key that can still be opened, to be locked under the key of the pending change. */
        fun keys(encryptedHistory: String): Map<Long, SecretKey>? {
            if (current == null && !(brokenCopy && known.isNotEmpty())) return null
            val readable = current?.let { runCatching { restoreChatKey(it, generation, encryptedHistory).previous }.getOrNull() }
            return readable.orEmpty() + known +
                current?.let { mapOf(generation to SecretKeySpec(it.encoded, "AES")) }.orEmpty()
        }
    }

    /**
     * Compares the chat with the keys that earlier changes replaced. When an earlier key is gone, or this device's
     * copy is junk, asks the server to start a new key change so that it can be published again.
     */
    private suspend fun checkKeys(conversation: ChatConversation, currentUid: String): KeyRepair? {
        val ref = firestore.collection("conversations").document(conversation.id)
        val snapshot = ref.get(Source.SERVER).await()
        val active = snapshot.getLong("roomKeyGeneration") ?: 0L
        if (active <= 0 || snapshot.get("closedAt") != null) return null
        val deviceId = KeyManager.deviceId()
        val known = readKeyArchive(ref, currentUid, deviceId)
        if (known.isEmpty()) return null
        val device = ref.collection("deviceKeys").document("$currentUid--$deviceId").get(Source.SERVER).await()
        val current = openCurrentKey(snapshot, device, currentUid, null)?.secretKey
        var broken = false
        val damaged = if (current != null) {
            val readable = runCatching {
                restoreChatKey(current, active, snapshot.getString("keyHistory").orEmpty()).previous
            }.getOrNull()
            known.any { (generation, key) -> generation < active && readable?.get(generation)?.encoded?.contentEquals(key.encoded) != true }
        } else {
            val username = conversation.participantUsernames[currentUid]?.trim()?.lowercase()
            val local = Base64.getEncoder().encodeToString(KeyManager.getOrCreatePublicKey().encoded)
            broken = !username.isNullOrBlank() && firestore.collection("messageDirectory").document(username)
                .get(Source.SERVER).await().getString("publicKey") == local
            broken
        }
        if (damaged && active == (snapshot.getLong("keyGeneration") ?: 0L)) {
            // If the server cannot start a change, the chat opens as it did before.
            runCatching { requestKeyRestore(conversation.id, active) }
                .onFailure { if (it is CancellationException) throw it }
        }
        return KeyRepair(active, current, known, broken)
    }

    /** Reads the keys that earlier changes replaced, as far as this device can still open them. */
    private suspend fun readKeyArchive(ref: DocumentReference, currentUid: String, deviceId: String): Map<Long, SecretKey> {
        val rows = ref.collection("keyArchive").get(Source.SERVER).await().documents
        fun unwrap(wrapped: Any?) = (wrapped as? String)?.let { runCatching { KeyManager.unwrapKey(it) }.getOrNull() }
        val entries = rows.mapNotNull { row ->
            val generation = row.getLong("generation")?.takeIf { it >= 0 } ?: return@mapNotNull null
            val deviceKeyId = row.getString("deviceKeyId")
            if (deviceKeyId != null) {
                if (deviceKeyId != "$currentUid--$deviceId") return@mapNotNull null
                ArchivedChatKey(generation, null, listOfNotNull(unwrap(row.getString("wrappedKey"))))
            } else {
                ArchivedChatKey(generation, row.getString("keyHistory").orEmpty(),
                    listOfNotNull(unwrap(row.roomKeys()?.get(currentUid))))
            }
        }
        // Conversation copies go first: a history bundle is needed to check a device copy.
        return archivedChatKeys(entries.sortedBy { it.encryptedHistory == null })
    }

    /**
     * Creates or unwraps the encrypted room key required before this participant can read messages.
     *
     * @param conversation Conversation that needs a room key.
     * @param participantPublicKeys Key value mapping of participant public keys entries.
     */
    suspend fun ensureRoomKey(
        conversation: ChatConversation, currentUid: String,
        participantPublicKeys: Map<String, PublicKey>
    ): SecretKey {
        require(participantPublicKeys.keys.containsAll(conversation.participantIds))
        val encodedPublicKeys = participantPublicKeys.mapValues { (_, key) ->
            Base64.getEncoder().encodeToString(key.encoded)
        }
        val ref = firestore.collection("conversations").document(conversation.id)
        val repair = try {
            checkKeys(conversation, currentUid)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Older server rules or no connection: keys are prepared as before.
            null
        }
        val locallyAvailableKey = try {
            existingRoomKey(conversation.id, currentUid)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // A bad history bundle must not stop the change that replaces it.
            if (repair == null) throw failure else null
        }
        // An empty chat can safely replace stale setup keys because there is no ciphertext to lose.
        val encryptedMessagesExist = !ref.collection("messages").limit(1).get(Source.SERVER).await().isEmpty
        val roomKey = firestore.runTransaction { transaction ->
            val snapshot = transaction.get(ref)
            val participants = (snapshot.get("participantIds") as? List<*>).orEmpty().filterIsInstance<String>().toSet()
            check(currentUid in participants && participants == conversation.participantIds.toSet()) { "Conversation membership changed" }
            val active = snapshot.getLong("roomKeyGeneration") ?: 0L
            val required = snapshot.getLong("keyGeneration") ?: 0L
            check(required >= active)
            val savedKeys = snapshot.participantPublicKeys().orEmpty()
            val savedWrapped = snapshot.roomKeys().orEmpty()
            val existing = locallyAvailableKey?.takeIf { it.chatGeneration == active }
                ?: savedWrapped[currentUid]?.let { wrapped -> runCatching {
                    restoreChatKey(KeyManager.unwrapKey(wrapped), active, snapshot.getString("keyHistory").orEmpty())
                }.getOrNull() }
            val repaired = repair?.takeIf { required > active && it.generation == active }
                ?.keys(snapshot.getString("keyHistory").orEmpty())
            val selected = when {
                repaired != null -> changeChatKeyFrom(repaired, required)
                existing != null && required > active -> changeChatKey(existing, required)
                existing != null -> existing
                else -> {
                    check(!encryptedMessagesExist && snapshot.getString("lastMessageId").orEmpty().isBlank()) {
                        "An existing authorized device must share this conversation key."
                    }
                    restoreChatKey(EncryptionUtils.generateSymmetricKey(), required, "")
                }
            }
            if (required > active || existing == null || savedKeys != encodedPublicKeys || !savedWrapped.keys.containsAll(participants)) {
                val wrapped = participantPublicKeys.mapValues { (uid, key) ->
                    if (required == active && existing != null && savedKeys[uid] == encodedPublicKeys[uid])
                        savedWrapped[uid] ?: KeyManager.wrapKey(selected, key)
                    else KeyManager.wrapKey(selected, key)
                }
                val updates = mutableMapOf<String, Any>(
                    "roomKeys" to wrapped, "participantPublicKeys" to encodedPublicKeys,
                    "roomKeyGeneration" to required,
                    "keyHistory" to (selected as? HistoryRoomKey)?.encryptedHistory.orEmpty(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (required > active) {
                    val recovery = participants.mapNotNull { uid ->
                        val directory = transaction.get(firestore.collection("accountKeyDirectories").document(uid))
                        if (!directory.exists()) {
                            check(snapshot.accountRoomKeys()[uid] == null) { "Account recovery directory unavailable" }
                            return@mapNotNull null
                        }
                        check(directory.getString("ownerUid") == uid)
                        uid to AccountKeysetWrappedKey(
                            directory.getString("keyId").orEmpty(), directory.getLong("epoch") ?: 0L,
                            directory.getString("algorithm").orEmpty(),
                            KeyManager.wrapForAccountKeyset(selected, KeyManager.decodePublicKey(directory.getString("publicKey").orEmpty())),
                        ).toMap()
                    }.toMap()
                    updates["accountRoomKeys"] = recovery
                    updates["accountRoomKeyGeneration"] = required
                }
                transaction.update(ref, updates)
            }
            selected
        }.await()
        shareWithRegisteredDevices(conversation, roomKey)
        return roomKey
    }

    /**
     * Secure messaging, gives each registered phone or browser its own wrapped copy of the room key.
     *
     * @param conversation Conversation whose room key is shared with registered devices.
     */
    suspend fun shareWithRegisteredDevices(
        conversation: ChatConversation,
        roomKey: SecretKey
    ): Unit = coroutineScope {
        val participantDevices = conversation.participantIds.mapNotNull { uid ->
            val username = conversation.participantUsernames[uid] ?: return@mapNotNull null
            async {
                authorizePeer(username)
                uid to firestore.collection("messageDirectory").document(username.trim().lowercase())
                    .collection("devices").get().await()
            }
        }.awaitAll()
        val conversationRef = firestore.collection("conversations").document(conversation.id)
        val ownUid = this@SecureChatRepository.currentUid()
        // A chat with no messages may have just been given a new key, so every copy is sent again. After that the
        // rules refuse overwriting another member's current copy, so those are left alone.
        val empty = conversationRef.get(Source.SERVER).await().getString("lastMessageId").isNullOrBlank()
        val published = conversationRef.collection("deviceKeys").get(Source.SERVER).await()
            .documents.associateBy { it.id }
        val deviceCommitTask = async {
            var batch = firestore.batch()
            var writes = 0
            participantDevices.forEach { (uid, devices) ->
                devices.documents.forEach { device ->
                    if (device.getString("uid") != uid) return@forEach
                    val deviceId = device.getString("deviceId") ?: return@forEach
                    val encoded = device.getString("publicKey") ?: return@forEach
                    val saved = published["$uid--$deviceId"]
                    if (!empty && uid != ownUid && saved != null && saved.getString("publicKey") == encoded &&
                        (saved.getLong("keyGeneration") ?: 0L) >= roomKey.chatGeneration
                    ) return@forEach
                    val publicKey = runCatching { KeyManager.decodePublicKey(encoded) }.getOrNull()
                        ?: return@forEach
                    val digest = if (device.getString("mgf1Digest") == "SHA-256")
                        MGF1ParameterSpec.SHA256 else MGF1ParameterSpec.SHA1
                    batch.set(
                        conversationRef.collection("deviceKeys").document("$uid--$deviceId"),
                        mapOf(
                            "uid" to uid,
                            "deviceId" to deviceId,
                            "keyGeneration" to roomKey.chatGeneration,
                            "publicKey" to encoded,
                            "wrappedKey" to KeyManager.wrapKey(roomKey, publicKey, digest),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        )
                    )
                    writes++
                    if (writes == 10) {
                        commitDeviceKeys(batch)
                        batch = firestore.batch()
                        writes = 0
                    }
                }
            }
            if (writes > 0) commitDeviceKeys(batch)
        }
        shareWithRecoverableAccounts(conversation, roomKey)
        deviceCommitTask.await()
    }

    /** Another member may have written the same copy a moment ago. The next open fills any gap. */
    private suspend fun commitDeviceKeys(batch: WriteBatch) {
        try {
            batch.commit().await()
        } catch (failure: FirebaseFirestoreException) {
            if (failure.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
        }
    }

    /**
     * Publishes optional account-recovery copies without requiring every chat role to enroll first.
     *
     * @param conversation Conversation whose recovery copies are published.
     * @param roomKey The conversation's symmetric encryption key.
     */
    private suspend fun shareWithRecoverableAccounts(
        conversation: ChatConversation,
        roomKey: SecretKey,
    ) {
        val wrappers = coroutineScope {
            conversation.participantIds.map { uid ->
                async {
                    val row = runCatching {
                        firestore.collection("accountKeyDirectories").document(uid)
                            .get(Source.SERVER).await()
                    }.getOrNull() ?: return@async null
                    if (!row.exists() || row.getString("ownerUid") != uid) return@async null
                    runCatching {
                        uid to AccountKeysetWrappedKey(
                            keyId = row.getString("keyId").orEmpty(),
                            epoch = row.getLong("epoch") ?: 0,
                            algorithm = row.getString("algorithm").orEmpty(),
                            wrappedKey = KeyManager.wrapForAccountKeyset(
                                roomKey,
                                KeyManager.decodePublicKey(row.getString("publicKey").orEmpty()),
                            ),
                        )
                    }.getOrNull()
                }
            }.awaitAll().filterNotNull().toMap()
        }
        if (wrappers.isEmpty()) return
        val reference = firestore.collection("conversations").document(conversation.id)
        firestore.runTransaction { transaction ->
            val snapshot = transaction.get(reference)
            val participants = (snapshot.get("participantIds") as? List<*>)
                .orEmpty().filterIsInstance<String>().toSet()
            check(participants == conversation.participantIds.toSet()) {
                "Conversation membership changed during key distribution."
            }
            check((snapshot.getLong("keyGeneration") ?: 0L) == roomKey.chatGeneration &&
                (snapshot.getLong("roomKeyGeneration") ?: 0L) == roomKey.chatGeneration) { "Conversation key changed" }
            val retained = (if ((snapshot.getLong("accountRoomKeyGeneration") ?: 0L) == roomKey.chatGeneration)
                snapshot.accountRoomKeys() else emptyMap()).filterKeys { it in participants }.toMutableMap()
            val ownUid = this@SecureChatRepository.currentUid()
            // Once a chat has messages, only missing copies can be added for others.
            val empty = snapshot.getString("lastMessageId").isNullOrBlank()
            val added = wrappers.filterKeys { empty || it == ownUid || it !in retained }
            if (added.isEmpty()) return@runTransaction
            retained.putAll(added)
            transaction.update(
                reference,
                mapOf(
                    "accountRoomKeys" to retained.mapValues { it.value.toMap() },
                    "accountRoomKeyGeneration" to roomKey.chatGeneration,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            )
        }.await()
    }

    /**
     * Encrypts and sends one chat message to every current participant.
     *
     * @param conversationId Conversation that receives the message.
     * @param text Plain message text to encrypt and send.
     */
    suspend fun send(
        conversationId: String,
        sender: AccountIdentity,
        text: String,
        roomKey: SecretKey
    ) {
        deliver(prepareOutgoingMessage(conversationId, sender, text, roomKey))
    }

    /** Re-encrypts an unsent record only after the server confirms its old attempt was never accepted. */
    internal suspend fun refreshOutgoing(outgoing: OutgoingMessage): OutgoingMessage {
        val reference = firestore.collection("conversations").document(outgoing.conversationId)
        val snapshot = reference.get(Source.SERVER).await()
        if (outgoing.ownerUid !in (snapshot.get("participantIds") as? List<*>).orEmpty()) {
            throw MessageDeliveryRejected("PERMISSION_DENIED")
        }
        val required = snapshot.getLong("keyGeneration") ?: 0L
        val active = snapshot.getLong("roomKeyGeneration") ?: 0L
        if (required == outgoing.keyGeneration && active == required) return outgoing
        val saved = reference.collection("messages").document(outgoing.id).get(Source.SERVER).await()
        if (saved.exists()) {
            if (!existingMessageMatches(saved.getString("senderUid"), saved.getString("ciphertext"), saved.getLong("clientSentAt"), outgoing)) {
                throw MessageDeliveryRejected("IDEMPOTENCY_CONFLICT")
            }
            return outgoing
        }
        check(required == active) { "Conversation key change pending" }
        val key = roomKeyAccess(outgoing.conversationId, outgoing.ownerUid, Source.SERVER)?.secretKey
            ?: error("Conversation key unavailable")
        check(key.chatGeneration == required) { "Conversation key changed" }
        val body = EncryptionUtils.decryptText(outgoing.ciphertext, key.atGeneration(outgoing.keyGeneration))
        return outgoing.copy(ciphertext = EncryptionUtils.encryptText(body, key), keyGeneration = key.chatGeneration)
    }

    /**
     * Sends a previously encrypted outbox record using its deterministic idempotency key.
     */
    suspend fun deliver(outgoing: OutgoingMessage) {
        val conversation = firestore.collection("conversations").document(outgoing.conversationId)
        val message = conversation.collection("messages").document(outgoing.id)
        firestore.runTransaction { transaction ->
            val saved = transaction.get(message)
            if (saved.exists()) {
                if (!existingMessageMatches(
                        senderUid = saved.getString("senderUid"),
                        ciphertext = saved.getString("ciphertext"),
                        clientSentAt = saved.getLong("clientSentAt"),
                        outgoing = outgoing,
                    )
                ) {
                    throw MessageDeliveryRejected("IDEMPOTENCY_CONFLICT")
                }
                return@runTransaction
            }
            // In a ticket the owner has a number for a name, so staff never receive the username.
            val ticketName = if (outgoing.conversationId.startsWith("support-") ||
                outgoing.conversationId.startsWith("plan-consult-")
            ) transaction.get(conversation).get("participantUsernames").cloudStringMap()?.get(outgoing.ownerUid) else null
            transaction.set(message, mapOf(
                "senderUid" to outgoing.ownerUid,
                "senderUsername" to (ticketName ?: outgoing.senderUsername),
                "ciphertext" to outgoing.ciphertext,
                "keyGeneration" to outgoing.keyGeneration,
                "deleted" to false,
                "sentAt" to FieldValue.serverTimestamp(),
                "clientSentAt" to outgoing.clientSentAt,
            ))
            transaction.update(conversation, mapOf(
                "lastMessage" to "Secure message", "lastMessageId" to message.id,
                "lastSenderUid" to outgoing.ownerUid, "updatedAt" to FieldValue.serverTimestamp()
            ))
        }.await()
    }

    /**
     * Streams encrypted chat records and decrypts each message with the active room key.
     *
     * @param conversationId Conversation whose messages are streamed.
     * @param onUpdate Receives the decrypted message list after each update.
     * @param onError Receives a readable message when streaming fails.
     * @param onServerCiphertext Called when server ciphertext is triggered.
     * @return Chat subscription that stops message listeners and decryption when closed.
     */
    fun observeMessages(
        conversationId: String, roomKey: SecretKey, onUpdate: (List<ChatMessage>) -> Unit,
        onError: (String) -> Unit,
        onServerCiphertext: ((List<EncryptedChatMessage>) -> Unit)? = null,
    ): ChatSubscription {
        val deliveryScope = CoroutineScope(Dispatchers.Main.immediate)
        var delivery: Job? = null
        var lastEncrypted: List<EncryptedChatMessage>? = null
        var lastDecoded = emptyList<ChatMessage>()
        val listener = firestore.collection("conversations").document(conversationId)
            .collection("messages").orderBy("sentAt").limitToLast(250)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                delivery?.cancel()
                if (error != null) {
                    lastListenerError = error
                    onError(error.localizedMessage.orEmpty())
                    return@addSnapshotListener
                }
                val encrypted = snapshot?.documents.orEmpty().mapNotNull { row ->
                    val sender = row.getString("senderUid") ?: return@mapNotNull null
                    EncryptedChatMessage(
                        id = row.id,
                        senderUid = sender,
                        senderUsername = row.getString("senderUsername").orEmpty(),
                        ciphertext = row.getString("ciphertext").orEmpty(),
                        sentAt = row.getTimestamp("sentAt")?.toDate()?.time
                            ?: row.getLong("clientSentAt") ?: 0L,
                        deleted = row.getBoolean("deleted") ?: false,
                        reactions = row.get("reactions").cloudStringMap().orEmpty(),
                        keyGeneration = row.getLong("keyGeneration") ?: 0L,
                    )
                }
                delivery = deliveryScope.launch {
                    if (lastEncrypted != encrypted) {
                        val decoded = withContext(Dispatchers.Default) {
                            runCatching { decryptMessages(encrypted, roomKey) }
                        }.getOrElse {
                            onError("Encrypted message authentication failed.")
                            return@launch
                        }
                        lastEncrypted = encrypted
                        lastDecoded = decoded
                    }
                    if (snapshot?.metadata?.isFromCache != true || encrypted.isNotEmpty()) onUpdate(lastDecoded)
                    if (snapshot != null && !snapshot.metadata.isFromCache) onServerCiphertext?.invoke(encrypted)
                }
            }
        return ChatSubscription {
            listener.remove()
            deliveryScope.cancel()
        }
    }

    /**
     * Authenticates ciphertext before any message is exposed to the UI. One damaged message is left blank, which the
     * chat shows as unavailable, so it cannot hide the others.
     *
     * @throws Exception If there are messages to open and none of them opens, which means the key is wrong.
     */
    fun decryptMessages(messages: List<EncryptedChatMessage>, roomKey: SecretKey): List<ChatMessage> {
        var opened = false
        var failure: Throwable? = null
        val result = messages.map { message ->
            val body = if (message.deleted) "" else runCatching {
                require(message.ciphertext.isNotBlank()) { "Missing encrypted message body" }
                EncryptionUtils.decryptText(message.ciphertext, roomKey.atGeneration(message.keyGeneration))
            }.onSuccess { opened = true }.getOrElse {
                failure = it
                ""
            }
            ChatMessage(
                id = message.id,
                senderUid = message.senderUid,
                senderUsername = message.senderUsername,
                body = body,
                sentAt = message.sentAt,
                unsent = message.deleted,
                // A reaction that cannot be opened is dropped rather than hiding the chat.
                reactions = if (message.deleted) emptyMap() else message.reactions.mapNotNull { (uid, value) ->
                    runCatching { uid to decryptChatReaction(value, roomKey, message.keyGeneration) }.getOrNull()
                }.toMap(),
            )
        }
        failure?.let { if (!opened) throw it }
        return result
    }

    /**
     * Sets or clears this account's reaction on one message. The reaction is stored encrypted.
     *
     * @param reaction Reaction code, or null to remove it.
     */
    suspend fun setReaction(
        conversationId: String, messageId: String, currentUid: String, reaction: String?, roomKey: SecretKey,
    ) {
        firestore.collection("conversations").document(conversationId).collection("messages").document(messageId)
            .update(
                "reactions.$currentUid",
                reaction?.let { "${roomKey.chatGeneration}:" + EncryptionUtils.encryptText(it, roomKey) } ?: FieldValue.delete(),
            ).await()
    }

    /** Records that this account has seen the chat up to the message sent at [upTo]. */
    suspend fun markSeen(conversationId: String, currentUid: String, upTo: Long) {
        firestore.collection("conversations").document(conversationId).collection("readState").document(currentUid)
            .set(mapOf("upTo" to upTo, "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    /** Streams how far each member has read. Errors are ignored, so older server rules only hide "Read". */
    fun observeReadState(conversationId: String, onUpdate: (Map<String, Long>) -> Unit): ChatSubscription {
        val listener = firestore.collection("conversations").document(conversationId).collection("readState")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                onUpdate(snapshot.documents.mapNotNull { row -> row.getLong("upTo")?.let { row.id to it } }.toMap())
            }
        return ChatSubscription { listener.remove() }
    }

    /**
     * Removes from secure messaging.
     *
     * @param conversationId Conversation that contains the message.
     * @param message Message to unsend, sent by the current account.
     */
    suspend fun unsend(conversationId: String, message: ChatMessage, currentUid: String) {
        require(message.senderUid == currentUid && !message.unsent)
        val conversation = firestore.collection("conversations").document(conversationId)
        val messageRef = conversation.collection("messages").document(message.id)
        firestore.runTransaction { transaction ->
            val savedMessage = transaction.get(messageRef)
            val savedConversation = transaction.get(conversation)
            check(savedMessage.getString("senderUid") == currentUid && savedMessage.getBoolean("deleted") != true)
            val updates =
                mutableMapOf("deleted" to true, "deletedAt" to FieldValue.serverTimestamp())
            if (savedMessage.contains("ciphertext")) updates["ciphertext"] =
                "Message unsent" else updates["body"] = "Message unsent"
            transaction.update(messageRef, updates)
            if (savedConversation.getString("lastMessageId") == message.id) transaction.update(
                conversation, mapOf(
                    "lastMessage" to "Secure message", "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }.await()
    }

    /**
     * Loads and unwraps the room key used to decrypt this conversation.
     *
     * @receiver The Firestore conversation document containing wrapped keys or public keys.
     */
    private fun DocumentSnapshot.roomKeys() =
        get("roomKeys").cloudStringMap()

    /**
     * Reads and parses account keyset wrapped room keys from the conversation document.
     *
     * @receiver The Firestore conversation document containing wrapped keys or public keys.
     * @return The room key wrappers indexed by account UID.
     */
    private fun DocumentSnapshot.accountRoomKeys(): Map<String, AccountKeysetWrappedKey> =
        (get("accountRoomKeys") as? Map<*, *>)?.mapNotNull { (uid, value) ->
            val id = uid as? String ?: return@mapNotNull null
            val fields = value as? Map<*, *> ?: return@mapNotNull null
            runCatching { id to AccountKeysetWrappedKey.fromMap(fields) }.getOrNull()
        }?.toMap().orEmpty()

    /**
     * Loads each participant's public key before sharing a room key.
     *
     * @receiver The Firestore conversation document containing wrapped keys or public keys.
     */
    private fun DocumentSnapshot.participantPublicKeys() =
        get("participantPublicKeys").cloudStringMap()
}

/**
 * Computes existing message matches.
 *
 * @param senderUid Firebase UID of the sending account, or null when not provided.
 */
internal fun existingMessageMatches(
    senderUid: String?,
    ciphertext: String?,
    clientSentAt: Long?,
    outgoing: OutgoingMessage,
) = senderUid == outgoing.ownerUid &&
        ciphertext == outgoing.ciphertext &&
        clientSentAt == outgoing.clientSentAt

// Retains only encrypted chat material for offline cold starts.

internal interface ChatCacheVault {
    /**
     * Reads the chat cache vault.
     *
     * @return Decrypted chat cache JSON root.
     */
    fun read(): JSONObject
    /**
     * Updates the chat cache vault.
     *
     * @param change Transformation applied to the decrypted cache JSON.
     */
    fun update(change: (JSONObject) -> Unit)
}

private class EncryptedChatCacheVault(context: Context) : ChatCacheVault {
    private val vault = EncryptedVault(context, "chat-cache")
    /**
     * Reads the encrypted chat cache vault.
     */
    override fun read() = vault.read()
    /**
     * Updates the encrypted chat cache vault.
     *
     * @param change Transformation applied to the decrypted cache JSON.
     */
    override fun update(change: (JSONObject) -> Unit) = vault.update(change)
}

class ChatCacheException(message: String) : IllegalStateException(message)

/** Account isolated encrypted index, wrapped room keys, and ciphertext message cache. */
class ChatCacheStore internal constructor(
    private val vault: ChatCacheVault,
    private val maxAccountBytes: Int = MAX_ACCOUNT_BYTES,
) {
    constructor(context: Context) : this(EncryptedChatCacheVault(context.applicationContext))

    /**
     * Computes conversations.
     *
     * @param ownerUid Account whose cached conversations are returned.
     */
    fun conversations(ownerUid: String): List<ChatConversation> {
        val entries = vault.read().optJSONObject(ACCOUNTS)?.optJSONObject(ownerUid)
            ?.optJSONObject(CONVERSATIONS) ?: return emptyList()
        return entries.keys().asSequence().mapNotNull { id ->
            runCatching {
                conversationFromCacheJson(entries.getJSONObject(id).getJSONObject(CONVERSATION))
            }.getOrNull()
        }.filter { ownerUid in it.participantIds }
            .sortedByDescending(ChatConversation::updatedAt)
            .toList()
    }

    /**
     * A server confirmed list is authoritative, so absent conversations and their keys are purged.
     *
     * @param ownerUid Account whose cached conversation index is replaced.
     * @param now Time in milliseconds when the index was confirmed.
     */
    fun replaceIndex(ownerUid: String, authoritative: List<ChatConversation>, now: Long) {
        require(authoritative.all { ownerUid in it.participantIds })
        vault.update { root ->
            val account = root.child(ACCOUNTS).child(ownerUid)
            val entries = conversations(account)
            val retained = authoritative.associateBy(ChatConversation::id)
            entries.keys().asSequence().toList().filterNot(retained::containsKey).forEach(entries::remove)
            authoritative.forEach { conversation ->
                val entry = entries.optJSONObject(conversation.id) ?: JSONObject().also {
                    entries.put(conversation.id, it)
                }
                entry.put(CONVERSATION, conversation.toCacheJson())
                if (!entry.has(LAST_ACCESSED_AT)) entry.put(LAST_ACCESSED_AT, now)
            }
            trim(account)
        }
    }

    /**
     * Saves access.
     *
     * @param ownerUid Account that owns the cached access record.
     * @param conversation Conversation whose access record is saved.
     * @param deviceId Device whose wrapped room key is saved.
     */
    fun saveAccess(
        ownerUid: String,
        conversation: ChatConversation,
        wrappedRoomKey: String,
        deviceId: String,
        validatedAt: Long,
        requireIndexed: Boolean = false,
    ) {
        require(ownerUid in conversation.participantIds)
        require(wrappedRoomKey.isNotBlank() && deviceId.isNotBlank())
        vault.update { root ->
            val account = root.child(ACCOUNTS).child(ownerUid)
            val entries = conversations(account)
            val entry = entries.optJSONObject(conversation.id) ?: run {
                if (requireIndexed) return@update
                JSONObject().also { entries.put(conversation.id, it) }
            }
            if (!requireIndexed) entry.put(CONVERSATION, conversation.toCacheJson())
            entry.put(WRAPPED_ROOM_KEY, wrappedRoomKey)
            entry.put(DEVICE_ID, deviceId)
            entry.put(VALIDATED_AT, validatedAt)
            entry.put(LAST_ACCESSED_AT, validatedAt)
            if (!entry.has(MESSAGES)) entry.put(MESSAGES, JSONArray())
            trim(account)
        }
    }

    /**
     * Saves messages.
     *
     * @param ownerUid Account that owns the cached messages.
     * @param conversationId Conversation whose messages are cached.
     * @param now Time in milliseconds when the messages were cached.
     */
    fun saveMessages(ownerUid: String, conversationId: String, messages: List<EncryptedChatMessage>, now: Long) {
        vault.update { root ->
            val account = root.child(ACCOUNTS).child(ownerUid)
            val entry = conversations(account).optJSONObject(conversationId)
                ?: throw ChatCacheException("Conversation access is not cached")
            val retained = messages.takeLast(MAX_MESSAGES_PER_CONVERSATION)
            entry.put(MESSAGES, JSONArray().apply { retained.forEach { put(it.toCacheJson()) } })
            entry.put(LAST_ACCESSED_AT, now)
            trim(account)
        }
    }

    /**
     * Opens the chat cache store.
     *
     * @param ownerUid Account that owns the cached conversation.
     * @param conversationId Conversation to open from the cache.
     * @param deviceId Device whose cached room key is opened.
     * @param now Current time in milliseconds for access checks.
     */
    fun open(ownerUid: String, conversationId: String, deviceId: String, now: Long): CachedChatAccess {
        val entry = vault.read().optJSONObject(ACCOUNTS)?.optJSONObject(ownerUid)
            ?.optJSONObject(CONVERSATIONS)?.optJSONObject(conversationId)
            ?: throw ChatCacheException("Conversation is not available offline")
        return try {
            val conversation = conversationFromCacheJson(entry.getJSONObject(CONVERSATION))
            if (ownerUid !in conversation.participantIds) throw ChatCacheException("Cached access was revoked")
            if (entry.getString(DEVICE_ID) != deviceId) throw ChatCacheException("Cached key belongs to another device")
            val validatedAt = entry.getLong(VALIDATED_AT)
            if (now < validatedAt || now - validatedAt > REVALIDATION_LEASE_MILLIS) {
                throw ChatCacheException("Offline access requires online revalidation")
            }
            val messages = entry.optJSONArray(MESSAGES)?.let { array ->
                List(array.length()) { index ->
                    encryptedMessageFromCacheJson(
                        array.getJSONObject(
                            index
                        )
                    )
                }
            }.orEmpty().takeLast(MAX_MESSAGES_PER_CONVERSATION)
            CachedChatAccess(conversation, entry.getString(WRAPPED_ROOM_KEY), messages)
        } catch (expected: ChatCacheException) {
            throw expected
        } catch (_: Exception) {
            throw ChatCacheException("Cached conversation is corrupt")
        }
    }

    /**
     * Removes the chat cache store.
     *
     * @param ownerUid Account that owns the cached conversation.
     * @param conversationId Conversation whose cache entry is deleted.
     */
    fun remove(ownerUid: String, conversationId: String) {
        vault.update { root ->
            root.optJSONObject(ACCOUNTS)?.optJSONObject(ownerUid)
                ?.optJSONObject(CONVERSATIONS)?.remove(conversationId)
        }
    }

    /**
     * Purges the chat cache store.
     *
     * @param ownerUid Account whose cached chat data is deleted.
     */
    fun purge(ownerUid: String) {
        vault.update { root -> root.optJSONObject(ACCOUNTS)?.remove(ownerUid) }
    }

    /**
     * Computes conversations.
     *
     * @return Serialized JSON object for conversations.
     */
    private fun conversations(account: JSONObject): JSONObject =
        account.child(CONVERSATIONS)

    /**
     * Evicts the least recently used ciphertext first, then metadata only if the account is still oversized.
     */
    private fun trim(account: JSONObject) {
        val entries = conversations(account)
        val oldest = entries.keys().asSequence().mapNotNull { id ->
            entries.optJSONObject(id)?.let { id to it.optLong(LAST_ACCESSED_AT) }
        }.sortedBy(Pair<String, Long>::second).map(Pair<String, Long>::first).toList()
        oldest.forEach { id ->
            if (sizeOf(account) <= maxAccountBytes) return
            entries.optJSONObject(id)?.put(MESSAGES, JSONArray())
        }
        oldest.forEach { id ->
            if (sizeOf(account) <= maxAccountBytes) return
            entries.remove(id)
        }
    }

    /**
     * Computes size of.
     */
    private fun sizeOf(value: JSONObject) = value.toString().toByteArray(Charsets.UTF_8).size

    companion object {
        const val MAX_MESSAGES_PER_CONVERSATION = 250
        const val REVALIDATION_LEASE_MILLIS = 24 * 60 * 60 * 1_000L
        const val MAX_ACCOUNT_BYTES = 25 * 1024 * 1024
        private const val ACCOUNTS = "accounts"
        private const val CONVERSATIONS = "conversations"
        private const val CONVERSATION = "conversation"
        private const val WRAPPED_ROOM_KEY = "wrappedRoomKey"
        private const val DEVICE_ID = "deviceId"
        private const val VALIDATED_AT = "validatedAt"
        private const val LAST_ACCESSED_AT = "lastAccessedAt"
        private const val MESSAGES = "messages"
    }
}

// Defines friends, conversations, and message records.
