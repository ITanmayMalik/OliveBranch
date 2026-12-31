// Sends a saved alert to Olive Branch and keeps trying in the background until the server confirms it.
package com.olive.app.data.emergency

import android.content.Context
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.safety.EmergencyPlanCopyWorker
import com.olive.app.data.sync.LockedAccounts
import com.olive.app.ui.covers.CoverSosSignal
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

internal sealed interface EmergencySendResult {
    /** @property response The server's answer, or null when only the earlier confirmation is known. */
    data class Confirmed(val alert: PendingEmergency, val response: Any?) : EmergencySendResult

    /** Not confirmed yet. It is still allowed to be sent. */
    data class Waiting(val alert: PendingEmergency) : EmergencySendResult

    /** An earlier alert with this id did arrive and was already resolved, so nobody is alerted by it now. */
    data object Closed : EmergencySendResult

    /** It will not be sent by itself: refused, too old, discarded or belonging to another account. */
    data class Stopped(val alert: PendingEmergency?) : EmergencySendResult
}

internal class EmergencyAlertSender(
    private val context: Context,
    private val functions: () -> FirebaseFunctions = { FirebaseFunctions.getInstance("northamerica-northeast1") },
    private val auth: () -> FirebaseAuth = { FirebaseAuth.getInstance() },
    private val appCheck: () -> FirebaseAppCheck = { FirebaseAppCheck.getInstance() },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val store = EmergencyAlertStore(context)

    /** Saves the alert, or returns the one already waiting, before anything uses the network. */
    fun begin(ownerUid: String): PendingEmergency =
        store.begin(ownerUid, now()) { UUID.randomUUID().toString() }

    /**
     * Makes one attempt. The server treats the same id and owner as the same alert, so repeating it is safe.
     *
     * @param saved False when the phone could not store the alert, so [alert] itself is the only record.
     * @param refresh Asks again for a confirmed alert, because its report needs the administrators' keys.
     */
    suspend fun send(alert: PendingEmergency, saved: Boolean = true, refresh: Boolean = true): EmergencySendResult =
        sending.withLock {
            var current = latest(alert, saved) ?: return@withLock missing(alert)
            fun stopped() = !current.confirmed && !current.isWaiting(now())
            if (stopped()) return@withLock EmergencySendResult.Stopped(current)
            if (current.confirmed && !refresh) return@withLock EmergencySendResult.Confirmed(current, null)
            fun turnedAway(): EmergencySendResult {
                if (!current.confirmed) current = change(current, saved) { it.copy(refused = true) }
                return EmergencySendResult.Stopped(current)
            }
            val maybeArrivedBefore = current.maybeArrived
            var called = false
            try {
                withTimeout(ATTEMPT_TIMEOUT_MILLIS) {
                    val user = auth().currentUser
                    // A locked account was signed out by the server and can be restored, so its alert is not given up.
                    if (user == null && LockedAccounts.isLocked(context, alert.ownerUid)) {
                        return@withTimeout EmergencySendResult.Waiting(current)
                    }
                    // Never send one person's alert from another account, and do not claim to keep trying without one.
                    if (user?.uid != alert.ownerUid) return@withTimeout turnedAway()
                    user.getIdToken(false).await()
                    appCheck().getAppCheckToken(false).await()
                    // Signing out, discarding or the time limit may have happened while waiting.
                    current = latest(alert, saved) ?: return@withTimeout missing(alert)
                    if (stopped()) return@withTimeout EmergencySendResult.Stopped(current)
                    if (auth().currentUser?.uid != alert.ownerUid) return@withTimeout turnedAway()
                    if (!current.confirmed) current = change(current, saved) { it.copy(maybeArrived = true) }
                    called = true
                    val response = functions().getHttpsCallable("emergencyStart").call(mapOf("id" to alert.id)).await().data
                    if ((response as? Map<*, *>)?.get("closed") == true) {
                        closed += alert.id
                        if (saved) runCatching { store.remove(alert.id) }
                        return@withTimeout EmergencySendResult.Closed
                    }
                    current = change(current, saved) {
                        it.copy(confirmed = true, refused = false, adminCount = emergencyAdminCount(response) ?: it.adminCount)
                    }
                    // Queued by itself. A problem with it never changes the result of the alert.
                    if ((response as? Map<*, *>)?.get("planCopy") == true) {
                        runCatching { EmergencyPlanCopyWorker.enqueue(context, alert.ownerUid, alert.id) }
                    }
                    EmergencySendResult.Confirmed(current, response)
                }
            } catch (failure: Exception) {
                if (failure is CancellationException && failure !is TimeoutCancellationException) throw failure
                if (current.confirmed) return@withLock EmergencySendResult.Confirmed(current, null)
                val refused = isEmergencyRefusal(failure)
                // Only a request that surely never arrived may be called "not sent".
                val maybeArrived = maybeArrivedBefore || (called && !refused && !neverArrived(failure))
                current = change(current, saved) { it.copy(refused = refused, maybeArrived = maybeArrived) }
                if (current.isWaiting(now())) EmergencySendResult.Waiting(current) else EmergencySendResult.Stopped(current)
            }
        }

    // The background worker may have been the one that learned the alert was resolved.
    private fun missing(alert: PendingEmergency): EmergencySendResult =
        if (alert.id in closed) EmergencySendResult.Closed else EmergencySendResult.Stopped(null)

    // A storage problem must not hold back an alert that is already on its way.
    private fun latest(alert: PendingEmergency, saved: Boolean): PendingEmergency? =
        if (!saved) alert else runCatching { store.get(alert.id) }.getOrElse { alert }

    private fun change(
        current: PendingEmergency, saved: Boolean, edit: (PendingEmergency) -> PendingEmergency,
    ): PendingEmergency = (if (saved) runCatching { store.update(current.id, edit) }.getOrNull() else null) ?: edit(current)

    companion object {
        private const val ATTEMPT_TIMEOUT_MILLIS = 45_000L

        // The open app and the background worker never send at the same time.
        private val sending = Mutex()
        private val closed: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    }
}

