package com.olive.app.ui.users.user.dashboard

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.olive.app.R
import com.olive.app.support.OliveUiTestHost
import com.olive.app.ui.shared.CalmBreathPattern
import com.olive.app.ui.shared.PacedBreathing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import androidx.compose.ui.test.assertTextEquals

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class CalmBreathingUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = RuntimeEnvironment.getApplication()

    /** The private app has no breathing page any more, so this drives the pacer that covers share. */
    private fun start() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OliveUiTestHost {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PacedBreathing(CalmBreathPattern, 3, "")
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
    }

    private fun phase(id: Int) {
        compose.onNodeWithTag("breathing_phase").assertTextEquals(context.getString(id))
    }

    private fun toggle() {
        compose.onNodeWithTag("breathing_toggle").performScrollTo().performClick()
        compose.mainClock.advanceTimeByFrame()
    }

    @Test
    fun threeBreathsCompleteAndAnExplicitRestartBeginsAnotherRound() {
        start()
        phase(R.string.home_breathe_in)
        compose.mainClock.advanceTimeBy(41_000)
        phase(R.string.home_breathe_out)
        compose.mainClock.advanceTimeBy(3_000)
        phase(R.string.home_breathing_complete)
        compose.mainClock.advanceTimeBy(60_000)
        phase(R.string.home_breathing_complete)
        toggle()
        phase(R.string.home_breathe_in)
        compose.mainClock.advanceTimeBy(2_000)
        phase(R.string.home_breathe_in)
    }

    @Test
    fun pauseDiscardsThePartialBreathAndResumeStartsItAgain() {
        start()
        compose.mainClock.advanceTimeBy(9_000)
        phase(R.string.home_breathe_out)
        toggle()
        phase(R.string.home_breathing_paused)
        compose.mainClock.advanceTimeBy(60_000)
        phase(R.string.home_breathing_paused)
        toggle()
        phase(R.string.home_breathe_in)
        compose.mainClock.advanceTimeBy(40_000)
        phase(R.string.home_breathe_out)
        compose.mainClock.advanceTimeBy(4_000)
        phase(R.string.home_breathing_complete)
    }
}
