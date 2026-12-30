// Reminds the person before the timer ends. Every word shown here belongs to the cover app and says nothing private.
package com.olive.app.data.checkin

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.OliveActivity
import com.olive.app.R
import com.olive.app.data.account.CoverType
import com.olive.app.data.fakecall.FakeCallScheduler
import com.olive.app.location.LiveLocationController
import com.olive.app.notification.CoverNotificationIdentity
import com.olive.app.notification.OliveNotificationManager
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

internal object CheckInReminders {
    internal const val ACTION_REMIND = "com.olive.app.ROUTINE_REMIND"
    internal const val ACTION_DONE = "com.olive.app.ROUTINE_DONE"
    internal const val ACTION_LATER = "com.olive.app.ROUTINE_LATER"
    internal const val EXTRA_ID = "id"
    internal const val EXTRA_DUE = "due"
    internal const val TAG = "routine"
    private const val RESULT_TIMEOUT = 6_000L

    /** Applies the server's answer to this phone: keep reminding, or go quiet for good. */
    fun settle(context: Context, uid: String, result: CheckIn, sharesLocation: Boolean? = null) {
        val saved = CheckInStore.saved(context)?.takeIf { it.id == result.id }
        when (result.state) {
            // An update that was already on its way when the timer ended must not bring it back.
            CheckInState.ACTIVE -> if (!CheckInStore.hasEnded(context, result.id)) {
                val shares = sharesLocation ?: (saved?.sharesLocation == true)
                CheckInStore.save(context, SavedCheckIn(result.id, uid, result.dueAt, shares, saved?.ending == true))
                setAlarm(context)
            }
            CheckInState.OK, CheckInState.CANCELLED -> {
                // Also when the map's time ran out first, because the last place would still be visible.
                if (saved?.sharesLocation == true) runCatching { LiveLocationController.stop(context, uid) }
                forget(context, result.id)
            }
            // The live map stays on, because now the people need it.
            CheckInState.SENT -> forget(context, result.id)
        }
    }

    /** Stops reminding on this phone. It does not end the timer on the server. */
    fun forget(context: Context, id: String? = null) {
        val saved = CheckInStore.saved(context)
        // An answer about an older timer leaves the running one alone.
        if (id != null && saved != null && saved.id != id) return
        alarm(context, PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
        }
        NotificationManagerCompat.from(context).cancel(TAG, 0)
        CheckInStore.clear(context, id)
    }

