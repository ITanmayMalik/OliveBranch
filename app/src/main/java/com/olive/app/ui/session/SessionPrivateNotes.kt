// Loads and saves private contact notes.
package com.olive.app.ui.session

import com.olive.app.R
import com.olive.app.data.account.FieldChange
import com.olive.app.data.account.PRIVATE_ENTRY_TRASH_RETENTION_MS
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryEdit
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.security.*
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.shared.failureText
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.*

// Owns private note edits, trash and restoration.
internal class SessionNotes(private val runtime: SessionRuntime) {
    /**
     * Removes the last private-note success or error message before a new action begins.
     */
    fun clearPrivateEntryStatus() {
        with(runtime) {
            with(state) {
                if (screen == SessionScreen.Safe && page == SafePage.Notes) message = null
            }
        }
    }

    /**
     * Creates or updates one encrypted private note.
     *
     * @param title Title of the private note.
     * @param body Text of the private note.
     * @param newEntryId Stable identity for a new note across repeated save attempts.
     * @param onSaved Runs once the text is safely stored, so the editor never closes on a failed save.
     */
    fun savePrivateEntry(
        id: String?, kind: PrivateEntryKind, title: String, body: String,
        incidentDate: String, incidentTime: String, incidentLocation: String,
        incidentLatitude: Double?, incidentLongitude: Double?, attachmentIds: List<String>,
        newEntryId: String = UUID.randomUUID().toString(),
        onSaved: () -> Unit = {},
    ): Boolean {
        with(runtime) {
            with(state) {
                if (screen != SessionScreen.Safe || page != SafePage.Notes || busy) return false
                val cleanTitle = title.trim()
                val cleanBody = body.trim()
                val cleanDate = incidentDate.trim()
                val cleanTime = incidentTime.trim()
                val cleanLocation = incidentLocation.trim()
                if (cleanBody.isBlank()) {
                    message =
                        runtime.application.getString(R.string.write_something_before_saving)
                    return false
                }
                if (cleanTitle.length > 120 || cleanBody.length > 10_000) {
                    message =
                        runtime.application.getString(R.string.use_up_to_120_title_characters_and_10_000_detail_characters)
                    return false
                }
                val uid = enrollment?.uid ?: return false
                val existing =
                    id?.let { wanted -> privateEntries.firstOrNull { it.id == wanted && it.deletedAt == null } }
                // An entry removed elsewhere while it was being edited is saved again as a new one, so no text is lost.
                if (existing == null && privateEntries.any { it.id == newEntryId }) {
                    onSaved()
                    return true
                }
                val changes = existing?.let { old ->
                    buildList {
                        /**
                         * Records a profile field only when its value really changed.
                         */
                        fun changed(field: String, before: String, after: String) {
                            if (before != after) add(FieldChange(field, before, after))
                        }
                        changed("Tag", old.kind.name, kind.name)
                        changed("Title", old.title, cleanTitle)
                        changed("Details", old.body, cleanBody)
                        changed("Incident date", old.incidentDate, cleanDate)
                        changed("Approximate time", old.incidentTime, cleanTime)
                        changed("Incident location", old.incidentLocation, cleanLocation)
                        changed("Attachments", old.attachmentIds.joinToString(), attachmentIds.distinct().joinToString())
                    }
                }.orEmpty()
                if (existing != null && changes.isEmpty()) {
                    message = runtime.application.getString(R.string.no_changes_to_save)
                    onSaved()
                    return true
                }
                val now = System.currentTimeMillis()
                val entry = PrivateEntry(
                    id = existing?.id ?: newEntryId,
                    timestamp = existing?.timestamp ?: now,
                    updatedAt = now,
                    kind = kind,
                    title = cleanTitle,
                    body = cleanBody,
                    incidentDate = if (kind == PrivateEntryKind.Incident) cleanDate else "",
                    incidentTime = if (kind == PrivateEntryKind.Incident) cleanTime else "",
                    incidentLocation = if (kind == PrivateEntryKind.Incident) cleanLocation else "",
                    incidentLatitude = if (kind == PrivateEntryKind.Incident) incidentLatitude else null,
                    incidentLongitude = if (kind == PrivateEntryKind.Incident) incidentLongitude else null,
                    attachmentIds = attachmentIds.distinct().take(20),
                    pinned = existing?.pinned ?: false,
                    edits = existing?.edits.orEmpty() + if (existing == null) emptyList() else listOf(
                        PrivateEntryEdit(timestamp = now, changes = changes)
                    )
                )
                operations.runOperation(runtime.application.getString(R.string.unable_to_save_this_private_entry_please_retry), failureFor = { runtime.application.failureText(R.string.unable_to_save_this_private_entry_please_retry, it) }) { token ->
                    withContext(Dispatchers.IO) { store.savePrivateEntry(uid, entry) }
                    // Update the note list only while the same Safe App notes page is open.
                    if (epoch == token && screen == SessionScreen.Safe && page == SafePage.Notes) {
                        onSaved()
                        privateEntries = withContext(Dispatchers.IO) { store.privateEntries(uid) }
                        message =
                            if (localMode) runtime.application.getString(R.string.saved_privately_on_this_device) else runtime.application.getString(
                                R.string.saved_privately_syncing_to_your_account
                            )
                    }
                    history.queueHistorySync()
                    secureSharing.syncEditedSharedEntry(entry)
                }
                return true
            }
        }
    }

