// Plain rules for the Zen cover: practices, daily reflections, search and streaks.
package com.olive.app.ui.covers.zen

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.olive.app.R
import com.olive.app.ui.shared.BreathPattern
import com.olive.app.ui.shared.BreathingState
import com.olive.app.ui.shared.CalmBreathPattern
import java.time.LocalDate
import kotlinx.coroutines.delay

/** Practice needed before a day counts toward the streak. One short session is enough. */
internal const val ZEN_DAY_SECONDS = 30

/** Breathing patterns offered on the Breathe page. Names are stored, so do not rename them. */
internal enum class ZenPattern(
    @param:StringRes val title: Int,
    @param:StringRes val detail: Int,
    val breath: BreathPattern,
) {
    UNWIND(R.string.zen_pattern_unwind, R.string.zen_pattern_unwind_detail, CalmBreathPattern),
    BOX(R.string.zen_pattern_box, R.string.zen_pattern_box_detail, BreathPattern(4, 4, 4, 4)),
    DEEP(R.string.zen_pattern_deep, R.string.zen_pattern_deep_detail, BreathPattern(4, 7, 8)),
    EVEN(R.string.zen_pattern_even, R.string.zen_pattern_even_detail, BreathPattern(5, 0, 5));

    companion object {
        /** Reads a stored name and falls back to the gentlest pattern. */
        fun fromStored(value: String?) = entries.firstOrNull { it.name == value } ?: UNWIND
    }
}

/** Quiet pictures shown behind the timer. Names are stored, so do not rename them. */
internal enum class ZenScene(@param:StringRes val title: Int) {
    RIPPLES(R.string.zen_scene_ripples),
    DUSK(R.string.zen_scene_dusk),
    LEAVES(R.string.zen_scene_leaves);

    companion object {
        /** Reads a stored name and falls back to the first scene. */
        fun fromStored(value: String?) = entries.firstOrNull { it.name == value } ?: RIPPLES
    }
}

internal val zenRoundChoices = listOf(4, 6, 8, 12)
internal val zenMinuteChoices = listOf(1, 3, 5, 10, 15)

/** Reflections bundled with the app, one for each day in turn. */
internal val zenReflections = listOf(
    R.string.zen_reflection_1, R.string.zen_reflection_2, R.string.zen_reflection_3, R.string.zen_reflection_4,
    R.string.zen_reflection_5, R.string.zen_reflection_6, R.string.zen_reflection_7, R.string.zen_reflection_8,
    R.string.zen_reflection_9, R.string.zen_reflection_10, R.string.zen_reflection_11, R.string.zen_reflection_12,
    R.string.zen_reflection_13, R.string.zen_reflection_14,
)

/** Picks the same reflection all day and moves on by one at midnight. */
internal fun zenReflectionIndex(date: LocalDate, count: Int = zenReflections.size): Int =
    Math.floorMod(date.toEpochDay(), count.toLong()).toInt()

/** Something the practice search can open. */
internal sealed interface ZenPractice {
    /** Stable suffix for the row's test tag. */
    val id: String

    data class Breathe(val pattern: ZenPattern) : ZenPractice {
        override val id = "breathe_${pattern.name.lowercase()}"
    }

    data class Timer(val minutes: Int) : ZenPractice {
        override val id = "timer_$minutes"
    }

    data object Grounding : ZenPractice {
        override val id = "grounding"
    }
}

/** Every practice in the app. */
internal val zenPractices: List<ZenPractice> = buildList {
    ZenPattern.entries.forEach { add(ZenPractice.Breathe(it)) }
    add(ZenPractice.Grounding)
    zenMinuteChoices.forEach { add(ZenPractice.Timer(it)) }
}

/** Short list shown before anything is typed. */
internal val zenSuggestedPractices: List<ZenPractice> = listOf(
    ZenPractice.Breathe(ZenPattern.UNWIND), ZenPractice.Grounding, ZenPractice.Timer(3),
    ZenPractice.Breathe(ZenPattern.EVEN),
)

/**
 * Finds practices whose text contains the search words.
 *
 * @param query Text typed by the person. It is only compared here and never kept.
 * @param text Returns the visible words of a practice.
 */
internal fun filterZenPractices(query: String, text: (ZenPractice) -> String): List<ZenPractice> {
    val words = query.trim()
    return if (words.isEmpty()) zenSuggestedPractices else zenPractices.filter { text(it).contains(words, ignoreCase = true) }
}

/** Practice time on one day. */
internal data class ZenDay(val date: LocalDate, val seconds: Int) {
    val minutes: Int get() = zenMinutes(seconds)
    val practised: Boolean get() = seconds >= ZEN_DAY_SECONDS
}

/** Rounds to whole minutes, and shows at least one once anything was practised. */
internal fun zenMinutes(seconds: Int): Int = if (seconds <= 0) 0 else ((seconds + 30) / 60).coerceAtLeast(1)

/**
 * Counts the days in a row that end today. A day that has only just begun does not break the run.
 *
 * @param today Current date.
 * @param practised Tells whether a date has enough practice.
 */
internal fun zenStreak(today: LocalDate, practised: (LocalDate) -> Boolean): Int {
    var day = if (practised(today)) today else today.minusDays(1)
    var days = 0
    while (days < ZEN_KEEP_DAYS && practised(day)) {
        days++
        day = day.minusDays(1)
    }
    return days
}

/** Counts one quiet timer down. */
@Stable
internal class ZenTimer(val totalSeconds: Int) {
    var state by mutableStateOf(BreathingState.Ready)
        private set
    var remaining by mutableIntStateOf(totalSeconds)
        private set
    val running: Boolean get() = state == BreathingState.Running

    /** Starts, pauses, resumes or restarts, depending on where the timer is. */
    fun toggle() {
        if (state == BreathingState.Complete) remaining = totalSeconds
        state = if (running) BreathingState.Paused else BreathingState.Running
    }

    /** Pauses a running timer and leaves every other state alone. */
    fun pause() {
        if (running) state = BreathingState.Paused
    }

    /** Ends the session and returns to the full time. */
    fun reset() {
        remaining = totalSeconds
        state = BreathingState.Ready
    }

    /** Counts down until the time is up or the timer is paused. */
    suspend fun run(onSecond: () -> Unit) {
        while (running && remaining > 0) {
            delay(1000)
            // A pause can arrive while the app is stopping and no frame is drawn.
            if (!running) return
            remaining--
            onSecond()
        }
        if (running) state = BreathingState.Complete
    }
}

/**
 * Collects practised seconds and saves them in small groups instead of writing once a second.
 *
 * @param save Stores the seconds collected so far.
 */
internal class ZenCredit(private val save: (Int) -> Unit) {
    private var pending = 0

    /** Adds one practised second. */
    fun tick() {
        pending++
        if (pending >= SAVE_EVERY_SECONDS) flush()
    }

    /** Saves anything not stored yet. */
    fun flush() {
        val seconds = pending
        pending = 0
        if (seconds > 0) save(seconds)
    }

    private companion object {
        const val SAVE_EVERY_SECONDS = 15
    }
}
