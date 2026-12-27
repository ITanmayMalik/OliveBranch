package com.olive.app.ui.users.shared.messaging

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.R
import com.olive.app.support.createUiTestSession
import com.olive.app.support.OliveUiTestHost
import com.olive.app.ui.shared.WalkthroughDirective
import com.olive.app.ui.shared.WalkthroughTargetRegistry
import com.olive.app.ui.users.safecontact.SafeContactArea
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.walkthrough.WalkthroughCoachmarkOverlay
import com.olive.app.ui.users.user.dashboard.PrivateFrame
import com.olive.app.ui.users.shared.walkthrough.walkthroughTourStepsForRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp")
class WalkthroughDemoChatTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun phoneShowsStaticExamplesThenReturnsToList() = checkExamples()

    @Test
    @Config(qualifiers = "w840dp-h915dp")
    fun wideScreenReplacesBothPanesThenReturnsToList() = checkExamples()

    @Test
    fun safeContactHasNoExitAndGetsMenuBack() = checkExamples(AccountRole.SAFE_CONTACT)

    private fun checkExamples(role: AccountRole = AccountRole.USER) {
        val user = role == AccountRole.USER
        val steps = walkthroughTourStepsForRole(role).filter {
            it.id in setOf("chat_in_chat_tools", "video_call_buttons", "chat_demo_call")
        }
        val targets = listOf("demo_chat_composer", "demo_chat_calls", "demo_call_controls")
        assertEquals(targets, steps.map { it.targetId })
        val registry = WalkthroughTargetRegistry()
        val directives = steps.map { WalkthroughDirective(it.id, it.targetId, it.action) }
        val current = mutableStateOf<WalkthroughDirective?>(directives.first())
        val app = RuntimeEnvironment.getApplication()
        val chat = app.getString(R.string.guide_example_chat)
        val call = app.getString(R.string.guide_example_call)
        val status = app.getString(R.string.nav_test)
        val overlay = mutableStateOf(false)
        var exits = 0
        val exit: () -> Unit = { exits++ }
        createUiTestSession(role = role, page = SafePage.Messages).use { handle ->
            if (!user) handle.session.runtime.state.profile = UserProfile(username = "test_user", role = role)
            compose.setContent {
                OliveUiTestHost(walkthroughTargets = registry, walkthroughDirective = current.value) {
                    val density = LocalDensity.current.density
                    CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                        Box {
                            if (user) PrivateFrame(handle.session, exit) { MessagesScreen(handle.session, exit) }
                            else SafeContactArea(handle.session, exit)
                            if (overlay.value) WalkthroughCoachmarkOverlay(
                                role, current.value?.stepId, showBottomControls = user,
                                onAdvance = {}, onOpenContents = {}, onSkip = {},
                            )
                        }
                    }
                }
            }
            directives.forEachIndexed { index, directive ->
                compose.runOnIdle { current.value = directive }
                val inCall = directive.action == "messages_demo_chat_call"
                val exitTag = if (inCall) "call_quick_exit" else "quick_exit"
                compose.onNodeWithContentDescription(if (inCall) call else chat).assertIsDisplayed()
                compose.onNodeWithTag("safe_home", useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithText(app.getString(R.string.messages)).assertDoesNotExist()
                compose.onNodeWithText(status, useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithTag("sc_quick_menu_toggle").assertDoesNotExist()
                compose.onNodeWithTag("support_menu_toggle").assertDoesNotExist()
                // Shared controls are drawn behind the shield. Only the real exit exposes an action.
                compose.onAllNodes(hasClickAction()).assertCountEquals(if (user) 1 else 0)
                compose.onAllNodes(
                    hasClickAction() and !hasAnyAncestor(hasTestTag("demo_illustration")),
                    useUnmergedTree = true,
                ).assertCountEquals(if (user) 1 else 0)
                compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
                compose.onNodeWithTag(if (inCall) "finish_voice_call" else "message_body", useUnmergedTree = true)
                    .performTouchInput { click() }
                compose.onAllNodes(isFocused(), useUnmergedTree = true).assertCountEquals(0)
                compose.runOnIdle { overlay.value = true }
                val popup = compose.onNodeWithTag("walkthrough_active_feature").assertIsDisplayed()
                    .fetchSemanticsNode().boundsInRoot
                if (user) {
                    val button = compose.onNodeWithTag(exitTag).assertIsDisplayed().assertHasClickAction()
                    assertTrue(button.getUnclippedBoundsInRoot().top < 96.dp)
                    assertTrue(button.fetchSemanticsNode().boundsInRoot.bottom <= popup.top)
                    button.performTouchInput { click() }
                    compose.runOnIdle { assertEquals(index + 1, exits) }
                } else {
                    compose.onNodeWithContentDescription(app.getString(R.string.a11y_quick_exit)).assertDoesNotExist()
                }
                compose.onNodeWithTag("messages_dms_tab", useUnmergedTree = true).assertDoesNotExist()
                compose.runOnIdle {
                    val bounds = registry.bounds.getValue(targets[index])
                    assertTrue(bounds.width > 0f && bounds.height > 0f)
                    assertTrue(popup.bottom <= bounds.top || popup.top >= bounds.bottom)
                    overlay.value = false
                }
            }
            compose.runOnIdle { current.value = null }
            compose.onNodeWithContentDescription(chat).assertDoesNotExist()
            compose.onNodeWithContentDescription(call).assertDoesNotExist()
            if (user) {
                compose.onNodeWithTag("safe_home").assertIsDisplayed()
                compose.onNodeWithText(app.getString(R.string.messages)).assertIsDisplayed()
                compose.onNodeWithText(status).assertIsDisplayed()
                assertTrue(compose.onNodeWithTag("quick_exit").getUnclippedBoundsInRoot().top > 320.dp)
            } else compose.onNodeWithTag("sc_quick_menu_toggle").assertIsDisplayed()
            compose.onNodeWithTag("messages_dms_tab").assertIsDisplayed()
            compose.runOnIdle { assertTrue(targets.none { it in registry.bounds }) }
        }
    }
}
