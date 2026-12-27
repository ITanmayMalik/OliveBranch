// Document controller failures: load errors and timeout, delete rollback, ignored requests and recovery choice.
package com.olive.app.ui.users.user.documents

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import com.olive.app.R
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.safety.DocumentListSnapshot
import com.olive.app.data.safety.DocumentListSource
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyDocumentDataSource
import com.olive.app.security.AccountKeysetWrappedKey
import com.olive.app.ui.shared.failureText
import java.time.Duration
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class SafetyDocumentControllerEdgeTest {
    private val context = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo = mock(SafetyDocumentDataSource::class.java)
    private val media = mock(MediaTransferOperations::class.java)
    private val controller = SafetyDocumentsController(context, scope, repo, media)
    private val doc = SafetyDocument("doc", "owner", "", "Synthetic.pdf", "application/pdf", listOf("owner"),
        objectKey = "objects/doc")
    private lateinit var snapshot: (DocumentListSnapshot) -> Unit
    private lateinit var listenerError: (String) -> Unit
    private var closed = 0

    @After
    fun tearDown() {
        controller.clear()
        scope.cancel()
    }

    private fun online(connected: Boolean) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (connected) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
    }

    private fun load(connected: Boolean = true) {
        online(connected)
        doAnswer { call ->
            snapshot = call.getArgument(1)
            listenerError = call.getArgument(2)
            ChatSubscription { closed++ }
        }.`when`(repo).observeFor(anyString(), any<(DocumentListSnapshot) -> Unit>() ?: {}, any<(String) -> Unit>() ?: {})
        controller.load("owner", "fixture_owner", false)
    }

    private fun loadFailed(reason: Int) =
        "${context.getString(R.string.documents_load_failed)} ${context.getString(reason)}"

    @Test
    fun aRefusedListSaysWhyAndCanBeRetried() {
        load()
        listenerError("PERMISSION_DENIED: Missing or insufficient permissions.")
        assertEquals(loadFailed(R.string.error_reason_denied), controller.state.error)
        assertEquals(false, controller.state.loading)
        assertEquals(1, closed)

        controller.load("owner", "fixture_owner", false)
        assertNull(controller.state.error)
        listenerError("UNAUTHENTICATED")
        assertEquals(loadFailed(R.string.error_reason_signed_out), controller.state.error)
    }

    @Test
    fun anOfflineFailureIsBlamedOnTheConnectionNotTheServer() {
        load(connected = false)
        listenerError("PERMISSION_DENIED")
        assertEquals(loadFailed(R.string.error_reason_offline), controller.state.error)
    }

    @Test
    fun aSilentServerEndsLoadingWithAnErrorAndKeepsTheSavedList() {
        load()
        snapshot(DocumentListSnapshot(listOf(doc), DocumentListSource.LOCAL_INDEX))
        assertTrue(controller.state.loading)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))

        assertEquals(false, controller.state.loading)
        assertEquals(context.failureText(R.string.documents_load_failed, TimeoutException()), controller.state.error)
        assertEquals(listOf(doc), controller.state.files)
    }

    @Test
    fun aFailedDeletePutsTheFileBack() = runBlocking<Unit> {
        load()
        snapshot(DocumentListSnapshot(listOf(doc), DocumentListSource.SERVER, 100))
        `when`(repo.delete(doc, "owner")).thenAnswer { error("Synthetic refusal") }

        controller.delete(doc, "owner")

        assertEquals(listOf(doc), controller.state.files)
        assertEquals(
            context.failureText(R.string.ft_doc_delete_failed, IllegalStateException("Synthetic refusal")),
            controller.state.error,
        )
    }

    @Test
    fun anotherAccountCannotDeleteOrMarkEvidence() = runBlocking<Unit> {
        load()
        snapshot(DocumentListSnapshot(listOf(doc), DocumentListSource.SERVER, 100))
        val foreign = doc.copy(ownerUid = "friend")

        controller.delete(doc, "friend")
        controller.setEvidence(doc, "friend", true)
        controller.setEvidence(foreign, "owner", true)
        controller.setEvidence(doc, "owner", false)

        verify(repo, never()).delete(doc, "friend")
        verify(repo, never()).setEvidence(doc, "friend", true)
        verify(repo, never()).setEvidence(foreign, "owner", true)
        verify(repo, never()).setEvidence(doc, "owner", false)
        assertEquals(listOf(doc), controller.state.files)
    }

    @Test
    fun previewByIdAsksTheServerOnlineAndTheSavedCopyOffline() = runBlocking<Unit> {
        `when`(repo.getFor("viewer", "doc")).thenReturn(doc)
        `when`(repo.cachedFor("viewer", "saved")).thenReturn(doc.copy(id = "saved"))
        controller.requestPreviewById("", "doc")
        controller.requestPreviewById("viewer", " ")
        assertNull(controller.state.ownerUid)

        online(true)
        controller.requestPreviewById("viewer", "doc")
        assertEquals("viewer", controller.state.ownerUid)
        assertEquals(doc, controller.documentById("doc"))
        // Already known, so it is not fetched again.
        controller.requestPreviewById("viewer", "doc")
        verify(repo, times(1)).getFor("viewer", "doc")

        online(false)
        controller.requestPreviewById("viewer", "saved")
        assertEquals("saved", controller.documentById("saved")?.id)
        verify(repo, never()).getFor("viewer", "saved")
    }

    @Test
    fun onlyReadableEncryptedFilesMissingThisDeviceKeyAreRecovered() {
        val wrapper = AccountKeysetWrappedKey("00000000-0000-0000-0000-000000000001", 1, "RSA-OAEP-256", "wrapped")
        val wanted = doc.copy(accountWrappedKeys = mapOf("owner" to wrapper))
        val others = listOf(
            wanted.copy(id = "legacy", objectKey = ""),
            wanted.copy(id = "revoked", allowedUsers = listOf("friend")),
            wanted.copy(id = "no-account-key", accountWrappedKeys = emptyMap()),
            wanted.copy(id = "has-device-key", deviceWrappedKeys = mapOf("owner--phone" to "key")),
        )
        // A key for another device does not count for this one.
        val otherPhone = wanted.copy(id = "other-phone", deviceWrappedKeys = mapOf("owner--tablet" to "key"))

        val chosen = recoverableMediaDocuments(others + wanted + otherPhone + wanted, "owner", "phone")

        assertEquals(listOf("doc", "other-phone"), chosen.map(SafetyDocument::id))
    }
}
