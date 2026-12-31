// Raises an SOS from a cover or its widget with three quick taps, with a short time to take it back.
package com.olive.app.ui.covers

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.work.WorkManager
import com.olive.app.data.account.AccountRole
import com.olive.app.data.emergency.EmergencyAlertSender
import com.olive.app.data.emergency.EmergencyAlertStore
import com.olive.app.data.emergency.EmergencyAlertWorker
import com.olive.app.data.emergency.PendingEmergency
import com.olive.app.location.AdminLocationService
import com.olive.app.location.StaffLocationSharing
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** True on the third tap within [windowMillis]. */
internal class QuickTaps(private val windowMillis: Long = 2_000L) {
    private val times = ArrayDeque<Long>()

    fun tap(now: Long): Boolean {
        while (times.isNotEmpty() && now - times.first() > windowMillis) times.removeFirst()
        times.addLast(now)
        if (times.size < 3) return false
        times.clear()
        return true
    }
}

/**
 * Uses the saved alert that the olive uses, so pressing again joins the same alarm. It shows nothing on screen:
 * one short vibration means the alert is saved, two mean it was taken back.
 */
internal object CoverSos {
    const val CANCEL_MILLIS = 5_000L

    /** Only used if this process is gone before the time to cancel has passed. */
    private const val BACKUP_MILLIS = CANCEL_MILLIS + 3_000L

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var cancellable: String? = null

    /**
     * @param uid Account signed in on this phone. The sender refuses any other.
     * @param fromWidget True when no screen of the app is open.
     */
    suspend fun raise(context: Context, uid: String, name: String, fromWidget: Boolean) {
        val app = context.applicationContext
        val sender = EmergencyAlertSender(app)
        var joined = false
        var alert: PendingEmergency? = null
        synchronized(lock) {
            // Already on its way: more taps change nothing.
            if (cancellable != null) return
            alert = runCatching {
                joined = EmergencyAlertStore(app).all(uid).any { it.isWaiting(System.currentTimeMillis()) }
                sender.begin(uid)
            }.getOrNull()
            alert?.let {
                // An alert that was already waiting is sent now and cannot be taken back from here.
                if (!joined) cancellable = it.id
                runCatching {
                    EmergencyAlertWorker.enqueue(app, it.id, restart = true, delayMillis = if (joined) 0L else BACKUP_MILLIS)
                }
            }
        }
        val saved = alert
        if (saved == null) {
            // The phone could not store it, so it is tried once, at once.
            vibrate(app, fromWidget)
            runCatching { sender.send(PendingEmergency(UUID.randomUUID().toString(), uid, System.currentTimeMillis()), saved = false) }
            return
        }
        vibrate(app, fromWidget)
        if (!joined) {
            delay(CANCEL_MILLIS)
            synchronized(lock) {
                if (cancellable != saved.id) return
                cancellable = null
                runCatching { EmergencyAlertWorker.enqueue(app, saved.id, restart = true) }
            }
        }
        shareLocation(app, uid, name, fromWidget)
    }

    /** Takes back the alert raised a moment ago. One that may already have arrived stays. */
    fun cancel(context: Context, fromWidget: Boolean) {
        val app = context.applicationContext
        synchronized(lock) {
            val id = cancellable ?: return
            val store = EmergencyAlertStore(app)
            val alert = runCatching { store.get(id) }.getOrNull() ?: return
            if (alert.confirmed || alert.maybeArrived) return
            cancellable = null
            runCatching { WorkManager.getInstance(app).cancelUniqueWork(EmergencyAlertWorker.WORK_NAME) }
            runCatching { store.remove(id) }
        }
        vibrate(app, fromWidget, cancelled = true)
    }

    private fun shareLocation(context: Context, uid: String, name: String, fromWidget: Boolean) {
        runCatching {
            // Without "allow all the time" Android does not let a widget start location updates.
            if (fromWidget && !AdminLocationService.canStart(context)) StaffLocationSharing.emergencyPressed(context, uid)
            else AdminLocationService.start(context, uid, name, emergency = true)
        }
    }

    private fun vibrate(context: Context, fromWidget: Boolean, cancelled: Boolean = false) {
        // Android ignores a touch vibration from an app that is not on screen.
        val usage = if (fromWidget) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
        runCatching { performEmergencyVibration(context, usage, if (cancelled) longArrayOf(0, 60, 90, 60) else null) }
    }
}

/**
 * The hidden gesture of every cover: three quick taps on its title, and a hold within a few seconds takes it back.
 * It adds nothing that can be seen or read aloud, and does nothing without a signed-in User account.
 */
@Composable
internal fun Modifier.coverSosTaps(session: SessionViewModel): Modifier {
    val context = LocalContext.current
    val uid = session.coverAccountId?.takeIf { session.accountRole == AccountRole.USER && !session.localMode }
    val account by rememberUpdatedState(uid)
    val taps = remember { QuickTaps() }
    if (uid == null) return this
    return pointerInput(Unit) {
        detectTapGestures(
            onLongPress = { CoverSos.scope.launch { CoverSos.cancel(context, fromWidget = false) } },
            onTap = {
                val owner = account
                if (owner != null && taps.tap(SystemClock.uptimeMillis())) {
                    CoverSos.scope.launch { CoverSos.raise(context, owner, session.coverFullName, fromWidget = false) }
                }
            },
        )
    }
}
