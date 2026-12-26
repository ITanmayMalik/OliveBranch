// Plain rules for the Zen cover: practices, moods, daily words, search and streaks.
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
import kotlinx.coroutines.delay
import java.time.LocalDate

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
    LEAVES(R.string.zen_scene_leaves),
    RAIN(R.string.zen_scene_rain),
    SUNRISE(R.string.zen_scene_sunrise),
    SHORE(R.string.zen_scene_shore),
    PEAKS(R.string.zen_scene_peaks),
    BAMBOO(R.string.zen_scene_bamboo);

    companion object {
        /** Reads a stored name and falls back to the first scene. */
        fun fromStored(value: String?) = entries.firstOrNull { it.name == value } ?: RIPPLES
    }
}

/** How the day feels, told as weather. Names are stored, so do not rename them. Order runs from low to high. */
internal enum class ZenMood(@param:StringRes val title: Int) {
    STORMY(R.string.zen_mood_stormy),
    LOW(R.string.zen_mood_low),
    OKAY(R.string.zen_mood_okay),
    GOOD(R.string.zen_mood_good),
    BRIGHT(R.string.zen_mood_bright);

    /** A practice that suits the mood. */
    val practice: ZenPractice
        get() = when (this) {
            STORMY -> ZenPractice.Breathe(ZenPattern.BOX)
            LOW -> ZenPractice.Guide(ZenGuideKind.KINDNESS)
            OKAY -> ZenPractice.Guide(ZenGuideKind.BODY)
            GOOD -> ZenPractice.Guide(ZenGuideKind.STRETCH)
            BRIGHT -> ZenPractice.Timer(5)
        }

    companion object {
        /** Reads a stored name, or null when nothing usable was saved. */
        fun fromStored(value: String?) = entries.firstOrNull { it.name == value }
    }
}

/**
 * Guided sessions written as short steps.
 *
 * @property stepSeconds Time before a step moves on by itself, or null when the person decides.
 */
internal enum class ZenGuideKind(
    @param:StringRes val title: Int,
    @param:StringRes val detail: Int,
    val scene: ZenScene,
    val stepSeconds: Int?,
    val steps: List<Int>,
) {
    GROUNDING(
        R.string.zen_grounding, R.string.zen_grounding_detail, ZenScene.LEAVES, null,
        listOf(
            R.string.home_ground_see, R.string.home_ground_touch, R.string.home_ground_hear,
            R.string.home_ground_smell, R.string.home_ground_taste,
        ),
    ),
    BODY(
        R.string.zen_guide_body, R.string.zen_guide_body_detail, ZenScene.RIPPLES, 36,
        listOf(
            R.string.zen_guide_body_1, R.string.zen_guide_body_2, R.string.zen_guide_body_3,
            R.string.zen_guide_body_4, R.string.zen_guide_body_5,
        ),
    ),
    STRETCH(
        R.string.zen_guide_stretch, R.string.zen_guide_stretch_detail, ZenScene.LEAVES, 24,
        listOf(
            R.string.zen_guide_stretch_1, R.string.zen_guide_stretch_2, R.string.zen_guide_stretch_3,
            R.string.zen_guide_stretch_4, R.string.zen_guide_stretch_5,
        ),
    ),
    KINDNESS(
        R.string.zen_guide_kindness, R.string.zen_guide_kindness_detail, ZenScene.DUSK, 45,
        listOf(
            R.string.zen_guide_kindness_1, R.string.zen_guide_kindness_2,
            R.string.zen_guide_kindness_3, R.string.zen_guide_kindness_4,
        ),
    ),
    THOUGHTS(
        R.string.zen_guide_thoughts, R.string.zen_guide_thoughts_detail, ZenScene.RAIN, 30,
        listOf(
            R.string.zen_guide_thoughts_1, R.string.zen_guide_thoughts_2,
            R.string.zen_guide_thoughts_3, R.string.zen_guide_thoughts_4,
        ),
    ),
    SLEEP(
        R.string.zen_guide_sleep, R.string.zen_guide_sleep_detail, ZenScene.DUSK, 60,
        listOf(
            R.string.zen_guide_sleep_1, R.string.zen_guide_sleep_2, R.string.zen_guide_sleep_3,
            R.string.zen_guide_sleep_4, R.string.zen_guide_sleep_5,
        ),
    ),
    FOCUS(
        R.string.zen_guide_focus, R.string.zen_guide_focus_detail, ZenScene.PEAKS, 45,
        listOf(
            R.string.zen_guide_focus_1, R.string.zen_guide_focus_2, R.string.zen_guide_focus_3,
            R.string.zen_guide_focus_4,
        ),
    ),
    SETTLE(
        R.string.zen_guide_settle, R.string.zen_guide_settle_detail, ZenScene.SHORE, 36,
        listOf(
            R.string.zen_guide_settle_1, R.string.zen_guide_settle_2, R.string.zen_guide_settle_3,
            R.string.zen_guide_settle_4, R.string.zen_guide_settle_5,
        ),
    ),
    MORNING(
        R.string.zen_guide_morning, R.string.zen_guide_morning_detail, ZenScene.SUNRISE, 30,
        listOf(
            R.string.zen_guide_morning_1, R.string.zen_guide_morning_2, R.string.zen_guide_morning_3,
            R.string.zen_guide_morning_4,
        ),
    ),
    WALK(
        R.string.zen_guide_walk, R.string.zen_guide_walk_detail, ZenScene.BAMBOO, 60,
        listOf(
            R.string.zen_guide_walk_1, R.string.zen_guide_walk_2, R.string.zen_guide_walk_3,
            R.string.zen_guide_walk_4, R.string.zen_guide_walk_5,
        ),
    );

    /** Whole minutes the session takes, or null when it has no set length. */
    val minutes: Int? get() = stepSeconds?.let { zenMinutes(it * steps.size) }
}

