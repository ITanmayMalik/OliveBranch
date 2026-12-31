package com.olive.app.ui.users.user.documents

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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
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
                    signedInUid = { identity.uid },
                    renderEmergencyReport = { _, _, _, _, files ->
                        selected.set(files)
                        rendered
                    },
                )
                controller.prepare(identity.uid)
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
                    fixture.scope.launch {
                        done.set(
                            controller.createEmergencyReport(
                                "alert", identity, profile, listOf(incident), emptyList(), { null },
                            ),
                        )
                    }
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
            } finally {
                rendered.delete()
            }
        }
    }
}
