// Tests the three quick taps that raise an SOS from a cover.
package com.olive.app.ui.covers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTapsTest {
    @Test
    fun onlyThreeTapsCloseTogetherCount() {
        val taps = QuickTaps()
        assertFalse(taps.tap(0))
        assertFalse(taps.tap(500))
        assertFalse(taps.tap(2_600))
        assertFalse(taps.tap(2_900))
        assertTrue(taps.tap(3_200))
        assertFalse(taps.tap(3_300))
    }
}