/** Reads how many administrators can receive alerts. Null when the server did not say. */
internal fun emergencyAdminCount(response: Any?): Int? =
    ((response as? Map<*, *>)?.get("adminCount") as? Number)?.toInt()?.takeIf { it >= 0 }

/** Only these answers are final. Sign-in, app check, connection and unknown problems can pass. */
internal fun isEmergencyRefusal(error: Throwable): Boolean =
    (error as? FirebaseFunctionsException)?.code in setOf(
        FirebaseFunctionsException.Code.PERMISSION_DENIED, FirebaseFunctionsException.Code.INVALID_ARGUMENT,
    )

/** True when the request cannot have been carried out: there was no connection, or sign-in was turned away. */
private fun neverArrived(error: Throwable): Boolean =
    (error as? FirebaseFunctionsException)?.code == FirebaseFunctionsException.Code.UNAUTHENTICATED ||
        generateSequence(error) { it.cause }.take(8).any {
            it is UnknownHostException || it is ConnectException || it is NoRouteToHostException
        }

/** Retries a saved alert after the app was closed or the phone restarted. It never shows a notification of its own. */
internal class EmergencyAlertWorker @JvmOverloads constructor(
    context: Context, parameters: WorkerParameters, private val sender: EmergencyAlertSender = EmergencyAlertSender(context),
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.success()
        val alert = try {
            EmergencyAlertStore(applicationContext).get(id) ?: return Result.success()
        } catch (_: Exception) {
            return Result.retry()
        }
        val result = sender.send(alert, refresh = false)
        if (result is EmergencySendResult.Confirmed && KEY_FROM_WIDGET in inputData.keyValueMap) {
            CoverSosSignal.sent(applicationContext, inputData.getBoolean(KEY_FROM_WIDGET, false))
        }
        // The person pressed again and joined an alert that administrators had already resolved, so nobody was told.
        // A new alert never counts as pressed again, so this cannot repeat by itself.
        if (result is EmergencySendResult.Closed && alert.requestedAt > alert.firstAttemptAt) raiseAgain(alert.ownerUid)
        return if (result is EmergencySendResult.Waiting) Result.retry() else Result.success()
    }

    private suspend fun raiseAgain(ownerUid: String) {
        val fromWidget = if (KEY_FROM_WIDGET in inputData.keyValueMap) inputData.getBoolean(KEY_FROM_WIDGET, false) else null
        val saved = runCatching {
            // Saved and queued first, so it is still sent if this process ends now.
            enqueue(applicationContext, sender.begin(ownerUid).id, restart = true, fromWidget = fromWidget)
        }.isSuccess
        if (!saved) sender.send(PendingEmergency(UUID.randomUUID().toString(), ownerUid, System.currentTimeMillis()), saved = false)
    }

    companion object {
        internal const val WORK_NAME = "olive_outgoing"
        internal const val KEY_ID = "id"
        internal const val KEY_FROM_WIDGET = "from_widget"
        private const val RETRY_SECONDS = 10L

        /**
         * @param restart Starts at once instead of waiting for the next planned try.
         * @param fromWidget Set for an alert raised from a cover (false) or its widget (true), which is told of success.
         */
        fun enqueue(context: Context, id: String, restart: Boolean, fromWidget: Boolean? = null) {
            val request = OneTimeWorkRequestBuilder<EmergencyAlertWorker>()
                .setInputData(
                    Data.Builder().putString(KEY_ID, id)
                        .apply { fromWidget?.let { putBoolean(KEY_FROM_WIDGET, it) } }
                        .build(),
                )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
                // Older versions would show a foreground service notification for expedited work.
                .apply {
                    if (Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_NAME, if (restart) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request,
            )
        }

        /** Signing out or switching accounts forgets every alert and stops the retries. */
        fun forget(context: Context) {
            runCatching { WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME) }
            runCatching { EmergencyPlanCopyWorker.forget(context) }
            runCatching { EmergencyAlertStore(context).keepOnly(null) }
        }
    }
}
