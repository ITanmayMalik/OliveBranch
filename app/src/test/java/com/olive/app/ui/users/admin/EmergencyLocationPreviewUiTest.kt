// The emergency preview never shows another person's location, reports a failed feed and stops listening.
package com.olive.app.ui.users.admin

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.errors.errorWithReason
import com.olive.app.data.location.AdminLocationRepository
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mockConstruction
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class EmergencyLocationPreviewUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun otherPeopleAreFilteredOutAndFailuresAreShown() {
        lateinit var update: (List<MapLocationPoint>) -> Unit
        lateinit var failure: (Throwable) -> Unit
        var closed = 0
        createUiTestSession(role = AccountRole.ADMIN, localMode = false).use { handle ->
            mockConstruction(AdminLocationRepository::class.java) { repository, _ ->
                doAnswer { call ->
                    update = call.getArgument(0)
                    failure = call.getArgument(1)
                    ChatSubscription { closed++ }
                }.`when`(repository).observe(
                    any<(List<MapLocationPoint>) -> Unit>() ?: {},
                    any<(Throwable) -> Unit>() ?: {},
                )
            }.use {
                var shown by mutableStateOf(true)
                compose.setContent {
                    OliveUiTestHost { if (shown) EmergencyLocationPreview(handle.session, "requester") }
                }
                val none = context.getString(R.string.emergency_response_no_location)
                // Still loading: nothing is claimed yet.
                compose.onNodeWithText(none).assertDoesNotExist()

                compose.runOnIdle {
                    update(listOf(MapLocationPoint("someone_else", "Other", 53.5, -113.5, 1L, true)))
                }
                compose.onNodeWithText(none).assertExists()

                val problem = IllegalStateException("Synthetic feed failure")
                compose.runOnIdle { failure(problem) }
                compose.onNodeWithText(context.errorWithReason(R.string.err_location_load, problem)).assertExists()

                compose.runOnIdle { shown = false }
                compose.runOnIdle { assertEquals(1, closed) }
            }
        }
    }
}
