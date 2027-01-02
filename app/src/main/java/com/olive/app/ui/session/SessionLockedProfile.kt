// Keeps the private profile details on this phone, because an SOS report is made from the saved copy.
package com.olive.app.ui.session

import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.UserProfile
import com.olive.app.data.account.withPrivateFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Saves a downloaded profile and returns it with the details this phone already knew. */
internal suspend fun keepSyncedProfile(runtime: SessionRuntime, uid: String, cloud: UserProfile): UserProfile =
    withContext(Dispatchers.IO) {
        runtime.store.cacheSyncedProfile(uid, cloud)
            ?: cloud.withPrivateFrom(runCatching { runtime.store.profile(uid) }.getOrNull())
    }

/**
 * Downloads the profile again when its private details could not be opened before. Does nothing when they are
 * already on this phone. A failure is ignored: the next start, account change or key unlock tries again.
 */
internal suspend fun openLockedProfile(runtime: SessionRuntime, uid: String) {
    try {
        val stored = withContext(Dispatchers.IO) { runtime.store.profile(uid) }
        if (!stored.privateLocked || runtime.enrollment?.uid != uid) return
        val cloud = runtime.accounts.profile(AccountIdentity(uid, stored.username)) ?: return
        if (cloud.privateLocked || runtime.enrollment?.uid != uid) return
        val saved = withContext(Dispatchers.IO) { runtime.store.cacheSyncedProfile(uid, cloud) } ?: return
        if (runtime.enrollment?.uid != uid) return
        val state = runtime.state
        state.deliveryAddress = saved.address
        if (state.profile?.privateLocked == true) {
            state.profile = saved.copy(
                coverType = state.coverType, triggerHash = runtime.enrollment?.triggerHash.orEmpty(),
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // Sign in and the SOS never wait for this.
    }
}
