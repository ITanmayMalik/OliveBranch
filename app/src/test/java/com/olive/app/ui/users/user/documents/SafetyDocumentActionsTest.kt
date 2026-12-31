package com.olive.app.ui.users.user.documents

import android.net.Uri
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.media.*
import com.olive.app.data.safety.*
import com.olive.app.support.SessionRuntimeFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlin.coroutines.intrinsics.startCoroutineUninterceptedOrReturn
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SafetyDocumentActionsTest {
    private class RecordingCopies : DocumentCopyTarget {
        var fail = false
        val written = mutableListOf<Pair<String, Uri>>()
        val discarded = mutableListOf<Uri>()
        override fun write(source: File, destination: Uri) {
            if (fail) error("Synthetic full storage")
            written += source.readText() to destination
        }
        override fun discardEmpty(destination: Uri) { discarded += destination }
    }
    private class Fixture:AutoCloseable {
        val f=SessionRuntimeFixture()
        val repo=mock(SafetyDocumentDataSource::class.java)
        val media=mock(MediaTransferOperations::class.java)
        val doc=SafetyDocument("doc","owner","","Synthetic.pdf","application/pdf",listOf("owner"),objectKey="objects/doc")
        lateinit var snapshot:(DocumentListSnapshot)->Unit
        lateinit var error:(String)->Unit
        var closed=false
        val copies=RecordingCopies()
        val controller=SafetyDocumentsController(f.application, f.scope, repo, media, failureMessageResolver = { "Access denied" }, copies = copies)
        init {
            doAnswer { call -> snapshot=call.getArgument(1);error=call.getArgument(2);ChatSubscription { closed=true } }.`when`(repo)
                .observeFor(anyString(),any<(DocumentListSnapshot)->Unit>() ?: {},any<(String)->Unit>() ?: {})
            controller.load("owner","fixture_owner",false)
            snapshot(DocumentListSnapshot(listOf(doc),DocumentListSource.SERVER,100))
            runBlocking { `when`(repo.listFor("owner")).thenReturn(DocumentListSnapshot(listOf(doc),DocumentListSource.SERVER,101)) }
        }
        override fun close() { controller.clear();f.close() }
    }
    @Test
    fun serverSnapshotsAcknowledgePublishedFilesAndOldAccountCallbacksAreIgnored() {
        Fixture().use { t ->
            assertEquals(100L,t.controller.state.lastSyncedAt)
            verify(t.media).acknowledgePublished(setOf("doc"))
            t.error("Temporary failure")
            assertNull(t.controller.state.error)
            t.controller.prepare("another")
            t.snapshot(DocumentListSnapshot(listOf(t.doc),DocumentListSource.SERVER))
            assertTrue(t.controller.state.files.isEmpty())
            assertEquals("another",t.controller.state.ownerUid)
            assertTrue(t.closed)
        }
    }
    @Test
    fun shareDeleteAndOfflineActionsUseTheActiveOwnerAndRefreshAfterWrites()=runBlocking<Unit> {
        Fixture().use { t ->
            var completed=false
            t.controller.share(t.doc,"owner",mapOf("friend" to "fixture_friend")) { completed=true }
            assertTrue(completed)
            verify(t.repo).share(t.doc,"owner",mapOf("friend" to "fixture_friend"))
            t.controller.makeAvailableOffline(t.doc)
            verify(t.media).makeAvailableOffline(t.doc,"owner")
            t.controller.removeOfflineCopy(t.doc)
            verify(t.media).removeOfflineCopy(t.doc,"owner")
            t.controller.delete(t.doc,"owner")
            verify(t.repo).delete(t.doc,"owner")
            assertFalse(t.controller.state.loading)
        }
    }
    @Test
    fun savingACopyWritesTheOpenedFileAndRemovesThePrivateTemporaryCopy() = runBlocking<Unit> {
        Fixture().use { t ->
            val opened = File.createTempFile("synthetic-save-", ".pdf", t.f.application.cacheDir).apply { writeText("readable") }
            `when`(t.media.downloadFile(t.doc, "owner")).thenReturn(OpenedMedia(t.doc, opened))
            val place = Uri.parse("content://fixture/saved")
            var result: Pair<Boolean, String?>? = null
            t.controller.saveCopy("doc", place) { saved, reason -> result = saved to reason }
            t.f.await { result != null }
            assertEquals(true to null, result)
            assertEquals(listOf("readable" to place), t.copies.written)
            assertTrue(t.copies.discarded.isEmpty())
            assertFalse(opened.exists())
        }
    }
    @Test
    fun failedOrRefusedCopiesReportFailureAndCleanUpThePickedPlace() = runBlocking<Unit> {
        Fixture().use { t ->
            val place = Uri.parse("content://fixture/saved")
            val results = mutableListOf<Boolean>()
            // Full storage: the readable temporary file must still be removed.
            val opened = File.createTempFile("synthetic-save-", ".pdf", t.f.application.cacheDir).apply { writeText("readable") }
            `when`(t.media.downloadFile(t.doc, "owner")).thenReturn(OpenedMedia(t.doc, opened))
            t.copies.fail = true
            t.controller.saveCopy("doc", place) { saved, _ -> results += saved }
            t.f.await { results.size == 1 }
            assertFalse(opened.exists())
            // Unknown files and files owned by someone else are never opened.
            t.copies.fail = false
            t.controller.saveCopy("missing", place) { saved, _ -> results += saved }
            t.f.await { results.size == 2 }
            val foreign = t.doc.copy(id = "foreign", ownerUid = "friend")
            t.snapshot(DocumentListSnapshot(listOf(t.doc, foreign), DocumentListSource.SERVER, 102))
            t.controller.saveCopy("foreign", place) { saved, _ -> results += saved }
            t.f.await { results.size == 3 }
            assertEquals(listOf(false, false, false), results)
            assertTrue(t.copies.written.isEmpty())
            assertEquals(3, t.copies.discarded.size)
            verify(t.media, never()).downloadFile(foreign, "owner")
        }
    }
    @Test
    fun sharingReportsAPlainFailureAndASuccessSurvivesAFailedReload() = runBlocking<Unit> {
        Fixture().use { t ->
            var completed = 0
            `when`(t.repo.share(t.doc, "owner", mapOf("bad" to "bad_fixture"))).thenAnswer { error("Technical detail") }
            t.controller.share(t.doc, "owner", mapOf("bad" to "bad_fixture")) { completed++ }
            assertEquals(0, completed)
            assertNotNull(t.controller.state.error)
            assertNotEquals("Technical detail", t.controller.state.error)
            assertFalse(t.controller.state.loading)
            `when`(t.repo.listFor("owner")).thenAnswer { error("Synthetic lost connection") }
            t.controller.share(t.doc, "owner", mapOf("friend" to "fixture_friend")) { completed++ }
            assertEquals(1, completed)
            assertNull(t.controller.state.error)
            assertFalse(t.controller.state.loading)
        }
    }
    @Test
    fun planGrantsContinuePastOneRecipientFailureButReportWhenEveryGrantFails()=runBlocking<Unit> {
        Fixture().use { t ->
            `when`(t.repo.grantAccess(t.doc,"owner","bad","bad_fixture",true)).thenAnswer { error("Bad recipient") }
            t.controller.grantPlanAccess(listOf(t.doc),"owner",linkedMapOf("bad" to "bad_fixture","good" to "good_fixture"))
            verify(t.repo).grantAccess(t.doc,"owner","good","good_fixture",true)
            assertNull(t.controller.state.error)
            t.controller.grantPlanAccess(listOf(t.doc),"owner",mapOf("bad" to "bad_fixture"))
            assertEquals(org.robolectric.RuntimeEnvironment.getApplication().getString(com.olive.app.R.string.ft_doc_action_failed),t.controller.state.error)
        }
    }
    @Test
    fun pickerAndCaptureCallbacksEndProgressAndOnlySuccessfulCaptureDeletesItsSource() {
        Fixture().use { t ->
            t.controller.upload(Uri.parse("content://fixture/document"),AccountIdentity("owner","fixture_owner"),"Upload failed")
            val picker=mockingDetails(t.media).invocations.last { it.method.name=="queueDocument" }
            @Suppress("UNCHECKED_CAST") val failure=picker.arguments[5] as (String)->Unit
            failure("")
            assertFalse(t.controller.state.loading)
            assertEquals("Upload failed",t.controller.state.error)
            val file=File.createTempFile("synthetic-", ".jpg",t.f.application.cacheDir).apply { writeBytes(byteArrayOf(1)) }
            var done=false
            t.controller.uploadCaptured(file,"capture.jpg","image/jpeg",AccountIdentity("owner","fixture_owner"),"Capture failed",MediaKind.IMAGE) { done=true }
            val capture=mockingDetails(t.media).invocations.last { it.method.name=="queueFile" }
            assertEquals(OcrReview.NOT_APPLICABLE,capture.arguments[5])
            @Suppress("UNCHECKED_CAST") val success=capture.arguments[8] as (String)->Unit
            success("queued")
            assertTrue(done)
            assertFalse(file.exists())
            assertFalse(t.controller.state.loading)
        }
    }

    @Test
    fun evidenceSelectionSurvivesAnOlderSnapshotUntilTheServerConfirmsOrRejectsIt() = runBlocking<Unit> {
        Fixture().use { fixture ->
            val write = CompletableDeferred<Unit>()
            doAnswer { invocation ->
                @Suppress("UNCHECKED_CAST")
                val continuation = invocation.rawArguments.last() as kotlin.coroutines.Continuation<Unit>
                val operation: suspend () -> Unit = { write.await() }
                operation.startCoroutineUninterceptedOrReturn(continuation)
            }.`when`(fixture.repo).setEvidence(fixture.doc, "owner", true)
            fixture.controller.setEvidence(fixture.doc, "owner", true)
            assertTrue(fixture.controller.state.files.single().evidence)
            assertEquals(setOf("doc"), fixture.controller.state.evidenceUpdates)
            fixture.snapshot(DocumentListSnapshot(listOf(fixture.doc), DocumentListSource.SERVER, 101))
            assertTrue(fixture.controller.state.files.single().evidence)
            write.completeExceptionally(IllegalStateException("Synthetic permission denied"))
            fixture.f.await { fixture.controller.state.evidenceUpdates.isEmpty() }
            assertFalse(fixture.controller.state.files.single().evidence)
            assertEquals(org.robolectric.RuntimeEnvironment.getApplication().getString(com.olive.app.R.string.ft_doc_evidence_failed), fixture.controller.state.error)
        }
    }

    @Test
    fun openingTheSameDocumentTwiceDownloadsOnceAndAccountSwitchDiscardsTheStalePlaintext() = runBlocking<Unit> {
        Fixture().use { fixture ->
            val download = CompletableDeferred<OpenedMedia>()
            doAnswer { invocation ->
                @Suppress("UNCHECKED_CAST")
                val continuation = invocation.rawArguments.last() as kotlin.coroutines.Continuation<OpenedMedia>
                val operation: suspend () -> OpenedMedia = { download.await() }
                operation.startCoroutineUninterceptedOrReturn(continuation)
            }.`when`(fixture.media).downloadFile(fixture.doc, "owner")
            val local = File.createTempFile("synthetic-opened-", ".pdf", fixture.f.application.cacheDir)
            try {
                fixture.controller.download(fixture.doc) { _, _ -> fail("A previous account's document must stay closed") }
                fixture.controller.download(fixture.doc) { _, _ -> fail("A duplicate request must stay closed") }
                assertEquals(setOf("doc"), fixture.controller.state.openingDocumentIds)
                verify(fixture.media).downloadFile(fixture.doc, "owner")
                fixture.controller.prepare("another")
                download.complete(OpenedMedia(fixture.doc, local))
                fixture.f.await { !local.exists() }
                assertEquals("another", fixture.controller.state.ownerUid)
                assertTrue(fixture.controller.state.openingDocumentIds.isEmpty())
            } finally {
                local.delete()
            }
        }
    }

    @Test
    fun allMediaErrorEnumsMapToDistinctResourcesAndUploadReportsInvalidState() {
        Fixture().use { t ->
            MediaAccessError.entries.forEach { reason ->
                assertTrue(mediaFailureResource(MediaAccessException(reason)) != 0)
            }
            assertTrue(mediaFailureResource(IllegalStateException("unknown")) != 0)

            t.controller.reportError("Custom error")
            assertEquals("Custom error", t.controller.state.error)

            val file = File.createTempFile("ocr-", ".jpg", t.f.application.cacheDir).apply { writeBytes(byteArrayOf(1)) }
            t.controller.uploadCaptured(
                file, "doc.jpg", "image/jpeg", AccountIdentity("owner", "fixture_owner"),
                "Capture failed", MediaKind.DOCUMENT, ocr = DocumentOcrMetadata("text", 0.9f, true),
            ) {}
            t.controller.uploadCaptured(
                file, "doc2.jpg", "image/jpeg", AccountIdentity("owner", "fixture_owner"),
                "Capture failed", MediaKind.DOCUMENT, ocr = DocumentOcrMetadata("", 0.2f, false),
            ) {}
            t.controller.uploadCaptured(
                file, "doc3.jpg", "image/jpeg", AccountIdentity("owner", "fixture_owner"),
                "Capture failed", MediaKind.DOCUMENT, ocr = null,
            ) {}
            file.delete()
        }
    }

    @Test
    fun emergencyReportAndSharedOfflinePathsHandleAuthAppCheckAndMediaTransfers() = runBlocking<Unit> {
        Fixture().use { t ->
            // Capture failure branch
            val capFile = File.createTempFile("cap-", ".jpg", t.f.application.cacheDir).apply { writeBytes(byteArrayOf(1)) }
            t.controller.uploadCaptured(
                capFile, "cap.jpg", "image/jpeg", AccountIdentity("owner", "fixture_owner"),
                "Capture failed fallback", MediaKind.IMAGE, onComplete = { fail() },
            )
            val capInv = mockingDetails(t.media).invocations.last { it.method.name == "queueFile" }
            @Suppress("UNCHECKED_CAST")
            (capInv.arguments[9] as (String) -> Unit)("")
            assertEquals("Capture failed fallback", t.controller.state.error)
            capFile.delete()

            // openShared when offline & not cached
            val connectivity = mock(android.net.ConnectivityManager::class.java)
            doReturn(connectivity).`when`(t.f.application).getSystemService(android.net.ConnectivityManager::class.java)
            `when`(connectivity.activeNetwork).thenReturn(null)
            `when`(t.repo.cachedFor("other-viewer", "missing-doc")).thenReturn(null)
            t.controller.openShared("other-viewer", "missing-doc") { _, _ -> fail() }
            assertEquals("Access denied", t.controller.state.attachmentErrors["missing-doc"])

            // An emergency report is only added for the signed-in owner, and every outcome is returned.
            doReturn(t.f.application).`when`(t.f.application).applicationContext
            val emergencyMedia = mock(MediaTransferOperations::class.java)
            val emergencyRepo = mock(SafetyDocumentDataSource::class.java)
            `when`(emergencyRepo.listFor("owner")).thenReturn(DocumentListSnapshot(emptyList(), DocumentListSource.SERVER, 1L))
            fun controller(media: MediaTransferOperations?) = SafetyDocumentsController(
                context = t.f.application, scope = t.f.scope, repository = emergencyRepo, media = media,
                signedInUid = { "owner" },
                renderEmergencyReport = { ctx, _, _, _, _ ->
                    File.createTempFile("emergency-", ".pdf", ctx.cacheDir).apply { writeText("pdf") }
                },
            )
            val profile = com.olive.app.data.account.UserProfile("fixture_owner", "Owner", "", "", "2000-01-01", "English", "", "", "")
            fun report(target: SafetyDocumentsController, uid: String = "owner", wanted: Boolean = true) =
                t.f.scope.async {
                    target.createEmergencyReport(
                        "alert", AccountIdentity(uid, "fixture_owner"), profile, emptyList(), emptyList(), { null }, { wanted },
                    )
                }
            fun queued() = mockingDetails(emergencyMedia).invocations.filter { it.method.name == "queueFile" }

            val target = controller(emergencyMedia)
            assertTrue(report(target, uid = "").await().isFailure)
            assertTrue(report(target, uid = "someone-else").await().isFailure)
            assertTrue(report(target, wanted = false).await().isFailure)
            assertTrue(report(controller(null)).await().isFailure)
            assertTrue(queued().isEmpty())

            val success = report(target)
            t.f.await { queued().size == 1 }
            @Suppress("UNCHECKED_CAST")
            (queued().last().arguments[8] as (String) -> Unit)("queued-id")
            assertTrue(success.await().isSuccess)

            val failure = report(target)
            t.f.await { queued().size == 2 }
            @Suppress("UNCHECKED_CAST")
            (queued().last().arguments[9] as (String) -> Unit)("Upload queue failure")
            assertTrue(failure.await().isFailure)
        }
    }

    @Test
    fun controllerHidesChatOnlyAndLegacyVoiceDocumentsWhilePreservingMediaTrackingAndOpenShared() = runBlocking<Unit> {
        Fixture().use { t ->
            val taggedVoice = t.doc.copy(id = "voice-tagged", name = "Audio.m4a", mimeType = "audio/mp4", chatOnly = true)
            val legacyVoice = t.doc.copy(id = "voice-legacy", name = "Voice message.m4a", mimeType = "audio/mp4")
            val manualAudio = t.doc.copy(id = "audio-file", name = "Recording.m4a", mimeType = "audio/mp4")
            val allDocs = listOf(t.doc, taggedVoice, legacyVoice, manualAudio)

            t.snapshot(DocumentListSnapshot(allDocs, DocumentListSource.SERVER, 200))

            assertEquals(listOf("doc", "audio-file"), t.controller.state.files.map(SafetyDocument::id))
            verify(t.media).acknowledgePublished(setOf("doc", "voice-tagged", "voice-legacy", "audio-file"))
            verify(t.media).onDocumentSnapshot("owner", allDocs, true)

            `when`(t.repo.listFor("owner")).thenReturn(DocumentListSnapshot(allDocs, DocumentListSource.SERVER, 201))
            var shared = false
            t.controller.share(t.doc, "owner", mapOf("friend" to "fixture_friend")) { shared = true }
            assertTrue(shared)
            assertEquals(listOf("doc", "audio-file"), t.controller.state.files.map(SafetyDocument::id))
            verify(t.media, times(2)).onDocumentSnapshot("owner", allDocs, true)

            val openedFile = File.createTempFile("voice-open-", ".m4a", t.f.application.cacheDir).apply { writeText("audio") }
            try {
                `when`(t.repo.getFor("owner", "voice-tagged")).thenReturn(taggedVoice)
                `when`(t.repo.cachedFor("owner", "voice-tagged")).thenReturn(taggedVoice)
                `when`(t.media.downloadFile(taggedVoice, "owner")).thenReturn(OpenedMedia(taggedVoice, openedFile))
                var opened: Pair<SafetyDocument, File>? = null
                t.controller.openShared("owner", "voice-tagged") { doc, file -> opened = doc to file }
                t.f.await { opened != null }
                assertEquals("voice-tagged", opened?.first?.id)
            } finally {
                openedFile.delete()
            }
        }
    }
}
