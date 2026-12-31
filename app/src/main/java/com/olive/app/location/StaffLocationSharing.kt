// Decides if this phone may send its location to staff and admins: only with the person's consent or during an SOS.
package com.olive.app.location

import android.content.Context
import android.content.SharedPreferences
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
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.olive.app.data.emergency.EMERGENCY_RETRY_LIMIT_MILLIS
import com.olive.app.data.location.LocationDatabase
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** The person's answer as far as this phone knows it. */
internal enum class StaffLocationChoice {
    /** The server has not answered on this phone yet. */
    UNKNOWN,

    /** Not agreed. Nothing is shared. */
    OFF,

    /** Agreed, and confirmed by the server. */
    ON,

    /** Turned off here, but the server has not confirmed the removal yet. */
    REMOVING,
}

/**
 * @property asked True once the person answered on this phone, so the question does not come back by itself.
 * @property emergency True while an SOS is open, or was pressed here a short time ago.
 * @property marked True once the server has marked the SOS as open. From then on it accepts a point without consent.
 */
internal data class StaffLocationState(
    val choice: StaffLocationChoice = StaffLocationChoice.UNKNOWN,
    val asked: Boolean = false,
    val emergency: Boolean = false,
    val marked: Boolean = false,
) {
    val mayTrack get() = choice == StaffLocationChoice.ON || emergency

    /** Only a phone that knows there is no answer yet asks for one, and never during an SOS. */
    val shouldAsk get() = choice == StaffLocationChoice.OFF && !asked && !emergency
}

/**
 * Consent belongs to the account and lives on the server, whose rules refuse a point without it. This phone keeps a
 * copy only to know what to do before it is online. An SOS needs no consent: the server marks it while it is open.
 */
internal object StaffLocationSharing {
    private const val PREFS = "olive_staff_location"
    private const val VERSION = 1
    private const val AGREE_TIMEOUT_MILLIS = 15_000L
    private const val REMOVE_TIMEOUT_MILLIS = 20_000L
    private const val LISTEN_AGAIN_MILLIS = 30_000L
    private const val CHECK_MILLIS = 60_000L

    /** An alert is retried for a limited time. After that, and a little slack, a press that was never confirmed ends. */
    internal const val PRESS_LIMIT_MILLIS = EMERGENCY_RETRY_LIMIT_MILLIS + 5 * 60_000L

    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val revision = MutableStateFlow(0)

    /** Counts how often sharing was turned off, so an answer that is still being saved can never undo one. */
    private val turnedOff = AtomicInteger()

    // The database reports a local write before the server has accepted it, so its events are ignored meanwhile.
    @Volatile
    private var agreeing: String? = null

    /** Tests replace it. */
    @Volatile
    internal var root: () -> DatabaseReference = { LocationDatabase.instance().reference }

    fun state(context: Context, uid: String): StaffLocationState {
        val saved = preferences(context)
        val pressed = saved.getLong("pressed_$uid", 0L)
        return StaffLocationState(
            choice = when {
                saved.getBoolean("removing_$uid", false) -> StaffLocationChoice.REMOVING
                saved.getBoolean("agreed_$uid", false) -> StaffLocationChoice.ON
                saved.getBoolean("known_$uid", false) -> StaffLocationChoice.OFF
                else -> StaffLocationChoice.UNKNOWN
            },
            asked = saved.getBoolean("asked_$uid", false),
            emergency = saved.getBoolean("open_$uid", false) ||
                (pressed > 0L && System.currentTimeMillis() - pressed in -CHECK_MILLIS until PRESS_LIMIT_MILLIS),
            marked = saved.getBoolean("open_$uid", false),
        )
    }