    /** Sets the next local alarm. It also reminds a phone that is offline and cannot hear the server. */
    fun setAlarm(context: Context, now: Long = System.currentTimeMillis()) {
        val saved = CheckInStore.saved(context) ?: return
        val time = nextCheckInReminder(saved.dueAt, now) ?: return
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = checkNotNull(alarm(context, PendingIntent.FLAG_UPDATE_CURRENT))
        if (FakeCallScheduler.canBeExact(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
                return
            } catch (_: SecurityException) {
                // The permission was taken away a moment ago, so use the approximate alarm.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, intent)
    }

    fun onAlarm(context: Context, now: Long = System.currentTimeMillis()) {
        val saved = CheckInStore.saved(context) ?: return
        setAlarm(context, now)
        if (!saved.ending && now < saved.dueAt) showReminder(context, saved, now)
    }

    /** Handles the server's pushes. Returns false when the push is about something else. */
    fun onPush(context: Context, uid: String, data: Map<String, String>, now: Long = System.currentTimeMillis()): Boolean {
        val type = data["type"].orEmpty()
        if (!type.startsWith("check_in_")) return false
        if (data["recipientId"] != uid) return true
        val id = data["checkInId"].orEmpty()
        when (type) {
            "check_in_alert" -> OliveNotificationManager.showSafeUpdate(
                context, R.string.fb_checkin_alert_notification, "$TAG:${data["conversationId"]}",
            )
            "check_in_reminder" -> remindFromServer(context, uid, id, data["dueAt"]?.toLongOrNull() ?: 0L, now)
            "check_in_sent" -> if (id.isNotBlank()) {
                forget(context, id)
                showResult(context, R.string.fb_checkin_cover_late, brief = false)
            }
            "check_in_nobody" -> if (id.isNotBlank()) {
                settle(context, uid, CheckIn(id, CheckInState.CANCELLED, 0L))
                showResult(context, R.string.fb_checkin_cover_not_saved, brief = false)
            }
        }
        return true
    }

    private fun remindFromServer(context: Context, uid: String, id: String, dueAt: Long, now: Long) {
        if (id.isBlank() || now >= dueAt || CheckInStore.hasEnded(context, id)) return
        val saved = CheckInStore.saved(context)?.takeIf { it.id == id }
        // The person already answered, or already moved the end.
        if (saved?.ending == true || (saved != null && saved.dueAt > dueAt)) return
        val current = saved?.copy(dueAt = dueAt) ?: SavedCheckIn(id, uid, dueAt)
        CheckInStore.save(context, current)
        setAlarm(context, now)
        showReminder(context, current, now)
    }

    private fun showReminder(context: Context, saved: SavedCheckIn, now: Long) {
        if (!CheckInStore.claimReminder(context, now)) return
        post(context, builder(context, reminderText(context))
            .setTimeoutAfter((saved.dueAt - now).coerceAtLeast(1L))
            .addAction(action(context, ACTION_DONE, R.string.fb_checkin_cover_done, saved))
            .addAction(action(context, ACTION_LATER, R.string.fb_checkin_cover_later, saved)))
    }

    /** Tells the person whether their tap counted, still in the cover's words. */
    fun showResult(context: Context, @StringRes text: Int, brief: Boolean) {
        val notification = builder(context, text).setOnlyAlertOnce(brief)
        post(context, if (brief) notification.setTimeoutAfter(RESULT_TIMEOUT) else notification)
    }

    /** What the reminder will say, also shown on the page so the person can recognise it. */
    @StringRes
    fun reminderText(context: Context): Int = when (CoverNotificationIdentity.selectedCover(context)) {
        CoverType.NEWS.name -> R.string.fb_checkin_cover_news
        CoverType.ZEN.name -> R.string.fb_checkin_cover_zen
        CoverType.PUZZLE.name -> R.string.park_checkin_reminder
        CoverType.GAMES.name -> R.string.games_checkin_reminder
        else -> R.string.fb_checkin_cover_fitness
    }

    private fun builder(context: Context, @StringRes text: Int): NotificationCompat.Builder {
        OliveNotificationManager.createNotificationChannels(context)
        // A tap on the text only opens the cover.
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, OliveActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, OliveNotificationManager.CHANNEL_SAFE_UPDATES)
            .setSmallIcon(CoverNotificationIdentity.smallIcon(context))
            .setContentTitle(CoverNotificationIdentity.title(context))
            .setContentText(context.getString(text))
            .setContentIntent(open).setAutoCancel(true)
            // The words are harmless, and a hidden reminder would cause a false alarm.
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
    }

    private fun action(context: Context, name: String, @StringRes label: Int, saved: SavedCheckIn): NotificationCompat.Action {
        val intent = Intent(context, CheckInReceiver::class.java).setAction(name)
            .putExtra(EXTRA_ID, saved.id).putExtra(EXTRA_DUE, saved.dueAt)
        val pending = PendingIntent.getBroadcast(
            context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // From the lock screen the phone must be unlocked first, so nobody else can answer.
        return NotificationCompat.Action.Builder(0, context.getString(label), pending)
            .setAuthenticationRequired(true).build()
    }

    @SuppressLint("MissingPermission") // Checked on the first line.
    private fun post(context: Context, builder: NotificationCompat.Builder) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { NotificationManagerCompat.from(context).notify(TAG, 0, builder.build()) }
    }

    private fun alarm(context: Context, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, CheckInReceiver::class.java).setAction(ACTION_REMIND),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Wakes for the local alarm, for the two buttons on the reminder, and after a restart or update. */
class CheckInReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CheckInReminders.ACTION_REMIND -> CheckInReminders.onAlarm(context)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> CheckInReminders.setAlarm(context)
            CheckInReminders.ACTION_DONE, CheckInReminders.ACTION_LATER -> answer(context, intent)
        }
    }

    private fun answer(context: Context, intent: Intent) {
        val id = intent.getStringExtra(CheckInReminders.EXTRA_ID) ?: return
        val uid = CheckInStore.saved(context)?.takeIf { it.id == id }?.uid ?: return
        val online = context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null
        CheckInReminders.showResult(
            context, if (online) R.string.fb_checkin_cover_saving else R.string.fb_checkin_cover_offline, brief = false,
        )
        if (intent.action == CheckInReminders.ACTION_DONE) CheckInWorker.end(context, uid, id, CheckInState.OK)
        else CheckInWorker.extend(context, uid, id, intent.getLongExtra(CheckInReminders.EXTRA_DUE, 0L))
    }
}

