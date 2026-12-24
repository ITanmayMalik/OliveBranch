// Keeps practice time and the last choices for one account on this phone only.
package com.olive.app.ui.covers.zen

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.olive.app.data.network.sha256Hex
import java.time.LocalDate

/** Oldest practice day kept on the phone. */
internal const val ZEN_KEEP_DAYS = 366

/**
 * Stores daily seconds, the last breathing pattern and the last scene. Nothing typed is ever saved.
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
        val oldest = KEY_SECONDS + date.minusDays(ZEN_KEEP_DAYS.toLong())
        val expired = preferences.all.keys.filter { it.startsWith(KEY_SECONDS) && it < oldest }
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

    private companion object {
        const val KEY_SECONDS = "seconds_"
        const val KEY_PATTERN = "pattern"
        const val KEY_SCENE = "scene"
        const val SECONDS_IN_DAY = 86_400
    }
}
