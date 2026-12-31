// Checks that the PIN and the emergency alert can never be reached with the same gesture on a cover.
package com.olive.app.ui.covers

import androidx.compose.runtime.remember
import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.olive.app.support.OliveUiTestHost
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class CoverTitleEntryTest {
    @get:Rule
    val compose = createComposeRule()

    private var inGame by mutableStateOf(true)
    private var enabled by mutableStateOf(true)
    private var entered = 0
    private var alerts = 0
    private val title get() = compose.onNodeWithTag("park_page_title")
    private val olive get() = compose.onNodeWithTag("discreet_cover_olive")

    @Before
    fun show() = compose.setContent {
        OliveUiTestHost(privateDesign = false) {
            Column {
                CoverGameHeader(
                    title = "Level 3", tag = "park", focus = remember { FocusRequester() }, enabled = enabled, onBack = {},
                    onDoubleTap = if (inGame) ({ entered++ }) else null, onSettings = {},
                )
                DiscreetCoverEntry(enabled = true, onOpen = { entered++ }, onEmergency = { alerts++ })
            }
        }
    }

    private fun counts(pin: Int, emergency: Int) = compose.runOnIdle {
        assertEquals("PIN", pin, entered)
        assertEquals("Emergency", emergency, alerts)
    }

    @Test
    fun theNameOpensThePinWithADoubleTapAndNeverWithAHold() {
        title.performTouchInput { longClick(durationMillis = 2_500L) }
        counts(0, 0)
        title.performClick()
        compose.mainClock.advanceTimeBy(1_000L)
        title.performClick()
        compose.mainClock.advanceTimeBy(1_000L)
        counts(0, 0)
        title.performTouchInput { doubleClick() }
        counts(1, 0)
    }

    @Test
    fun theOliveKeepsItsTwoGestures() {
        olive.performTouchInput { doubleClick() }
        counts(1, 0)
        olive.performTouchInput { longClick(durationMillis = 2_500L) }
        counts(1, 1)
        // Letting go too early sends nothing.
        olive.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1_500L)
        olive.performTouchInput { up() }
        counts(1, 1)
    }

    @Test
    fun aDoubleTapOutsideAGameOrBesideTheNameDoesNothing() {
        // The free space between the name and Settings belongs to neither.
        title.performTouchInput { doubleClick(Offset(width + 60f, centerY)) }
        counts(0, 0)
        inGame = false
        compose.waitForIdle()
        title.performTouchInput { doubleClick() }
        inGame = true
        enabled = false
        compose.waitForIdle()
        title.performTouchInput { doubleClick() }
        counts(0, 0)
    }

    @Test
    fun aScreenReaderHearsOnlyAHeading() {
        title.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        title.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnLongClick))
    }
}