/** Delivers "I'm OK", a cancellation or extra time. It keeps trying by itself until the server has answered. */
internal class CheckInWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val uid = inputData.getString(KEY_UID) ?: return Result.success()
        val id = inputData.getString(KEY_ID) ?: return Result.success()
        // Another account must never answer for this one.
        if (FirebaseAuth.getInstance().currentUser?.uid != uid) return Result.success()
        val outcome = CheckInState.entries.firstOrNull { it.name == inputData.getString(KEY_OUTCOME) }
        return try {
            val gateway = CheckInRepository()
            val result = if (outcome != null) gateway.end(id, outcome)
                else gateway.extend(id, CHECK_IN_EXTRA_MINUTES, inputData.getLong(KEY_DUE, 0L))
            CheckInReminders.settle(applicationContext, uid, result)
            if (result.state == CheckInState.SENT) show(R.string.fb_checkin_cover_late, brief = false)
            else if (result.nobodyLeft && outcome == null) show(R.string.fb_checkin_cover_not_saved, brief = false)
            else show(R.string.fb_checkin_cover_saved, brief = true)
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // A sign-in or app check problem can pass, so it is worth another try.
            val code = (error as? FirebaseFunctionsException)?.code
            if (isCheckInRefusal(error) && code != FirebaseFunctionsException.Code.UNAUTHENTICATED) {
                // The server knows this timer is over, so stop reminding about it.
                if (outcome != null && code == FirebaseFunctionsException.Code.FAILED_PRECONDITION) {
                    CheckInReminders.forget(applicationContext, id)
                }
                show(R.string.fb_checkin_cover_not_saved, brief = false)
                Result.success()
            } else {
                if (runAttemptCount == 0) show(R.string.fb_checkin_cover_offline, brief = false)
                Result.retry()
            }
        }
    }

    /** Cancelling after a start that was never confirmed stays silent, because the page already explained it. */
    private fun show(@StringRes text: Int, brief: Boolean) {
        if (!inputData.getBoolean(KEY_SILENT, false)) CheckInReminders.showResult(applicationContext, text, brief)
    }

    companion object {
        private const val KEY_UID = "uid"
        private const val KEY_ID = "id"
        private const val KEY_OUTCOME = "outcome"
        private const val KEY_DUE = "due"
        private const val KEY_SILENT = "silent"
        private const val RETRY_SECONDS = 10L

        fun end(context: Context, uid: String, id: String, outcome: CheckInState, silent: Boolean = false) {
            CheckInStore.saved(context)?.takeIf { it.id == id }?.let { CheckInStore.save(context, it.copy(ending = true)) }
            enqueue(context, "end:$id", KEY_UID to uid, KEY_ID to id, KEY_OUTCOME to outcome.name, KEY_SILENT to silent)
        }

        fun extend(context: Context, uid: String, id: String, dueAt: Long) =
            enqueue(context, "later:$id", KEY_UID to uid, KEY_ID to id, KEY_DUE to dueAt)

        private fun enqueue(context: Context, name: String, vararg values: Pair<String, Any?>) {
            val request = OneTimeWorkRequestBuilder<CheckInWorker>()
                .setInputData(workDataOf(*values))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, RETRY_SECONDS, TimeUnit.SECONDS)
                // Older versions would show a foreground service notification for expedited work.
                .apply { if (Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("${CheckInReminders.TAG}:$name", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
