// Prompt trimming and answer cleanup for the helper model.
package com.olive.app.data.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperModelPromptTest {
    @Test fun longFactsAreCutButTheQuestionIsKept() {
        val prompt = helperPrompt("Where is my plan?", "fact line\n".repeat(2_000))
        assertTrue(prompt.endsWith("Question:\nWhere is my plan?"))
        assertTrue(estimateTokens(prompt) <= PROMPT_TOKEN_BUDGET + 10)
    }

    @Test fun nonLatinTextCountsMoreHeavily() {
        assertEquals(1, estimateTokens("abc"))
        assertEquals(3, estimateTokens("\u4e2d\u6587\u5b57"))
        assertEquals("\u4e2d\u6587", trimToTokens("\u4e2d\u6587\u5b57", 2))
    }

    @Test fun instructionNamesTheLanguage() {
        assertTrue(helperSystemInstruction("es").endsWith("Reply in Spanish."))
        assertTrue(helperSystemInstruction("").endsWith("Reply in English."))
        assertTrue(helperSystemInstruction("es", general = true).endsWith("Reply in Spanish."))
    }

    @Test fun instructionAsksForShortAnswersToTheQuestionOnly() {
        listOf(true, false).forEach { general ->
            val rules = helperSystemInstruction("en", general)
            assertTrue("Answer only what was asked" in rules && "Do not repeat the question" in rules)
            assertTrue("Never give phone numbers or links" in rules)
        }
        assertTrue("Never help anyone track, trick or hurt a person" in helperSystemInstruction("en", general = true))
        assertTrue("Never tell anyone to leave or to confront someone" in helperSystemInstruction("en"))
    }

    @Test fun cleanupHidesReasoningLinksAndPhoneNumbers() {
        assertEquals("Hello", cleanHelperReply("<think>\n\n</think>\nHello"))
        assertEquals("", cleanHelperReply("<think>still going"))
        assertEquals("Call ... or see ...", cleanHelperReply("Call 555-010-9999 or see https://example.com/a"))
        assertEquals("Wait 10 minutes.", cleanHelperReply("Wait 10 minutes."))
    }

    @Test fun everydayAnswersKeepYearsAndAmountsButNotPhoneNumbers() {
        assertEquals("In 1945 it cost 1200.", cleanHelperReply("In 1945 it cost 1200.", general = true))
        assertEquals("Call ... now", cleanHelperReply("Call 416-555-0100 now", general = true))
        assertEquals("Question:\nWhat is a poem?", helperPrompt("What is a poem?", ""))
    }
}
