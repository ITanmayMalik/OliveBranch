package com.olive.app.ui.shared

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.SafetyPlanIntake
import com.olive.app.data.messaging.FriendInvite
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.messaging.FriendInviteDialog
import com.olive.app.ui.users.shared.messaging.LocalInboxQuickExit
import com.olive.app.ui.users.shared.messaging.WalkthroughInviteClaim
import com.olive.app.ui.users.shared.messaging.groupedInviteCode
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.onboarding.SafetyPlanQuestionnaireDialog
import com.olive.app.ui.users.shared.walkthrough.WalkthroughCoachmarkOverlay
import com.olive.app.ui.users.shared.walkthrough.walkthroughTourStepsForRole
import com.olive.app.ui.users.user.dashboard.PrivateFrame
import com.olive.app.ui.users.user.documents.SafetyDocumentUploadFlow
import com.olive.app.ui.users.user.location.DirectoryPlacesListDialog
import com.olive.app.ui.users.user.location.ShareDurationDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class WalkthroughPopupParityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun sheetRegistersItsFullWidthAtTheBottomEdge() {
        val targets = WalkthroughTargetRegistry()
        var exits = 0
        compose.setContent {
            OliveUiTestHost(walkthroughTargets = targets) {
                Box(Modifier.fillMaxSize().testTag("host")) {
                    WalkthroughInWindowBottomSheet("sheet", {}, title = "Files", quickExit = { exits++ }) {
                        Text("Add file")
                    }
                }
            }
        }
        val host = compose.onNodeWithTag("host").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val sheet = targets.bounds.getValue("sheet")
            assertEquals(host.left, sheet.left, 1f)
            assertEquals(host.right, sheet.right, 1f)
            assertEquals(host.bottom, sheet.bottom, 1f)
            assertTrue(sheet.top > host.top && sheet.height > 0f)
        }
        compose.onNodeWithTag("sheet_quick_exit").performClick()
        compose.runOnIdle { assertEquals(1, exits) }
    }

    @Test
    fun dialogRegistersAtTheCentreOfItsHost() {
        val targets = WalkthroughTargetRegistry()
        compose.setContent {
            OliveUiTestHost(walkthroughTargets = targets) {
                Box(Modifier.fillMaxSize().testTag("host")) {
                    WalkthroughInWindowDialog("dialog", { Text("Time") }, {}, { Text("OK") }) {
                        Text("Choose a duration")
                    }
                }
            }
        }
        val host = compose.onNodeWithTag("host").fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val dialog = targets.bounds.getValue("dialog")
            assertTrue(dialog.width > 0f && dialog.height > 0f)
            assertEquals(host.center.x, dialog.center.x, 1f)
            assertEquals(host.center.y, dialog.center.y, 1f)
        }
    }

    private fun popupTags(): List<String> {
        val key = SemanticsProperties.TestTag
        return compose.onAllNodes(SemanticsMatcher.keyIsDefined(key), useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.config[key] }.sorted()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp")
    fun everyPopupKeepsOneReachableExitClearOfTheCard() {
        val steps = walkthroughTourStepsForRole(AccountRole.USER).filter { it.opensPopup }
        assertEquals(8, steps.size)
        val targets = WalkthroughTargetRegistry()
        var current by mutableStateOf(steps.first())
        var exits = 0
        val exit: () -> Unit = { exits++ }
        createUiTestSession(
            role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Documents, localMode = true,
        ).use { handle ->
            compose.setContent {
                val step = current
                val directive = WalkthroughDirective(step.id, step.targetId, step.action)
                OliveUiTestHost(walkthroughTargets = targets, walkthroughDirective = directive, onQuickExit = exit) {
                    CompositionLocalProvider(
                        LocalInboxQuickExit provides exit,
                        LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f),
                        LocalLayoutDirection provides LayoutDirection.Rtl,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            PrivateFrame(handle.session, exit) {
                                key(step.id) {
                                    when (step.action) {
                                        "plan_open_questionnaire" -> SafetyPlanQuestionnaireDialog(
                                            SafetyPlanIntake(), true, {}, {}, inWindow = true,
                                        )
                                        "notes_open_attachment_sheet", "docs_open_upload" -> SafetyDocumentUploadFlow(
                                            handle.session, true, {}, inWindowSheet = true,
                                            onSelectExisting = if (step.tourPage == SafePage.Notes) ({ _ -> }) else null,
                                        )
                                        "messages_open_invite" -> FriendInviteDialog(
                                            "user", { error("Sample only") }, { _, _ -> error("Sample only") },
                                            {}, inWindow = true,
                                        )
                                        "messages_enter_invite" -> WalkthroughInviteClaim(handle.session) {}
                                        "location_open_directory" -> DirectoryPlacesListDialog(
                                            emptyList(), emptySet(), {}, {}, {}, inWindow = true,
                                        )
                                        "location_open_duration" -> ShareDurationDialog(
                                            onDismiss = {}, inWindow = true, onSelected = {},
                                        )
                                        else -> error(step.id)
                                    }
                                }
                            }
                            WalkthroughCoachmarkOverlay(AccountRole.USER, step.id, true, {}, {}, {})
                        }
                    }
                }
            }
            steps.forEachIndexed { index, step ->
                compose.runOnIdle { current = step }
                val frame = step.id in setOf("plan_tailor_questionnaire", "loc_live_sharing_duration")
                val tag = if (frame) "quick_exit" else "sheet_quick_exit"
                assertEquals(step.id, listOf(tag), popupTags().filter { it == "quick_exit" || it == "sheet_quick_exit" })
                val button = compose.onNodeWithTag(tag).assertIsDisplayed().assertHasClickAction()
                val bounds = button.fetchSemanticsNode().boundsInRoot
                val card = compose.onNodeWithTag("walkthrough_active_feature").assertIsDisplayed()
                    .fetchSemanticsNode().boundsInRoot
                assertTrue(step.id, !card.overlaps(bounds))
                button.performTouchInput { click() }
                compose.runOnIdle { assertEquals(index + 1, exits) }
            }
        }
    }

    @Test
    fun addFileKeepsTheSameSources() {
        createUiTestSession(
            role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Documents, localMode = true,
        ).use { handle ->
            var touring by mutableStateOf(false)
            compose.setContent {
                OliveUiTestHost {
                    SafetyDocumentUploadFlow(handle.session, visible = true, onDismiss = {}, inWindowSheet = touring)
                }
            }
            fun checkSources() {
                compose.onNodeWithTag("documents_choose_camera").assertExists()
                compose.onNodeWithTag("documents_choose_media").assertExists()
                compose.onNodeWithTag("documents_choose_document").assertExists()
                compose.onNodeWithTag("documents_choose_olive_storage").assertDoesNotExist()
            }
            checkSources()
            val real = popupTags()
            compose.runOnIdle { touring = true }
            checkSources()
            assertEquals(real, popupTags())
        }
    }

    @Test
    fun tourNeverDisplaysOrRefreshesTheRealInvite() {
        var requests = 0
        val real = FriendInvite("PRIVATE1", "", System.currentTimeMillis() + 600_000)
        compose.setContent {
            OliveUiTestHost {
                FriendInviteDialog(
                    uid = "user",
                    createInvite = { requests++; real },
                    observeUnavailable = { _, _ -> error("Sample invites need no subscription") },
                    onDismiss = {},
                    inWindow = true,
                    cachedInvite = real,
                )
            }
        }
        compose.onNodeWithText(groupedInviteCode("SAMPLE22")).assertExists()
        compose.onNodeWithText(groupedInviteCode(real.code)).assertDoesNotExist()
        compose.onNodeWithText(RuntimeEnvironment.getApplication().getString(R.string.friend_invite_refresh)).performClick()
        compose.runOnIdle { assertEquals(0, requests) }
        compose.onNodeWithText(groupedInviteCode("SAMPLE22")).assertExists()
    }
}
