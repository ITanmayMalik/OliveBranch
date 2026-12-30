// Users and safe contacts: removes, blocks and unblocks people, and remembers what the person must still be told.
package com.olive.app.ui.session

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ConnectionEnd
import com.olive.app.data.messaging.ConnectionGateway
import com.olive.app.data.messaging.ConnectionPerson
import com.olive.app.data.messaging.ConnectionRepository
import com.olive.app.data.messaging.Friend
import com.olive.app.location.EndedConnections
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A removal that the person was asked about, is running, or did not finish. */
internal data class ConnectionRequest(val person: ConnectionPerson, val block: Boolean)

/** A removal that the server confirmed as finished. */
internal data class ConnectionResult(val request: ConnectionRequest, val end: ConnectionEnd)

/** It belongs to the session, because the chat closes by itself while the server is still working. */
internal class SessionConnections(private val runtime: SessionRuntime) {
    var gateway: ConnectionGateway = ConnectionRepository()

    /** Someone from the contact list, before the person chose between removing and blocking. */
    var choosing by mutableStateOf<ConnectionPerson?>(null)
    var asking by mutableStateOf<ConnectionRequest?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    var unfinished by mutableStateOf(false)
        private set
    var result by mutableStateOf<ConnectionResult?>(null)
        private set

    /** Null until the list was loaded once. */
    var blocked by mutableStateOf<List<ConnectionPerson>?>(null)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var unblocking by mutableStateOf<ConnectionPerson?>(null)
    var unblockFailed by mutableStateOf(false)
        private set

    /** Staff and administrators have no personal connections. */
    val available: Boolean
        get() = !runtime.localMode && runtime.state.accountRole in setOf(AccountRole.USER, AccountRole.SAFE_CONTACT)

    /** Private windows may only appear over the open app, never over a cover. */
    val open: Boolean get() = available && runtime.enrollment != null &&
        !runtime.state.privacyBlackout && runtime.state.screen == SessionScreen.Safe

    /** Forgets everything when another account opens on this phone. */
    fun clear() {
        choosing = null
        asking = null
        unfinished = false
        result = null
        blocked = null
        loadFailed = false
        unblocking = null
        unblockFailed = false
    }

    fun ask(person: ConnectionPerson, block: Boolean) {
        if (working) return
        choosing = null
        unfinished = false
        asking = ConnectionRequest(person, block)
    }

    fun dismiss() {
        if (!working) asking = null
    }

    fun closeResult() {
        result = null
    }

    /**
     * Ends the connection. Location stops on this phone first, also when the server cannot be reached.
     *
     * @param onEnded Runs once the server confirmed that everything ended.
     */
    fun confirm(onEnded: (ConnectionRequest) -> Unit = {}) {
        val request = asking ?: return
        val uid = runtime.enrollment?.uid ?: return
        if (working) return
        working = true
        unfinished = false
        // Quick Exit must not cancel this work, so it does not run as a normal screen operation.
        runtime.scope.launch {
            try {
                runCatching { EndedConnections.stopSharing(runtime.application, uid, request.person.uid) }
                val end = gateway.end(request.person.uid, request.block)
                if (runtime.enrollment?.uid == uid) {
                    asking = null
                    result = ConnectionResult(request, end)
                    onEnded(request)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Even a lost answer counts as not finished. A second try is safe.
                unfinished = runtime.enrollment?.uid == uid
            } finally {
                working = false
            }
            if (request.block) refreshBlocked()
        }
    }

    suspend fun refreshBlocked() {
        val uid = runtime.enrollment?.uid ?: return
        if (!available) return
        try {
            val people = gateway.blocked()
            if (runtime.enrollment?.uid != uid) return
            blocked = people
            loadFailed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    fun unblock(person: ConnectionPerson) {
        val uid = runtime.enrollment?.uid ?: return
        if (working) return
        working = true
        unblockFailed = false
        runtime.scope.launch {
            try {
                gateway.unblock(person.uid)
                if (runtime.enrollment?.uid != uid) return@launch
                blocked = blocked?.filter { it.uid != person.uid }
                unblocking = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                unblockFailed = runtime.enrollment?.uid == uid
            } finally {
                working = false
            }
        }
    }

    /** Runs only with a list that the server confirmed. */
    fun friendsChanged(uid: String, friends: List<Friend>) {
        runCatching { EndedConnections.keepOnly(runtime.application, uid, friends.mapTo(mutableSetOf()) { it.uid }) }
    }
}