    /** Follows the answer and any open SOS, also when they change on another phone or by an admin. */
    fun follow(context: Context, uid: String): Flow<StaffLocationState> = callbackFlow {
        val application = context.applicationContext
        val listening = mutableListOf<Pair<DatabaseReference, ValueEventListener>>()
        fun listen(path: String, onValue: (DataSnapshot) -> Unit) {
            runCatching {
                val reference = root().child(path).child(uid)
                val listener = object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) = onValue(snapshot)

                    // The account may not be signed in yet. Until then the saved copy counts, and the rules still decide.
                    override fun onCancelled(error: DatabaseError) {
                        launch {
                            delay(LISTEN_AGAIN_MILLIS)
                            listen(path, onValue)
                        }
                    }
                }
                reference.addValueEventListener(listener)
                listening += reference to listener
            }
        }
        launch { revision.collect { trySend(state(application, uid)) } }
        launch {
            while (true) {
                delay(CHECK_MILLIS)
                trySend(state(application, uid))
            }
        }
        listen(CONSENT) { consentSeen(application, uid, agreed = ((it.child("version").value as? Number)?.toInt() ?: 0) >= VERSION) }
        listen(OPEN_EMERGENCIES) { emergencySeen(application, uid, open = it.value == true) }
        awaitClose { listening.forEach { (reference, listener) -> runCatching { reference.removeEventListener(listener) } } }
    }.distinctUntilChanged()

    internal fun consentSeen(context: Context, uid: String, agreed: Boolean) {
        if (agreeing == uid) return
        change(context) {
            putBoolean("known_$uid", true)
            putBoolean("agreed_$uid", agreed)
            if (agreed) putBoolean("asked_$uid", true)
        }
    }

    internal fun emergencySeen(context: Context, uid: String, open: Boolean) = change(context) {
        putBoolean("open_$uid", open)
        // From here on the server says when it is over.
        if (open) remove("pressed_$uid")
    }

    /** The person asked for help. Tracking may start now, although the server accepts nothing before the alert is saved. */
    fun emergencyPressed(context: Context, uid: String) =
        change(context) { putLong("pressed_$uid", System.currentTimeMillis()) }

    /** The alert was given up before it was confirmed, or the account leaves this phone. */
    fun emergencyDiscarded(context: Context, uid: String) = change(context) { remove("pressed_$uid") }

    /** The person does not want to share now. Only the switch in Settings offers it again. */
    fun notNow(context: Context, uid: String) = change(context) { putBoolean("asked_$uid", true) }

    /**
     * Saves the person's consent.
     *
     * @return True only once the server has it. Otherwise nothing is shared and a late arrival is taken back.
     */
    suspend fun agree(context: Context, uid: String): Boolean {
        val application = context.applicationContext
        // Leaving the page must not cut this off half way.
        return scope.async { mutex.withLock { save(application, uid) } }.await()
    }

    private suspend fun save(context: Context, uid: String): Boolean {
        if (signedInUid() != uid) return false
        val before = turnedOff.get()
        agreeing = uid
        try {
            val answer = runCatching {
                withTimeoutOrNull(AGREE_TIMEOUT_MILLIS) {
                    root().child(CONSENT).child(uid)
                        .setValue(mapOf("version" to VERSION, "agreedAt" to ServerValue.TIMESTAMP)).await()
                    true
                } ?: false
            }
            if (answer.getOrDefault(false) && turnedOff.get() == before) {
                change(context) {
                    putBoolean("known_$uid", true)
                    putBoolean("agreed_$uid", true)
                    putBoolean("asked_$uid", true)
                    remove("removing_$uid")
                }
                return true
            }
            // Without a clear refusal the answer may still arrive later, so it is taken back until that is confirmed.
            val refused = answer.exceptionOrNull()?.message?.contains("permission", ignoreCase = true) == true
            if (!refused) markRemoving(context, uid)
        } finally {
            agreeing = null
        }
        if (state(context, uid).choice == StaffLocationChoice.REMOVING) retry(context, uid)
        return false
    }

    /**
     * Stops sharing at once on this phone, and removes the consent and the last point together from the server.
     * During an open SOS the point stays, because the SOS sends it. The server deletes it when the SOS is over.
     */
    fun turnOff(context: Context, uid: String) {
        turnedOff.incrementAndGet()
        markRemoving(context, uid)
        // Sent right away too, because the first retry may have to wait for a slow answer.
        runCatching {
            if (signedInUid() == uid) root().updateChildren(removal(context, uid))
        }
        retry(context, uid)
    }

    private fun markRemoving(context: Context, uid: String) = change(context) {
        putBoolean("removing_$uid", true)
        putBoolean("agreed_$uid", false)
    }

    private fun removal(context: Context, uid: String) = buildMap<String, Any?> {
        put("$CONSENT/$uid", null)
        if (!state(context, uid).emergency) put("$POINTS/$uid", null)
    }

    /** Finishes a removal that this phone could not confirm earlier. */
    fun reconcile(context: Context, uid: String) {
        if (state(context, uid).choice == StaffLocationChoice.REMOVING) retry(context, uid)
    }

    private fun retry(context: Context, uid: String) {
        val application = context.applicationContext
        runCatching { StaffLocationCleanupWorker.enqueue(application, uid) }
        scope.launch { runCatching { run(application, uid) } }
    }

    /** @return True when nothing is left to remove. */
    suspend fun run(context: Context, uid: String): Boolean = mutex.withLock {
        if (state(context, uid).choice != StaffLocationChoice.REMOVING) return@withLock true
        if (signedInUid() != uid) return@withLock false
        val removed = try {
            withTimeoutOrNull(REMOVE_TIMEOUT_MILLIS) {
                root().updateChildren(removal(context, uid)).await()
                true
            } ?: false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (removed) change(context) {
            remove("removing_$uid")
            putBoolean("agreed_$uid", false)
            putBoolean("known_$uid", true)
        }
        removed
    }

    internal fun signedInUid(): String? = runCatching { LiveLocationCleanup.signedInUid() }.getOrNull()

    private fun preferences(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // Saved at once, because the app can be closed at any moment.
    @Synchronized
    private fun change(context: Context, action: SharedPreferences.Editor.() -> Unit) {
        preferences(context).edit(commit = true, action = action)
        revision.update { it + 1 }
    }

    const val CONSENT = "staffLocationConsent"
    const val OPEN_EMERGENCIES = "openEmergencies"
    const val POINTS = "adminLiveLocations"
}

/** Repeats the removal once there is internet, even if the app was closed in between. */
internal class StaffLocationCleanupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString(OWNER_UID)?.takeIf(String::isNotBlank) ?: return Result.success()
        if (StaffLocationSharing.run(applicationContext, uid)) return Result.success()
        // Without this account nothing can be removed. The next sign-in on this phone tries again.
        return if (StaffLocationSharing.signedInUid() == uid) Result.retry() else Result.success()
    }

    companion object {
        private const val OWNER_UID = "owner_uid"

        fun enqueue(context: Context, uid: String) {
            val request = OneTimeWorkRequestBuilder<StaffLocationCleanupWorker>()
                .setInputData(workDataOf(OWNER_UID to uid))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10L, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("staff-location-cleanup-$uid", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
