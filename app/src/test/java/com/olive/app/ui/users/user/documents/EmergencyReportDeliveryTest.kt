package com.olive.app.ui.users.user.documents

import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.safety.DocumentListSnapshot
import com.olive.app.data.safety.DocumentListSource
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyDocumentDataSource
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.UserProfile
import com.olive.app.data.media.MediaRecipientAccountKeyset
import com.olive.app.data.media.MediaRecipientDeviceKey
import com.olive.app.data.media.MediaUploadRecipient
import com.olive.app.support.SessionRuntimeFixture
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EmergencyReportDeliveryTest {
    @Test
    fun cancellationDuringRenderingRemovesThePlaintextBeforeQueueing() {
        SessionRuntimeFixture().use { fixture ->
            val context = fixture.application.applicationContext
            val identity = AccountIdentity("owner", "fixture_owner")
            val profile = UserProfile("fixture_owner", "Synthetic owner", "", "", "2000-01-01", "English", "", "", "")
            val media = mock(MediaTransferOperations::class.java)
            val rendered = File.createTempFile("fixture-report-", ".pdf", context.cacheDir)
            try {
                runBlocking {
                    launch {
                        val job = checkNotNull(coroutineContext[kotlinx.coroutines.Job])
                        val controller = SafetyDocumentsController(context, fixture.scope, null, media,
                            signedInUid = { identity.uid },
                            renderEmergencyReport = { _, _, _, _, _ ->
                                job.cancel()
                                rendered
                            },
                        )
                        controller.createEmergencyReport("alert", identity, profile, emptyList(), emptyList(), { null })
                    }.join()
                }
                assertFalse(rendered.exists())
                verifyNoInteractions(media)
            } finally {
                rendered.delete()
            }
        }
    }

    @Test
    fun emergencyUploadCombinesIncidentAttachmentsAndTaggedEvidenceAndCleansUpTheReport() {
        SessionRuntimeFixture().use { fixture ->
            val identity = AccountIdentity("owner", "fixture_owner")
            val profile = UserProfile("fixture_owner", "Synthetic owner", "", "", "2000-01-01", "English", "", "", "")
            val context = fixture.application.applicationContext
            val response = mapOf(
                        "recipients" to listOf(
                            mapOf(
                                "uid" to "admin1",
                                "accountKeyset" to mapOf(
                                    "keyId" to "123e4567-e89b-42d3-a456-426614174000",
                                    "epoch" to 1,
                                    "algorithm" to "RSA-OAEP-256",
                                    "publicKey" to "admin-keyset-pub",
                                ),
                                "publicKey" to "admin-primary-pub",
                                "devices" to listOf(
                                    mapOf(
                                        "deviceId" to "admin-dev-1",
                                        "publicKey" to "admin-dev-pub",
                                        "mgf1Digest" to "SHA-256",
                                    ),
                                ),
                            ),
                        ),
                    )
            val documents = mock(SafetyDocumentDataSource::class.java)
            val media = mock(MediaTransferOperations::class.java)
            val attachment = SafetyDocument("incident-attachment", "owner", "", "Synthetic attachment.txt", "text/plain", listOf("owner"))
            val evidence = attachment.copy(id = "separate-evidence", evidence = true)
            val unrelated = attachment.copy(id = "unrelated")
            val incident = PrivateEntry(title = "Synthetic incident", body = "Details", kind = PrivateEntryKind.Incident,
                attachmentIds = listOf(attachment.id))
            val note = incident.copy(kind = PrivateEntryKind.Note, attachmentIds = listOf(unrelated.id))
            val selected = AtomicReference<Map<String, EmergencyReportMedia>>()
            val rendered = File.createTempFile("fixture-report-", ".pdf", context.cacheDir)
            try {
                val controller = SafetyDocumentsController(context, fixture.scope, documents, media,
                    signedInUid = { identity.uid },
                    renderEmergencyReport = { _, _, entries, _, files ->
                        assertEquals(listOf(incident), entries)
                        selected.set(files)
                        rendered
                    },
                )
                controller.prepare(identity.uid)
                runBlocking {
                    `when`(documents.listFor(identity.uid)).thenReturn(
                        DocumentListSnapshot(listOf(attachment, evidence, unrelated), DocumentListSource.SERVER),
                    )
                    val done = AtomicReference<Result<Unit>>()
                    fixture.scope.launch {
                        done.set(controller.createEmergencyReport("alert-id", identity, profile, listOf(incident, note),
                            parseEmergencyRecipients(response), { null }))
                    }
                    fixture.await { mockingDetails(media).invocations.any { it.method.name == "queueFile" } || done.get() != null }
                    val queue = mockingDetails(media).invocations.single { it.method.name == "queueFile" }
                    assertEquals(setOf(attachment.id, evidence.id), selected.get().keys)
                    verify(documents, never()).download(context, unrelated)
                    assertEquals("emergency-report-alert-id.pdf", queue.arguments[1])
                    assertEquals("application/pdf", queue.arguments[2])
                    assertEquals(identity, queue.arguments[3])
                    assertEquals(
                        listOf(
                            MediaUploadRecipient(
                                uid = "admin1",
                                accountKeyset = MediaRecipientAccountKeyset(
                                    keyId = "123e4567-e89b-42d3-a456-426614174000",
                                    epoch = 1L,
                                    algorithm = "RSA-OAEP-256",
                                    publicKey = "admin-keyset-pub",
                                ),
                                publicKey = "admin-primary-pub",
                                devices = listOf(
                                    MediaRecipientDeviceKey("admin-dev-1", "admin-dev-pub", "SHA-256"),
                                ),
                            ),
                        ),
                        queue.arguments[10],
                    )
                    @Suppress("UNCHECKED_CAST")
                    (queue.arguments[9] as (String) -> Unit)("Synthetic upload rejected")
                    fixture.await { done.get() != null }
                    assertEquals("Synthetic upload rejected", done.get().exceptionOrNull()?.message)
                    assertFalse(rendered.exists())
                    assertFalse(controller.state.loading)
                }
            } finally {
                rendered.delete()
            }
        }
    }

}
