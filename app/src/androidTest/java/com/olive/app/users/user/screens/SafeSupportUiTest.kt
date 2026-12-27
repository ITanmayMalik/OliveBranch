// Tests support actions and quick exit while the menu is open.
package com.olive.app

import com.olive.app.ui.shared.*

import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.walkthrough.walkthroughTourStepsForRole
import com.olive.app.ui.users.user.dashboard.*

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.UserProfile
import com.olive.app.security.InputPolicy
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SafeSupportUiTest : OliveUiTestBase() {
    @Test
    fun charcoalHomeAndWalkthroughRenderWithReadableThemeColors() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val preferences = context.getSharedPreferences("olive_appearance", android.content.Context.MODE_PRIVATE)
        val previous = preferences.getString("appearance", null)
        preferences.edit().putString("appearance", "DARK").commit()
        try {
            setup(showInitialWalkthrough = true)
            waitFor("walkthrough_active_feature")
            compose.onNodeWithTag("walkthrough_tour_skip").assertIsDisplayed()
            capture("contrast-charcoal-walkthrough.png")
            compose.onNodeWithTag("walkthrough_tour_skip").performClick()
            compose.onNodeWithTag("walkthrough_active_feature").assertDoesNotExist()
            compose.onNodeWithTag("safe_notes").assertExists()
            capture("contrast-charcoal-home.png")
        } finally {
            preferences.edit().apply { if (previous == null) remove("appearance") else putString("appearance", previous) }.commit()
        }
    }

    @Test
    fun notesBoardSortsAndFiltersEntries() {
        val session = setup()
        val note = "Earlier sample note"
        val incident = "Later sample incident"
        click("safe_notes")
        compose.runOnIdle {
            session.savePrivateEntry(null, PrivateEntryKind.Note, note, "Synthetic note", "", "", "")
        }
        compose.waitUntil(10_000) { !session.busy && session.privateEntries.any { it.title == note } }
        compose.runOnIdle {
            session.savePrivateEntry(
                null, PrivateEntryKind.Incident, incident, "Synthetic incident", "2026-11-01", "", "Edmonton"
            )
        }
        compose.waitUntil(10_000) { !session.busy && session.privateEntries.any { it.title == incident } }
        fun precedes(first: String, second: String): Boolean {
            val a = compose.onNodeWithText(first).getUnclippedBoundsInRoot()
            val b = compose.onNodeWithText(second).getUnclippedBoundsInRoot()
            return a.top < b.top || (a.top == b.top && a.left < b.left)
        }
        assertTrue(precedes(incident, note))
        click("private_sort")
        click("private_sort_oldest")
        compose.waitUntil(4_000) { precedes(note, incident) }
        click("private_filter_note")
        compose.onNodeWithText(note).assertExists()
        compose.onNodeWithText(incident).assertDoesNotExist()
        click("private_filter_incident")
        compose.onNodeWithText(incident).assertExists()
        compose.onNodeWithText(note).assertDoesNotExist()
        fill("private_notes_search", "missing fixture")
        compose.onNodeWithText("No notes or incidents match.").assertExists()
    }

    @Test
    fun idleLockChoicesSaveRecommendedAndMaximumDelays() {
        val session = setup()
        click("home_settings_row")
        click("settings_tab_profile")
        fill("settings_full_name", "Unsaved test name")
        hideKeyboard()
        androidx.test.espresso.Espresso.pressBack()
        click("settings_tab_privacy")
        compose.onNodeWithTag("settings_full_name").assertDoesNotExist()
        val choices = compose.onNodeWithTag("idle_timeout").performScrollTo()
        choices.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(1f) }
        compose.runOnIdle { assertEquals(120, session.idleTimeoutSeconds()) }
        choices.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "2 min (Recommended)"))
        choices.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(6f) }
        compose.runOnIdle { assertEquals(420, session.idleTimeoutSeconds()) }
        androidx.test.espresso.Espresso.pressBack()
        click("settings_tab_profile")
        compose.onNodeWithTag("settings_full_name").assertTextContains("Unsaved test name")
        androidx.test.espresso.Espresso.pressBack()
        androidx.test.espresso.Espresso.pressBack()
        waitFor("home_settings_row")
        click("home_settings_row")
        click("settings_tab_privacy")
        compose.onNodeWithTag("idle_timeout").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "7 min")
        )
    }

    @Test
    fun incidentCalendarAndClockSaveTheSelectedValues() {
        val session = setup()
        click("safe_notes")
        click("new_private_entry")
        click("private_kind_incident")
        fill("private_entry_title", "Test incident")
        fill("private_entry_body", "Synthetic test details")
        hideKeyboard()
        click("incident_date")
        compose.onNodeWithTag("incident_calendar").assertIsDisplayed()
        click("incident_date_apply")
        click("incident_time")
        compose.onNodeWithTag("incident_clock").assertIsDisplayed()
        click("incident_time_apply")
        fill("incident_location", "Edmonton")
        hideKeyboard()
        click("save_private_entry")
        compose.waitUntil(15_000) { session.privateEntries.any { it.title == "Test incident" } }
        compose.runOnIdle {
            val entry = session.privateEntries.single { it.title == "Test incident" }
            assertEquals(java.time.LocalDate.now(), java.time.LocalDate.parse(entry.incidentDate))
            assertTrue(entry.incidentTime.matches(Regex("[0-9]{2}:[0-9]{2}")))
        }
    }

    @Test
    fun incidentCanClearOptionalDateAndTimeAndSaveTypedCoordinatesWithoutATitle() {
        val session = setup()
        click("safe_notes")
        click("new_private_entry")
        click("private_kind_incident")
        fill("private_entry_body", "Synthetic coordinate fixture")
        hideKeyboard()
        click("incident_date")
        click("incident_date_apply")
        val dateClear = compose.onNodeWithContentDescription(compose.activity.getString(R.string.incident_clear_date))
        dateClear.performScrollTo().performClick()
        dateClear.assertDoesNotExist()
        click("incident_time")
        click("incident_time_apply")
        val timeClear = compose.onNodeWithContentDescription(compose.activity.getString(R.string.incident_clear_time))
        timeClear.performScrollTo().performClick()
        timeClear.assertDoesNotExist()
        fill("incident_location", "53.5, -113.5")
        hideKeyboard()
        click("save_private_entry")
        compose.waitUntil(15_000) { !session.busy && session.privateEntries.any { it.body == "Synthetic coordinate fixture" } }
        compose.runOnIdle {
            val entry = session.privateEntries.single { it.body == "Synthetic coordinate fixture" }
            assertTrue(entry.title.isBlank() && entry.incidentDate.isBlank() && entry.incidentTime.isBlank())
            assertEquals(53.5, entry.incidentLatitude ?: Double.NaN, 0.0)
            assertEquals(-113.5, entry.incidentLongitude ?: Double.NaN, 0.0)
        }
    }

    @Test
    fun staffHelpShowsTheOfflineErrorAndCanReturnToTheSafeDashboard() {
        val session = setup()
        click("home_talk_to_staff")
        waitFor("staff_help_back")
        compose.onNodeWithText(compose.activity.getString(R.string.safety_account_required)).assertExists()
        compose.onNodeWithTag("cancel_staff_help").assertDoesNotExist()
        compose.runOnIdle { assertEquals(SafePage.StaffHelp, session.page) }
        click("staff_help_back")
        waitFor("safe_home_content")
        compose.runOnIdle { assertEquals(SafePage.Home, session.page) }
    }

    @Test
    fun safeHomeKeepsNavigationAndQuickExitAvailableWhenScrolled() {
        val session = setup()
        val home = compose.onNodeWithTag("safe_home_content")
        home.performScrollToNode(hasTestTag("safe_notes"))
        compose.onNodeWithTag("safe_notes").assertIsDisplayed()
        home.performScrollToNode(hasTestTag("safe_documents"))
        compose.onNodeWithTag("safe_documents").assertIsDisplayed()
        click("home_settings_row")
        compose.runOnIdle { assertEquals(SafePage.Settings, session.page) }
        home.assertDoesNotExist()
        androidx.test.espresso.Espresso.pressBack()
        waitFor("safe_home_content")
        compose.runOnIdle { assertEquals(SafePage.Home, session.page) }
        compose.onNodeWithTag("sign_out").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("quick_exit").assertIsDisplayed().performClick()
        waitCover()
        home.assertDoesNotExist()
        compose.onNodeWithTag("support_menu_toggle").assertDoesNotExist()
    }

    @Test
    fun cornerButtonsSitInTheirCornersAndNeverCoverTheLastRow() {
        setup()
        assertCornerButtons(compose.onRoot().fetchSemanticsNode().boundsInRoot, checkInsets = true)
        scrollHomeToEnd()
        val buttonsTop = menuButtonTop()
        val footer = compose.activity.getString(
            R.string.leaving_the_app_locks_this_area_a_cover_app_does_not_make_olive_branch_impossible_to_discover,
        )
        listOf(compose.onNodeWithTag("sign_out"), compose.onNodeWithText(footer)).forEach {
            val row = it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("The end of Home scrolls clear of the corner buttons", row.bottom <= buttonsTop)
        }
    }

    @Test
    fun quickExitIsAtTheBottomEndOnEveryPageAndMessagesHasNoMenuButton() {
        val session = setup()
        compose.runOnIdle { session.navigation.openSafePage(SafePage.Messages) }
        compose.waitForIdle()
        assertQuickExitAtBottomEnd(compose.onRoot().fetchSemanticsNode().boundsInRoot, checkInsets = true)
        compose.onNodeWithTag("support_menu_toggle").assertDoesNotExist()

        listOf(SafePage.Home, SafePage.Documents, SafePage.Notes, SafePage.Contacts, SafePage.Settings).forEach { page ->
            compose.runOnIdle { session.navigation.openSafePage(page) }
            compose.waitForIdle()
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            // The secondary menu belongs to Home; every page keeps Quick Exit in the bottom end corner.
            if (page == SafePage.Home) assertCornerButtons(root, checkInsets = true)
            else {
                assertQuickExitAtBottomEnd(root, checkInsets = true)
                compose.onNodeWithTag("support_menu_toggle").assertDoesNotExist()
            }
        }
        // The pull chain hangs at the top end of the settings bar, clear of Quick Exit at the bottom.
        val frame = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val exit = compose.onNodeWithTag("quick_exit").fetchSemanticsNode().boundsInRoot
        val chain = compose.onNodeWithTag("appearance_pull_chain").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("The pull chain is not at the top end: $chain", chain.center.x > frame.center.x && chain.center.y < frame.center.y)
        assertTrue("The pull chain overlaps Quick Exit: $chain and $exit", !chain.overlaps(exit))
    }

    @Test
    fun documentsTitleIsAboveTheStatusStrip() {
        val session = setup()
        compose.runOnIdle { session.navigation.openSafePage(SafePage.Documents) }
        compose.waitForIdle()
        val title = compose.onNode(
            hasText(compose.activity.getString(R.string.support_documents)) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading),
        ).fetchSemanticsNode().boundsInRoot
        val back = compose.onNodeWithTag("documents_back").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("The back button is not on the first line: $back", back.top <= title.bottom)
        // The strip only shows offline or with changes waiting, so its order is checked when it is on screen.
        listOf(R.string.nav_test, R.string.nav_sync).forEach { label ->
            compose.onAllNodesWithText(compose.activity.getString(label)).fetchSemanticsNodes()
                .firstOrNull()?.let { strip ->
                    assertTrue("The status strip sits above the Documents title", strip.boundsInRoot.top > title.bottom)
                }
        }
    }

    private fun scrollHomeToEnd() {
        val home = compose.onNodeWithTag("safe_home_content")
        val range = home.fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        val left = range.maxValue() - range.value()
        home.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, left) }
        compose.waitForIdle()
        assertEquals(range.maxValue(), range.value(), 1f)
    }

    private fun menuButtonTop() = compose.onNodeWithTag("support_menu_toggle").fetchSemanticsNode().boundsInRoot.top

    private fun floatingButton(tag: String, frame: androidx.compose.ui.geometry.Rect): androidx.compose.ui.geometry.Rect {
        val bounds = compose.onNodeWithTag(tag).assertIsDisplayed().assertHasClickAction()
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$tag at $bounds leaves $frame",
            bounds.left >= frame.left && bounds.right <= frame.right && bounds.top >= frame.top && bounds.bottom <= frame.bottom,
        )
        return bounds
    }

    private fun safeInsets() = requireNotNull(
        androidx.core.view.ViewCompat.getRootWindowInsets(compose.activity.window.decorView),
    ).getInsets(
        androidx.core.view.WindowInsetsCompat.Type.systemBars() or
            androidx.core.view.WindowInsetsCompat.Type.displayCutout(),
    )

    // The design margin is at most 16dp. The rest allows for rounding.
    private fun cornerMargin() = 20 * compose.activity.resources.displayMetrics.density

    // Quick Exit sits in the bottom end corner of every private page, outside an open chat.
    private fun assertQuickExitAtBottomEnd(
        frame: androidx.compose.ui.geometry.Rect, checkInsets: Boolean,
    ): androidx.compose.ui.geometry.Rect {
        val exit = floatingButton("quick_exit", frame)
        assertTrue("Quick Exit is not in the bottom end corner", exit.center.x > frame.center.x && exit.center.y > frame.center.y)
        if (checkInsets) {
            val insets = safeInsets()
            assertTrue("Quick Exit is not at the end", frame.right - insets.right - exit.right in 0f..cornerMargin())
            assertTrue("Quick Exit is not at the bottom", frame.bottom - insets.bottom - exit.bottom in 0f..cornerMargin())
        }
        return exit
    }

    // Quick Exit belongs to the bottom end corner and the menu button to the bottom start, side by side.
    private fun assertCornerButtons(frame: androidx.compose.ui.geometry.Rect, checkInsets: Boolean) {
        val exit = assertQuickExitAtBottomEnd(frame, checkInsets)
        val toggle = floatingButton("support_menu_toggle", frame)
        assertTrue("The corner buttons overlap: $toggle and $exit", !toggle.overlaps(exit))
        assertTrue("The corner buttons are not side by side: $toggle and $exit", toggle.right <= exit.left)
        assertTrue("The menu button is not at the bottom start", toggle.center.x < frame.center.x && toggle.center.y > frame.center.y)
        if (!checkInsets) return
        val insets = safeInsets()
        assertTrue("The menu button is not at the start", toggle.left - frame.left - insets.left in 0f..cornerMargin())
        assertTrue("The menu button is not at the bottom", frame.bottom - insets.bottom - toggle.bottom in 0f..cornerMargin())
    }

    @Test
    fun screenAndNavigationExposeTalkBackSemantics() {
        val session = setup()
        compose.onNodeWithTag("session_screen_content").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.TraversalIndex,
                AccessibilityTraversalOrder.ScreenContent.index
            )
        )
        compose.onNodeWithTag("safe_home_content").assertIsDisplayed()
        compose.onNodeWithTag("support_contacts").assertHasClickAction()
        compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertHasClickAction()
        click("support_contacts")
        waitFor("trusted_contacts_back")
        compose.runOnIdle { assertEquals(SafePage.Contacts, session.page) }
        compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
        assertQuickExitAtBottomEnd(compose.onRoot().fetchSemanticsNode().boundsInRoot, checkInsets = true)
        compose.onNodeWithTag("support_menu_toggle").assertDoesNotExist()
        click("trusted_contacts_back")
        waitFor("safe_home_content")
        assertCornerButtons(compose.onRoot().fetchSemanticsNode().boundsInRoot, checkInsets = true)
        listOf("quick_exit", "support_menu_toggle").forEach {
            compose.onNodeWithTag(it).assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.TraversalIndex,
                    AccessibilityTraversalOrder.PersistentActions.index
                )
            )
        }
        click("support_menu_toggle")
        compose.onNodeWithTag("support_action_list").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.TraversalIndex,
                AccessibilityTraversalOrder.OverlayContent.index
            )
        )
        click("support_menu_toggle")
        compose.onNodeWithTag("support_action_list").assertDoesNotExist()
        compose.runOnIdle { assertEquals(SafePage.Home, session.page) }
    }

    @Test
    fun oneTapOnQuickExitLeavesEvenWhenTheMenuIsOpen() {
        setup()
        click("support_menu_toggle")
        val menu = compose.onNodeWithTag("support_action_list").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val exit = compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertHasClickAction()
            .fetchSemanticsNode().boundsInRoot
        assertTrue("The menu never covers Quick Exit", menu.bottom <= exit.top)
        // The page behind the open menu is hidden from screen readers.
        compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
        // A real touch, so a layer drawn above the button would swallow it and fail this test.
        compose.onNodeWithTag("quick_exit").performTouchInput { click() }
        waitCover()
        compose.onNodeWithTag("support_action_list").assertDoesNotExist()
    }

    @Test
    fun backClosesTheOpenMenuBeforeLeavingThePage() {
        val session = setup()
        click("support_menu_toggle")
        compose.onNodeWithTag("support_action_list").assertIsDisplayed()
        androidx.test.espresso.Espresso.pressBack()
        compose.waitForIdle()
        compose.onNodeWithTag("support_action_list").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(SessionScreen.Safe, session.screen)
            assertEquals(SafePage.Home, session.page)
        }
    }

    // Checks the setup step with the test's sample data.
    private fun setup(showInitialWalkthrough: Boolean = false): SessionViewModel {
        openOnboarding()
        compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
        val session = ViewModelProvider(compose.activity)[SessionViewModel::class.java]
        compose.runOnIdle {
            session.account.chooseNew()
            session.account.authenticate(
                "support_tester",
                "test-password-123",
                true
            )
        }
        waitForProfileSetup()
        compose.runOnIdle {
            session.account.saveSetupProfile(
                UserProfile(
                    "support_tester",
                    "Support Tester",
                    "",
                    "",
                    "2000-01-02",
                    "English",
                    "",
                    "Edmonton",
                    InputPolicy.triggerHash("moon garden"),
                    address = DeliveryAddress(city = "Edmonton")
                )
            )
        }
        chooseAppPin()
        fill("new_pin", "123456")
        fill(
            "confirm_pin",
            "123456"
        )
        submitPinSetup()
        waitCover()
        if (!showInitialWalkthrough) markInitialWalkthroughSeen(session)
        compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
        unlock()
        return session
    }

    // Checks the capture step with the test's sample data.
    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.getExternalFilesDir(null), name)
        file.outputStream().use {
            instrumentation.uiAutomation.takeScreenshot()
                .compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun homeAndMenuKeepSupportActionsAndQuickExitAvailable() {
        setup()
        compose.onNodeWithTag("support_emergency").assertIsEnabled()
        compose.onNodeWithTag("support_location").assertIsEnabled()
        compose.onNodeWithTag("support_hotlines").assertIsEnabled()
        compose.onNodeWithTag("safe_safety_plan").assertIsEnabled()
        compose.onNodeWithTag("support_walkthrough").assertIsEnabled()
        compose.onNodeWithTag("support_contacts").assertIsEnabled()
        compose.onNodeWithTag("home_settings_row").assertIsEnabled()
        capture("safety-hub.png")
        click("support_menu_toggle")
        compose.onNodeWithTag("support_action_list").assertIsDisplayed()
        listOf(
            "support_emergency", "support_location", "support_hotlines", "support_contacts",
            "support_walkthrough",
        ).forEach { compose.onNodeWithTag(it).assertIsEnabled().assertHasClickAction() }
        // Home already offers staff help in its own button.
        compose.onNodeWithTag("support_staff_help").assertDoesNotExist()
        click("support_menu_toggle")
        compose.onNodeWithTag("home_talk_to_staff").assertIsEnabled()
        compose.onNodeWithTag("quick_exit").performClick()
        waitCover()
        compose.onNodeWithTag("support_hotlines").assertDoesNotExist()
        compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
    }

    @Test
    fun walkthroughOpensFromHomeAndHighlightsStaffHelpAndAllSettingsGroups() {
        val session = setup()
        click("support_walkthrough")
        waitFor("walkthrough_screen")
        assertEquals(SafePage.Walkthrough, session.page)
        compose.onNodeWithTag("walkthrough_toc").assertExists()

        compose.onNodeWithTag("walkthrough_toc_staff_help").performScrollTo().performClick()
        waitFor("walkthrough_active_feature")
        assertEquals(SafePage.Home, session.page)
        compose.onNodeWithTag("home_talk_to_staff").assertIsEnabled()
        compose.onNodeWithTag("walkthrough_target_highlight").assertExists()
        compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertIsEnabled()

        compose.onNodeWithTag("walkthrough_tour_toc").performClick()
        waitFor("walkthrough_toc")
        compose.onNodeWithTag("walkthrough_toc_cover_entry").performScrollTo().performClick()
        waitFor("walkthrough_active_feature")
        assertEquals(SafePage.Settings, session.page)
        val settingsSteps = walkthroughTourStepsForRole(session.accountRole)
            .filter { it.topicId == "cover_entry" && it.settingsTabTag != null }
        assertEquals(
            listOf("settings_tab_profile", "settings_tab_password", "settings_tab_privacy", "settings_tab_permissions"),
            settingsSteps.mapNotNull { it.settingsTabTag }.distinct(),
        )
        settingsSteps.forEachIndexed { index, step ->
            if (index > 0) clickAccessibleAction("walkthrough_tour_next")
            compose.waitUntil(10_000) { session.runtime.state.walkthroughTourStepId == step.id }
            runCatching { waitFor("walkthrough_target_highlight") }
                .onFailure { throw AssertionError("Nothing is highlighted for ${step.id}", it) }
            compose.onNodeWithTag("walkthrough_target_highlight").assertExists()
            compose.onNodeWithTag(requireNotNull(step.settingsTabTag)).assertIsDisplayed()
        }

        compose.onNodeWithTag("walkthrough_tour_skip").performClick()
        compose.onNodeWithTag("walkthrough_active_feature").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(SafePage.Home, session.page)
            assertTrue(session.runtime.safePageHistory.isEmpty())
            assertNull(session.runtime.state.walkthroughTourStepId)
        }
        compose.onNodeWithTag("safe_home_content").assertIsDisplayed()
    }

    @Test
    fun firstLoginAutoOpensWalkthroughWithoutBlockingQuickExitAndNeverReopens() {
        val session = setup(showInitialWalkthrough = true)
        waitFor("walkthrough_active_feature")
        compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("walkthrough_tour_skip").assertIsDisplayed().performClick()
        compose.onNodeWithTag("walkthrough_active_feature").assertDoesNotExist()

        click("safe_notes")
        waitFor("new_private_entry")
        compose.onNodeWithTag("walkthrough_active_feature").assertDoesNotExist()

        compose.runOnIdle { session.navigation.openSafePage(SafePage.Documents) }
        compose.waitForIdle()
        compose.onNodeWithTag("walkthrough_active_feature").assertDoesNotExist()

        compose.onNodeWithTag("quick_exit").performClick()
        waitCover()
        unlock()
        compose.onNodeWithTag("walkthrough_active_feature").assertDoesNotExist()
    }

    @Test
    fun trustedContactsAndSettingsOpenFromHome() {
        val session = setup()
        click("support_contacts")
        waitFor("contact_name")
        assertEquals(SafePage.Contacts, session.page)
        compose.onNodeWithTag("safe_contacts").assertDoesNotExist()
        compose.onNodeWithTag("trusted_contacts_back").performClick()
        waitFor("safe_home_content")
        assertEquals(SafePage.Home, session.page)
        click("home_settings_row")
        compose.runOnIdle { assertEquals(SafePage.Settings, session.page) }
        compose.onNodeWithTag("safe_contacts").assertDoesNotExist()
    }

    // Checks the hotlines match the saved city and can browse another province step with the test's sample data.
    @Test
    fun hotlinesMatchTheSavedCityAndCanBrowseAnotherProvince() {
        val session = setup()
        compose.runOnIdle { session.navigation.openSafePage(SafePage.Hotlines) }
        waitFor("hotline_page")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("hotline_use_device_location").fetchSemanticsNodes()
                .isNotEmpty()
        }
        compose.onNodeWithTag("hotline_city").assertDoesNotExist()
        compose.onNodeWithTag("hotline_region")
            .assertTextContains(compose.activity.getString(R.string.support_region_ab))
        compose.onNodeWithTag("hotline_page")
            .performScrollToNode(hasText("Family Violence Info Line"))
        compose.onNodeWithText("Family Violence Info Line").assertIsDisplayed()
        capture("hotline-page.png")
        compose.onNodeWithTag("hotline_page").performScrollToNode(hasTestTag("hotline_region"))
        compose.onNodeWithTag("hotline_region").performClick()
        compose.onNodeWithTag("hotline_region_ON").performScrollTo().performClick()
        compose.onNodeWithTag("hotline_page").performScrollToNode(hasText("1-866-863-0511"))
        compose.onNodeWithText("1-866-863-0511").assertExists()
        compose.onNodeWithTag("hotline_page").performScrollToNode(hasTestTag("hotline_search"))
        fill("hotline_search", "no-such-provider")
        compose.onNodeWithTag("hotline_page")
            .performScrollToNode(hasText("No matching resources. Try another search or region."))
        compose.onNodeWithText("No matching resources. Try another search or region.")
            .assertExists()
        compose.runOnIdle {
            assertEquals(
                "Edmonton",
                session.profile!!.address.city
            )
            assertEquals("", session.profile!!.address.province)
        }
    }

    // Checks the device location changes resources without changing the saved address step with the test's sample data.
    @Test
    fun deviceLocationChangesResourcesWithoutChangingTheSavedAddress() {
        val session = setup()
        var locationPermissionGranted = false
        // Supply a deterministic location result; the separate permission-flow test exercises the real Android dialog.
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            compose.activity.setContent {
                CompositionLocalProvider(
                    LocalLocationPermissionRequest provides { locationPermissionGranted },
                    LocalHotlineLocationLookup provides {
                        DeliveryAddress(
                            city = "Toronto",
                            province = "ON",
                            country = "CA"
                        )
                    }) {
                    OliveTheme { OliveRoot(session) }
                }
            }
        }
        compose.runOnIdle { session.navigation.openSafePage(SafePage.Hotlines) }
        waitFor("hotline_use_device_location")
        compose.onNodeWithTag("hotline_use_device_location").performScrollTo().performClick()
        waitFor("hotline_location_error")
        compose.onNodeWithTag("hotline_location_permissions").assertExists()
        compose.runOnIdle { locationPermissionGranted = true }
        compose.onNodeWithTag("hotline_use_device_location").performScrollTo().performClick()
        compose.waitUntil(10_000) {
            runCatching {
                compose.onNodeWithTag("hotline_region")
                    .assertTextContains(compose.activity.getString(R.string.support_region_on))
            }.isSuccess
        }
        compose.onNodeWithTag("hotline_page").performScrollToNode(hasText("1-866-863-0511"))
        compose.onNodeWithText("1-866-863-0511").assertExists()
        compose.runOnIdle {
            assertEquals(
                "Edmonton",
                session.profile!!.address.city
            )
            assertEquals("", session.profile!!.address.province)
        }
        compose.onNodeWithTag("hotline_city").assertDoesNotExist()
        val hotlineList = compose.onNodeWithTag("hotline_page")
        val region = hasTestTag("hotline_region")
        hotlineList.performScrollToNode(region)
        compose.onNode(region).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.support_saved_location)).performClick()
        compose.onNode(region).assertTextContains(compose.activity.getString(R.string.support_region_ab))
    }

    @Test
    fun backReturnsFromHotlinesThroughContactsToHome() {
        val session = setup()
        click("support_contacts")
        waitFor("trusted_contacts_back")
        compose.onNodeWithTag("support_menu_toggle").assertDoesNotExist()
        compose.runOnIdle { session.navigation.openSafePage(SafePage.Hotlines) }
        waitFor("hotline_page")
        androidx.test.espresso.Espresso.pressBack()
        waitFor("trusted_contacts_back")
        assertEquals(SafePage.Contacts, session.page)
        androidx.test.espresso.Espresso.pressBack()
        waitFor("safe_home_content")
        assertEquals(SessionScreen.Safe, session.screen)
        assertEquals(SafePage.Home, session.page)
    }

    @Test
    fun navigationFitsCompactScreensWithLargeFrenchText() {
        val session = setup()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val config = android.content.res.Configuration(compose.activity.resources.configuration)
                .apply { setLocale(java.util.Locale.FRENCH) }
            val context = android.view.ContextThemeWrapper(compose.activity, 0).apply {
                applyOverrideConfiguration(config)
            }
            compose.activity.setContent {
                val density = LocalDensity.current.density
                CompositionLocalProvider(
                    LocalContext provides context, LocalConfiguration provides config,
                    LocalDensity provides Density(density, 2f)
                ) {
                    OliveTheme {
                        Box(Modifier.size(320.dp, 480.dp).testTag("support_compact")) {
                            OliveRoot(session)
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(SafePage.Home, session.page) }
        val bounds = compose.onNodeWithTag("support_compact").fetchSemanticsNode().boundsInRoot
        assertCornerButtons(bounds, checkInsets = false)
        for (tag in listOf(
            "safe_profile", "home_settings_row", "support_emergency", "home_talk_to_staff",
            "safe_safety_plan", "safe_messages", "safe_notes", "safe_documents", "quick_exit",
        )) {
            val node = compose.onNodeWithTag(tag)
            if (runCatching { node.assertIsDisplayed() }.isFailure) node.performScrollTo()
            val action = node.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue(
                "$tag extends outside compact screen",
                action.left >= bounds.left && action.right <= bounds.right && action.bottom <= bounds.bottom
            )
        }
        compose.onNodeWithTag("support_hotlines").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("support_contacts").performScrollTo().assertIsDisplayed()
        scrollHomeToEnd()
        // The note under Sign out is taller than this screen, so at the very end the row may already be above it.
        val signOut = compose.onNodeWithTag("sign_out")
        val signOutBottom = signOut.fetchSemanticsNode().let { it.positionInRoot.y + it.size.height }
        assertTrue("Sign out scrolls clear of the corner buttons", signOutBottom <= menuButtonTop())
        signOut.performScrollTo().assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithTag("support_menu_toggle").performClick()
        val menu = compose.onNodeWithTag("support_action_list").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "The menu extends outside compact screen or over the corner buttons",
            menu.left >= bounds.left && menu.right <= bounds.right &&
                menu.bottom <= compose.onNodeWithTag("quick_exit").fetchSemanticsNode().boundsInRoot.top &&
                menu.bottom <= menuButtonTop(),
        )
        compose.onNodeWithTag("support_walkthrough").performScrollTo().assertIsDisplayed()
        capture("navigation-large-text.png")
    }

    @Test
    fun talkBackCanOpenSupportMenuAndQuickExitWithoutReachingTheUnderlyingScreen() {
        val session = setup()
        TalkBackTestSession(compose.activity).use { talkBack ->
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            compose.waitUntil(10_000) { context.getSystemService(android.view.accessibility.AccessibilityManager::class.java).isTouchExplorationEnabled }
            fun activate(tag: String) =
                compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick) { it() }
            activate("support_menu_toggle")
            compose.onNodeWithTag("support_action_list").assertIsDisplayed()
            compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
            compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertHasClickAction()
            compose.onNodeWithTag("support_emergency").assertIsEnabled()
            activate("support_hotlines")
            waitFor("hotline_page")
            compose.runOnIdle { assertEquals(SafePage.Hotlines, session.page) }
            compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
            activate("quick_exit")
            waitCover()
            val returnedToCover = compose.activity.getString(
                R.string.a11y_returned_to_cover,
                session.coverType.localizedTitle(ResourceText(compose.activity.resources)),
            )
            compose.waitUntil(10_000) { returnedToCover in talkBack.announcements }
            compose.onNodeWithContentDescription(returnedToCover).assertDoesNotExist()
            assertTrue(
                "Quick-exit status must not move TalkBack focus",
                talkBack.focused.none { it.contains(returnedToCover) })
            assertNull(session.profile)
            compose.onNodeWithTag("hotline_page").assertDoesNotExist()
        }
    }
}
