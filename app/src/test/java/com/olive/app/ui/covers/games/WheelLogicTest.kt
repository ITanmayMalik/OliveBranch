package com.olive.app.ui.covers.games

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the scoring, the stars and the saved text of Word Wheel, and that every puzzle line parses. */
class WheelLogicTest {
    private val puzzle = parseWheel("cagikln|acacia call calling canal caning|acini cilia clink")!!

    @Test
    fun pointsFollowTheLengthAndTheSevenLetterBonus() {
        assertEquals(1, wheelPoints("call", puzzle.letters))
        assertEquals(5, wheelPoints("canal", puzzle.letters))
        // "calling" has seven letters but no k, so there is no bonus.
        assertEquals(7, wheelPoints("calling", puzzle.letters))
        // "calking" uses all of c, a, g, i, k, l, n: 7 letters plus the 7 bonus.
        assertEquals(14, wheelPoints("calking", puzzle.letters))
    }

    @Test
    fun starsComeFromTheMarksOfTheCommonTotal() {
        val total = 100
        assertEquals(0, wheelStars(24, total))
        assertEquals(1, wheelStars(25, total))
        assertEquals(1, wheelStars(44, total))
        assertEquals(2, wheelStars(45, total))
        assertEquals(2, wheelStars(69, total))
        assertEquals(3, wheelStars(70, total))
        assertFalse(wheelDone(69, total))
        assertTrue(wheelDone(70, total))
    }

    @Test
    fun checksTheWordBeforeItIsSent() {
        assertEquals(WheelCheck.SHORT, wheelCheck("cal", puzzle, emptyList()))
        assertEquals(WheelCheck.NO_CENTRE, wheelCheck("lain", puzzle, emptyList()))
        assertEquals(WheelCheck.OK, wheelCheck("call", puzzle, emptyList()))
        assertEquals(WheelCheck.FOUND, wheelCheck("call", puzzle, listOf("call")))
        assertEquals(WheelCheck.NOT_WORD, wheelCheck("cacaca", puzzle, emptyList()))
    }

    @Test
    fun savedTextRestoresFoundWordsAndTyping() {
        val found = listOf("call", "canal")
        val text = wheelSaved(found, "ca")
        assertEquals(found to "ca", wheelRestore(text, puzzle))
        assertEquals(emptyList<String>() to "", wheelRestore("", puzzle))
        assertNull(wheelRestore(null, puzzle))
        assertNull(wheelRestore("call,zzzz", puzzle))
        assertNull(wheelRestore("call,call", puzzle))
        assertNull(wheelRestore("call|z", puzzle))
    }

    @Test
    fun everyPuzzleLineParsesAndHasItsCommonWords() {
        val lines = File("src/main/assets/games/wheel.txt").readLines().filter { it.isNotBlank() }
        assertTrue(lines.size >= 365)
        lines.forEach { line ->
            val parsed = parseWheel(line)
            assertNotNull("Does not parse: $line", parsed)
            parsed!!
            assertTrue("Few common words: $line", parsed.common.size in 20..45)
            assertTrue("No word with all seven letters: $line", parsed.common.any { word -> parsed.letters.all { it in word } })
            assertTrue("Centre letter missing: $line", parsed.common.all { parsed.centre in it })
        }
    }
}
