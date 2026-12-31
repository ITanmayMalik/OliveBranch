// Restores this phone's copy of the account recovery key at sign-in, because sign-out removes it.
package com.olive.app.ui.session

import com.olive.app.security.AccountRecoveryKeyDeviceRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Uses the password entered at sign-in, so that notes are saved encrypted and encrypted notes can be
 * read. A failure never stops sign-in: access can still be restored later with the password.
 */
internal suspend fun restoreDeviceRecoveryKey(runtime: SessionRuntime, uid: String, password: String, token: Long) {
    try {
        val saved = withContext(Dispatchers.IO) { runtime.accountKeysets.read(uid) }
        val current = runtime.accountKeysetRepository?.fetch(uid) ?: return
        if (saved != null && saved.deviceRecord.version == AccountRecoveryKeyDeviceRecord.VERSION_APP_MANAGED &&
            saved.envelope.keyId == current.keyId && saved.envelope.epoch == current.epoch
        ) return
        val key = runtime.opaqueRecoveryRepository?.unlock(uid, password) ?: return
        withContext(Dispatchers.IO) { current.unlock(uid, key) }
        runtime.settings.protectDeviceRecoveryKey(uid, key, current, token)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // The encrypted access card shows the state and lets the person try again.
    }
}
