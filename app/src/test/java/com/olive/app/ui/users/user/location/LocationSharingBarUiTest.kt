// The sharing line says whether location is shared, with whom and for how long, with the matching button.
package com.olive.app.ui.users.user.location

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.olive.app.R
import com.olive.app.location.LastKnownPlace
import com.olive.app.support.OliveUiTestHost
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class LocationSharingBarUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)

    // Half a minute of slack keeps the whole-minute figure steady while the test runs.
    private fun inMinutes(minutes: Int) = System.currentTimeMillis() + minutes * 60_000L + 30_000L

    private var stops = 0
    private var shares = 0
    private fun sharing(names: List<String>, expiresAt: Long, active: Boolean = true) =
        FullScreenSharing(names, expiresAt, { stops++ }, active, { shares++ })

    @Test
    fun notSharingOffersToShareAndShowsNoCountdown() {
        compose.setContent {
            OliveUiTestHost { LocationSharingBar(sharing(listOf("Sam"), inMinutes(10), active = false)) }
        }
        compose.onNodeWithText(text(R.string.maps_not_sharing)).assertExists()
        compose.onNodeWithText(text(R.string.map4_left_minutes, 10)).assertDoesNotExist()
        compose.onNodeWithTag("stop_location_sharing").assertDoesNotExist()
        compose.onNodeWithTag("open_location_sharing").performClick()
        compose.runOnIdle { assertEquals(0 to 1, stops to shares) }
    }

    @Test
    fun aKeptLastPlaceIsShownWithOneTapToRemoveIt() {
        var current by mutableStateOf(FullScreenSharing(emptyList(), 0L, { stops++ }, false, { shares++ }, LastKnownPlace.VISIBLE))
        compose.setContent { OliveUiTestHost { LocationSharingBar(current) } }
        compose.onNodeWithText(text(R.string.location_kept_visible)).assertExists()
        compose.onNodeWithTag("open_location_sharing").assertDoesNotExist()
        compose.onNodeWithTag("remove_last_known_place").performClick()
        compose.runOnIdle {
            assertEquals(1 to 0, stops to shares)
            current = FullScreenSharing(emptyList(), 0L, { stops++ }, false, { shares++ }, LastKnownPlace.REMOVING)
        }
        // Until the server confirms, the screen must not say that nothing is shared.
        compose.onNodeWithText(text(R.string.location_kept_removing)).assertExists()
        compose.onNodeWithText(text(R.string.maps_not_sharing)).assertDoesNotExist()
    }

    @Test
    fun sharingNamesThePeopleAndTheTimeLeftAndStopsInOneTap() {
        var current by mutableStateOf(sharing(listOf("Sam", "Pat"), inMinutes(150)))
        compose.setContent { OliveUiTestHost { LocationSharingBar(current) } }
        val names = listOf("Sam", "Pat").joinToString(text(R.string.maps_name_separator))
        compose.onNodeWithText(text(R.string.maps_sharing_with, names)).assertExists()
        compose.onNodeWithText(text(R.string.map4_left_hours, 2, 30)).assertExists()
        compose.onNodeWithTag("open_location_sharing").assertDoesNotExist()

        // Names may still be loading; the line must still say the location is shared.
        compose.runOnIdle { current = sharing(emptyList(), inMinutes(5)) }
        compose.onNodeWithText(text(R.string.maps_sharing_live)).assertExists()
        compose.onNodeWithText(text(R.string.map4_left_minutes, 5)).assertExists()

        compose.runOnIdle { current = sharing(emptyList(), System.currentTimeMillis() - 1_000L) }
        compose.onNodeWithText(text(R.string.map4_left_moment)).assertExists()

        compose.onNodeWithTag("stop_location_sharing").performClick()
        compose.runOnIdle { assertEquals(1 to 0, stops to shares) }
    }

    @Test
    fun largeTextStacksTheLineButKeepsTheCountdownAndStop() {
        val expires = inMinutes(20)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                OliveUiTestHost { LocationSharingBar(sharing(listOf("Sam"), expires)) }
            }
        }
        compose.onNodeWithText(text(R.string.map4_left_minutes, 20)).assertExists()
        compose.onNodeWithTag("stop_location_sharing").performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }
}
