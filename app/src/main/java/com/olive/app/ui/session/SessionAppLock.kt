// Locks the app for accounts without a cover: Safe Contacts, Staff and Admins.
package com.olive.app.ui.session

import android.os.SystemClock
import android.text.format.DateUtils
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.errors.errorWithReason
import com.olive.app.security.DeviceEnrollment
import com.olive.app.security.DeviceLockKey
import com.olive.app.security.EncryptedVault
import com.olive.app.security.InputPolicy
import com.olive.app.security.PinResult
import com.olive.app.security.hasAppLock
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

/** How long the app may stay in the background before it locks. */
internal const val APP_LOCK_AFTER_MS = 60_000L

/** The longest time a camera, file picker or permission page opened by the app may delay the lock. */
internal const val APP_LOCK_AFTER_HANDOFF_MS = 5 * 60_000L

private const val CHECK_TIMEOUT_MS = 25_000L
private const val PHONE_LOCK_TIMEOUT_MS = 120_000L

/** What the lock page asks for. */
internal enum class AppLockStage(@param:StringRes val title: Int) {
    /** Open the lock that is already set up. */
    Unlock(R.string.app_lock_title),

    /** No lock exists yet, so the person must first prove that the account is theirs. */
    Confirm(R.string.app_lock_confirm_title),

    /** The person has just proved it and now chooses the lock. */
    Setup(R.string.app_lock_setup_title),
}

/**
 * Owns the app lock. Users never reach it, because their cover and private entry protect them instead.
 *
 * It keeps its own progress and message, so work that was running when the app locked can neither block the
 * lock page nor write private text on it.
 */
