package com.olive.app.ui.users.user.helper

import com.olive.app.data.account.AccountRole
import com.olive.app.ui.users.shared.navigation.SafePage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HelperNavigationTest {
    @Test
    fun safeContactCanOpenOnlyPagesWithRoutesInItsWorkspace() {
        val expected = setOf(
            "Home", "Messages", "Notes", "Profile", "Settings", "Location",
            "SafetyPlan", "Documents", "Camera", "Walkthrough",
        )
        val pages = SafePage.entries.mapNotNull { helperOpenablePage(AccountRole.SAFE_CONTACT, it.name) }.toSet()
        assertEquals(expected, pages)
    }

    @Test
    fun userCanOpenPrivatePagesButCannotLinkBackToTheHelper() {
        val pages = SafePage.entries.mapNotNull { helperOpenablePage(AccountRole.USER, it.name) }.toSet()
        // Safety, Vault and More were folded into Home and are never opened from here.
        val retired = setOf("Safety", "Vault", "More")
        assertEquals((SafePage.entries - SafePage.Helper).map { it.name }.toSet() - retired, pages)
        assertNull(helperOpenablePage(AccountRole.USER, "unknown"))
        assertNull(helperOpenablePage(AccountRole.USER, null))
    }

    @Test
    fun walkthroughAnswersUseWorkspaceRoutesAndKeepPortalAnswersTextOnly() {
        val contactTopics = helperNavigationTopics(AccountRole.SAFE_CONTACT, Int::toString)
        assertEquals("Messages", contactTopics.single { it.id == "video_calls" }.page)
        assertTrue(contactTopics.none { it.page in setOf("Contacts", "Activity", "Hotlines", "StaffHelp", "Helper") })
        for (role in listOf(AccountRole.STAFF, AccountRole.ADMIN)) {
            assertNull(helperOpenablePage(role, "Messages"))
            val topics = helperNavigationTopics(role, Int::toString)
            assertTrue(topics.isNotEmpty() && topics.all { it.page == null })
        }
    }
}
