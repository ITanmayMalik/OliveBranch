// Verifies that alert statuses move only after the server confirms, and that stale alert data never reads as all clear.
package com.olive.app.ui.users.admin

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GetTokenResult
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import com.google.firebase.FirebaseApp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.EmergencyAlert
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class AdminEmergencyFreshnessUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun text(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test
    fun resolveStaysActiveUntilTheServerConfirmsAndCanBeRetried() =
        statusChange(resolvedAt = 0L, action = R.string.emergency_response_resolve, callable = "emergencyResolve")

    @Test
    fun reopenStaysResolvedUntilTheServerConfirmsAndCanBeRetried() =
        statusChange(resolvedAt = 2_000L, action = R.string.emergency_response_reopen, callable = "emergencyReopen")

    private fun statusChange(resolvedAt: Long, action: Int, callable: String) {
        createUiTestSession(role = AccountRole.ADMIN).use { handle ->
            val user = mock(FirebaseUser::class.java)
            `when`(user.uid).thenReturn(handle.session.coverAccountId)
            `when`(user.getIdToken(anyBoolean())).thenReturn(Tasks.forResult(mock(GetTokenResult::class.java)))
            val auth = mock(FirebaseAuth::class.java)
            `when`(auth.currentUser).thenReturn(user)
            val appCheck = mock(FirebaseAppCheck::class.java)
            `when`(appCheck.getAppCheckToken(anyBoolean()))
                .thenReturn(Tasks.forResult(mock(AppCheckToken::class.java)))
            var answer = TaskCompletionSource<HttpsCallableResult>()
            val reference = mock(HttpsCallableReference::class.java)
            doAnswer { answer.task }.`when`(reference).call(any())
            val functions = mock(FirebaseFunctions::class.java)
            `when`(functions.getHttpsCallable(callable)).thenReturn(reference)
            val alerts = listOf(EmergencyAlert("a", "u", "Fixture Person", 1_000L, "", resolvedAt))

            mockStatic(FirebaseAuth::class.java).use { authSdk ->
                authSdk.`when`<FirebaseAuth> { FirebaseAuth.getInstance() }.thenReturn(auth)
                mockStatic(FirebaseAppCheck::class.java).use { checkSdk ->
                    checkSdk.`when`<FirebaseAppCheck> { FirebaseAppCheck.getInstance() }.thenReturn(appCheck)
                    // FirebaseFunctions.getInstance is a Kotlin companion call, so it is answered through the app's component.
                    val component = mock(
                        Class.forName("com.google.firebase.functions.FunctionsMultiResourceComponent"),
                        Answer<Any> { functions },
                    )
                    val app = mock(FirebaseApp::class.java, Answer<Any?> { call -> if (call.method.name == "get") component else null })
                    mockStatic(FirebaseApp::class.java).use { appSdk ->
                        appSdk.`when`<FirebaseApp> { FirebaseApp.getInstance() }.thenReturn(app)
                        compose.setContent {
                            OliveUiTestHost { EmergencyResponseScreen(handle.session, alerts, null, {}, {}) }
                        }
                        if (resolvedAt > 0L) {
                            compose.onNodeWithText(text(R.string.emergency_response_resolved)).performClick()
                        }

                        compose.onNodeWithText(text(action)).performClick()
                        compose.waitForIdle()
                        compose.onNodeWithText("Fixture Person").assertExists()
                        compose.onNodeWithText(text(R.string.handover_saving)).assertIsNotEnabled()

                        answer.setException(IllegalStateException("Synthetic failure"))
                        compose.waitForIdle()
                        compose.onNodeWithText("Fixture Person").assertExists()
                        compose.onNodeWithText(
                            "${text(R.string.err_alert_update)} ${text(R.string.error_reason_unknown)}",
                        ).assertExists()
                        compose.onNodeWithText("Synthetic failure").assertDoesNotExist()

                        answer = TaskCompletionSource()
                        compose.onNodeWithText(text(action)).assertIsEnabled().performClick()
                        compose.waitForIdle()
                        compose.onNodeWithText("Fixture Person").assertExists()

                        compose.mainClock.autoAdvance = false
                        answer.setResult(mock(HttpsCallableResult::class.java))
                        compose.mainClock.advanceTimeBy(500)
                        compose.onNodeWithText("Fixture Person").assertDoesNotExist()
                    }
                }
            }
        }
    }

    @Test
    fun emptyListThatCouldNotBeRefreshedIsNotShownAsNothingOpen() {
        createUiTestSession(role = AccountRole.ADMIN).use { handle ->
            compose.setContent {
                OliveUiTestHost {
                    EmergencyResponseScreen(
                        handle.session, emptyList(), text(R.string.emergency_alerts_load_failed), {}, {},
                    )
                }
            }
            compose.onNodeWithText(text(R.string.emergency_alerts_load_failed)).assertExists()
            compose.onNodeWithText(text(R.string.emergency_response_empty)).assertDoesNotExist()
            compose.onNodeWithText("0").assertDoesNotExist()
        }
    }

    @Test
    fun dashboardAndListReportCachedDataUntilTheServerAnswersAgain() {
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
                fun receive(fromCache: Boolean) {
                    compose.runOnUiThread { checkNotNull(captured).onEvent(snapshot(fromCache), null) }
                    compose.waitForIdle()
                    compose.mainClock.advanceTimeBy(500)
                    compose.waitForIdle()
                }

                receive(fromCache = false)
                assertStatus(text(R.string.admin_no_open_emergencies))

                receive(fromCache = true)
                assertStatus(text(R.string.emergency_alerts_load_failed))
                compose.onNodeWithText(text(R.string.admin_no_open_emergencies), useUnmergedTree = true)
                    .assertDoesNotExist()

                compose.onNodeWithContentDescription(text(R.string.admin_emergency_response), substring = true)
                    .performClick()
                compose.mainClock.advanceTimeBy(1_000)
                compose.onNodeWithText(text(R.string.emergency_alerts_load_failed)).assertExists()
                compose.onNodeWithText(text(R.string.emergency_response_empty)).assertDoesNotExist()

                receive(fromCache = false)
                compose.onNodeWithText(text(R.string.emergency_alerts_load_failed)).assertDoesNotExist()
                compose.onNodeWithText(text(R.string.emergency_response_empty)).assertExists()
            }
        }
    }

    private fun assertStatus(expected: String) {
        compose.onNodeWithContentDescription(text(R.string.admin_emergency_response), substring = true)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, expected))
    }

    private fun snapshot(fromCache: Boolean): QuerySnapshot {
        val metadata = mock(SnapshotMetadata::class.java)
        `when`(metadata.isFromCache).thenReturn(fromCache)
        val snapshot = mock(QuerySnapshot::class.java)
        `when`(snapshot.metadata).thenReturn(metadata)
        `when`(snapshot.documents).thenReturn(emptyList())
        return snapshot
    }
}
