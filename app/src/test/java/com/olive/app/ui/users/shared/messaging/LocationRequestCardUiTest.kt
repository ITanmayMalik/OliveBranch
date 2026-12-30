// The request card shares nothing without a choice, and the person who asked never sees an answer.
package com.olive.app.ui.users.shared.messaging

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.olive.app.R
import com.olive.app.support.OliveUiTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class LocationRequestCardUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)

    @Test
    fun bothWaysToShareExplainThemselvesFirstAndNotNowSharesNothing() {
        val shared = mutableListOf<Long>()
        var notNow = 0
        var state by mutableStateOf(LocationRequestState.OPEN)
        compose.setContent {
            OliveUiTestHost { ReceivedLocationRequest("Sam", state, null, { shared += it }, { notNow++ }, {}, inWindow = true) }
        }
        compose.onNodeWithTag("location_request_timed").performClick()
        compose.onNodeWithTag("location_kept_notice").assertExists()
        compose.runOnIdle { assertTrue(shared.isEmpty()) }
        compose.onNodeWithText(text(R.string.location_one_hour)).performScrollTo().performClick()
        compose.onNodeWithTag("location_request_always").performClick()
        compose.onNodeWithText(text(R.string.location_always_ask, "Sam")).assertExists()
        compose.runOnIdle { assertEquals(listOf(3_600_000L), shared) }
        compose.onNodeWithText(text(R.string.cancel)).performClick()
        compose.onNodeWithTag("location_request_not_now").performClick()
        compose.runOnIdle {
            assertEquals(1, notNow)
            assertEquals(listOf(3_600_000L), shared)
            state = LocationRequestState.ALREADY_SHARING
        }
        compose.onNodeWithText(text(R.string.location_request_already, "Sam")).assertExists()
        for (tag in listOf("timed", "always", "not_now")) compose.onNodeWithTag("location_request_$tag").assertDoesNotExist()
        compose.runOnIdle { state = LocationRequestState.CLOSED }
        compose.onNodeWithTag("location_request_timed").assertDoesNotExist()
    }

    @Test
    fun theSenderSeesOnlyRequestedAndCannotAskTwice() {
        var open by mutableStateOf(false)
        var sent = 0
        compose.setContent {
            OliveUiTestHost {
                SentLocationRequest {}
                LocationRequestDialog("Alex", open, {}) { sent++ }
            }
        }
        compose.onNodeWithText(text(R.string.location_request_sent)).assertExists()
        compose.onNodeWithTag("location_request_send").performClick()
        compose.runOnIdle { assertEquals(1, sent); open = true }
        compose.onNodeWithText(text(R.string.location_request_already_asked)).assertExists()
        compose.onNodeWithTag("location_request_send").assertDoesNotExist()
    }

    @Test
    fun answersStayWithTheAccountOnThisPhone() {
        LocationRequestAnswers.remember(context, "a", "m1")
        LocationRequestAnswers.remember(context, "a", "m2")
        assertTrue(LocationRequestAnswers.answered(context, "a", "m1"))
        assertFalse(LocationRequestAnswers.answered(context, "b", "m1"))
    }
}
