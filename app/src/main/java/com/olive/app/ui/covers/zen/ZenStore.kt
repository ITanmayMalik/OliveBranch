// Keeps practice time, moods, journal notes and choices for one account on this phone only.
package com.olive.app.ui.covers.zen

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.olive.app.data.network.sha256Hex
import java.time.LocalDate

/** Oldest practice day kept on the phone. */
internal const val ZEN_KEEP_DAYS = 366

/**
 * Stores daily seconds, one mood a day, journal notes, favourites and the last choices.
 * The only typed text it ever holds is a journal note the person chose to save. Searches are never saved.
 *
 * @param context Context used to open the account's preferences.
 * @param accountId Account that owns the practice, or "guest" before anyone signs in.
 */
internal class ZenStore(context: Context, accountId: String) {
    // The account ID is hashed so the file name does not reveal it.
    internal val preferences: SharedPreferences =
        context.getSharedPreferences("zen_cover_" + sha256Hex(accountId), Context.MODE_PRIVATE)

    var pattern: ZenPattern
        get() = ZenPattern.fromStored(preferences.getString(KEY_PATTERN, null))
        set(value) = preferences.edit { putString(KEY_PATTERN, value.name) }

    var scene: ZenScene
        get() = ZenScene.fromStored(preferences.getString(KEY_SCENE, null))
        set(value) = preferences.edit { putString(KEY_SCENE, value.name) }

    /**
     * Adds practice time to a day and forgets days that are too old to show.
     *
     * @param seconds Practised seconds. Zero and negative values are ignored.
     * @param date Day that receives the time.
     */
    fun addSeconds(seconds: Int, date: LocalDate = LocalDate.now()) {
        if (seconds <= 0) return
        val total = (secondsOn(date) + seconds).coerceAtMost(SECONDS_IN_DAY)
        val expired = expired(KEY_SECONDS, date)
        preferences.edit {
            expired.forEach { remove(it) }
            putInt(KEY_SECONDS + date, total)
        }
    }

    /** Returns the practised seconds saved for one day. */
    fun secondsOn(date: LocalDate): Int = preferences.getInt(KEY_SECONDS + date, 0)

    /** Returns the last [count] days, oldest first, ending with [today]. */
    fun days(today: LocalDate, count: Int = 7): List<ZenDay> = (count - 1 downTo 0).map { back ->
        val date = today.minusDays(back.toLong())
        ZenDay(date, secondsOn(date))
    }

    /** Returns how many days in a row were practised, up to and including [today]. */
    fun streak(today: LocalDate): Int = zenStreak(today) { secondsOn(it) >= ZEN_DAY_SECONDS }

    /** Returns the mood saved for one day, or null. */
    fun moodOn(date: LocalDate): ZenMood? = ZenMood.fromStored(preferences.getString(KEY_MOOD + date, null))

    /** Saves the mood of a day. A later choice on the same day replaces the first. */
    fun setMood(mood: ZenMood, date: LocalDate) {
        val expired = expired(KEY_MOOD, date)
        preferences.edit {
            expired.forEach { remove(it) }
            putString(KEY_MOOD + date, mood.name)
        }
    }

    /** Returns the moods of the last [count] days, oldest first. Days without one are null. */
    fun moods(today: LocalDate, count: Int = 14): List<ZenMood?> =
        (count - 1 downTo 0).map { moodOn(today.minusDays(it.toLong())) }

    /** IDs of the practices marked as favourites. */
    var favourites: Set<String>
        get() = preferences.getStringSet(KEY_FAVOURITES, null).orEmpty().toSet()
        set(value) = preferences.edit {
            if (value.isEmpty()) remove(KEY_FAVOURITES) else putStringSet(KEY_FAVOURITES, value)
        }

    /** Returns every journal note, newest first. */
    fun notes(): List<ZenNote> = preferences.all.mapNotNull { (key, value) ->
        val id = if (key.startsWith(KEY_NOTE)) key.removePrefix(KEY_NOTE).toLongOrNull() else null
        if (id != null && value is String) ZenNote(id, value) else null
    }.sortedByDescending { it.id }

    /** Saves a note. Blank text is ignored. [at] is moved on when another note already uses it. */
    fun addNote(text: String, at: Long = System.currentTimeMillis()) {
        val clean = text.trim().take(ZEN_NOTE_LENGTH)
        if (clean.isEmpty()) return
        var id = at
        while (preferences.contains(KEY_NOTE + id)) id++
        preferences.edit { putString(KEY_NOTE + id, clean) }
    }

    /** Deletes one note for good. */
    fun removeNote(id: Long) = preferences.edit { remove(KEY_NOTE + id) }

    /** Returns the positions of the evening habits ticked on [date]. */
    fun habitsOn(date: LocalDate): Set<Int> =
        preferences.getStringSet(KEY_HABITS + date, null).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    /** Saves the ticked evening habits of [date] and forgets every other day. */
    fun setHabits(ticked: Set<Int>, date: LocalDate) {
        val old = preferences.all.keys.filter { it.startsWith(KEY_HABITS) }
        preferences.edit {
            old.forEach { remove(it) }
            if (ticked.isNotEmpty()) putStringSet(KEY_HABITS + date, ticked.map { it.toString() }.toSet())
        }
    }

    /** Returns the IDs of the practices done on [date]. */
    fun doneOn(date: LocalDate): Set<String> = preferences.getStringSet(KEY_DONE + date, null).orEmpty().toSet()

    /** Marks a practice as done on [date] and forgets every other day. */
    fun markDone(id: String, date: LocalDate = LocalDate.now()) {
        val done = doneOn(date) + id
        val old = preferences.all.keys.filter { it.startsWith(KEY_DONE) }
        preferences.edit {
            old.forEach { remove(it) }
            putStringSet(KEY_DONE + date, done)
        }
    }

    /** Finds dated keys that are too old to show. */
    private fun expired(prefix: String, date: LocalDate): List<String> {
        val oldest = prefix + date.minusDays(ZEN_KEEP_DAYS.toLong())
        return preferences.all.keys.filter { it.startsWith(prefix) && it < oldest }
    }

    private companion object {
        const val KEY_MOOD = "mood_"
        const val KEY_FAVOURITES = "favourites"
        const val KEY_NOTE = "note_"
        const val KEY_HABITS = "habits_"
        const val KEY_DONE = "done_"
        const val KEY_SECONDS = "seconds_"
        const val KEY_PATTERN = "pattern"
        const val KEY_SCENE = "scene"
        const val SECONDS_IN_DAY = 86_400
    }
}
