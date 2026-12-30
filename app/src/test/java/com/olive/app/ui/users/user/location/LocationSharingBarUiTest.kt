// The sharing line says whether location is shared, with whom and for how long, with the matching button.
package com.olive.app.ui.users.user.location

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.olive.app.R
import com.olive.app.data.messaging.Friend
import com.olive.app.location.AlwaysShare
import com.olive.app.location.AlwaysStatus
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
        // A new share is as easy to start as removing the old place.
        compose.onNodeWithTag("open_location_sharing").performClick()
        compose.onNodeWithTag("remove_last_known_place").performClick()
        compose.runOnIdle {
            assertEquals(1 to 1, stops to shares)
            current = FullScreenSharing(emptyList(), 0L, { stops++ }, false, { shares++ }, LastKnownPlace.REMOVING)
        }
        // Until the server confirms, the screen must not say that nothing is shared.
        compose.onNodeWithText(text(R.string.location_kept_removing)).assertExists()
        compose.onNodeWithText(text(R.string.maps_not_sharing)).assertDoesNotExist()
    }

    private fun always(status: AlwaysStatus, updatedAt: Long = System.currentTimeMillis()) =
        AlwaysLine(listOf("Alex"), status, updatedAt) { stops++ }

    @Test
    fun aTimeForOneContactIsNeverCalledAlways() {
        val end = System.currentTimeMillis() + 60 * 60_000L
        var line by mutableStateOf(AlwaysLine(listOf("Alex"), AlwaysStatus.ON, System.currentTimeMillis(), end) { stops++ })
        var short = ""
        var time = ""
        compose.setContent {
            OliveUiTestHost {
                short = shortSharingText(AlwaysShare("alex", AlwaysStatus.ON, 1L, "id", end))
                time = formatShareTime(end)
                LocationSharingBar(FullScreenSharing(emptyList(), 0L, {}, false, { shares++ }, always = listOf(line)))
            }
        }
        compose.onNodeWithText(text(R.string.location_always_on, "Alex")).assertDoesNotExist()
        compose.runOnIdle { assertEquals(text(R.string.location_short_until, time), short) }
        compose.onNodeWithText(text(R.string.location_until_on, "Alex", time)).assertExists()
        // After the end the kept place is named, with one tap to remove it.
        compose.runOnIdle { line = AlwaysLine(listOf("Alex"), AlwaysStatus.ENDED, 1L, end) { stops++ } }
        compose.onNodeWithText(text(R.string.location_ended, "Alex")).assertExists()
        compose.onNodeWithText(text(R.string.location_kept_remove)).performClick()
        compose.runOnIdle { assertEquals(1, stops) }
    }

    @Test
    fun alwaysOnIsVisibleNeverCalledNotSharingAndEndsWithOneTap() {
        var current by mutableStateOf(always(AlwaysStatus.ON))
        compose.setContent {
            OliveUiTestHost {
                LocationSharingBar(FullScreenSharing(emptyList(), 0L, {}, false, { shares++ }, always = listOf(current)))
            }
        }
        compose.onNodeWithText(text(R.string.location_always_on, "Alex")).assertExists()
        compose.onNodeWithText(text(R.string.maps_not_sharing)).assertDoesNotExist()
        compose.onNodeWithTag("open_location_sharing").performClick()
        compose.onNodeWithTag("location_always_turn_off").performClick()
        compose.runOnIdle {
            assertEquals(1 to 1, stops to shares)
            current = always(AlwaysStatus.PAUSED, 0L)
        }
        compose.onNodeWithText(text(R.string.location_always_on, "Alex")).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.location_always_paused, "Alex")).assertExists()
        compose.onNodeWithText(text(R.string.location_always_nothing_sent)).assertExists()
        compose.runOnIdle { current = always(AlwaysStatus.REMOVING) }
        compose.onNodeWithText(text(R.string.location_always_removing_help)).assertExists()
        compose.onNodeWithTag("location_always_turn_off").assertDoesNotExist()
    }

    @Test
    fun theSwitchAsksBeforeTurningOnAndTurnsOffAtOnce() {
        val friend = Friend("friendship", "alex", "alex_s")
        var asked = 0
        var turnedOff = 0
        var share by mutableStateOf<AlwaysShare?>(null)
        compose.setContent {
            OliveUiTestHost {
                LocationShareFriendPicker(
                    "owner", listOf(friend), emptyMap(), emptySet(), true, { _, _ -> shares++ },
                    AlwaysToggles(listOfNotNull(share).associateBy { it.contactUid }, true, null, { asked++ }, { turnedOff++ }),
                )
            }
        }
        compose.onNodeWithTag("location_always_alex").performClick()
        compose.runOnIdle {
            assertEquals(1 to 0, asked to turnedOff)
            share = AlwaysShare("alex", AlwaysStatus.ON, 1L, "id")
        }
        compose.onNodeWithText(text(R.string.location_always_short_on)).assertExists()
        // Someone who is always on cannot also be picked for a timed share.
        compose.onNodeWithTag("location_friend_alex").assertIsNotEnabled()
        compose.onNodeWithTag("location_always_alex").performClick()
        compose.runOnIdle { assertEquals(1 to 1, asked to turnedOff); assertEquals(0, shares) }
    }

    @Test
    fun theQuestionSaysWhatARestartDoes() {
        compose.setContent { OliveUiTestHost { AlwaysShareDialog("Alex", {}, { shares++ }) } }
        compose.onNodeWithText(text(R.string.location_always_ask_restart_stops)).assertExists()
        compose.onNodeWithTag("location_always_confirm").performClick()
        compose.runOnIdle { assertEquals(1, shares) }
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
