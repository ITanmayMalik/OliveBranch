// Saved helper chats in an encrypted phone vault, kept apart for each account. Notes never see them.
package com.olive.app.data.helper

import com.olive.app.security.JsonVault
import com.olive.app.security.child
import org.json.JSONObject

/**
 * Each entry is either a chat with its sync marks, or a marker that the chat was deleted and the cloud copy
 * still has to go.
 */
internal class HelperChatVault(private val vault: JsonVault) {
    /** Saved chats, newest first. */
    fun chats(uid: String): List<HelperChatRecord> =
        entries(uid).filterNot { it.second.optBoolean(DELETED) }.map { chatOf(it.second) }
            .sortedByDescending { it.updatedAt }

    /** Saves a chat changed on this phone. A deleted chat stays deleted. */
    fun put(uid: String, record: HelperChatRecord) = change(uid) { rows ->
        val old = rows.optJSONObject(record.id)
        if (old?.optBoolean(DELETED) == true) return@change
        rows.put(record.id, entry(record, dirty = true, cloud = old?.optBoolean(CLOUD) == true,
            stamp = old?.optLong(STAMP) ?: 0L))
        cap(rows)
    }

    fun delete(uid: String, id: String) = change(uid) { rows -> rows.put(id, tombstone()) }

    /** Also asks the next sync to remove chats that only the cloud knows about. */
    fun deleteAll(uid: String) = vault.update { root ->
        val rows = root.child(CHATS).child(uid)
        rows.keys().asSequence().toList().forEach { rows.put(it, tombstone()) }
        root.child(WIPES).put(uid, true)
    }

    fun wipeRequested(uid: String): Boolean = vault.read().optJSONObject(WIPES)?.optBoolean(uid) == true

    fun wiped(uid: String) = vault.update { it.child(WIPES).remove(uid) }

    fun deleted(uid: String): List<String> = entries(uid).filter { it.second.optBoolean(DELETED) }.map { it.first }

    fun forget(uid: String, id: String) = change(uid) { rows -> rows.remove(id) }

    fun unsent(uid: String): List<HelperChatRecord> =
        entries(uid).filter { it.second.optBoolean(DIRTY) }.map { chatOf(it.second) }

    /** Marks an upload as done, unless the chat changed again while it was on its way. */
    fun uploaded(uid: String, record: HelperChatRecord) = change(uid) { rows ->
        val row = rows.optJSONObject(record.id) ?: return@change
        if (row.optBoolean(DELETED)) return@change
        // The server gave this upload a time not known here yet, so the next sync reads it back once.
        row.put(CLOUD, true).put(STAMP, 0L)
        if (chatOf(row).updatedAt == record.updatedAt) row.put(DIRTY, false)
    }

    fun stamp(uid: String, id: String): Long = entries(uid).firstOrNull { it.first == id }?.second?.optLong(STAMP) ?: 0L

    /** Takes a cloud copy unless it was deleted here or this phone has a newer unsent one. */
    fun accept(uid: String, record: HelperChatRecord, stamp: Long) = change(uid) { rows ->
        val old = rows.optJSONObject(record.id)
        if (old?.optBoolean(DELETED) == true) return@change
        if (old != null && old.optBoolean(DIRTY) && chatOf(old).updatedAt >= record.updatedAt) return@change
        rows.put(record.id, entry(record, dirty = false, cloud = true, stamp = stamp))
        cap(rows)
    }

    /** A chat that was in the cloud and is no longer listed was deleted elsewhere, so a change here does not undo it. */
    fun dropMissing(uid: String, listed: Set<String>) = change(uid) { rows ->
        rows.keys().asSequence().toList().forEach { id ->
            val row = rows.getJSONObject(id)
            if (id !in listed && row.optBoolean(CLOUD)) rows.remove(id)
        }
    }

    private fun cap(rows: JSONObject) {
        rows.keys().asSequence().toList().filterNot { rows.getJSONObject(it).optBoolean(DELETED) }
            .sortedByDescending { chatOf(rows.getJSONObject(it)).updatedAt }
            .drop(HELPER_CHAT_LIMIT)
            .forEach { rows.put(it, tombstone()) }
    }

    private fun entry(record: HelperChatRecord, dirty: Boolean, cloud: Boolean, stamp: Long) =
        JSONObject().put(CHAT, record.toJson()).put(DIRTY, dirty).put(CLOUD, cloud).put(STAMP, stamp)

    private fun tombstone() = JSONObject().put(DELETED, true)

    private fun chatOf(row: JSONObject) = HelperChatRecord.fromJson(row.getJSONObject(CHAT))

    private fun entries(uid: String): List<Pair<String, JSONObject>> {
        val rows = vault.read().optJSONObject(CHATS)?.optJSONObject(uid) ?: return emptyList()
        return rows.keys().asSequence().map { it to rows.getJSONObject(it) }.toList()
    }

    private fun change(uid: String, action: (JSONObject) -> Unit) = vault.update { action(it.child(CHATS).child(uid)) }

    private companion object {
        const val CHATS = "helperChats"
        const val WIPES = "helperWipes"
        const val CHAT = "chat"
        const val DIRTY = "dirty"
        const val CLOUD = "cloud"
        const val STAMP = "stamp"
        const val DELETED = "deleted"
    }
}
