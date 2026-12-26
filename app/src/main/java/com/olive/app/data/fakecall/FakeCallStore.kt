// Remembers the one waiting fake call and why the last one did not ring. Backups exclude all app preferences.
package com.olive.app.data.fakecall

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal object FakeCallStore {
    private const val FILE = "olive_line"
    private const val KEY_NUMBER = "number"
    private const val KEY_NAME = "name"
    private const val KEY_AT = "at"
    private const val KEY_FAILURE = "failure"
    private const val KEY_REGISTERED = "registered"
    private const val KEY_ENABLED = "enabled"

    private val revisions = MutableStateFlow(0)

    /** Goes up after every change, so an open page can read the store again. */
    val changes: StateFlow<Int> = revisions.asStateFlow()

    private fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Writes at once, because the process may end right after an alarm. Returns false when storage refused. */
    private fun write(context: Context, change: SharedPreferences.Editor.() -> Unit): Boolean =
        preferences(context).edit().apply(change).commit().also { revisions.value++ }

    fun pending(context: Context): FakeCall? = preferences(context).let { saved ->
        val number = saved.getString(KEY_NUMBER, null) ?: return null
        FakeCall(number, saved.getString(KEY_NAME, null).orEmpty(), saved.getLong(KEY_AT, 0L))
    }

    fun savePending(context: Context, call: FakeCall): Boolean = write(context) {
        putString(KEY_NUMBER, call.number).putString(KEY_NAME, call.name).putLong(KEY_AT, call.ringAt)
        remove(KEY_FAILURE)
    }

    fun clearPending(context: Context): Boolean = write(context) { remove(KEY_NUMBER).remove(KEY_NAME).remove(KEY_AT) }

    fun failure(context: Context): FakeCallFailure? = preferences(context).getString(KEY_FAILURE, null)
        ?.let { name -> FakeCallFailure.entries.firstOrNull { it.name == name } }

    fun saveFailure(context: Context, failure: FakeCallFailure?) {
        write(context) { if (failure == null) remove(KEY_FAILURE) else putString(KEY_FAILURE, failure.name) }
    }

    fun registered(context: Context): Boolean = preferences(context).getBoolean(KEY_REGISTERED, false)

    fun saveRegistered(context: Context) {
        write(context) { putBoolean(KEY_REGISTERED, true) }
    }

    /** Last known answer, used only while a real call stops the app from asking Android. */
    fun lastEnabled(context: Context): Boolean = preferences(context).getBoolean(KEY_ENABLED, false)

    fun saveEnabled(context: Context, enabled: Boolean) {
        if (lastEnabled(context) != enabled) write(context) { putBoolean(KEY_ENABLED, enabled) }
    }
}
