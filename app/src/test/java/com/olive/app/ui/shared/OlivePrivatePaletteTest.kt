package com.olive.app.ui.shared

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OlivePrivatePaletteTest {
    @Test
    fun featureTintsStayReadableOnTheirOwnFillAndOnCardsInBothThemes() {
        for (tint in OliveTint.entries) {
            assertReadable(tint.lightSolid, tint.lightSoft, "$tint light icon")
            assertReadable(tint.lightSolid, OliveDepth.pearl, "$tint light heading")
            assertReadable(tint.lightSolid, OliveDepth.mist, "$tint light heading on the page")
            assertReadable(Color.White, tint.lightSolid, "$tint light solid")
            assertReadable(tint.darkSolid, tint.darkSoft, "$tint dark icon")
            assertReadable(tint.darkSolid, OliveDepth.slate, "$tint dark heading")
            assertReadable(OliveDepth.charcoal, tint.darkSolid, "$tint dark solid")
        }
    }

    @Test
    fun goldLineCardTextIsReadableAcrossTheWholeGradient() {
        for (surface in listOf(OliveGold.cardStart, OliveGold.cardMiddle, OliveGold.cardEnd)) {
            assertReadable(OliveGold.text, surface, "Gold title")
            assertReadable(OliveGold.body, surface, "Card text")
            val gap = oliveContrastRatio(OliveGold.done, OliveGold.todo.compositeOver(surface))
            assertTrue("Finished steps must stand out, was $gap", gap >= 1.9f)
        }
    }

    @Test
    fun privateAvatarsKeepWhiteInitialsReadable() {
        for ((start, end) in olivePrivateAvatarPalette) {
            assertReadable(Color.White, start, "Avatar start")
            assertReadable(Color.White, end, "Avatar end")
        }
        assertEquals("Both palettes share one index", oliveAvatarPalette.size, olivePrivateAvatarPalette.size)
    }

    @Test
    fun coversKeepTheirOwnColours() {
        assertEquals(Color(0xFF175438), coverLightColors.primary)
        assertEquals(Color(0xFFF6F7F8), coverLightColors.background)
        assertEquals(Color(0xFF7FD6A4), coverDarkColors.primary)
        assertEquals(Color(0xFF121416), coverDarkColors.background)
    }

    private fun assertReadable(foreground: Color, background: Color, label: String) {
        val ratio = oliveContrastRatio(foreground, background)
        assertTrue("$label contrast was $ratio", ratio >= 4.5f)
    }
}
