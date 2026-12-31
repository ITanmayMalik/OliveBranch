// Makes sure that a live location share which was stopped is really removed from the server, also without internet.
// A share whose time ran out keeps only its last place, until the person removes it or shares again.
package com.olive.app.location

import android.content.Context
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.olive.app.data.location.LocationDatabase
import com.olive.app.data.location.LocationSharingRepository
import com.olive.app.data.location.ServerClock
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** What contacts can still see of a share that no longer runs. */
internal enum class LastKnownPlace {
    /** Nothing is left. */
    NONE,

    /** The time ran out, so the last place stays until the person removes it or shares again. */
    VISIBLE,

    /** The person stopped, but the server has not confirmed the removal yet. */
    REMOVING,
}

/**
 * Remembers every share this phone put on the server until its removal is confirmed. The end time names a share,
 * so a retry can tell an old share from a newer one, including one started on another phone.
 */
internal object LiveLocationCleanup {
    private const val PREFS = "olive_location_sharing"
    private const val OPEN_TIMEOUT_MILLIS = 15_000L
    private const val CLEAN_TIMEOUT_MILLIS = 20_000L
    private const val SIGN_OUT_TIMEOUT_MILLIS = 6_000L
    private const val CLOCK_CHANGE_MILLIS = 1_000L
    private const val LEGACY_SILENCE_MILLIS = 5 * 60_000L

    /** Written in place of a position while a share is starting. */
    const val NO_PLACE = "pending"

    // Opening and cleaning never overlap, so a clean-up can never remove a share that has just been opened.
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var startingUid: String? = null

    private val revision = MutableStateFlow(0)

    /** Changes each time [lastKnown] may give another answer. */
    val changes = revision.asStateFlow()

