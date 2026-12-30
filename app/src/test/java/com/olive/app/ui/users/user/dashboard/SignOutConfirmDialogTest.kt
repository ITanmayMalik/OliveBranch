package com.olive.app.ui.users.user.dashboard

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.olive.app.R
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.checkin.SavedCheckIn
import com.olive.app.location.LiveLocationCleanup
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SignOutConfirmDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun cancelNeverSignsOutAndConfirmDoesOnce() {
        var signedOut = 0
        var closed = 0
        compose.setContent { SignOutConfirmDialog({ signedOut++ }) { closed++ } }
        compose.onNodeWithTag("sign_out_cancel").performClick()
        compose.runOnIdle {
            assertEquals(0, signedOut)
            assertEquals(1, closed)
        }
        compose.onNodeWithTag("sign_out_confirm").performClick()
        compose.runOnIdle { assertEquals(1, signedOut) }
    }

    @Test
    fun aPlaceThatCouldNotBeRemovedAsksAgainAndKeepsTheAlertWarning() {
        val app = RuntimeEnvironment.getApplication()
        val shares = app.getSharedPreferences("olive_location_sharing", 0)
        shares.edit().putLong("live_kept_owner", 5L).commit()
        // Signed in for the question only. The removal then finds nobody signed in, so it is never confirmed.
        val answers = ArrayDeque(listOf("owner"))
        LiveLocationCleanup.signedInUid = { synchronized(answers) { answers.removeFirstOrNull() } }
        try {
            var signedOut = 0
            var closed = 0
            compose.setContent { SignOutConfirmDialog({ signedOut++ }) { closed++ } }
            compose.onNodeWithTag("sign_out_location").assertDoesNotExist()
            compose.onNodeWithTag("sign_out_confirm").performClick()
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText(app.getString(R.string.sign_out_anyway)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(app.getString(R.string.sign_out_location_unconfirmed)).assertExists()
            compose.runOnIdle { assertEquals(0 to 0, signedOut to closed) }
            compose.onNodeWithText(app.getString(R.string.sign_out_stay)).performClick()
            compose.runOnIdle { assertEquals(0 to 1, signedOut to closed) }
            compose.onNodeWithTag("sign_out_confirm").performClick()
            compose.runOnIdle { assertEquals(1, signedOut) }
        } finally {
            LiveLocationCleanup.signedInUid = { null }
            shares.edit().clear().commit()
        }
    }

    @Test
    fun aRunningCheckInTimerIsMentionedOnlyWhileItRuns() {
        val app = RuntimeEnvironment.getApplication()
        CheckInStore.save(app, SavedCheckIn("timer", "owner", Long.MAX_VALUE))
        var open by mutableStateOf(true)
        compose.setContent { if (open) SignOutConfirmDialog({}) {} }
        compose.onNodeWithTag("sign_out_check_in").assertIsDisplayed()
        compose.runOnIdle { open = false; CheckInStore.clear(app, "timer") }
        compose.runOnIdle { open = true }
        compose.onNodeWithTag("sign_out_check_in").assertDoesNotExist()
    }
}
