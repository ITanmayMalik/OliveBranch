// Sets, cancels and restores the alarm that makes a fake call ring, even when the app is closed.
package com.olive.app.data.fakecall

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.net.toUri

internal object FakeCallScheduler {
    internal const val ACTION_RING = "com.olive.app.LINE_ALARM"

    /** Without this Android may deliver the alarm several minutes late. */
    fun canBeExact(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /** The page where the user allows exact alarms, or null when this Android version needs no permission. */
    fun exactAlarmPage(context: Context): Intent? = if (Build.VERSION.SDK_INT < 31) null
        else Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, "package:${context.packageName}".toUri())

    /**
     * Saves the call and sets its alarm, replacing any earlier one.
     *
     * @return False when the phone could not save the call, in which case nothing will ring.
     */
    fun schedule(context: Context, call: FakeCall): Boolean {
        if (!FakeCallStore.savePending(context, call)) {
            cancel(context)
            return false
        }
        setAlarm(context, call.ringAt)
        return true
    }

    /** Forgets the waiting call and its alarm. */
    fun cancel(context: Context) {
        alarmIntent(context, PendingIntent.FLAG_NO_CREATE)?.let {
            context.getSystemService(AlarmManager::class.java).cancel(it)
            it.cancel()
        }
        FakeCallStore.clearPending(context)
    }

    /** Puts the alarm back after a restart, an update or a permission change. Safe to run at any time. */
    fun restore(context: Context, now: Long = System.currentTimeMillis()) {
        val call = FakeCallStore.pending(context) ?: return
        val waiting = alarmIntent(context, PendingIntent.FLAG_NO_CREATE) != null
        when (fakeCallRecovery(call.ringAt, now, waiting)) {
            FakeCallRecovery.SetAlarmAgain -> setAlarm(context, call.ringAt)
            FakeCallRecovery.KeepWaiting -> Unit
            FakeCallRecovery.Missed -> {
                FakeCallStore.clearPending(context)
                FakeCallStore.saveFailure(context, FakeCallFailure.PhoneWasOff)
            }
        }
    }

    /** Rings the waiting call. It is cleared first, so it can never ring twice. */
    fun ringPending(context: Context) {
        val call = FakeCallStore.pending(context) ?: return
        cancel(context)
        FakeCallStore.saveFailure(context, FakeCallTelecom.ring(context, call.number, call.name))
    }

    /** Uses an ordinary exact alarm, because an alarm clock alarm would show an icon on the lock screen. */
    private fun setAlarm(context: Context, ringAt: Long) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = checkNotNull(alarmIntent(context, PendingIntent.FLAG_UPDATE_CURRENT))
        if (canBeExact(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ringAt, intent)
                return
            } catch (_: SecurityException) {
                // The permission was taken away a moment ago, so use the approximate alarm.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ringAt, intent)
    }

    private fun alarmIntent(context: Context, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, 0, Intent(context, FakeCallAlarmReceiver::class.java).setAction(ACTION_RING),
        flag or PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Wakes for the alarm, and after a restart, an app update or a change to the exact alarm permission. */
class FakeCallAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FakeCallScheduler.ACTION_RING -> FakeCallScheduler.ringPending(context)
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> FakeCallScheduler.restore(context)
        }
    }
}
