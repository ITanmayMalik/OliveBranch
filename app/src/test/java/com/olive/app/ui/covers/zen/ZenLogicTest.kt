package com.olive.app.ui.covers.zen

import com.olive.app.ui.shared.BreathPattern
import com.olive.app.ui.shared.BreathPhase
import com.olive.app.ui.shared.BreathingPacer
import com.olive.app.ui.shared.BreathingState
import com.olive.app.ui.shared.oliveContrastRatio
import androidx.compose.ui.graphics.Color
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ZenLogicTest {
    private val today = LocalDate.of(2026, 3, 1)

    @Test
    fun patternsSkipEmptyPartsAndKeepTheirPace() {
        assertEquals(listOf(4, 4, 6), ZenPattern.UNWIND.breath.steps.map { it.second })
        assertEquals(listOf(4, 4, 4, 4), ZenPattern.BOX.breath.steps.map { it.second })
        assertEquals(listOf(4, 7, 8), ZenPattern.DEEP.breath.steps.map { it.second })
        assertEquals(listOf(BreathPhase.In to 5, BreathPhase.Out to 5), ZenPattern.EVEN.breath.steps)
        assertFalse(ZenPattern.EVEN.breath.hasHold)
        assertTrue(ZenPattern.BOX.breath.hasHold)
        assertThrows(IllegalArgumentException::class.java) { BreathPattern(0, 1, 1) }
    }

    @Test
    fun unknownStoredChoicesUseSafeDefaults() {
        assertEquals(ZenPattern.UNWIND, ZenPattern.fromStored("REMOVED"))
        assertEquals(ZenPattern.UNWIND, ZenPattern.fromStored(null))
        assertEquals(ZenScene.RIPPLES, ZenScene.fromStored("REMOVED"))
        assertEquals(ZenScene.LEAVES, ZenScene.fromStored("LEAVES"))
    }

    @Test
    fun reflectionStaysTheSameAllDayAndMovesOnAtMidnight() {
        val index = zenReflectionIndex(today)
        assertEquals(index, zenReflectionIndex(today))
        assertEquals((index + 1) % zenReflections.size, zenReflectionIndex(today.plusDays(1)))
        assertTrue(zenReflectionIndex(LocalDate.of(1960, 1, 1)) in zenReflections.indices)
        assertEquals(zenReflections.size, (0L until 14L).map { zenReflectionIndex(today.plusDays(it)) }.toSet().size)
    }

    @Test
    fun searchFindsPracticesAndTreatsOtherTextAsAnOrdinaryMiss() {
        val words: (ZenPractice) -> String = { it.id }
        assertEquals(zenSuggestedPractices, filterZenPractices("  ", words))
        assertEquals(listOf(ZenPractice.Breathe(ZenPattern.BOX)), filterZenPractices(" BOX ", words))
        assertEquals(zenMinuteChoices.size, filterZenPractices("timer", words).size)
        assertTrue(filterZenPractices("moon garden", words).isEmpty())
    }

    @Test
    fun streakCrossesMonthsAndWaitsForTodayWithoutBreaking() {
        val practised = setOf(today.minusDays(1), today.minusDays(2), today.minusDays(3), today.minusDays(5))
        assertEquals(3, zenStreak(today) { it in practised })
        assertEquals(4, zenStreak(today) { it in practised || it == today })
        assertEquals(0, zenStreak(today.plusDays(1)) { it in practised })
        assertEquals(0, zenStreak(today) { false })
        assertEquals(ZEN_KEEP_DAYS, zenStreak(today) { true })
    }

    @Test
    fun minutesNeverHideAShortSession() {
        assertEquals(0, zenMinutes(0))
        assertEquals(1, zenMinutes(5))
        assertEquals(1, zenMinutes(89))
        assertEquals(2, zenMinutes(90))
    }

    @Test
    fun creditIsSavedInGroupsAndTheRestIsFlushedOnce() {
        val saved = mutableListOf<Int>()
        val credit = ZenCredit { saved += it }
        repeat(20) { credit.tick() }
        assertEquals(listOf(15), saved)
        credit.flush()
        credit.flush()
        assertEquals(listOf(15, 5), saved)
    }

    @Test
    fun timerPausesResumesAndResets() {
        val timer = ZenTimer(60)
        assertEquals(BreathingState.Ready, timer.state)
        timer.pause()
        assertEquals(BreathingState.Ready, timer.state)
        timer.toggle()
        assertTrue(timer.running)
        timer.pause()
        assertEquals(BreathingState.Paused, timer.state)
        timer.toggle()
        assertTrue(timer.running)
        timer.reset()
        assertEquals(BreathingState.Ready, timer.state)
        assertEquals(60, timer.remaining)
    }

    @Test
    fun finishedTimerCreditsEverySecond() = runBlocking {
        val timer = ZenTimer(2)
        var seconds = 0
        timer.toggle()
        timer.run { seconds++ }
        assertEquals(2, seconds)
        assertEquals(BreathingState.Complete, timer.state)
        timer.toggle()
        assertEquals(2, timer.remaining)
    }

    @Test
    fun pacerWaitsForAStartUnlessItIsToldToBeginAtOnce() {
        val waiting = BreathingPacer(ZenPattern.BOX.breath, 4, autoStart = false)
        assertEquals(BreathingState.Ready, waiting.state)
        waiting.toggle()
        assertTrue(waiting.running)
        waiting.toggle()
        assertEquals(BreathingState.Paused, waiting.state)
        waiting.reset()
        assertEquals(BreathingState.Ready, waiting.state)
        assertTrue(BreathingPacer(ZenPattern.BOX.breath, 4, autoStart = true).running)
    }

    @Test
    fun favouritesComeFirstAndNothingIsListedTwice() {
        assertEquals(zenSuggestedPractices, zenForYou(emptySet()))
        val list = zenForYou(setOf("guide_body", "grounding", "removed"))
        assertEquals(listOf("grounding", "guide_body"), list.take(2).map { it.id })
        assertEquals(list.size, list.toSet().size)
        assertTrue(list.containsAll(zenSuggestedPractices))
        assertEquals(zenPractices.size, zenPractices.map { it.id }.toSet().size)
    }

    @Test
    fun guideMovesThroughItsStepsAndStopsAtTheEnd() {
        val guide = ZenGuide(ZenGuideKind.KINDNESS)
        assertTrue(guide.running)
        guide.back()
        assertEquals(0, guide.step)
        guide.next()
        guide.next()
        guide.back()
        assertEquals(1, guide.step)
        guide.pause()
        assertEquals(BreathingState.Paused, guide.state)
        repeat(3) { guide.next() }
        assertEquals(BreathingState.Complete, guide.state)
        guide.next()
        guide.pause()
        assertEquals(BreathingState.Complete, guide.state)
        guide.toggle()
        assertEquals(0, guide.step)
        assertTrue(guide.running)
    }

    @Test
    fun timedGuideRunsToTheEndAndCreditsEverySecond() = runTest {
        val guide = ZenGuide(ZenGuideKind.STRETCH)
        var seconds = 0
        guide.run { seconds++ }
        assertEquals(BreathingState.Complete, guide.state)
        assertEquals(24 * 5, seconds)
        assertEquals(2, guide.kind.minutes)
    }

    @Test
    fun groundingWaitsForThePersonAndHasNoSetLength() = runTest {
        val guide = ZenGuide(ZenGuideKind.GROUNDING)
        var seconds = 0
        guide.run { if (++seconds == 600) guide.pause() }
        assertEquals(0, guide.step)
        assertEquals(null, guide.kind.minutes)
    }

    @Test
    fun everyMoodSuggestsAPracticeOfTheApp() {
        assertTrue(ZenMood.entries.all { it.practice in zenPractices })
        assertEquals(null, ZenMood.fromStored("REMOVED"))
        assertEquals(ZenMood.GOOD, ZenMood.fromStored("GOOD"))
    }

    @Test
    fun everyAccentCarriesItsTextInLightAndDark() {
        ZenHue.entries.forEach { hue ->
            assertTrue("$hue light", oliveContrastRatio(Color.White, hue.light) >= 4.5f)
            assertTrue("$hue light on its fill", oliveContrastRatio(hue.light, hue.lightSoft) >= 4.5f)
            assertTrue("$hue dark", oliveContrastRatio(Color(0xFF24143F), hue.dark) >= 4.5f)
            assertTrue("$hue dark on its fill", oliveContrastRatio(hue.dark, hue.darkSoft) >= 4.5f)
        }
    }
}
