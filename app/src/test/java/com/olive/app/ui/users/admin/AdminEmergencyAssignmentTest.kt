// Verifies who is shown as working on an emergency, which actions each administrator has, and when an alert returns.
package com.olive.app.ui.users.admin

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.EmergencyAlert
import com.olive.app.ui.session.EmergencyAssignment
import com.olive.app.ui.session.assignmentError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h1800dp")
class AdminEmergencyAssignmentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    private fun shown(id: Int, vararg values: Any) = compose.onNodeWithText(context.getString(id, *values)).assertExists()
    private fun hidden(id: Int) = compose.onNodeWithText(context.getString(id)).assertDoesNotExist()

    @Test
    fun eachAdministratorSeesWhoHasItAndOnlyTheActionsTheyCanUse() {
        createUiTestSession(role = AccountRole.ADMIN).use { handle ->
            val me = checkNotNull(handle.session.coverAccountId)
            val alert = EmergencyAlert("a", "owner", "Jordan Doe", 1_700_000_000_000L, "")
            var state by mutableStateOf(EmergencyAssignments())
            compose.setContent {
                OliveUiTestHost { EmergencyResponseScreen(handle.session, listOf(alert), null, {}, {}, state) }
            }
            fun show(assignment: EmergencyAssignment?) {
                compose.runOnUiThread { state = EmergencyAssignments(listOfNotNull(assignment).associateBy { it.id }) }
                compose.waitForIdle()
            }
            val since = 1_700_000_000_000L
            val asked = since + 1_800_000L

            shown(R.string.emergency_assign_checking)
            hidden(R.string.emergency_assign_nobody)

            show(null)
            shown(R.string.emergency_assign_nobody)
            compose.onNodeWithText(context.getString(R.string.emergency_assign_take)).assertHeightIsAtLeast(48.dp)
            hidden(R.string.emergency_assign_back)

            show(EmergencyAssignment("a", uid = "other", name = "Ana", since = since))
            shown(R.string.emergency_assign_other, "Ana", assignmentTime(since))
            hidden(R.string.emergency_assign_take)
            hidden(R.string.emergency_assign_back)
            // Any administrator can still resolve it.
            shown(R.string.emergency_response_resolve)

            show(EmergencyAssignment("a", uid = "other", name = "Ana", since = since, askedAt = asked))
            hidden(R.string.emergency_assign_question)
            hidden(R.string.emergency_assign_take)

            show(EmergencyAssignment("a", uid = "other", name = "Ana", since = since, askedAt = asked, unanswered = true))
            shown(R.string.emergency_assign_unanswered_other, "Ana")
            shown(R.string.emergency_assign_take)

            show(EmergencyAssignment("a", uid = me, name = "Me", since = since))
            shown(R.string.emergency_assign_mine, assignmentTime(since))
            shown(R.string.emergency_assign_back)
            hidden(R.string.emergency_assign_still)

            show(EmergencyAssignment("a", uid = me, name = "Me", since = since, askedAt = asked, answerBy = asked + 600_000L))
            shown(R.string.emergency_assign_question)
            shown(R.string.emergency_assign_question_until, assignmentTime(asked + 600_000L))
            shown(R.string.emergency_assign_still)
            shown(R.string.emergency_assign_back)

            compose.runOnUiThread { state = EmergencyAssignments(failed = true) }
            compose.waitForIdle()
            shown(R.string.emergency_assign_load_failed)
            hidden(R.string.emergency_assign_nobody)
            // The server decides, so a failed list never blocks taking it.
            shown(R.string.emergency_assign_take)
        }
    }

    @Test
    fun aSuggestionIsNotAResponseAndTakingAnUnreadableReportWarnsFirst() {
        createUiTestSession(role = AccountRole.ADMIN).use { handle ->
            val me = checkNotNull(handle.session.coverAccountId)
            var assignment by mutableStateOf(EmergencyAssignment("a", suggestedUid = "ben", suggestedName = "Ben",
                readers = mapOf("ben" to "Ben", "cat" to "Cat")))
            compose.setContent {
                OliveUiTestHost { EmergencyAssignmentPanel(handle.session, "a", EmergencyAssignments(mapOf("a" to assignment))) }
            }
            fun show(value: EmergencyAssignment) {
                compose.runOnUiThread { assignment = value }
                compose.waitForIdle()
            }
            shown(R.string.emergency_assign_nobody)
            shown(R.string.emergency_assign_suggested, "Ben")
            shown(R.string.emergency_assign_cannot_open, "Ben, Cat")
            hidden(R.string.emergency_assign_warning)

            compose.onNodeWithText(context.getString(R.string.emergency_assign_take)).performClick()
            shown(R.string.emergency_assign_warning)
            shown(R.string.emergency_assign_take_anyway)
            compose.onNodeWithText(context.getString(R.string.cancel)).performClick()
            hidden(R.string.emergency_assign_warning)
            shown(R.string.emergency_assign_take)

            show(EmergencyAssignment("a", suggestedUid = me, suggestedName = "Me", readers = mapOf(me to "Me")))
            shown(R.string.emergency_assign_suggested_you)
            hidden(R.string.emergency_assign_nobody_opens)

            show(EmergencyAssignment("a", readers = emptyMap()))
            shown(R.string.emergency_assign_nobody_opens)

            // Not known, for example for an older request: nothing is claimed.
            show(EmergencyAssignment("a"))
            hidden(R.string.emergency_assign_nobody_opens)

            show(EmergencyAssignment("a", uid = "cat", name = "Cat", since = 1L, suggestedUid = "ben", suggestedName = "Ben"))
            compose.onNodeWithText(context.getString(R.string.emergency_assign_suggested, "Ben")).assertDoesNotExist()
        }
    }

    @Test
    fun closingAnAlertHidesOnlyThatRound() {
        val waiting = EmergencyAssignment("a")
        assertEquals("a", emergencyPopupKey("a", null, "me", emptySet()))
        assertEquals("a", emergencyPopupKey("a", waiting, "me", emptySet()))
        assertNull(emergencyPopupKey("a", waiting, "me", setOf("a")))
        assertEquals("a#2", emergencyPopupKey("a", waiting.copy(round = 2), "me", setOf("a")))
        assertNull(emergencyPopupKey("a", waiting.copy(round = 2), "me", setOf("a", "a#2")))

        // Somebody else has it: seen once, and again only when they stopped answering.
        val taken = waiting.copy(uid = "other", round = 2)
        assertEquals("a#2", emergencyPopupKey("a", taken, "me", emptySet()))
        assertNull(emergencyPopupKey("a", taken, "me", setOf("a")))
        assertEquals("a#3", emergencyPopupKey("a", taken.copy(round = 3, unanswered = true), "me", setOf("a", "a#2")))

        // The person working on it is interrupted only by the question, each time it is asked.
        val mine = waiting.copy(uid = "me")
        assertNull(emergencyPopupKey("a", mine, "me", emptySet()))
        assertEquals("a?50", emergencyPopupKey("a", mine.copy(askedAt = 50), "me", setOf("a")))
        assertNull(emergencyPopupKey("a", mine.copy(askedAt = 50), "me", setOf("a", "a?50")))
        assertEquals("a?90", emergencyPopupKey("a", mine.copy(askedAt = 90), "me", setOf("a", "a?50")))
    }

    @Test
    fun refusalsNameWhoHasTheEmergency() {
        fun refusal(reason: String, name: String = ""): Throwable {
            val error = mock(FirebaseFunctionsException::class.java)
            `when`(error.details).thenReturn(mapOf("reason" to reason, "name" to name))
            return error
        }
        assertEquals("Someone else took it first: Ana", assignmentError(context, refusal("taken", "Ana")))
        assertEquals(context.getString(R.string.emergency_assign_moved, "Ana"), assignmentError(context, refusal("not_yours", "Ana")))
        assertEquals(context.getString(R.string.emergency_assign_released), assignmentError(context, refusal("not_yours")))
        assertEquals(context.getString(R.string.emergency_assign_resolved), assignmentError(context, refusal("resolved")))
    }
}