/** Sessions shown as posters on the home page. */
internal val zenPosters =
    listOf(ZenGuideKind.BODY, ZenGuideKind.STRETCH, ZenGuideKind.KINDNESS, ZenGuideKind.THOUGHTS)

/** Sessions that take turns as the session of the day. */
internal val zenDailySessions = listOf(
    ZenGuideKind.BODY, ZenGuideKind.FOCUS, ZenGuideKind.SETTLE, ZenGuideKind.KINDNESS,
    ZenGuideKind.WALK, ZenGuideKind.THOUGHTS, ZenGuideKind.STRETCH,
)

/** Picks one session for the whole day. */
internal fun zenDailySession(date: LocalDate): ZenGuideKind =
    zenDailySessions[zenReflectionIndex(date, zenDailySessions.size)]

/** Small evening habits on the sleep page. */
internal val zenEveningHabits = listOf(
    R.string.zen_habit_lights, R.string.zen_habit_list, R.string.zen_habit_wash, R.string.zen_habit_phone,
)

/** Questions that open the journal, one for each day in turn. */
internal val zenPrompts = listOf(
    R.string.zen_prompt_1, R.string.zen_prompt_2, R.string.zen_prompt_3,
    R.string.zen_prompt_4, R.string.zen_prompt_5, R.string.zen_prompt_6,
)

/** Longest journal note that can be saved. */
internal const val ZEN_NOTE_LENGTH = 400

/** One saved journal note. [id] is the time it was written, in milliseconds. */
internal data class ZenNote(val id: Long, val text: String)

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

    data class Guide(val kind: ZenGuideKind) : ZenPractice {
        override val id = "guide_${kind.name.lowercase()}"
    }

    data object Grounding : ZenPractice {
        override val id = "grounding"
    }

    /** The evening page. */
    data object WindDown : ZenPractice {
        override val id = "wind_down"
    }
}

/** Every practice in the app. */
internal val zenPractices: List<ZenPractice> = buildList {
    ZenPattern.entries.forEach { add(ZenPractice.Breathe(it)) }
    add(ZenPractice.Grounding)
    ZenGuideKind.entries.filter { it != ZenGuideKind.GROUNDING }.forEach { add(ZenPractice.Guide(it)) }
    add(ZenPractice.WindDown)
    zenMinuteChoices.forEach { add(ZenPractice.Timer(it)) }
}

/** What someone comes for. Each one is a shelf of the library, and [ALL] shows every shelf. */
internal enum class ZenNeed(@param:StringRes val title: Int, val practices: List<ZenPractice>) {
    ALL(R.string.zen_need_all, emptyList()),
    SLEEP(
        R.string.zen_need_sleep,
        listOf(
            ZenPractice.WindDown, ZenPractice.Guide(ZenGuideKind.SLEEP), ZenPractice.Breathe(ZenPattern.DEEP),
            ZenPractice.Guide(ZenGuideKind.BODY), ZenPractice.Timer(15),
        ),
    ),
    STRESS(
        R.string.zen_need_stress,
        listOf(
            ZenPractice.Guide(ZenGuideKind.SETTLE), ZenPractice.Breathe(ZenPattern.UNWIND), ZenPractice.Grounding,
            ZenPractice.Guide(ZenGuideKind.THOUGHTS), ZenPractice.Guide(ZenGuideKind.KINDNESS),
        ),
    ),
    FOCUS(
        R.string.zen_need_focus,
        listOf(
            ZenPractice.Guide(ZenGuideKind.FOCUS), ZenPractice.Breathe(ZenPattern.BOX), ZenPractice.Timer(10),
            ZenPractice.Timer(5), ZenPractice.Timer(3),
        ),
    ),
    ENERGY(
        R.string.zen_need_energy,
        listOf(
            ZenPractice.Guide(ZenGuideKind.MORNING), ZenPractice.Guide(ZenGuideKind.STRETCH),
            ZenPractice.Guide(ZenGuideKind.WALK), ZenPractice.Breathe(ZenPattern.EVEN), ZenPractice.Timer(1),
        ),
    );
}

