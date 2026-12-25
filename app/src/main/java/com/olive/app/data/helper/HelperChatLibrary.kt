// Keeps helper chats on the phone and brings the account's cloud copies in step with them.
package com.olive.app.data.helper

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val REMOTE_TIMEOUT_MS = 20_000L

// One thread for every account page, so writes reach the vault in the order they were made.
private val VaultDispatcher = Dispatchers.IO.limitedParallelism(1)
private val SyncLock = Mutex()

/** What the helper page needs from saved chats. */
internal interface HelperChatLibrary {
    /** Chats saved on this phone, newest first. */
    suspend fun load(): List<HelperChatRecord>

    /** Syncs with the account, then returns the saved chats. Offline, it returns what the phone has. */
    suspend fun refresh(): List<HelperChatRecord>

    fun save(record: HelperChatRecord)
    fun delete(id: String)
    fun deleteAll()
}

/** The account copies. Implementations lock a chat before it leaves the phone. */
internal interface HelperChatRemote {
    /** Every chat id the server holds for the account, with the time the server last saw it change. */
    suspend fun list(uid: String): Map<String, Long>
    suspend fun fetch(uid: String, id: String): HelperChatRecord
    suspend fun upload(uid: String, record: HelperChatRecord)
    suspend fun delete(uid: String, id: String)
}

/**
 * @param scope Outlives the helper page, so leaving straight after a change does not lose it.
 * @param remote Null keeps chats on this phone only.
 */
internal class SyncedHelperChats(
    private val uid: String,
    private val vault: HelperChatVault,
    private val remote: HelperChatRemote?,
    private val scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = VaultDispatcher,
) : HelperChatLibrary {
    override suspend fun load(): List<HelperChatRecord> =
        withContext(dispatcher) { runCatching { vault.chats(uid) }.getOrDefault(emptyList()) }

    override suspend fun refresh(): List<HelperChatRecord> {
        // Runs in [scope], so leaving the page cannot stop it between two changes to the account copy.
        scope.launch(dispatcher) { sync() }.join()
        return load()
    }

    /** Sends deletions that could not be sent before. Does nothing, and reads nothing, when none are waiting. */
    fun sendWaitingDeletions() {
        scope.launch(dispatcher) {
            attempt { if (vault.wipeRequested(uid) || vault.deleted(uid).isNotEmpty()) SyncLock.withLock { sendDeletions() } }
        }
    }

    override fun save(record: HelperChatRecord) = write { vault.put(uid, record) }

    override fun delete(id: String) = write { vault.delete(uid, id) }

    override fun deleteAll() = write { vault.deleteAll(uid) }

    private fun write(change: () -> Unit) {
        scope.launch(dispatcher) {
            attempt { change() }
            sync()
        }
    }

    /** Deletions first, then other phones' changes, so an older copy here never replaces a newer or deleted one. */
    private suspend fun sync() = attempt {
        SyncLock.withLock {
            sendDeletions()
            pull()
            sendChanges()
            // Chats over the limit were marked deleted while pulling.
            sendDeletions()
        }
    }

    /** Anything that fails stays marked for the next time. */
    private suspend fun sendDeletions() {
        val cloud = remote
        if (cloud == null) {
            vault.deleted(uid).forEach { vault.forget(uid, it) }
            vault.wiped(uid)
            return
        }
        if (vault.wipeRequested(uid)) {
            timed { cloud.list(uid) }.keys.forEach { timed { cloud.delete(uid, it) } }
            vault.wiped(uid)
        }
        vault.deleted(uid).forEach {
            timed { cloud.delete(uid, it) }
            vault.forget(uid, it)
        }
    }

    private suspend fun sendChanges() {
        val cloud = remote ?: return
        vault.unsent(uid).forEach {
            timed { cloud.upload(uid, it) }
            vault.uploaded(uid, it)
        }
    }

    private suspend fun pull() {
        val cloud = remote ?: return
        val listed = timed { cloud.list(uid) }
        listed.forEach { (id, stamp) ->
            if (stamp != 0L && vault.stamp(uid, id) == stamp) return@forEach
            // One unreadable chat must not stop the others.
            attempt { vault.accept(uid, timed { cloud.fetch(uid, id) }, stamp) }
        }
        vault.dropMissing(uid, listed.keys)
    }

    private suspend fun <T> timed(call: suspend () -> T): T = withTimeout(REMOTE_TIMEOUT_MS) { call() }

    /** Failures are never logged, because messages from storage code could repeat private words. */
    private suspend fun attempt(action: suspend () -> Unit) {
        try {
            action()
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            // Offline. The change is already saved on the phone.
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Kept on the phone and tried again the next time the helper opens.
        }
    }
}
