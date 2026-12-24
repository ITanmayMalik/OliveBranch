// Exact offline answers: sums, percentages, conversions and dates, and what must not be read as one.
package com.olive.app.data.helper

import com.olive.app.R
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HelperSumsTest {
    private val sums = HelperSums(Locale.CANADA) { LocalDateTime.of(2026, 12, 24, 9, 30) }

    private fun result(question: String) = sums.answer(question)?.takeIf { it.text == R.string.assist2_sum }?.values?.last()

    @Test
    fun sumsFollowTheUsualOrderInFiveLanguages() {
        mapOf(
            "12 + 7 * 3" to "33", "what is (2 + 3) * 4?" to "20", "10 / 4" to "2.5", "18 x 7" to "126",
            "What's 15% of 60?" to "9", "What is 15 percent of 60?" to "9", "Combien font 15 pour cent de 60 ?" to "9",
            "¿Cuánto es el 15 por ciento de 60?" to "9", "كم 15 بالمئة من 60؟" to "9", "18乘以7等于多少？" to "126", "340的10%是多少" to "34",
            "what is 1,200 - 350" to "850", "20 times 4" to "80",
        ).forEach { (question, answer) -> assertEquals(question, answer, result(question)) }
    }

    @Test
    fun unitsConvertOnlyWithinTheirKind() {
        assertEquals("8.05 km", result("5 miles in km"))
        assertEquals("212 °F", result("convert 100 c to f"))
        assertEquals("4.41 lb", result("how many pounds in 2 kg"))
        assertEquals("30.48 cm", result("12 inches to cm"))
        assertNull(result("5 miles in kg"))
    }

    @Test
    fun datesUseTheClockOfThisPhone() {
        fun id(question: String) = sums.answer(question)?.text
        assertEquals(R.string.assist2_today, id("what day is it?"))
        assertEquals(R.string.assist2_date_is, id("what date is it in 90 days"))
        assertEquals(R.string.assist2_time, id("what time is it?"))
        assertEquals("1", sums.answer("how many days until christmas")?.values?.last())
        assertEquals("10", sums.answer("how many days until 3 January")?.values?.last())
        assertEquals(R.string.assist2_today, id("今天几号？"))
    }

    @Test
    fun otherNumbersAreNotSums() {
        listOf(
            "416-555-0100", "call 416 555 0100", "24/12/2026", "10 / 0", "lock after 5 minutes", "how long may I stay",
            "He came at 5 and left at 7", "add 2 shirts to my plan", "",
        ).forEach { assertNull(it, sums.answer(it)) }
    }
}
