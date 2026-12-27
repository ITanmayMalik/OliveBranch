package com.olive.app.ui.users.user.documents

import com.google.android.gms.tasks.Tasks
import com.google.firebase.appcheck.AppCheckToken
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GetTokenResult
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.UserProfile
import com.olive.app.data.safety.DocumentListSnapshot
import com.olive.app.data.safety.DocumentListSource
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyDocumentDataSource
import com.olive.app.support.SessionRuntimeFixture
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.anyMap
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EmergencyReportExclusionTest {
    @Test
    fun olderEmergencyPdfsAreNotPulledInAsEvidenceWhileManualIncidentAttachmentsStay() {
        SessionRuntimeFixture().use { fixture ->
            val identity = AccountIdentity("owner", "fixture_owner")
            val profile = UserProfile("fixture_owner", "Synthetic owner", "", "", "2000-01-01", "English", "", "", "")
            val context = fixture.application.applicationContext
            val auth = mock(FirebaseAuth::class.java)
            val user = mock(FirebaseUser::class.java)
            val token = mock(GetTokenResult::class.java)
            `when`(auth.currentUser).thenReturn(user)
            `when`(user.uid).thenReturn(identity.uid)
            `when`(user.getIdToken(false)).thenReturn(Tasks.forResult(token))
            val appCheck = mock(FirebaseAppCheck::class.java)
            val proof = mock(AppCheckToken::class.java)
            `when`(appCheck.getAppCheckToken(false)).thenReturn(Tasks.forResult(proof))
            val functions = mock(FirebaseFunctions::class.java)
            val start = mock(HttpsCallableReference::class.java)
            val startResult = HttpsCallableResult::class.java
                .getConstructor(Any::class.java)
                .newInstance(mapOf("recipients" to emptyList<Any>()))
            `when`(functions.getHttpsCallable("emergencyStart")).thenReturn(start)
            `when`(start.call(anyMap<String, Any>())).thenReturn(Tasks.forResult(startResult))
            val documents = mock(SafetyDocumentDataSource::class.java)
            val media = mock(MediaTransferOperations::class.java)

            val olderEmergency = SafetyDocument(
                id = "older-emergency",
                ownerUid = "owner",
                storagePath = "",
                name = "emergency-report-old-1.pdf",
                mimeType = "application/pdf",
                allowedUsers = listOf("owner"),
                evidence = true,
            )
            val olderEmergencyUpper = olderEmergency.copy(
                id = "older-emergency-upper",
                name = "EMERGENCY-REPORT-OLD-2.PDF",
            )
            val manuallyAttachedEmergency = olderEmergency.copy(
                id = "attached-emergency",
                name = "emergency-report-attached.pdf",
                evidence = false,
            )
            val normalEvidence = SafetyDocument(
                id = "normal-evidence",
                ownerUid = "owner",
                storagePath = "",
                name = "statement.pdf",
                mimeType = "application/pdf",
                allowedUsers = listOf("owner"),
                evidence = true,
            )
            val incident = PrivateEntry(
                title = "Synthetic incident",
                body = "Details",
                kind = PrivateEntryKind.Incident,
                attachmentIds = listOf(manuallyAttachedEmergency.id),
            )
            val selected = AtomicReference<Map<String, EmergencyReportMedia>>()
            val rendered = File.createTempFile("fixture-report-excl-", ".pdf", context.cacheDir)
            try {
                val controller = SafetyDocumentsController(
                    context = context,
                    scope = fixture.scope,
                    repository = documents,
                    media = media,
                    emergencyFunctions = { functions },
                    renderEmergencyReport = { _, _, _, _, files ->
                        selected.set(files)
                        rendered
                    },
                )
                controller.prepare(identity.uid)
                mockStatic(FirebaseAuth::class.java).use { authStatic ->
                    authStatic.`when`<FirebaseAuth> { FirebaseAuth.getInstance() }.thenReturn(auth)
                    mockStatic(FirebaseAppCheck::class.java).use { checkStatic ->
                        checkStatic.`when`<FirebaseAppCheck> { FirebaseAppCheck.getInstance() }.thenReturn(appCheck)
                        runBlocking {
                            `when`(documents.listFor(identity.uid)).thenReturn(
                                DocumentListSnapshot(
                                    listOf(
                                        olderEmergency,
                                        olderEmergencyUpper,
                                        manuallyAttachedEmergency,
                                        normalEvidence,
                                    ),
                                    DocumentListSource.SERVER,
                                ),
                            )
                            val done = AtomicReference<Result<Unit>>()
                            controller.createEmergencyReport(
                                identity = identity,
                                profile = profile,
                                entries = listOf(incident),
                                location = { null },
                                onFinished = done::set,
                            )
                            fixture.await {
                                mockingDetails(media).invocations.any { it.method.name == "queueFile" } ||
                                    done.get() != null
                            }
                            assertEquals(
                                setOf(manuallyAttachedEmergency.id, normalEvidence.id),
                                selected.get().keys,
                            )
                            verify(documents, never()).download(context, olderEmergency)
                            verify(documents, never()).download(context, olderEmergencyUpper)
                        }
                    }
                }
            } finally {
                rendered.delete()
            }
        }
    }
}