/** Part of the day with one practice planned for it. */
internal enum class ZenDayPart(@param:StringRes val title: Int, private val turns: List<ZenPractice>) {
    MORNING(
        R.string.zen_part_morning,
        listOf(
            ZenPractice.Guide(ZenGuideKind.MORNING), ZenPractice.Breathe(ZenPattern.EVEN),
            ZenPractice.Guide(ZenGuideKind.STRETCH),
        ),
    ),
    AFTERNOON(
        R.string.zen_part_afternoon,
        listOf(
            ZenPractice.Breathe(ZenPattern.BOX), ZenPractice.Guide(ZenGuideKind.WALK),
            ZenPractice.Breathe(ZenPattern.UNWIND), ZenPractice.Timer(5),
        ),
    ),
    EVENING(R.string.zen_part_evening, listOf(ZenPractice.WindDown));

    /** The practice planned for [date]. It stays the same all day. */
    fun practice(date: LocalDate): ZenPractice = turns[zenReflectionIndex(date, turns.size)]

    companion object {
        /** Returns the part of the day an hour belongs to. The small hours still count as evening. */
        fun at(hour: Int): ZenDayPart = when (hour) {
            in 5..11 -> MORNING
            in 12..17 -> AFTERNOON
            else -> EVENING
        }
    }
}

/** Short list shown before anything is typed. */
internal val zenSuggestedPractices: List<ZenPractice> = listOf(
    ZenPractice.Breathe(ZenPattern.UNWIND), ZenPractice.Grounding, ZenPractice.Timer(3),
    ZenPractice.Breathe(ZenPattern.EVEN),
)

/** Favourites first, in the order of the app, followed by the suggestions that are not among them. */
internal fun zenForYou(favourites: Set<String>): List<ZenPractice> =
    (zenPractices.filter { it.id in favourites } + zenSuggestedPractices).distinct()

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

/** Walks through the steps of one guided session. It is running as soon as it is opened. */
@Stable
internal class ZenGuide(val kind: ZenGuideKind) {
    var state by mutableStateOf(BreathingState.Running)
        private set
    var step by mutableIntStateOf(0)
        private set
    var elapsed by mutableIntStateOf(0)
        private set
    val running: Boolean get() = state == BreathingState.Running

    /** Pauses, resumes or starts over, depending on where the session is. */
    fun toggle() {
        if (state == BreathingState.Complete) {
            step = 0
            elapsed = 0
        }
        state = if (running) BreathingState.Paused else BreathingState.Running
    }

    /** Pauses a running session and leaves every other state alone. */
    fun pause() {
        if (running) state = BreathingState.Paused
    }

    /** Opens the next step, or finishes after the last one. */
    fun next() {
        if (state == BreathingState.Complete) return
        elapsed = 0
        if (step < kind.steps.lastIndex) step++ else state = BreathingState.Complete
    }

    /** Returns to the step before. */
    fun back() {
        if (state == BreathingState.Complete || step == 0) return
        elapsed = 0
        step--
    }

    /** Counts practised seconds and moves timed steps on until the session is paused or done. */
    suspend fun run(onSecond: () -> Unit) {
        while (running) {
            delay(1000)
            // A pause can arrive while the app is stopping and no frame is drawn.
            if (!running) return
            elapsed++
            onSecond()
            if (kind.stepSeconds != null && elapsed >= kind.stepSeconds) next()
        }
    }
}

/**
 * Adds up the time given to each practice while the app is open, and reports a practice once it counts as done.
 *
 * @param onDone Receives the ID of a practice that reached [ZEN_DAY_SECONDS].
 */
internal class ZenDoneTracker(private val onDone: (String) -> Unit) {
    private val seconds = mutableMapOf<String, Int>()

    /** Practice on the screen, or the last one that was. It receives the saved time. */
    var current: ZenPractice? = null

    /** Gives [added] seconds to the current practice. */
    fun add(added: Int) {
        val id = current?.id ?: return
        val before = seconds[id] ?: 0
        seconds[id] = before + added
        if (before < ZEN_DAY_SECONDS && before + added >= ZEN_DAY_SECONDS) onDone(id)
    }

    /** Starts again, so yesterday's time never counts for today. */
    fun clear() = seconds.clear()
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