    /** The account that may write to the server now. Tests replace it. */
    @Volatile
    internal var signedInUid: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid }

    /**
     * Puts an empty share on the server before any contact is told about it. A contact who looks for a share that
     * does not exist yet is refused, and older app versions never look again.
     *
     * @param write Writes the empty share with the given end time and returns once the server has it.
     * @return When the share ends, in the server's time.
     */
    suspend fun open(context: Context, uid: String, durationMillis: Long, write: suspend (Long) -> Unit): Long =
        mutex.withLock {
            // An earlier share ends first, so its own end can never remove the new one while that is starting.
            LiveLocationController.expire(context)
            if (LiveLocationController.saved(context) != null) LiveLocationController.stop(context)
            startingUid = uid
            suspend fun attempt(end: Long) {
                remember(context, uid, end)
                withTimeoutOrNull(OPEN_TIMEOUT_MILLIS) {
                    write(end)
                    true
                } ?: throw IOException("Live location is unavailable")
            }

            val offset = ServerClock.offsetMillis
            var end = ServerClock.now() + durationMillis
            val first = runCatching { attempt(end) }
            currentCoroutineContext().ensureActive()
            // The first connection also reveals how wrong this phone's clock is.
            if (abs(ServerClock.offsetMillis - offset) > CLOCK_CHANGE_MILLIS) {
                end = ServerClock.now() + durationMillis
                attempt(end)
            } else first.getOrThrow()
            // The new share replaced everything that was there before.
            replace(context, uid, setOf(end))
            keep(context, uid, 0L)
            AlwaysLocationSharing.timedShareOpened(context, uid)
            end
        }

    /** The contacts of the running share changed. */
    fun contactsChanged() = revision.update { it + 1 }

    /** The share is now saved as the current one, so it no longer needs special protection. */
    fun started(uid: String) {
        if (startingUid != uid) return
        startingUid = null
        revision.update { it + 1 }
    }

    /** Notes that the server may hold this share. Saved at once, because the app can be closed at any moment. */
    @Synchronized
    fun remember(context: Context, uid: String, serverExpiresAt: Long) =
        replace(context, uid, known(context, uid) + serverExpiresAt)

    /** Removes a share now, and keeps trying later if the server cannot be reached. */
    fun revoke(context: Context, uid: String) {
        started(uid)
        if (known(context, uid).isEmpty()) return
        runCatching {
            if (signedInUid() != uid) return@runCatching
            val root = LocationDatabase.instance().reference
            root.child("liveLocations").child(uid).onDisconnect().cancel()
            root.updateChildren(removal(uid))
            FirebaseFirestore.getInstance().collection("liveLocationSessions").document(uid).delete()
        }
        retry(context, uid)
    }

    /** Closes a saved share whose time is over, finishes any open removal, and looks for a kept last place. */
    fun reconcile(context: Context, uid: String) {
        LiveLocationController.expire(context)
        if (needed(context, uid) || AlwaysLocationSharing.needed(context, uid)) retry(context, uid)
        val application = context.applicationContext
        scope.launch { runCatching { refresh(application, uid) } }
    }

    /**
     * Keeps the last place of a share whose time ran out. It leaves the list of shares to remove, so no retry deletes it.
     * The server deletes the trail, because it also does so when this phone is off.
     */
    fun retain(context: Context, uid: String, serverExpiresAt: Long) {
        keep(context, uid, serverExpiresAt)
        replace(context, uid, known(context, uid) - serverExpiresAt)
        runCatching {
            if (signedInUid() == uid) LocationDatabase.instance().reference.child("liveLocations").child(uid).onDisconnect().cancel()
        }
    }

    /** Puts a kept last place back on the list of shares to remove, because the person stopped sharing. */
    fun release(context: Context, uid: String) {
        val kept = kept(context, uid)
        if (kept == 0L) return
        remember(context, uid, kept)
        keep(context, uid, 0L)
    }

    /** Says what contacts can still see while no share runs. An unfinished stop counts more than a kept place. */
    fun lastKnown(context: Context, uid: String): LastKnownPlace = when {
        startingUid == uid || LiveLocationController.saved(context)?.ownerUid == uid -> LastKnownPlace.NONE
        known(context, uid).isNotEmpty() -> LastKnownPlace.REMOVING
        kept(context, uid) != 0L -> LastKnownPlace.VISIBLE
        else -> LastKnownPlace.NONE
    }

    /** Asks the server if a last place is still there, because this phone may be new or the share may be from another one. */
    internal suspend fun refresh(context: Context, uid: String) {
        withTimeoutOrNull(CLEAN_TIMEOUT_MILLIS) {
            if (signedInUid() != uid || startingUid == uid || known(context, uid).isNotEmpty()) return@withTimeoutOrNull
            val database = LocationDatabase.instance()
            ServerClock.watch(database)
            val location = database.reference.child("liveLocations").child(uid).get().await()
            synchronized(LiveLocationController) {
                // A share that started or stopped during the question makes the answer old.
                if (startingUid == uid || LiveLocationController.saved(context) != null || known(context, uid).isNotEmpty()) {
                    return@withTimeoutOrNull
                }
                val end = (location.child("expiresAt").value as? Number)?.toLong() ?: 0L
                keep(context, uid, if (location.child("ciphertext").value == NO_PLACE) 0L else end)
            }
        }
    }

    /**
     * Removes the point, the trail, the contacts' keys and the session record.
     *
     * @return True when nothing is left to remove.
     */
    suspend fun run(context: Context, uid: String): Boolean {
        if (!needed(context, uid) && !AlwaysLocationSharing.needed(context, uid)) return true
        return mutex.withLock {
            val timed = !needed(context, uid) || confirmed { clean(context, uid) }
            val always = !AlwaysLocationSharing.needed(context, uid) || confirmed {
                (signedInUid() == uid).also { if (it) AlwaysLocationSharing.clean(context, uid) }
            }
            timed && always
        }
    }

    private suspend fun confirmed(removal: suspend () -> Boolean): Boolean = try {
        withTimeoutOrNull(CLEAN_TIMEOUT_MILLIS) { removal() } ?: false
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    /** Runs [action] while nothing else is opened or removed. */
    suspend fun <T> exclusive(action: suspend () -> T): T = mutex.withLock { action() }

    /** True while a contact can see a place that this phone shares, or that it could not remove yet. */
    fun anythingShared(context: Context, uid: String): Boolean =
        startingUid == uid || LiveLocationController.saved(context)?.ownerUid == uid || lastKnown(context, uid) != LastKnownPlace.NONE ||
            AlwaysLocationSharing.on(context, uid).isNotEmpty() || AlwaysLocationSharing.needed(context, uid)

    /**
     * Ends everything this phone shares, before signing out.
     *
     * @return True once the server has confirmed that no contact can see a place any more.
     */
    suspend fun removeEverything(context: Context, uid: String): Boolean {
        LiveLocationController.stop(context, uid)
        AlwaysLocationSharing.stopAll(context, uid)
        return withTimeoutOrNull(SIGN_OUT_TIMEOUT_MILLIS) { run(context, uid) } ?: false
    }

    /** True while a share may be left on the server that is not the one running or starting now. */
    internal fun needed(context: Context, uid: String): Boolean {
        val saved = LiveLocationController.saved(context)
        // A saved share is either running or about to be kept, so it is never removed from here.
        return startingUid != uid && known(context, uid).isNotEmpty() && saved?.ownerUid != uid
    }

    private suspend fun clean(context: Context, uid: String): Boolean {
        // Only the owner may remove a share. After signing out, the server removes it when its time ends.
        if (signedInUid() != uid) return false
        val database = LocationDatabase.instance()
        ServerClock.watch(database)
        val location = database.reference.child("liveLocations").child(uid).get().await()
        if (!isNewer(location, known(context, uid))) {
            database.reference.updateChildren(removal(uid)).await()
            val firestore = FirebaseFirestore.getInstance()
            LocationSharingRepository(context, firestore).setLiveRecipients(uid, emptyList())
            firestore.collection("liveLocationSessions").document(uid).delete().await()
        }
        replace(context, uid, emptySet())
        return true
    }

    /** A share this phone does not know was started on another phone, so it is left alone. */
    private fun isNewer(location: DataSnapshot, known: Set<Long>): Boolean {
        if (!location.exists()) return false
        val end = (location.child("expiresAt").value as? Number)?.toLong()
        if (end != null) return end !in known
        val updated = (location.child("updatedAt").value as? Number)?.toLong() ?: 0L
        return location.child("active").value == true && updated > ServerClock.now() - LEGACY_SILENCE_MILLIS
    }

    private fun removal(uid: String) =
        mapOf<String, Any?>("liveLocations/$uid" to null, "liveLocationTrails/$uid" to null)

    fun retry(context: Context, uid: String) {
        val application = context.applicationContext
        runCatching { LiveLocationCleanupWorker.enqueue(application, uid) }
        scope.launch { runCatching { run(application, uid) } }
    }

    private fun known(context: Context, uid: String) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getStringSet("live_uploaded_$uid", emptySet()).orEmpty().mapNotNullTo(mutableSetOf(), String::toLongOrNull)

    @Synchronized
    private fun replace(context: Context, uid: String, shares: Set<Long>) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            if (shares.isEmpty()) remove("live_uploaded_$uid")
            else putStringSet("live_uploaded_$uid", shares.mapTo(mutableSetOf(), Long::toString))
        }.also { revision.update { it + 1 } }

    private fun kept(context: Context, uid: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("live_kept_$uid", 0L)

    private fun keep(context: Context, uid: String, serverExpiresAt: Long) {
        if (kept(context, uid) == serverExpiresAt) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) {
            if (serverExpiresAt == 0L) remove("live_kept_$uid") else putLong("live_kept_$uid", serverExpiresAt)
        }
        revision.update { it + 1 }
    }
}

/** Repeats the removal once there is internet, even if the app was closed in between. */
internal class LiveLocationCleanupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString(OWNER_UID)?.takeIf(String::isNotBlank) ?: return Result.success()
        if (LiveLocationCleanup.run(applicationContext, uid)) return Result.success()
        // Without this account nothing can be removed. The next sign-in on this phone tries again.
        val signedIn = runCatching { LiveLocationCleanup.signedInUid() }.getOrNull() == uid
        return if (signedIn) Result.retry() else Result.success()
    }

    companion object {
        private const val OWNER_UID = "owner_uid"

        fun enqueue(context: Context, uid: String) {
            val request = OneTimeWorkRequestBuilder<LiveLocationCleanupWorker>()
                .setInputData(workDataOf(OWNER_UID to uid))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("live-location-cleanup-$uid", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