internal class SessionAppLock(
    private val runtime: SessionRuntime,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val keys = DeviceLockKey(if (runtime.localMode) "demo" else "firebase")
    private var job: Job? = null
    private var awayTimer: Job? = null
    private var lockAt: Long? = null

    /** The account that was proved a moment ago, by its password or by its current lock. */
    private var confirmedUid by mutableStateOf<String?>(null)

    /** True when an unlocked person asked to replace the lock. */
    var changing by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var signingOut by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var errorVersion by mutableIntStateOf(0)
        private set

    val stage: AppLockStage
        get() {
            val device = runtime.enrollment
            return when {
                device != null && confirmedUid == device.uid -> AppLockStage.Setup
                device?.hasAppLock() == true -> AppLockStage.Unlock
                else -> AppLockStage.Confirm
            }
        }

    /** Whether this account opens behind the app lock. */
    private fun applies() = runtime.enrollment != null && runtime.state.accountRole != AccountRole.USER

    private fun open() = runtime.state.screen == SessionScreen.Locked && applies()

    /** Lets a person who has just signed in with their password choose a lock without being asked again. */
    fun allowSetup(uid: String) {
        confirmedUid = uid
    }

    /** Replaces the page with the lock. Calls, message listeners and unsent text are left as they are. */
    fun lock() = with(runtime) {
        if (!applies()) return@with
        confirmedUid = null
        changing = false
        if (state.screen !in setOf(SessionScreen.Safe, SessionScreen.Portal)) return@with
        clearMessage()
        pinAuthorizedUid = null
        pinAuthorizedEpoch = -1L
        state.screen = SessionScreen.Locked
        EncryptedVault.purgeAll()
    }

    /**
     * Starts counting when the app is no longer on screen.
     *
     * @param systemHandoff Whether the app itself opened a camera, file picker or permission page.
     */
    fun left(systemHandoff: Boolean) {
        if (!applies()) return
        val wait = if (systemHandoff) APP_LOCK_AFTER_HANDOFF_MS else APP_LOCK_AFTER_MS
        lockAt = clock() + wait
        awayTimer?.cancel()
        awayTimer = runtime.scope.launch {
            delay(wait.milliseconds)
            lock()
        }
    }

    /** Android may pause timers in the background, so the time away is checked again before the page is drawn. */
    fun returned() {
        awayTimer?.cancel()
        awayTimer = null
        val due = lockAt?.let { clock() >= it } == true
        lockAt = null
        if (due) lock()
    }

    /** Shows why something entered on the lock page was not accepted. */
    fun fail(text: String) {
        message = text
        errorVersion++
    }

    fun clearMessage() {
        message = null
    }

    /** Asks for the current lock and then offers a new one. */
    fun startChange() {
        if (runtime.state.screen !in setOf(SessionScreen.Safe, SessionScreen.Portal)) return
        lock()
        changing = open()
    }

    /** Keeps the current lock. Before it was opened again, the app stays locked. */
    fun cancelChange() {
        if (!changing || busy) return
        val proved = stage == AppLockStage.Setup
        changing = false
        if (proved) enter()
    }

    /**
     * Checks the app PIN with the same limits as a User's private entry PIN.
     */
    fun submitPin(pin: String) {
        val device = runtime.enrollment ?: return
        if (stage != AppLockStage.Unlock || !device.hasAppPin) return
        if (!InputPolicy.validPin(pin)) return fail(text(R.string.enter_your_4_6_digit_pin))
        run(R.string.unable_to_check_the_pin_or_record_this_attempt_access_remains_locked) {
            val result = withContext(Dispatchers.IO) { runtime.store.verify(device.uid, pin) }
            if (!stillFor(device)) return@run
            when (result) {
                PinResult.Accepted -> {
                    runtime.enrollment = device.copy(pinLength = pin.length)
                    unlocked(device.uid)
                }
                is PinResult.Rejected -> if (result.failures >= 5) {
                    val seconds = (withContext(Dispatchers.IO) { runtime.store.pinWait(device.uid) } + 999) / 1_000
                    fail(runtime.application.getString(R.string.app_lock_wait, DateUtils.formatElapsedTime(seconds)))
                } else fail(
                    runtime.application.resources.getQuantityString(
                        R.plurals.ui_incorrect_pin_value_attempts_remaining, 5 - result.failures, 5 - result.failures,
                    )
                )
            }
        }
    }

    /**
     * Checks the account password before this phone may have a new lock. It needs a connection, so without one the
     * app simply stays locked.
     */
    fun confirmPassword(password: String) {
        val device = runtime.enrollment ?: return
        if (stage != AppLockStage.Confirm) return
        if (password.isEmpty()) return fail(text(R.string.err_password_missing))
        run(R.string.app_lock_password_failed) {
            try {
                val recovery = runtime.opaqueRecoveryRepository
                if (recovery != null) recovery.verifyAccountPassword(device.uid, password)
                else check(
                    runtime.accounts.authenticate(runtime.state.coverUsername, password, device.role).uid == device.uid,
                )
            } catch (_: FirebaseAuthInvalidCredentialsException) {
                return@run fail(text(R.string.fb_errchat_wrong_password))
            }
            if (stillFor(device)) confirmedUid = device.uid
        }
    }

    /** Saves a new PIN and opens the app. */
    fun savePin(pin: String, confirmation: String) {
        val device = runtime.enrollment ?: return
        if (stage != AppLockStage.Setup) return
        if (!InputPolicy.validPin(pin) || pin != confirmation)
            return fail(text(R.string.enter_the_same_4_6_digit_pin_in_both_fields))
        run(R.string.err_pin_save) { save(device, pin, null) }
    }

    /**
     * Opens the phone's own lock. It opens an app lock that uses it, or sets one up. Setting it up also proves that
     * the person can unlock this phone, so no password is needed first.
     */
    fun usePhoneLock() {
        val device = runtime.enrollment ?: return
        val enroll = stage != AppLockStage.Unlock
        if (!enroll && device.hasAppPin) return
        if (!runtime.phoneSecure()) return fail(text(R.string.app_lock_phone_missing))
        run(R.string.app_lock_phone_failed, PHONE_LOCK_TIMEOUT_MS, explain = false) {
            val challenge = withContext(Dispatchers.IO) {
                keys.prepare(device.uid, if (enroll) null else runtime.store.deviceLockGrant(device.uid))
            }
            val request = DeviceLockRequest(challenge, subtitleRes = R.string.app_lock_phone_prompt)
            try {
                if (!stillFor(device)) return@run
                runtime.state.deviceLockRequest = request
                val cipher = request.result.await() ?: return@run fail(text(R.string.entry_auth_cancelled))
                val grant = withContext(Dispatchers.IO) { challenge.finish(cipher) }
                if (!stillFor(device)) return@run
                if (enroll) {
                    save(device, null, checkNotNull(grant)) { challenge.markEnrolled() }
                } else unlocked(device.uid)
            } finally {
                if (runtime.state.deviceLockRequest === request) runtime.state.deviceLockRequest = null
                challenge.close()
            }
        }
    }

    /** Stops anything being entered while the account signs out. */
    fun beginSignOut() {
        signingOut = true
        job?.cancel()
        clearMessage()
    }

    /** Forgets everything about the last account. */
    fun reset() {
        signingOut = false
        changing = false
        confirmedUid = null
        lockAt = null
        awayTimer?.cancel()
        clearMessage()
    }

    /** A saved lock must also reach this session, even if the page closes during the write. */
    private suspend fun save(device: DeviceEnrollment, pin: String?, grant: JSONObject?, onSaved: () -> Unit = {}) {
        withContext(NonCancellable) {
            val saved = withContext(Dispatchers.IO) { runtime.store.saveAppLock(device.uid, pin, grant) }
            onSaved()
            if (runtime.enrollment?.uid == saved.uid) runtime.enrollment = saved
        }
        if (runtime.enrollment?.uid == device.uid && open()) enter()
    }

    private fun unlocked(uid: String) {
        if (changing) confirmedUid = uid else enter()
    }

    /** Opens the page that was there before, or the account's first page. */
    private fun enter() = with(runtime) {
        val device = enrollment ?: return@with
        confirmedUid = null
        changing = false
        clearMessage()
        pinAuthorizedUid = device.uid
        pinAuthorizedEpoch = epoch
        state.screen = if (device.role == AccountRole.SAFE_CONTACT) SessionScreen.Safe else SessionScreen.Portal
        state.activeConversation?.let(conversationActions::markConversationRead)
        if (device.role == AccountRole.ADMIN && !localMode) organization.queueAdminRefresh()
    }

    private fun stillFor(device: DeviceEnrollment) = open() && runtime.enrollment?.uid == device.uid

    private fun text(@StringRes id: Int) = runtime.application.getString(id)

    /** Runs one check at a time. Anything unexpected leaves the app locked with a reason. */
    private fun run(
        @StringRes failure: Int,
        timeoutMillis: Long = CHECK_TIMEOUT_MS,
        explain: Boolean = true,
        work: suspend () -> Unit,
    ) {
        if (busy || signingOut || !open()) return
        busy = true
        clearMessage()
        job = runtime.scope.launch {
            try {
                withTimeout(timeoutMillis.milliseconds) { work() }
            } catch (timeout: TimeoutCancellationException) {
                fail(runtime.application.errorWithReason(failure, timeout))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fail(if (explain) runtime.application.errorWithReason(failure, error) else text(failure))
            } finally {
                busy = false
            }
        }
    }
}
