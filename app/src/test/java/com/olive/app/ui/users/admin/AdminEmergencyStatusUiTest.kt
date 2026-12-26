// Verifies the administrator emergency tabs and that the dashboard never calls unknown alert data all clear.
package com.olive.app.ui.users.admin

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.EmergencyAlert
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class AdminEmergencyStatusUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    private fun text(id: Int) = context.getString(id)

    @Test
    fun activeAndResolvedTabsShowOnlyTheirOwnAlerts() {
        val alerts = listOf(
            EmergencyAlert("open", "u1", "Open Person", 1_700_000_000_000L, ""),
            EmergencyAlert("done", "u2", "Finished Person", 1_600_000_000_000L, "", resolvedAt = 1_600_000_100_000L),
        )
        createUiTestSession(role = AccountRole.ADMIN).use { handle ->
            compose.setContent {
                OliveUiTestHost { EmergencyResponseScreen(handle.session, alerts, null, onBack = {}, onTrack = {}) }
            }
            val active = hasText(text(R.string.emergency_response_active)) and isSelectable()
            val resolved = hasText(text(R.string.emergency_response_resolved)) and isSelectable()

            compose.onNode(active).assertIsSelected()
            compose.onNodeWithText("Open Person").assertExists()
            compose.onNodeWithText("Finished Person").assertDoesNotExist()

            compose.onNode(resolved).performClick()
            compose.onNode(resolved).assertIsSelected()
            compose.onNodeWithText("Finished Person").assertExists()
            compose.onNodeWithText("Open Person").assertDoesNotExist()

            compose.onNode(active).performClick()
            compose.onNodeWithText("Open Person").assertExists()
            compose.onNodeWithText("Finished Person").assertDoesNotExist()
        }
    }

    @Test
    fun dashboardSaysCheckingUntilTheServerAnswers() = withDashboard { listener ->
        assertStatus(text(R.string.admin_checking_emergencies))
        assertNotAllClear()

        // A cached snapshot is not an answer from the server.
        compose.runOnUiThread { listener().onEvent(snapshot(fromCache = true), null) }
        compose.mainClock.advanceTimeBy(500)
        assertStatus(text(R.string.admin_checking_emergencies))
        assertNotAllClear()

        // Positive control: only a confirmed empty result reads as all clear.
        compose.runOnUiThread { listener().onEvent(snapshot(fromCache = false), null) }
        compose.mainClock.advanceTimeBy(500)
        assertStatus(text(R.string.admin_no_open_emergencies))
        compose.onNodeWithText(text(R.string.admin_no_open_emergencies), useUnmergedTree = true).assertExists()
    }

    @Test
    fun dashboardReportsAFailedLoadInsteadOfAllClear() = withDashboard { listener ->
        val failure = mock(FirebaseFirestoreException::class.java)
        `when`(failure.code).thenReturn(FirebaseFirestoreException.Code.PERMISSION_DENIED)
        compose.runOnUiThread { listener().onEvent(null, failure) }
        compose.mainClock.advanceTimeBy(500)
        assertStatus(
            "${text(R.string.err_alerts_refresh)} ${text(R.string.error_reason_denied)}",
        )
        assertNotAllClear()
    }

    @Test
    fun dashboardReportsAnUnansweredLoadInsteadOfAllClear() = withDashboard {
        compose.mainClock.advanceTimeBy(13_000)
        assertStatus(text(R.string.emergency_alerts_load_failed))
        assertNotAllClear()
    }

    private fun assertStatus(expected: String) {
        compose.onNodeWithContentDescription(text(R.string.admin_emergency_response), substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected))
    }

    private fun assertNotAllClear() {
        compose.onNodeWithText(text(R.string.admin_no_open_emergencies), useUnmergedTree = true).assertDoesNotExist()
    }

    private fun snapshot(fromCache: Boolean): QuerySnapshot {
        val metadata = mock(SnapshotMetadata::class.java)
        `when`(metadata.isFromCache).thenReturn(fromCache)
        val snapshot = mock(QuerySnapshot::class.java)
        `when`(snapshot.metadata).thenReturn(metadata)
        `when`(snapshot.documents).thenReturn(emptyList())
        return snapshot
    }

    /** Shows the live administrator portal with the emergency listener held by the test. */
    private fun withDashboard(body: (() -> EventListener<QuerySnapshot>) -> Unit) {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.ADMIN, localMode = false).use { handle ->
            var captured: EventListener<QuerySnapshot>? = null
            val registration = mock(ListenerRegistration::class.java)
            val reports = mock(CollectionReference::class.java)
            doAnswer { captured = it.getArgument(1); registration }
                .`when`(reports).addSnapshotListener(eq(MetadataChanges.INCLUDE), any<EventListener<QuerySnapshot>>())
            val firestore = mock(FirebaseFirestore::class.java, RETURNS_DEEP_STUBS)
            `when`(firestore.collection("emergencyReports")).thenReturn(reports)
            mockStatic(FirebaseFirestore::class.java).use { sdk ->
                sdk.`when`<FirebaseFirestore> { FirebaseFirestore.getInstance() }.thenReturn(firestore)
                compose.setContent { OliveUiTestHost { AdminPortal(handle.session) } }
                compose.mainClock.advanceTimeBy(500)
                body { checkNotNull(captured) }
            }
        }
    }
}
