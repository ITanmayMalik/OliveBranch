// Remembers an alert the person asked for until it is confirmed. It holds no names, words, places or report contents.
package com.olive.app.data.emergency

import android.content.Context
import com.olive.app.security.EncryptedVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** An alert not confirmed within this time is never sent by itself later. The website uses the same limit. */
internal const val EMERGENCY_RETRY_LIMIT_MINUTES = 30
internal const val EMERGENCY_RETRY_LIMIT_MILLIS = EMERGENCY_RETRY_LIMIT_MINUTES * 60_000L

/** The report of a confirmed alert is still added for this long. */
private const val REPORT_LIMIT_MILLIS = 24 * 60 * 60_000L

/** How far the phone's clock may move back before a saved time is no longer trusted. */
private const val CLOCK_TOLERANCE_MILLIS = 60_000L

/**
 * @property requestedAt Time of the latest press. Pressing again is a new request for help, so it restarts the limit.
 * @property maybeArrived True once a request may have reached the server although no answer came back.
 * @property adminCount Enabled administrators the server counted, or null when it did not say.
 * @property refused True when the server will never accept this alert.
 * @property seen True after the person closed its status in the private area.
 */
internal data class PendingEmergency(
    val id: String,
    val ownerUid: String,
    val firstAttemptAt: Long,
    val requestedAt: Long = firstAttemptAt,
    val maybeArrived: Boolean = false,
    val confirmed: Boolean = false,
    val adminCount: Int? = null,
    val refused: Boolean = false,
    val reportQueued: Boolean = false,
    val seen: Boolean = false,
) {
    /** A time in the future means the clock was changed, so the real age is unknown and nothing is sent by itself. */
    fun isExpired(now: Long): Boolean =
        now - requestedAt !in -CLOCK_TOLERANCE_MILLIS until EMERGENCY_RETRY_LIMIT_MILLIS

    /** True while this phone may still send the alert by itself. */
    fun isWaiting(now: Long): Boolean = !confirmed && !refused && !isExpired(now)

    fun needsReport(now: Long): Boolean =
        confirmed && !reportQueued && now - firstAttemptAt < REPORT_LIMIT_MILLIS

    internal fun toJson(): JSONObject = JSONObject().put("id", id).put("owner", ownerUid).put("at", firstAttemptAt)
        .put("asked", requestedAt).put("maybe", maybeArrived).put("confirmed", confirmed).put("admins", adminCount ?: JSONObject.NULL)
        .put("refused", refused).put("report", reportQueued).put("seen", seen)

    companion object {
        internal fun fromJson(value: JSONObject): PendingEmergency? {
            val id = value.optString("id").ifBlank { return null }
            val owner = value.optString("owner").ifBlank { return null }
            return PendingEmergency(
                id, owner, value.optLong("at"), value.optLong("asked"), value.optBoolean("maybe"), value.optBoolean("confirmed"),
                if (value.isNull("admins")) null else value.optInt("admins"),
                value.optBoolean("refused"), value.optBoolean("report"), value.optBoolean("seen"),
            )
        }
    }
}

/** Encrypted on the phone and kept out of backups, so it survives a restart but never leaves the device. */
internal class EmergencyAlertStore(context: Context) {
    private val vault = EncryptedVault(context.applicationContext, "outgoing")

    fun get(id: String): PendingEmergency? =
        vault.read().optJSONObject(ITEMS)?.optJSONObject(id)?.let(PendingEmergency::fromJson)

    /** Newest first. */
    fun all(ownerUid: String): List<PendingEmergency> =
        items(vault.read()).filter { it.ownerUid == ownerUid }.sortedByDescending { it.firstAttemptAt }

    /** True when signing out now would lose an alert that was never confirmed. */
    fun hasUnconfirmed(): Boolean = items(vault.read()).any { !it.confirmed }

    /**
     * Returns the alert that is still waiting, or saves a new one. Pressing again therefore never creates a duplicate.
     *
     * @param now Time of the press.
     */
    fun begin(ownerUid: String, now: Long, newId: () -> String): PendingEmergency {
        lateinit var result: PendingEmergency
        val change = { root: JSONObject ->
            val saved = items(root)
            result = saved.firstOrNull { it.ownerUid == ownerUid && it.isWaiting(now) }?.copy(requestedAt = now)
                ?: PendingEmergency(newId(), ownerUid, now)
            // Another account's alerts and finished ones are dropped. A confirmed one stays until its report is added.
            val kept = saved.filter { it.ownerUid == ownerUid && it.id != result.id && it.needsReport(now) }
            root.put(ITEMS, JSONObject().apply { (kept + result).forEach { put(it.id, it.toJson()) } })
            Unit
        }
        try {
            vault.update(change)
        } catch (_: Exception) {
            // An unreadable file must not stop a new alert.
            vault.clear()
            vault.update(change)
        }
        changed()
        return result
    }

    /** Changes one saved alert. An alert that was discarded or signed out meanwhile is never brought back. */
    fun update(id: String, change: (PendingEmergency) -> PendingEmergency): PendingEmergency? {
        var result: PendingEmergency? = null
        vault.update { root ->
            val saved = root.optJSONObject(ITEMS) ?: return@update
            val current = saved.optJSONObject(id)?.let(PendingEmergency::fromJson) ?: return@update
            result = change(current).also { saved.put(id, it.toJson()) }
        }
        changed()
        return result
    }

    fun remove(id: String) {
        vault.update { it.optJSONObject(ITEMS)?.remove(id) }
        changed()
    }

    /** Removes every alert except those of [ownerUid]. Null removes all of them. */
    fun keepOnly(ownerUid: String?) {
        if (ownerUid != null && items(vault.read()).all { it.ownerUid == ownerUid }) return
        try {
            vault.update { root ->
                val kept = items(root).filter { it.ownerUid == ownerUid }
                root.put(ITEMS, JSONObject().apply { kept.forEach { put(it.id, it.toJson()) } })
            }
        } catch (_: Exception) {
            vault.clear()
        }
        changed()
    }

    private fun items(root: JSONObject): List<PendingEmergency> {
        val saved = root.optJSONObject(ITEMS) ?: return emptyList()
        return saved.keys().asSequence().mapNotNull { saved.optJSONObject(it)?.let(PendingEmergency::fromJson) }.toList()
    }

    companion object {
        private const val ITEMS = "items"
        private val revisions = MutableStateFlow(0)

        /** Goes up after every change, so an open screen can read the store again. */
        val changes: StateFlow<Int> = revisions.asStateFlow()

        private fun changed() { synchronized(revisions) { revisions.value++ } }
    }
}
