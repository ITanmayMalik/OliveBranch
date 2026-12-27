package com.olive.app.ui.users.user.dashboard

import android.app.Application
import android.content.Context
import com.olive.app.data.network.sha256Hex
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.oliveTintOf
import com.olive.app.ui.users.shared.navigation.SafePage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class QuickMenuChoicesTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val defaults = listOf(
        SafePage.Documents, SafePage.Location, SafePage.Hotlines, SafePage.Contacts, SafePage.Walkthrough,
    )

    @Test
    fun defaultShortcutsFollowEmergencyInOrder() {
        val pages = QuickMenuChoices(context, "first").read()
        assertEquals(defaults, pages.toList())
        val menu = quickMenuItems(pages, false, OliveTileColor.Rose, {}, {})
        assertEquals(
            listOf("support_emergency", "quick_menu_documents", "support_location", "support_hotlines",
                "support_contacts", "support_walkthrough"),
            menu.map { it.testTag },
        )
        assertTrue(menu.first().emergency)
    }

    @Test
    fun savedChoicesAreSeparateForEachAccountAndCanBeEmpty() {
        QuickMenuChoices(context, "first").save(setOf(SafePage.FakeCall, SafePage.Notes))
        assertEquals(defaults, QuickMenuChoices(context, "second").read().toList())
        QuickMenuChoices(context, "second").save(emptySet())
        assertEquals(listOf(SafePage.Notes, SafePage.FakeCall), QuickMenuChoices(context, "first").read().toList())
        val pages = QuickMenuChoices(context, "second").read()
        assertTrue(pages.isEmpty())
        var pressed = false
        val only = quickMenuItems(pages, false, OliveTileColor.Rose, { pressed = true }, {}).single()
        assertTrue(only.emergency && only.enabled)
        only.onClick()
        assertTrue(pressed)
    }

    @Test
    fun unknownNamesAndPagesOutsideTheMenuAreIgnored() {
        context.getSharedPreferences("olive_quick_menu", Context.MODE_PRIVATE).edit()
            .putStringSet(sha256Hex("quick_menu:first"), setOf("Removed", "Notes", "Settings")).apply()
        assertEquals(setOf(SafePage.Notes), QuickMenuChoices(context, "first").read())
    }

    @Test
    fun menuAccentsMatchHomeFeatures() {
        val expected = mapOf(
            SafePage.Documents to OliveTint.Sky, SafePage.Location to OliveTint.Teal,
            SafePage.Hotlines to OliveTint.Sky, SafePage.Contacts to OliveTint.Plum,
            SafePage.Walkthrough to OliveTint.Teal, SafePage.Messages to OliveTint.Olive,
            SafePage.Notes to OliveTint.Gold, SafePage.SafetyPlan to OliveTint.Gold,
            SafePage.CheckIn to OliveTint.Clay, SafePage.FakeCall to OliveTint.Olive,
        )
        val menu = quickMenuItems(expected.keys, true, OliveTileColor.Rose, {}, {})
        assertTrue(menu.first().emergency)
        assertFalse(menu.first().enabled)
        assertEquals(expected.size + 1, menu.size)
        assertEquals(expected.keys.toList(), quickMenuChoices.map { it.page })
        quickMenuChoices.forEachIndexed { index, choice ->
            assertEquals(expected.getValue(choice.page), choice.page.featureTint())
            assertEquals(choice.page.featureTint(), oliveTintOf(menu[index + 1].tint))
        }
        assertEquals(OliveTint.Teal, SafePage.StaffHelp.featureTint())
        assertEquals(OliveTint.Gold, SafePage.Activity.featureTint())
    }
}
