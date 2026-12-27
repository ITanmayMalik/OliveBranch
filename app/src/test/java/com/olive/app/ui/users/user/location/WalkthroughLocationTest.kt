package com.olive.app.ui.users.user.location

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.data.location.RouteProfile
import com.olive.app.support.createUiTestSession
import com.olive.app.support.OliveUiTestHost
import com.olive.app.ui.shared.WalkthroughDirective
import com.olive.app.ui.shared.WalkthroughTargetRegistry
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.walkthrough.walkthroughTourStepsForRole
import com.olive.app.ui.users.user.dashboard.LocalBackgroundLocationPermissionRequest
import com.olive.app.ui.users.user.dashboard.LocalLocationPermissionRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w360dp-h640dp")
class WalkthroughLocationTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun mapAndSheetsWaitUntilTourEndsToRequestAccess() {
        val steps = walkthroughTourStepsForRole(AccountRole.USER).filter { it.topicId == "location_map" }
        val directives = steps.map { WalkthroughDirective(it.id, it.targetId, it.action) }
        assertEquals(
            listOf("location_open_directory", "location_open_duration"),
            directives.mapNotNull { it.action },
        )
        val current = mutableStateOf<WalkthroughDirective?>(directives.first())
        val registry = WalkthroughTargetRegistry()
        var foreground = 0
        var background = 0
        val askForeground: suspend () -> Boolean = {
            foreground++
            false
        }
        val askBackground: suspend () -> Boolean = {
            background++
            false
        }
        compose.mainClock.autoAdvance = false
        createUiTestSession(page = SafePage.Location).use { handle ->
            handle.session.runtime.state.profile = UserProfile(username = "test_user", role = AccountRole.USER)
            val controller = handle.session.locationMap
            compose.setContent {
                OliveUiTestHost(walkthroughTargets = registry, walkthroughDirective = current.value) {
                    CompositionLocalProvider(
                        LocalLocationPermissionRequest provides askForeground,
                        LocalBackgroundLocationPermissionRequest provides askBackground,
                    ) {
                        LocationMapScreen(handle.session, controller)
                    }
                }
            }
            compose.mainClock.advanceTimeBy(300)
            // Opening the map again would reset the selected mode to walking.
            compose.runOnIdle { controller.setRouteProfile(RouteProfile.DRIVING) }
            directives.forEach { directive ->
                compose.runOnIdle { current.value = directive }
                compose.mainClock.advanceTimeBy(300)
                // The clock is driven by hand: ask for a layout, then run frames until the pop-up has a place.
                compose.onRoot().fetchSemanticsNode()
                if (directive.action != null) compose.mainClock.advanceTimeUntil(5_000) {
                    requireNotNull(directive.targetId) in registry.bounds
                }
                compose.runOnIdle {
                    assertEquals(0, foreground)
                    assertEquals(0, background)
                    assertEquals(RouteProfile.DRIVING, controller.state.routeProfile)
                    if (directive.action != null) assertTrue(requireNotNull(directive.targetId) in registry.bounds)
                }
            }
            compose.runOnIdle { current.value = null }
            // Let Android lay out the closing popup between Compose frames.
            compose.mainClock.advanceTimeBy(300)
            compose.onRoot().fetchSemanticsNode()
            compose.mainClock.advanceTimeBy(300)
            compose.runOnIdle {
                assertTrue(requireNotNull(directives.last().targetId) !in registry.bounds)
                assertEquals(1, foreground)
                assertEquals(0, background)
            }
        }
    }
}
