// An account that an admin locked can still be restored, so the phone keeps its data. Signed out, it can only ask the
// server whether the account was erased, and removes the data when it was.
package com.olive.app.data.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctions
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

internal enum class AccountLockState { LOCKED, ERASED, DISABLED, ACTIVE }

internal object LockedAccounts {
    private const val PREFERENCES = "olive-locked-accounts"

    /** Null when the server could not be asked. Then nothing may be removed. */
    suspend fun state(uid: String): AccountLockState? = try {
        withTimeout(20_000L) {
            val data = FirebaseFunctions.getInstance("northamerica-northeast1")
                .getHttpsCallable("accountLockState").call(mapOf("uid" to uid)).await().data
            when ((data as? Map<*, *>)?.get("state")) {
                "locked" -> AccountLockState.LOCKED
                "erased" -> AccountLockState.ERASED
                "disabled" -> AccountLockState.DISABLED
                "active" -> AccountLockState.ACTIVE
                else -> null
            }
        }
    } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    fun isLocked(context: Context, uid: String): Boolean = runCatching {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(uid, false)
    }.getOrDefault(false)

    /** Keeps asking once a day until the account is erased or restored. */
    fun remember(context: Context, uid: String) {
        runCatching {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putBoolean(uid, true).apply()
            val request = PeriodicWorkRequestBuilder<LockedAccountWorker>(24, TimeUnit.HOURS)
                .setInputData(workDataOf(LockedAccountWorker.KEY_UID to uid))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniquePeriodicWork(workName(uid), ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }

    fun forget(context: Context, uid: String) {
        runCatching {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().remove(uid).apply()
            WorkManager.getInstance(context.applicationContext).cancelUniqueWork(workName(uid))
        }
    }

    private fun workName(uid: String) = "olive-locked-account-$uid"
}

internal class LockedAccountWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString(KEY_UID)?.takeIf(String::isNotBlank) ?: return Result.success()
        when (LockedAccounts.state(uid)) {
            AccountLockState.ERASED, AccountLockState.DISABLED -> {
                // Waiting alerts are stored for one account only, so another signed-in account keeps its own.
                val signedIn = FirebaseAuth.getInstance().currentUser?.uid
                removeAccountData(
                    applicationContext, uid, SyncCheckpointStore(applicationContext),
                    forgetAlerts = signedIn == null || signedIn == uid,
                )
                LockedAccounts.forget(applicationContext, uid)
            }
            AccountLockState.ACTIVE -> LockedAccounts.forget(applicationContext, uid)
            AccountLockState.LOCKED, null -> Unit
        }
        return Result.success()
    }

    companion object {
        const val KEY_UID = "uid"
    }
}
