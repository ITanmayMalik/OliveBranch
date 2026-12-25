package com.olive.app.security

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TriggerShortcutTest {
    @Test
    fun onlyTheChosenTriggerForTheCurrentVerifierIsRecognisedAndQuickly() {
        TriggerShortcut.attach(InstrumentationRegistry.getInstrumentation().targetContext)
        val stored = InputPolicy.triggerHash("Moon Garden")
        assertTrue(InputPolicy.recognisesTrigger("moon garden", stored))
        assertFalse(InputPolicy.recognisesTrigger("moon gardens", stored))
        assertFalse(InputPolicy.recognisesTrigger("", stored))
        val started = System.nanoTime()
        assertTrue(InputPolicy.recognisesTrigger("moon garden", stored))
        assertTrue("Recognising the trigger took too long", System.nanoTime() - started < 250_000_000L)

        val changed = InputPolicy.triggerHash("help")
        assertTrue(InputPolicy.recognisesTrigger("Help", changed))
        assertFalse(InputPolicy.recognisesTrigger("moon garden", stored))
        assertFalse(InputPolicy.recognisesTrigger("help", stored))
        assertTrue(InputPolicy.matchesTrigger("moon garden", stored))
    }
}
