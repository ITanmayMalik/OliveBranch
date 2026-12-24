// Tests that bundled lines load and written answers are translated and limited by role.
package com.olive.app.data.helper

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.olive.app.data.account.AccountRole
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class HelperKnowledgeTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun writtenAnswersFollowTheRole() {
        val user = curatedHelperTopics(context, AccountRole.USER).map { it.id }
        assertTrue(user.containsAll(listOf("video_calls", "quick_exit", "support_now", "helper_privacy", "staff_away")))
        assertFalse("breathing" in user)
        val staff = curatedHelperTopics(context, AccountRole.STAFF).map { it.id }
        assertTrue(staff.containsAll(listOf("staff_shift", "staff_handover", "helper_privacy")))
        assertFalse("video_calls" in staff)
        assertFalse("quick_exit" in curatedHelperTopics(context, AccountRole.ADMIN).map { it.id })
    }

    @Test
    @Config(qualifiers = "fr")
    fun writtenAnswersAreTranslated() {
        val exit = curatedHelperTopics(context, AccountRole.USER).first { it.id == "quick_exit" }
        assertEquals("Sortie rapide", exit.title)
        assertTrue(exit.steps.isNotEmpty())
    }

    @Test
    fun bundledLinesLoadWithNumbers() {
        val lines = loadHelperHotlines(context)
        assertTrue(lines.size >= 110)
        assertTrue(lines.all { it.phone.isNotBlank() && it.region.isNotBlank() })
        assertTrue(lines.any { it.crisis })
    }
}
