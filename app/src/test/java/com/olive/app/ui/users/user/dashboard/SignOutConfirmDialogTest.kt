package com.olive.app.ui.users.user.dashboard

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.checkin.SavedCheckIn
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
