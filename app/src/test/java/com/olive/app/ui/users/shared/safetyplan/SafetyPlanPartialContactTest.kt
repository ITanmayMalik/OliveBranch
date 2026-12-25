package com.olive.app.ui.users.shared.safetyplan

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SafetyPlanPartialContactTest {
    @Test
    fun anySingleValueMakesANamedContactWithoutInventingDetails() {
        listOf(
            Triple(partialSafeContact("1", " Sam ", "", ""), "Sam", ""),
            Triple(partialSafeContact("2", "", "", "555-0102"), "555-0102", "555-0102"),
            Triple(partialSafeContact("3", "", "Aunt", " "), "Aunt", ""),
        ).forEach { (contact, name, details) ->
            assertEquals(name, contact!!.name)
            assertEquals(details, contact.details)
        }
        assertEquals(120, partialSafeContact("5", "a".repeat(300), "", "")!!.name.length)
        assertNull(partialSafeContact("4", " ", "", ""))
    }

    @Test
    fun repeatedValuesAreNotShownTwice() {
        assertEquals("", safeContactSummary("Sam", "", "Sam"))
        assertEquals("Aunt \u00b7 555-0102", safeContactSummary("Sam", "Aunt", "555-0102"))
    }

    @Test
    fun detailsAreCheckedOnlyWhenTyped() {
        assertTrue(contactDetailsValid(" "))
        assertTrue(contactDetailsValid("sam@example.com"))
        assertTrue(contactDetailsValid("+1 (780) 555-0102"))
        assertFalse(contactDetailsValid("sam@"))
        assertFalse(contactDetailsValid("phone"))
    }
}
