// End-to-end encryption for calls. The key travels through the encrypted chat, never through the call server.
package com.olive.app.data.messaging

import android.content.Context
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.olive.app.data.network.cloudStringMap
import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import io.livekit.android.LiveKit
import io.livekit.android.RoomOptions
import io.livekit.android.e2ee.BaseKeyProvider
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.e2ee.E2EEState
import io.livekit.android.events.RoomEvent
import io.livekit.android.room.Room
import io.livekit.android.room.participant.AudioTrackPublishOptions
import io.livekit.android.room.participant.LocalParticipant
import io.livekit.android.room.participant.VideoTrackPublishOptions
import io.livekit.android.room.track.LocalTrackPublication
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.security.spec.MGF1ParameterSpec
import java.util.Base64
import java.util.Date
import java.util.UUID
import javax.crypto.SecretKey
import kotlin.coroutines.CoroutineContext

/** The call could not be protected, so it must not start or go on. */
class VoipEncryptionException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** One key of a call. A higher [epoch] replaces every lower one. */
class VoipCallKey(val epoch: Int, val secret: String) {
    override fun toString() = "VoipCallKey(epoch=$epoch)"
}

/** Shares call keys between the members of a chat. */
interface VoipCallKeys {
    /**
     * Makes and shares the first key of a new call.
     *
     * @return Public name of the key, which the call record carries so the others can find it.
     */
    suspend fun create(conversationId: String): String

    /** Reports the newest key now, and every newer one while collected. */
    fun observe(conversationId: String, callKey: String): Flow<VoipCallKey>

    /** Shares a new key after [epoch]. Does nothing when someone else already did. */
    suspend fun replace(conversationId: String, callKey: String, epoch: Int)
}

/**
 * Keeps call keys beside the chat. Each key is wrapped for every phone that is registered to a current member, and
 * then locked again with the chat key. A former member or a removed phone has no copy, and the server cannot open or
 * forge one.
 */
