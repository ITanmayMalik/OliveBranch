package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the marks, the stars and the saved text of Five Letters, and that every puzzle line is a usable word. */
class FiveLogicTest {
    @Test
    fun rightPlacesAreTakenBeforeOtherPlaces() {
        // "hello" has two l's, both in place for "lolle": the first l is a miss, the o and the final e are other places.
        assertEquals(
            listOf(FiveMark.MISS, FiveMark.NEAR, FiveMark.RIGHT, FiveMark.RIGHT, FiveMark.NEAR),
            fiveMarks("lolle", "hello"),
        )
        assertEquals(
            listOf(FiveMark.NEAR, FiveMark.MISS, FiveMark.MISS, FiveMark.MISS, FiveMark.MISS),
            fiveMarks("ataxx", "bread"),
        )
        assertEquals(
            listOf(FiveMark.RIGHT, FiveMark.RIGHT, FiveMark.NEAR, FiveMark.MISS, FiveMark.NEAR),
            fiveMarks("speed", "spade"),
        )
    }

    @Test
    fun aSecondCopyOfALetterIsNotMarkedWhenTheAnswerHasOne() {
        // "crane" has one "e", already right at the end, so the e's at the start are misses.
        assertEquals(
            listOf(FiveMark.MISS, FiveMark.MISS, FiveMark.NEAR, FiveMark.MISS, FiveMark.RIGHT),
            fiveMarks("eerie", "crane"),
        )
    }

    @Test
    fun keyboardKeepsTheBestMark() {
        val best = fiveBestMarks(listOf("crane", "eerie"), "shade")
        assertEquals(FiveMark.RIGHT, best['e'])
        assertEquals(FiveMark.MISS, best['i'])
    }

    @Test
    fun starsFollowTheNumberOfGuesses() {
        assertEquals(3, fiveStars(1, true))
        assertEquals(3, fiveStars(3, true))
        assertEquals(2, fiveStars(4, true))
        assertEquals(2, fiveStars(5, true))
        assertEquals(1, fiveStars(6, true))
        assertEquals(0, fiveStars(6, false))
    }

    @Test
    fun theDayEndsOnTheAnswerOrAfterSixTries() {
        assertEquals(GameResult(3, 2), fiveOutcome(listOf("abbey", "house"), "house"))
        assertNull(fiveOutcome(listOf("abbey"), "house"))
        assertEquals(GameResult(0, 6), fiveOutcome(List(6) { "abbey" }, "house"))
    }

    @Test
    fun savedTextRestoresGuessesAndTyping() {
        val state = FiveState(listOf("crane", "slate"), "bo")
        assertEquals("crane,slate|bo", fiveSaved(state))
        assertEquals(state, fiveRestore(fiveSaved(state), "house"))
        assertEquals(FiveState(), fiveRestore("", "house"))
        assertEquals(FiveState(listOf("crane")), fiveRestore("crane", "house"))
    }

    @Test
    fun badSavedTextStartsAFreshDay() {
        assertNull(fiveRestore(null, "house"))
        assertNull(fiveRestore("CRANE", "house"))
        assertNull(fiveRestore("crane,slate|bo|x", "house"))
        assertNull(fiveRestore("house,crane", "house"))
        assertNull(fiveRestore("crane,crane,crane,crane,crane,crane,crane", "house"))
        assertNull(fiveRestore("crane|abcdef", "house"))
    }

    @Test
    fun aFullRowThatWasNotEnteredIsKept() {
        assertEquals(FiveState(listOf("crane"), "abcde"), fiveRestore("crane|abcde", "house"))
    }

    @Test
    fun everyPuzzleLineIsAFiveLetterWordThatIsAccepted() {
        val accepted = fiveWordSet(File("src/main/assets/games/five_words.txt").readLines())
        val answers = File("src/main/assets/games/five.txt").readLines().filter { it.isNotBlank() }
        assertTrue(answers.size >= 500)
        answers.forEach { line ->
            assertTrue("Not five letters: $line", isFiveWord(line.trim()))
            assertTrue("Not accepted: $line", line.trim() in accepted)
        }
    }
}
