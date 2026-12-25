package com.olive.app.ui.users.shared.messaging

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InviteCodeFormatTest {
    @Test
    fun numberCodesAreGroupedAndOlderCodesStayUnchanged() {
        assertEquals("0123 4567", groupedInviteCode("01234567"))
        assertEquals("5BGbsH13", groupedInviteCode("5BGbsH13"))
        assertEquals("AbCd-12_efGH", groupedInviteCode("AbCd-12_efGH"))
    }

    @Test
    fun typedPastedAndLinkedCodesAreUnderstood() {
        assertEquals("12345678", cleanInviteCode(" 1234 5678 "))
        assertEquals("12345678", cleanInviteCode("\u200E1234\u00A05678"))
        assertEquals("12345678", cleanInviteCode("\u0661\u0662\u0663\u0664 \u0665\u0666\u0667\u0668"))
        assertEquals("AbCd-12_efGH", cleanInviteCode("https://yourolivebranch.ca/get/?invite=AbCd-12_efGH"))
        assertEquals("12345678", cleanInviteCode("Join me: https://yourolivebranch.ca/get/?invite=12345678&x=1 thanks"))
    }

    @Test
    fun onlyPossibleCodesAreSent() {
        assertTrue(isInviteCode("12345678"))
        assertTrue(isInviteCode("AbCd-12_efGH"))
        assertFalse(isInviteCode("1234567"))
        assertFalse(isInviteCode("1234 5678"))
        assertFalse(isInviteCode(""))
    }

    @Test
    fun newCodesOfSixToEightCharactersAreAcceptedWithTheirCase() {
        listOf("aB3dE4", "aB3dE4f", "aB3dE4fG").forEach { code ->
            assertEquals(code, cleanInviteCode(" ${code.take(3)} ${code.drop(3)}\u200B"))
            assertEquals(code, cleanInviteCode("https://yourolivebranch.ca/get/?invite=$code"))
            assertTrue(isInviteCode(code))
            assertEquals(code, groupedInviteCode(code))
            assertEquals(code, InviteCodeGrouping.filter(AnnotatedString(code)).text.text)
        }
        listOf("aB3dE", "abcde4", "ABCDE4", "aBcDeF", "aB3-E4", "aB3_E4f", "a".repeat(33)).forEach {
            assertFalse(it, isInviteCode(it))
        }
        assertEquals("12345", InviteCodeGrouping.filter(AnnotatedString("12345")).text.text)
    }

    @Test
    fun theVisibleSpaceNeverMovesTheCursorOutsideTheCode() {
        val shown = InviteCodeGrouping.filter(AnnotatedString("12345678"))
        assertEquals("1234 5678", shown.text.text)
        (0..8).forEach { offset ->
            val moved = shown.offsetMapping.originalToTransformed(offset)
            assertEquals(offset, shown.offsetMapping.transformedToOriginal(moved))
        }
        assertEquals(8, shown.offsetMapping.transformedToOriginal(9))
        assertEquals("1234", InviteCodeGrouping.filter(AnnotatedString("1234")).text.text)
        assertEquals("AbCd12", InviteCodeGrouping.filter(AnnotatedString("AbCd12")).text.text)
    }
}
