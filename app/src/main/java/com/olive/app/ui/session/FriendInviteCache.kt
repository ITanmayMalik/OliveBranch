// Keeps the open account's friend invite ready so the invite sheet does not wait for the network.
package com.olive.app.ui.session

import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.FriendInvite
import com.olive.app.data.messaging.FriendInviteRepository
import com.olive.app.data.messaging.activeFriendInvite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/**
 * Holds one invite in memory for one account. Nothing is saved on the phone, and [clear] drops it on
 * Quick Exit, lock, and account changes. Used from the main thread only.
 *
 * @param scope Scope of the running session.
 * @param find Reads an existing invite without creating one.
 * @param create Creates an invite, or replaces it when refresh is true.
 * @param watch Reports when a code was claimed or replaced.
 * @param now The current time in milliseconds.
 */
internal class FriendInviteCache(
    private val scope: () -> CoroutineScope,
    private val find: suspend (uid: String) -> FriendInvite? = { uid -> activeFriendInvite(uid) },
    private val create: suspend (uid: String, refresh: Boolean) -> FriendInvite = { uid, refresh ->
        FriendInviteRepository(uid).create(refresh)
    },
    private val watch: (uid: String, code: String, onUnavailable: () -> Unit) -> ChatSubscription =
        { uid, code, onUnavailable -> FriendInviteRepository(uid).observeUnavailable(code, onUnavailable) },
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var owner: String? = null
    private var invite: FriendInvite? = null
    private var watcher: ChatSubscription? = null
    private var work: Deferred<Result<FriendInvite?>>? = null
    private var generation = 0L

    /** The invite that can be shown right away, or null when there is none for this account. */
    fun cached(uid: String): FriendInvite? = invite?.takeIf { owner == uid && it.expiresAt > now() }

    /** Looks for an existing invite when Messages opens. It never creates one. */
    fun lookUp(uid: String) {
        if (uid.isBlank()) return
        if (owner != uid) clear()
        if (cached(uid) != null || work?.isActive == true) return
        start(uid) { find(uid) }
    }

    /** Gets an invite ready while the person is still on the Add page. Problems are shown only if they open it. */
    fun prepare(uid: String) {
        if (uid.isBlank()) return
        scope().launch {
            try {
                get(uid)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The invite page tries again and shows the problem there.
            }
        }
    }

    /**
     * Returns the active invite, waiting for a request that is already running instead of sending another.
     *
     * @param uid The account that owns the invite.
     * @param refresh Whether to replace the current code.
     */
    suspend fun get(uid: String, refresh: Boolean = false): FriendInvite {
        // The old code is dropped first, so a failed refresh never leaves a cancelled code on screen.
        if (refresh || owner != uid) clear()
        val opened = generation
        while (!refresh) {
            cached(uid)?.let { return it }
            val running = work?.takeIf { it.isActive } ?: break
            running.join()
            check(opened == generation) { "Messages was closed." }
        }
        return checkNotNull(start(uid) { create(uid, refresh) }.await().getOrThrow())
    }

    /** Forgets the invite and ignores requests that are still running. */
    fun clear() {
        generation++
        work?.cancel()
        work = null
        owner = null
        forget()
    }

    private fun forget() {
        invite = null
        watcher?.close()
        watcher = null
    }

    /** Runs one request and keeps its invite unless the session was cleared meanwhile. */
    private fun start(uid: String, request: suspend () -> FriendInvite?): Deferred<Result<FriendInvite?>> {
        owner = uid
        val opened = generation
        return scope().async {
            val result: Result<FriendInvite?> = try {
                Result.success(request())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
            if (opened == generation) result.getOrNull()?.let { keep(uid, it) }
            result
        }.also { work = it }
    }

    private fun keep(uid: String, value: FriendInvite) {
        forget()
        invite = value
        watcher = runCatching {
            watch(uid, value.code) { if (invite?.code == value.code) forget() }
        }.getOrNull()
    }
}

/** Whether the server stopped this account because of too many wrong invite codes. */
internal fun inviteLimitReached(error: Throwable): Boolean =
    error is FirebaseFunctionsException && error.code == FirebaseFunctionsException.Code.RESOURCE_EXHAUSTED
