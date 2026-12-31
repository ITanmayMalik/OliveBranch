// Raises an SOS from a cover or its widget with three quick taps, sent at once.
package com.olive.app.ui.covers

import android.content.Context
import android.media.AudioAttributes
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountRole
import com.olive.app.data.emergency.EmergencyAlertSender
import com.olive.app.data.emergency.EmergencyAlertStore
import com.olive.app.data.emergency.EmergencyAlertWorker
import com.olive.app.data.emergency.EmergencySendResult
import com.olive.app.data.emergency.PendingEmergency
import com.olive.app.location.AdminLocationService
import com.olive.app.location.StaffLocationSharing
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
 * Sends at once, using the saved alert that the olive uses, so pressing again joins the same alarm. It shows no words:
 * one short vibration means the alert is saved, and [CoverSosSignal] tells when the server has it.
 */
internal object CoverSos {
    /** A second three taps this soon is the same call for help, even if the server already has the first. */
    private const val REPEAT_MILLIS = 10_000L

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var lastId: String? = null
    private var lastAt = 0L

    /**
     * @param uid Account signed in on this phone. The sender refuses any other.
     * @param fromWidget True when no screen of the app is open.
     * @param sender Makes the one attempt when the phone cannot store the alert.
     */
    suspend fun raise(
        context: Context, uid: String, name: String, fromWidget: Boolean,
        sender: EmergencyAlertSender = EmergencyAlertSender(context.applicationContext),
    ) {
        val app = context.applicationContext
        var accepted = false
        val saved = synchronized(lock) {
            runCatching {
                val now = SystemClock.elapsedRealtime()
                val recent = lastId?.takeIf { now - lastAt < REPEAT_MILLIS }
                    ?.let { EmergencyAlertStore(app).get(it) }
                    ?.takeIf { it.ownerUid == uid && !it.refused }
                val alert = recent ?: sender.begin(uid).also {
                    lastId = it.id
                    lastAt = now
                }
                accepted = alert.confirmed
                // The worker outlives this process. A quick repeat must not restart a send already in progress.
                if (!alert.confirmed) runCatching {
                    EmergencyAlertWorker.enqueue(app, alert.id, restart = recent == null, fromWidget = fromWidget)
                }
            }.isSuccess
        }
        shareLocation(app, uid, name, fromWidget)
        if (saved) {
            if (accepted) CoverSosSignal.sent(app, fromWidget) else vibrate(app, fromWidget)
            return
        }
        // The phone could not store it, so it is tried once, at once.
        val once = PendingEmergency(UUID.randomUUID().toString(), uid, System.currentTimeMillis())
        val result = runCatching { sender.send(once, saved = false) }.getOrNull()
        if (result is EmergencySendResult.Confirmed) CoverSosSignal.sent(app, fromWidget)
    }

    private fun shareLocation(context: Context, uid: String, name: String, fromWidget: Boolean) {
        runCatching {
            // Without "allow all the time" Android does not let a widget start location updates.
            if (fromWidget && !AdminLocationService.canStart(context)) StaffLocationSharing.emergencyPressed(context, uid)
            else AdminLocationService.start(context, uid, name, emergency = true)
        }
    }

    private fun vibrate(context: Context, fromWidget: Boolean) {
        // Android ignores a touch vibration from an app that is not on screen.
        val usage = if (fromWidget) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION
        runCatching { performEmergencyVibration(context, usage) }
    }
}

/**
 * The hidden gesture of every cover: three quick taps on its title send an SOS.
 * It adds nothing that can be seen or read aloud, and does nothing without a signed-in User account.
 */
@Composable
internal fun Modifier.coverSosTaps(session: SessionViewModel): Modifier {
    val context = LocalContext.current
    val uid = session.coverAccountId?.takeIf { session.accountRole == AccountRole.USER && !session.localMode }
    val account by rememberUpdatedState(uid)
    val taps = remember { QuickTaps() }
    val shake = remember { Animatable(0f) }
    if (uid == null) return this
    LaunchedEffect(Unit) {
        CoverSosSignal.accepted.collect {
            if (isMotionEnabled(context)) shake.animateTo(0f, keyframes {
                durationMillis = 360
                -5f at 60
                5f at 150
                -3f at 240
            })
        }
    }
    return graphicsLayer { translationX = shake.value.dp.toPx() }.pointerInput(Unit) {
        detectTapGestures(
            onTap = {
                val owner = account
                if (owner != null && taps.tap(SystemClock.uptimeMillis())) {
                    CoverSos.scope.launch { CoverSos.raise(context, owner, session.coverFullName, fromWidget = false) }
                }
            },
        )
    }
}