    /**
     * Switches private entry PIN on or off.
     */
    fun togglePrivateEntryPin(id: String) {
        with(runtime) {
            with(state) {
                if (screen != SessionScreen.Safe || page != SafePage.Notes || busy) return
                val uid = enrollment?.uid ?: return
                val existing =
                    privateEntries.firstOrNull { it.id == id && it.deletedAt == null } ?: return
                val now = System.currentTimeMillis()
                val pinned = !existing.pinned
                // Pinning changes placement only, so it never creates a content revision in the edit log.
                val entry = existing.copy(updatedAt = now, pinned = pinned)
                operations.runOperation(runtime.application.getString(R.string.ui_unable_to_update_this_private_entry_please_retry), failureFor = { runtime.application.failureText(R.string.ui_unable_to_update_this_private_entry_please_retry, it) }) { token ->
                    withContext(Dispatchers.IO) { store.savePrivateEntry(uid, entry) }
                    if (epoch == token && screen == SessionScreen.Safe && page == SafePage.Notes)
                        privateEntries = withContext(Dispatchers.IO) { store.privateEntries(uid) }
                    history.queueHistorySync()
                }
            }
        }
    }

    /**
     * Removes private entry from the signed in session.
     *
     * @param onTrashed Runs after the entry has been moved to trash.
     */
    fun trashPrivateEntry(id: String, onTrashed: (() -> Unit)? = null) {
        with(runtime) {
            with(state) {
                val existing =
                    privateEntries.firstOrNull { it.id == id && it.deletedAt == null } ?: return
                if (busy) return
                val now = System.currentTimeMillis()
                updatePrivateEntry(
                    existing.copy(updatedAt = now, pinned = false, deletedAt = now),
                    runtime.application.getString(R.string.entry_trash_failed),
                    when {
                        onTrashed != null -> null
                        PRIVATE_ENTRY_TRASH_RETENTION_MS < 60_000L ->
                            runtime.application.getString(R.string.entry_moved_to_trash_short)
                        else -> runtime.application.getString(R.string.entry_moved_to_trash_days)
                    },
                    onTrashed,
                )
                val uid = enrollment?.uid ?: return
                if (!localMode) secureSharing.revokeTrashedEntry(id, uid)
                scope.launch {
                    delay((PRIVATE_ENTRY_TRASH_RETENTION_MS + 100L).milliseconds)
                    val purged =
                        withContext(Dispatchers.IO) { store.purgeExpiredPrivateEntries(uid) }
                    if (purged && enrollment?.uid == uid) {
                        privateEntries = withContext(Dispatchers.IO) { store.privateEntries(uid) }
                        history.queueHistorySync()
                    }
                }
            }
        }
    }

    /**
     * Restores private entry.
     */
    fun restorePrivateEntry(id: String) {
        with(runtime) {
            with(state) {
                val existing =
                    privateEntries.firstOrNull { it.id == id && it.deletedAt != null } ?: return
                updatePrivateEntry(
                    existing.copy(updatedAt = System.currentTimeMillis(), deletedAt = null),
                    "Unable to restore this entry. Please retry.", "Restored from Trash."
                )
            }
        }
    }

    /**
     * Encrypts and saves an edited private note, then reports success or failure to its screen.
     *
     * @param failure Exception that caused the save to fail.
     * @param onSaved Runs after the requested changes are saved.
     */
    private fun updatePrivateEntry(entry: PrivateEntry, failure: String, success: String?, onSaved: (() -> Unit)? = null) {
        with(runtime) {
            with(state) {
                if (screen != SessionScreen.Safe || page != SafePage.Notes || busy) return
                val uid = enrollment?.uid ?: return
                val previous = privateEntries.firstOrNull { it.id == entry.id } ?: return
                privateEntries = privateEntries.map { if (it.id == entry.id) entry else it }
                operations.runOperation(failure) { token ->
                    try {
                        withContext(Dispatchers.IO) { store.savePrivateEntry(uid, entry) }
                    } catch (failure: Exception) {
                        if (epoch == token && enrollment?.uid == uid) {
                            privateEntries = privateEntries.map { if (it == entry) previous else it }
                        }
                        throw failure
                    }
                    if (epoch == token && screen == SessionScreen.Safe && page == SafePage.Notes) {
                        privateEntries = withContext(Dispatchers.IO) { store.privateEntries(uid) }
                        message = success
                        onSaved?.invoke()
                    }
                    history.queueHistorySync()
                    if (entry.deletedAt == null) secureSharing.syncEditedSharedEntry(entry)
                }
            }
        }
    }
}