class FirestoreCallKeys(
    private val store: () -> FirebaseFirestore = { FirebaseFirestore.getInstance() },
    private val chatKey: suspend (String, String) -> SecretKey? = { conversationId, uid ->
        SecureChatRepository().existingRoomKey(conversationId, uid)
    },
    private val currentUid: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid },
    private val authorizePeer: suspend (String) -> Unit = ::authorizeMessagingPeer,
) : VoipCallKeys {
    override suspend fun create(conversationId: String): String =
        UUID.randomUUID().toString().also { share(conversationId, it, 0) }

    override suspend fun replace(conversationId: String, callKey: String, epoch: Int) =
        share(conversationId, callKey, epoch + 1)

    override fun observe(conversationId: String, callKey: String): Flow<VoipCallKey> = flow {
        val uid = signedIn()
        var lock = chatLock(conversationId, uid)
        val device = "$uid--${KeyManager.deviceId()}"
        var newest = -1
        snapshots(conversationId, callKey).conflate().collect { rows ->
            // The chat key can change during a call. This phone's copy of it may arrive a moment after the call key.
            val needed = rows.documents.maxOfOrNull { it.getLong("keyGeneration") ?: 0L } ?: 0L
            var tries = 0
            while (needed > lock.chatGeneration && tries++ < LOCK_TRIES) {
                try {
                    lock = chatKey(conversationId, uid) ?: lock
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The present lock is kept, so a call that is working goes on.
                }
                if (needed > lock.chatGeneration) delay(LOCK_WAIT_MILLIS)
            }
            // A damaged newer key is skipped, so it cannot silence a call that is working.
            val key = rows.documents.sortedByDescending { it.getLong("epoch") ?: -1 }
                .firstNotNullOfOrNull { openCallKey(it, callKey, device, lock) } ?: return@collect
            if (key.epoch <= newest) return@collect
            newest = key.epoch
            emit(key)
        }
    }.flowOn(Dispatchers.Default)

    private fun snapshots(conversationId: String, callKey: String): Flow<QuerySnapshot> = callbackFlow {
        val listener = keys(conversationId).whereEqualTo("callKey", callKey).addSnapshotListener { rows, failure ->
            if (failure != null) close(failure) else if (rows != null) trySend(rows)
        }
        awaitClose { listener.remove() }
    }

    private suspend fun share(conversationId: String, callKey: String, epoch: Int) = withContext(Dispatchers.Default) {
        val uid = signedIn()
        val chat = store().collection("conversations").document(conversationId).get(Source.SERVER).await()
        val members = (chat.get("participantIds") as? List<*>).orEmpty().filterIsInstance<String>()
        if (uid !in members) throw VoipEncryptionException("Only a chat member can share a call key")
        val lock = chatLock(conversationId, uid)
        val names = chat.get("participantUsernames").cloudStringMap().orEmpty()
        val phones = coroutineScope {
            members.map { member -> async { names[member]?.let { phones(member, it) }.orEmpty() } }.awaitAll()
        }.flatten()
        val secret = EncryptionUtils.generateSymmetricKey()
        val copies = phones.mapNotNull { sealCallKey(it, callKey, epoch, secret, lock) }.toMap()
        if ("$uid--${KeyManager.deviceId()}" !in copies) {
            throw VoipEncryptionException("This phone is not registered for encrypted chat")
        }
        val row = keys(conversationId).document("${callKey}_$epoch")
        // A transaction waits for the server, so a key that lost the race is never used, not even for a moment.
        store().runTransaction { transaction ->
            if (!transaction.get(row).exists()) transaction.set(
                row,
                mapOf(
                    "callKey" to callKey, "epoch" to epoch, "createdBy" to uid, "keys" to copies,
                    "keyGeneration" to lock.chatGeneration,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "expiresAt" to Timestamp(Date(System.currentTimeMillis() + KEY_LIFETIME_MILLIS)),
                ),
            )
        }.await()
        Unit
    }

    /** Finds the phones a member is signed in on, asking for access first when the server wants that. */
    private suspend fun phones(uid: String, username: String): List<DocumentSnapshot> {
        val name = username.trim().lowercase()
        val devices = store().collection("messageDirectory").document(name).collection("devices")
        val rows = try {
            devices.get(Source.SERVER).await()
        } catch (failure: FirebaseFirestoreException) {
            if (failure.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
            authorizePeer(name)
            devices.get(Source.SERVER).await()
        }
        return rows.documents.filter { it.getString("uid") == uid && it.getString("platform") == "ANDROID" }
            .sortedByDescending { it.getTimestamp("updatedAt")?.seconds ?: 0 }.take(MAX_PHONES_PER_MEMBER)
    }

    private fun keys(conversationId: String) =
        store().collection("conversations").document(conversationId).collection("callKeys")

    private fun signedIn() = currentUid() ?: throw VoipEncryptionException("Sign in before using calls")

    private suspend fun chatLock(conversationId: String, uid: String) = chatKey(conversationId, uid)
        ?: throw VoipEncryptionException("The chat key is not available on this phone")

    private companion object {
        const val KEY_LIFETIME_MILLIS = 24 * 60 * 60 * 1_000L
        const val MAX_PHONES_PER_MEMBER = 20
        const val LOCK_TRIES = 10
        const val LOCK_WAIT_MILLIS = 1_000L
    }
}

/** Wraps [secret] for one phone, then locks it with the chat key together with the call it belongs to. */
internal fun sealCallKey(
    phone: DocumentSnapshot, callKey: String, epoch: Int, secret: SecretKey, chatKey: SecretKey,
): Pair<String, String>? {
    val device = "${phone.getString("uid")}--${phone.getString("deviceId") ?: return null}"
    val digest = if (phone.getString("mgf1Digest") == "SHA-256") MGF1ParameterSpec.SHA256 else MGF1ParameterSpec.SHA1
    val wrapped = runCatching {
        KeyManager.wrapKey(secret, KeyManager.decodePublicKey(phone.getString("publicKey").orEmpty()), digest)
    }.getOrNull() ?: return null
    val body = JSONObject().put("callKey", callKey).put("epoch", epoch).put("device", device).put("wrapped", wrapped)
    return device to EncryptionUtils.encryptText(body.toString(), chatKey)
}

/** Opens this phone's copy. Null when it is missing, damaged, or was made for another call, key or phone. */
internal fun openCallKey(
    row: DocumentSnapshot, callKey: String, device: String, chatKey: SecretKey,
    unwrap: (String) -> SecretKey = { KeyManager.unwrapKey(it) },
): VoipCallKey? = runCatching {
    val epoch = checkNotNull(row.getLong("epoch")).toInt()
    val body = JSONObject(EncryptionUtils.decryptText(row.get("keys").cloudStringMap().orEmpty().getValue(device), chatKey.atGeneration(row.getLong("keyGeneration") ?: 0L)))
    check(body.getString("callKey") == callKey && body.getInt("epoch") == epoch && body.getString("device") == device)
    VoipCallKey(epoch, Base64.getEncoder().encodeToString(unwrap(body.getString("wrapped")).encoded))
}.getOrNull()

/** Follows the keys of one call for as long as this phone is in it. */
internal class CallKeyring(
    private val keys: VoipCallKeys,
    private val call: VoipCall,
    private val use: (String) -> Unit,
) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Unconfined)
    @Volatile
    private var latest: VoipCallKey? = null

    /** Waits for the first key. Without one there is no call. */
    suspend fun open(): VoipCallKey {
        if (call.callKey.isBlank()) throw VoipEncryptionException("This call was started without encryption")
        val first = CompletableDeferred<VoipCallKey>()
        scope.launch {
            try {
                keys.observe(call.conversationId, call.callKey).collect { key ->
                    synchronized(this@CallKeyring) {
                        latest = key
                        if (!first.complete(key)) use(key.secret)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                first.completeExceptionally(VoipEncryptionException("The call key could not be read", failure))
            }
        }
        return withTimeoutOrNull(KEY_WAIT_MILLIS) { first.await() }
            ?: throw VoipEncryptionException("The call key did not arrive")
    }

    /** Uses a key that arrived while the room was still connecting. */
    fun catchUp(used: VoipCallKey) = synchronized(this) {
        latest?.takeIf { it.epoch > used.epoch }?.let { use(it.secret) }
        Unit
    }

    /**
     * Changes the key after someone left. One phone does it, and the next in line steps in if that fails. Until then
     * the call goes on with its present key, so it is never unprotected.
     *
     * @param remaining Everyone still in the call, without this phone.
     */
    fun replaceAfterLeaving(self: String, remaining: Set<String>) {
        val before = latest ?: return
        if (remaining.isEmpty()) return
        scope.launch {
            delay((remaining + self).sorted().indexOf(self) * NEXT_IN_LINE_MILLIS)
            if (latest?.epoch != before.epoch) return@launch
            try {
                keys.replace(call.conversationId, call.callKey, before.epoch)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The next person in line tries, and everyone keeps the present key meanwhile.
            }
        }
    }

    fun close() = job.cancel()

    private companion object {
        const val KEY_WAIT_MILLIS = 12_000L
        const val NEXT_IN_LINE_MILLIS = 4_000L
    }
}

/** A LiveKit room that encrypts everything, and the way to change its key. */
internal class EncryptedRoom(val room: Room, val setKey: (String) -> Boolean)

/** Creates a room with LiveKit's own end-to-end encryption switched on. */
internal fun createEncryptedRoom(context: Context): EncryptedRoom {
    // The room comes first because it loads the native library that the key provider needs.
    val room = LiveKit.create(context, RoomOptions(dynacast = true))
    // Without ratcheting, a phone that is trying old keys can never undo a key change that arrives meanwhile.
    val provider = BaseKeyProvider(
        ratchetWindowSize = 0,
        failureTolerance = UNREADABLE_FRAME_LIMIT,
        discardFrameWhenCryptorNotReady = true,
    )
    room.e2eeOptions = E2EEOptions(provider)
    return EncryptedRoom(room) { provider.setSharedKey(it, 0) }
}

/** Frames from one person that may fail before it is reported, which is well past the short gap of a key change. */
private const val UNREADABLE_FRAME_LIMIT = 500

/**
 * Turns this phone's microphone and camera on only once they are encrypted.
 *
 * LiveKit starts sending a track a moment before it attaches the encryption, both when a track is first published and
 * when it is published again after a lost connection. The track is therefore silent or black until that is done.
 *
 * @param onMicrophoneLost The microphone was on and could not be brought back after a lost connection. It is now off.
 * @param onCameraLost The same for the camera.
 */
internal class ProtectedMedia(
    private val local: LocalParticipant,
    scope: CoroutineScope,
    onMicrophoneLost: () -> Unit = {},
    onCameraLost: () -> Unit = {},
) {
    private val microphone = ProtectedTrack(
        local, Track.Source.MICROPHONE,
        first = { local.getOrCreateDefaultAudioTrack() }, another = { local.createAudioTrack() },
        publish = {
            // Redundant audio copies are not used with encryption, as in LiveKit's other apps.
            local.publishAudioTrack(it, AudioTrackPublishOptions(base = local.audioTrackPublishDefaults).copy(red = false))
        },
        change = { local.setMicrophoneEnabled(it) },
        scope = scope, onLost = onMicrophoneLost,
    )
    private val camera = ProtectedTrack<LocalVideoTrack>(
        local, Track.Source.CAMERA,
        first = { local.getOrCreateDefaultVideoTrack() }, another = { local.createVideoTrack() },
        publish = { local.publishVideoTrack(it, VideoTrackPublishOptions(base = local.videoTrackPublishDefaults)) },
        change = { local.setCameraEnabled(it) },
        scope = scope, onLost = onCameraLost,
        capture = { track, on -> if (on) track.startCapture() else track.stopCapture() },
    )

    /** False when the microphone could not be changed. After a failed attempt to turn it on, it is off. */
    suspend fun setMicrophoneEnabled(enabled: Boolean) = microphone.set(enabled)

    /** False when the camera could not be changed. After a failed attempt to turn it on, it is off. */
    suspend fun setCameraEnabled(enabled: Boolean) = camera.set(enabled)

    fun onEvent(event: RoomEvent) {
        microphone.onEvent(event)
        camera.onEvent(event)
    }

    /** The call is over, so LiveKit's tracks may no longer be touched. */
    fun end() {
        microphone.end()
        camera.end()
    }
}

/** Keeps one track closed whenever it might not be encrypted. */
private class ProtectedTrack<T : Track>(
    private val local: LocalParticipant,
    private val source: Track.Source,
    private val first: () -> T,
    private val another: () -> T,
    private val publish: suspend (T) -> Boolean,
    private val change: suspend (Boolean) -> Boolean,
    private val scope: CoroutineScope,
    private val onLost: () -> Unit,
    private val capture: (T, Boolean) -> Unit = { _, _ -> },
) {
    private var track: T? = null
    private var wanted = false
    private var reconnecting = false

    /** LiveKit is going to publish the present track again, so nothing else may publish it. */
    private var returning = false
    private var publishing = false
    private var check: Job? = null

    private fun published() = local.getTrackPublication(source)

    suspend fun set(enabled: Boolean): Boolean {
        if (!enabled) {
            close()
            // Muting through LiveKit now would stop it from bringing the track back, so the others are told afterwards.
            if (published() != null && !reconnecting) return change(false)
            track?.let { capture(it, false) }
            return true
        }
        if (reconnecting || returning) {
            // A track that was off when the connection was lost cannot be opened safely until it is back.
            if (!returning) return false
            wanted = true
            track?.let { capture(it, true) }
            return true
        }
        wanted = true
        var opened = false
        try {
            opened = if (published() != null) change(true).also { if (it) open() } else publishClosed()
        } finally {
            // Otherwise a later reconnect could open a track that the screen shows as off.
            if (!opened) {
                returning = false
                close()
            }
        }
        return opened
    }

    private suspend fun publishClosed(): Boolean {
        // LiveKit may still be letting go of the old track, so a new one is used after a lost connection.
        val old = track
        val next = if (old == null) first() else another()
        next.enabled = false
        old?.let {
            capture(it, false)
            it.stop()
        }
        track = next
        var kept = false
        publishing = true
        try {
            if (!publish(next) || !wanted) return false
            // Someone who left while this was publishing must never be heard or seen.
            currentCoroutineContext().ensureActive()
            capture(next, true)
            if (reconnecting) returning = true else next.start()
            kept = true
        } finally {
            publishing = false
            if (!kept) next.stop()
        }
        return true
    }

    fun onEvent(event: RoomEvent) {
        when (event) {
            is RoomEvent.Reconnecting -> {
                if (wanted && track != null) returning = true
                reconnecting = true
                check?.cancel()
                hold()
            }
            // LiveKit announces a new connection either way, depending on how the old one was lost.
            is RoomEvent.Connected, is RoomEvent.Reconnected -> {
                reconnecting = false
                // After a full reconnect this is announced before the track is published again.
                if (published() != null) settle()
                check?.cancel()
                check = scope.launch {
                    delay(RETURN_MILLIS)
                    if (wanted && !publishing && published() == null) lose()
                }
            }
            is RoomEvent.TrackPublished ->
                if (event.participant === local && event.publication === published() && !reconnecting) settle()
            is RoomEvent.TrackPublicationFailed -> if (event.track === track && returning && !publishing) lose()
            else -> Unit
        }
    }

    /** Turns the track off and says so, because nobody may believe they are heard when they are not. */
    private fun lose() {
        returning = false
        close()
        track?.let { capture(it, false) }
        onLost()
    }

    /** LiveKit attaches the encryption in the same step that lists the track, so a listed track is protected. */
    private fun settle() {
        returning = false
        if (wanted) {
            open()
        } else {
            hold()
            // It was turned off while the connection was away, so the others are told now.
            (published() as? LocalTrackPublication)?.muted = true
        }
    }

    private fun open() {
        (published()?.track ?: track)?.enabled = true
    }

    private fun hold() {
        track?.enabled = false
        published()?.track?.enabled = false
    }

    private fun close() {
        wanted = false
        hold()
    }

    fun end() {
        wanted = false
        check?.cancel()
    }

    private companion object {
        /** Enough for LiveKit to publish a track again over a slow connection. */
        const val RETURN_MILLIS = 10_000L
    }
}

/**
 * Notices sound or video that cannot be encrypted or opened, and gives it time to recover.
 *
 * @param retry Applies the present key again. LiveKit stops trying to open someone's sound after enough failures, even
 * once they use the right key, until that is done. It is slow and pauses all sound briefly, so it runs seldom, once for
 * everyone, and away from the screen's thread.
 */
internal class EncryptionWatch(
    private val scope: CoroutineScope,
    private val retry: () -> Unit,
    private val retryOn: CoroutineContext = Dispatchers.Default,
    private val onLost: () -> Unit,
) {
    /** Seconds allowed for each track that is failing, also while it is muted. */
    private val failing = mutableMapOf<String, Int>()
    private val timers = mutableMapOf<String, Job>()
    private var retrying: Job? = null

    fun onEvent(event: RoomEvent) {
        when (event) {
            is RoomEvent.TrackE2EEStateEvent -> when (event.state) {
                E2EEState.OK, E2EEState.KEY_RATCHETED, E2EEState.NEW -> recovered(event.publication.sid)
                else -> {
                    failing[event.publication.sid] =
                        if (event.participant is LocalParticipant) OWN_SECONDS else OTHERS_SECONDS
                    if (!event.publication.muted) startTimer(event.publication.sid)
                }
            }
            // Someone silent sends nothing that could show whether they have recovered, so the time stops for them.
            is RoomEvent.TrackMuted -> stopTimer(event.publication.sid)
            is RoomEvent.TrackUnmuted -> startTimer(event.publication.sid)
            is RoomEvent.TrackUnsubscribed -> recovered(event.publications.sid)
            is RoomEvent.TrackUnpublished -> recovered(event.publication.sid)
            is RoomEvent.Reconnecting, is RoomEvent.Disconnected -> close()
            else -> Unit
        }
    }

    private fun startTimer(track: String) {
        val seconds = failing[track] ?: return
        if (timers[track]?.isActive == true) return
        timers[track] = scope.launch {
            delay(seconds * 1_000L)
            onLost()
        }
        if (retrying?.isActive == true) return
        retrying = scope.launch {
            while (true) {
                delay(RETRY_MILLIS)
                withContext(retryOn) { retry() }
            }
        }
    }

    private fun stopTimer(track: String) {
        timers.remove(track)?.cancel()
        if (timers.isEmpty()) retrying?.cancel()
    }

    private fun recovered(track: String) {
        failing.remove(track)
        stopTimer(track)
    }

    fun close() {
        failing.clear()
        timers.values.forEach { it.cancel() }
        timers.clear()
        retrying?.cancel()
    }

    companion object {
        const val OWN_SECONDS = 8
        /** Longer, because the other phone may need time to fetch a new key over a slow connection. */
        const val OTHERS_SECONDS = 30
        const val RETRY_MILLIS = 5_000L
    }
}
