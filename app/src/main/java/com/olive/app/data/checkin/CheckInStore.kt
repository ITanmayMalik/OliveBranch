// Remembers the running timer on this phone for reminders and offline screens. It holds no names, words or places.
package com.olive.app.data.checkin

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * @property sharesLocation True when this timer started the live map, so ending the timer also stops it.
 * @property ending True when the person already said they are OK but the server has not confirmed it.
 */
internal data class SavedCheckIn(
    val id: String,
    val uid: String,
    val dueAt: Long,
    val sharesLocation: Boolean = false,
    val ending: Boolean = false,
)

internal object CheckInStore {
    private const val FILE = "olive_routine"
    private const val KEY_ID = "id"
    private const val KEY_UID = "uid"
    private const val KEY_DUE = "due"
    private const val KEY_SHARES = "shares"
    private const val KEY_ENDING = "ending"
    private const val KEY_ENDED = "ended"
    private const val KEY_SEEN = "seen"
    private const val KEY_SHOWN = "shown"

    private val revisions = MutableStateFlow(0)

    /** Goes up after every change, so an open page can read the store again. */
    val changes: StateFlow<Int> = revisions.asStateFlow()

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // Written at once, because the process may end right after an alarm or a push.
    private fun write(context: Context, change: android.content.SharedPreferences.Editor.() -> Unit) {
        preferences(context).edit().apply(change).commit()
        revisions.value++
    }

    fun saved(context: Context): SavedCheckIn? = preferences(context).let { values ->
        SavedCheckIn(
            values.getString(KEY_ID, null) ?: return null, values.getString(KEY_UID, null) ?: return null,
            values.getLong(KEY_DUE, 0L), values.getBoolean(KEY_SHARES, false), values.getBoolean(KEY_ENDING, false),
        )
    }

    fun save(context: Context, value: SavedCheckIn) = write(context) {
        putString(KEY_ID, value.id).putString(KEY_UID, value.uid).putLong(KEY_DUE, value.dueAt)
        putBoolean(KEY_SHARES, value.sharesLocation).putBoolean(KEY_ENDING, value.ending)
    }

    /** Forgets the timer. Its id is kept so a late reminder for it stays silent. */
    fun clear(context: Context, endedId: String?) = write(context) {
        remove(KEY_ID).remove(KEY_UID).remove(KEY_DUE).remove(KEY_SHARES).remove(KEY_ENDING).remove(KEY_SHOWN)
        if (endedId != null) putString(KEY_ENDED, endedId)
    }

    fun hasEnded(context: Context, id: String) = preferences(context).getString(KEY_ENDED, null) == id

    /** True after the person closed the page that says the alert was sent. */
    fun hasSeen(context: Context, id: String) = preferences(context).getString(KEY_SEEN, null) == id

    fun markSeen(context: Context, id: String) = write(context) { putString(KEY_SEEN, id) }

    /** The phone's own alarm and the server both remind. Returns false when the other one just did. */
    fun claimReminder(context: Context, now: Long): Boolean {
        val last = preferences(context).getLong(KEY_SHOWN, 0L)
        if (now - last in 0 until SAME_REMINDER) return false
        write(context) { putLong(KEY_SHOWN, now) }
        return true
    }

    private const val SAME_REMINDER = 3 * 60_000L
}
