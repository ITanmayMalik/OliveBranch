// All account roles: loads the account's devices, asks about new ones and removes a device.
package com.olive.app.ui.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.olive.app.R
import com.olive.app.data.account.AccountDevice
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.DeviceRemovalUnfinishedException
import com.olive.app.data.account.DeviceSignedOutException
import com.olive.app.data.account.ThisDevice
import com.olive.app.data.account.sessionEnded
import com.olive.app.data.errors.errorReasonRes
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class SessionAccountDevices(private val runtime: SessionRuntime) {
    /** Null until the list was loaded once. */
    var devices by mutableStateOf<List<AccountDevice>?>(null)
    var loadFailed by mutableStateOf(false)
        private set
    /** This phone's sign-in ended. The open app asks for the password until it works again. */
    var needsSignIn by mutableStateOf(false)
        private set
    /** Whether the sign-in was lost while this phone itself was removing a device, and how far that got. */
    var lostWhileRemoving by mutableStateOf<Boolean?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var error by mutableStateOf<Int?>(null)
    /** Device the person chose to remove. The dialog explains the limits first. */
    var removing by mutableStateOf<AccountDevice?>(null)
    var removed by mutableStateOf(false)
        private set
    /** This phone signed in again after something done elsewhere ended its session. */
    var signedBackIn by mutableStateOf(false)
        private set
    /** The person accepted the offer to change the password. */
    var changingPassword by mutableStateOf(false)
    private var later by mutableStateOf(emptySet<String>())
    var signInLater by mutableStateOf(false)
        private set

    /** The new device to ask about, if any. "Later" only lasts until the app is opened again. */
    val question: AccountDevice? get() = devices?.firstOrNull { it.warn && it.id !in later }

    /** Private windows may only appear over the open app, never over a cover. */
    val open: Boolean get() = !runtime.localMode && runtime.enrollment != null && !runtime.state.privacyBlackout &&
        runtime.state.walkthroughTourStepId == null &&
        (runtime.state.screen == SessionScreen.Safe || runtime.state.screen == SessionScreen.Portal)

    private val thisId get() = ThisDevice.signInId(runtime.application)

    /** Forgets everything when another account opens on this phone. */
    fun clear() {
        devices = null
        loadFailed = false
        needsSignIn = false
        lostWhileRemoving = null
        error = null
        removing = null
        removed = false
        signedBackIn = false
        changingPassword = false
        later = emptySet()
        signInLater = false
    }

    /**
     * Tells the server which phone this is.
     *
     * @param registerOnly Sent for older servers. The server now warns about every new device regardless.
     */
    suspend fun report(registerOnly: Boolean) {
        val details = withContext(Dispatchers.Default) { ThisDevice.details(runtime.application) }
        runtime.accounts.recordDeviceSignIn(thisId, registerOnly, details)
    }

    /** Runs each time the private area opens. */
    suspend fun opened() {
        later = emptySet()
        signInLater = false
        refresh()
    }

    /** Loads the list again. */
    suspend fun refresh() {
        val uid = runtime.enrollment?.uid ?: return
        if (runtime.localMode || working) return
        if (ThisDevice.reconnectNeeded(runtime.application, uid)) {
            needsSignIn = true
            return
        }
        try {
            var list = runtime.accounts.accountDevices(thisId)
            if (list.none { it.thisDevice }) {
                report(registerOnly = true)
                list = runtime.accounts.accountDevices(thisId)
            }
            if (runtime.enrollment?.uid != uid) return
            devices = list
            loadFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (runtime.enrollment?.uid != uid) return
            if (failure.sessionEnded()) needsSignIn = true else loadFailed = true
        }
    }

    /** Another device changed the account. A closed app asks nothing and shows nothing. */
    fun changedElsewhere() {
        if (open) runtime.scope.launch { refresh() }
    }

    fun askLater(device: AccountDevice) {
        later = later + device.id
    }

    fun signInLater() {
        signInLater = true
    }

    fun closeNotice() {
        removed = false
        signedBackIn = false
    }

    /** The person says that the new device is theirs. */
    fun confirm(device: AccountDevice) = act {
        runtime.accounts.confirmDevice(thisId, device.id)
        devices = devices?.map { if (it.id == device.id) it.copy(warn = false) else it }
    }

    /**
     * Removes a device. The server ends every session, so the repository signs this phone in again at once.
     *
     * @param password Account password typed for this removal. It is never stored.
     */
    fun remove(device: AccountDevice, password: String) = act { uid ->
        val application = runtime.application
        ThisDevice.setReconnectNeeded(application, uid)
        try {
            runtime.accounts.removeDevice(thisId, device.id, password)
        } catch (signedOut: DeviceSignedOutException) {
            lostWhileRemoving = signedOut.removed
            removing = null
            signInLater = false
            needsSignIn = true
            return@act
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // The repository reports every other failure only while this phone is signed in.
            ThisDevice.setReconnectNeeded(application, null)
            if (failure is DeviceRemovalUnfinishedException) resume(uid)
            throw failure
        }
        ThisDevice.setReconnectNeeded(application, null)
        removing = null
        removed = true
        devices = devices?.filter { it.id != device.id }
        resume(uid)
    }

    /**
     * Signs this phone in again after its session ended.
     *
     * @param password Account password. It is never stored.
     */
    fun signInAgain(password: String) = act { uid ->
        runtime.accounts.reconnect(
            thisId, AccountIdentity(uid, runtime.state.coverUsername), password, runtime.state.accountRole,
        )
        ThisDevice.setReconnectNeeded(runtime.application, null)
        removed = lostWhileRemoving == true
        signedBackIn = lostWhileRemoving == null
        needsSignIn = false
        lostWhileRemoving = null
        resume(uid)
    }

    // The old listeners and the published chat key belonged to the ended session.
    private fun resume(uid: String) {
        val identity = AccountIdentity(uid, runtime.state.coverUsername)
        runtime.cloudState.edit { remove("registered_identity") }
        runtime.verifiedMessagingIdentityMarker = null
        // The phone is signed in at this point, so a listener that fails must not look like a failed removal.
        runCatching { runtime.accountSession.watchAccountChanges(identity) }
        runCatching { runtime.messaging.syncLocalNotificationHandler() }
        runtime.scope.launch { runCatching { runtime.messaging.registerMessagingIdentity(identity) } }
    }

    // Quick Exit must not cancel this work, so it does not run as a normal screen operation.
    private fun act(work: suspend (String) -> Unit) {
        val uid = runtime.enrollment?.uid ?: return
        if (working) return
        working = true
        error = null
        runtime.scope.launch {
            try {
                work(uid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = when {
                    failure is DeviceRemovalUnfinishedException -> R.string.devices_unfinished
                    failure is FirebaseAuthInvalidCredentialsException -> R.string.devices_wrong_password
                    failure.sessionEnded() -> { needsSignIn = true; null }
                    else -> errorReasonRes(failure)
                }
            } finally {
                working = false
            }
            refresh()
        }
    }
}
