// Counts the wait after too many wrong PINs without using the phone's date and time, which anyone can change.
package com.olive.app.security

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONObject

/** Time that only moves forward while the phone is on, and a number that changes each time the phone starts. */
internal interface PinClock {
    /** Milliseconds since the phone started, including sleep. */
    fun sinceStart(): Long

    /** How many times the phone has started, or -1 when Android does not say. */
    fun startCount(): Int
}

internal class PhonePinClock(private val context: Context? = null) : PinClock {
    override fun sinceStart(): Long = SystemClock.elapsedRealtime()
    override fun startCount(): Int = runCatching {
        Settings.Global.getInt(checkNotNull(context).contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)
}

/**
 * The wait is saved as the time still left at one moment since the phone started. Time spent switched off cannot be
 * measured safely, so after a restart only the time since that restart is taken off. A restart therefore never
 * skips the wait, and adds at most the part that had already passed.
 */
internal object PinLockout {
    private const val FIRST_WAIT_MS = 30_000L
    private const val LONGEST_WAIT_MS = 900_000L
    private const val LEFT = "lockLeft"
    private const val AT = "lockAt"
    private const val START = "lockStart"
    private const val LOCKOUTS = "pinLockouts"

    /** The end of the wait by the phone's date and time, as older versions saved it. */
    private const val OLD_END = "lockedUntil"

    /** Returns the wait that is left, in milliseconds. */
    fun left(entry: JSONObject, clock: PinClock, now: Long): Long {
        if (!entry.has(LEFT)) {
            if (!entry.has(OLD_END)) return 0L
            // An old wait never lasts longer than it was set for, even if the date was moved back since.
            return (entry.optLong(OLD_END) - now).coerceIn(0L, longest(entry))
        }
        val saved = entry.optLong(LEFT, -1L)
        val savedAt = entry.optLong(AT, -1L)
        // Values this app never writes count as a full wait, which [keep] then starts.
        if (saved !in 0L..LONGEST_WAIT_MS || savedAt < 0L) return longest(entry)
        val sinceStart = clock.sinceStart()
        val restarted = entry.optInt(START, -1) != clock.startCount() || sinceStart < savedAt
        val passed = if (restarted) sinceStart else sinceStart - savedAt
        return (saved - passed.coerceAtLeast(0L)).coerceAtLeast(0L)
    }

    /** Saves the wait that is left from this moment on, and drops the old date-based value. */
    fun keep(entry: JSONObject, left: Long, clock: PinClock) {
        entry.put(LEFT, left).put(AT, clock.sinceStart()).put(START, clock.startCount()).remove(OLD_END)
    }

    /** Starts the next wait: 30 seconds, doubling each time up to 15 minutes. */
    fun start(entry: JSONObject, clock: PinClock) {
        val earlier = entry.optInt(LOCKOUTS).coerceIn(0, 5)
        keep(entry, wait(earlier), clock)
        entry.put(LOCKOUTS, (earlier + 1).coerceAtMost(5))
    }

    fun clear(entry: JSONObject) = listOf(LEFT, AT, START, OLD_END, LOCKOUTS).forEach(entry::remove)

    private fun wait(earlier: Int) = (FIRST_WAIT_MS shl earlier).coerceAtMost(LONGEST_WAIT_MS)

    /** The longest the current wait can have been. The count stops at 5, so the last two waits look alike. */
    private fun longest(entry: JSONObject) =
        entry.optInt(LOCKOUTS).coerceIn(0, 5).let { if (it == 5) LONGEST_WAIT_MS else wait((it - 1).coerceAtLeast(0)) }
}
