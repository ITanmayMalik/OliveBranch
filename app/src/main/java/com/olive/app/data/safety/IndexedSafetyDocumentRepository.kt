// Serves safety documents from the encrypted local index while the server catches up.
package com.olive.app.data.safety

import com.olive.app.data.network.cloudStringMap

import android.content.Context
import com.google.firebase.firestore.*
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.OutgoingMessage
import com.olive.app.data.media.MediaAccessError
import com.olive.app.data.media.MediaAccessException
import com.olive.app.data.media.MediaTicketDataSource
import com.olive.app.security.AccountKeysetWrappedKey
import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import java.io.File
import java.security.spec.MGF1ParameterSpec
import javax.crypto.SecretKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Emits the encrypted local index immediately and mutates it only from server confirmed results. */
class IndexedSafetyDocumentRepository(
    private val remote: SafetyDocumentDataSource,
    private val index: DocumentIndexDataSource,
    private val deviceId: () -> String = { KeyManager.deviceId() },
    private val clock: () -> Long = System::currentTimeMillis,
) : SafetyDocumentDataSource {
    /**
     * Sets evidence.
     *
     * @param document Document whose evidence flag is changed.
     * @param ownerUid Account that owns the document.
     */
    override suspend fun setEvidence(document: SafetyDocument, ownerUid: String, evidence: Boolean) {
        remote.setEvidence(document, ownerUid, evidence)
        // The acknowledged write must also survive an offline fallback before the listener catches up.
        val cached = index.read(ownerUid)
        if (cached.documents.any { it.id == document.id }) index.replace(
            ownerUid,
            cached.documents.map { if (it.id == document.id) it.copy(evidence = evidence) else it },
            cached.lastSyncedAt ?: clock(),
        )
    }

    /**
     * Computes list for.
     *
     * @param uid Account whose documents are loaded.
     */
    override suspend fun listFor(uid: String): DocumentListSnapshot = try {
        persist(uid, remote.listFor(uid))
    } catch (failure: Exception) {
        val local = index.read(uid)
        if (local.documents.isEmpty()) throw failure
        local.snapshot()
    }

    /**
     * Starts observing for.
     *
     * @param uid Account whose documents are observed.
     * @param onUpdate Called with the latest document list whenever it changes.
     * @param onError Called with the error message when observation fails.
     * @return Registration handle that stops observation when closed.
     */
    override fun observeFor(
        uid: String,
        onUpdate: (DocumentListSnapshot) -> Unit,
        onError: (String) -> Unit,
    ): ChatSubscription {
        onUpdate(index.read(uid).snapshot())
        return remote.observeFor(uid, { incoming ->
            when (incoming.source) {
                DocumentListSource.SERVER -> onUpdate(persist(uid, incoming))
                DocumentListSource.FIRESTORE_CACHE -> {
                    val durable = index.read(uid)
                    val merged = (durable.documents + incoming.documents)
                        .associateBy(SafetyDocument::id).values.sortedByDescending(SafetyDocument::createdAt)
                    onUpdate(DocumentListSnapshot(merged, DocumentListSource.FIRESTORE_CACHE, durable.lastSyncedAt))
                }
                DocumentListSource.LOCAL_INDEX -> onUpdate(incoming)
            }
        }, { message ->
            val local = index.read(uid)
            if (local.documents.isEmpty()) onError(message) else onUpdate(local.snapshot())
        })
    }

    /**
     * Server reads never silently fall back after an authorization failure.
     *
     * @param uid Account requesting the document.
     */
    override suspend fun getFor(uid: String, id: String): SafetyDocument = remote.getFor(uid, id)

    /**
     * Finds a document in the local index if the account is still listed as a recipient.
     *
     * @param uid Account whose cached copy is requested.
     */
    override fun cachedFor(uid: String, id: String): SafetyDocument? =
        index.read(uid).documents.firstOrNull { it.id == id && uid in it.allowedUsers }

    /**
     * Retains authenticated metadata and the current device wrapper in encrypted local storage.
     *
     * @param uid Account isolated encrypted-index partition.
     * @param document Locally authenticated record to retain.
     */
    override fun rememberRecovered(uid: String, document: SafetyDocument) {
        require(uid in document.allowedUsers)
        val current = index.read(uid)
        index.replace(
            uid,
            current.documents.filterNot { it.id == document.id } + document,
            current.lastSyncedAt ?: clock(),
            preferredDeviceKey = "$uid--${deviceId()}",
        )
    }

    /**
     * Shares the indexed safety document repository.
     *
     * @param document Document to share with the recipients.
     * @param ownerUid Account that owns the document.
     * @param recipients Recipient UIDs mapped to usernames that receive access.
     */
    override suspend fun share(document: SafetyDocument, ownerUid: String, recipients: Map<String, String>) =
        remote.share(document, ownerUid, recipients)

    /**
     * Shares the document as a chat attachment with the given recipients.
     *
     * @param document Document attached to the outgoing chat message.
     * @param recipients Recipient UIDs mapped to usernames for the chat.
     */
    override suspend fun shareInChat(document: SafetyDocument, outgoing: OutgoingMessage, recipients: Map<String, String>) =
        remote.shareInChat(document, outgoing, recipients)

    /**
     * Grants access.
     *
     * @param document Document to share with the recipient.
     * @param ownerUid Account that owns the document.
     * @param recipientUid Account receiving access to the document.
     */
    override suspend fun grantAccess(
        document: SafetyDocument,
        ownerUid: String,
        recipientUid: String,
        recipientUsername: String,
        forPlan: Boolean,
    ) = remote.grantAccess(document, ownerUid, recipientUid, recipientUsername, forPlan)

    /**
     * Revokes access.
     *
     * @param documentId ID of the document to remove access from.
     * @param ownerUid Account that owns the document.
     * @param recipientUid Account losing access to the document.
     */
    override suspend fun revokeAccess(
        documentId: String, ownerUid: String, recipientUid: String, unsentMessageKey: String?,
    ) = remote.revokeAccess(documentId, ownerUid, recipientUid, unsentMessageKey)

    /**
     * Records that these readers need the file for a shared note.
     *
     * @param documentId ID of the note attachment.
     * @param ownerUid Account that owns the attachment.
     * @param recipientUids Readers of the note who already have the attachment.
     */
    override suspend fun keepForNote(documentId: String, ownerUid: String, recipientUids: Set<String>, noteId: String) =
        remote.keepForNote(documentId, ownerUid, recipientUids, noteId)

    /**
     * Ensures every target chat recipient has decryption access to [documentId].
     *
     * @param documentId The ID of the document.
     * @param callerUid Signed in account making the request. It must be an allowed user of the document.
     * @param recipients The accounts receiving access to the shared content.
     */
    override suspend fun ensureChatMediaAccess(
        documentId: String,
        callerUid: String,
        recipients: Map<String, String>,
        noteId: String?,
    ) = remote.ensureChatMediaAccess(documentId, callerUid, recipients, noteId)

    /**
     * Deletes the indexed safety document repository.
     *
     * @param document Document to delete from the indexed repository.
     * @param ownerUid Account that owns the document being deleted.
     */
    override suspend fun delete(document: SafetyDocument, ownerUid: String) {
        remote.delete(document, ownerUid)
        index.remove(ownerUid, document.id)
    }

    /**
     * Downloads the indexed safety document repository.
     *
     * @param context Context whose cache directory receives the decrypted copy.
     * @param document Document to download and decrypt for viewing.
     */
    override suspend fun download(context: Context, document: SafetyDocument): File = remote.download(context, document)

    /**
     * Approves current account devices.
     *
     * @param document Document whose key copies are issued to this account's devices.
     * @param username Username of the current account.
     */
    override suspend fun approveCurrentAccountDevices(document: SafetyDocument, currentUid: String, username: String) =
        remote.approveCurrentAccountDevices(document, currentUid, username)

    /**
     * Persists the indexed safety document repository.
     *
     * @param uid Account whose snapshot is saved to the encrypted index.
     * @param snapshot Document list snapshot to save for this account.
     */
    private fun persist(uid: String, snapshot: DocumentListSnapshot): DocumentListSnapshot {
        if (snapshot.source != DocumentListSource.SERVER) return snapshot
        val local = index.read(uid).documents.associateBy(SafetyDocument::id)
        val deviceKey = "$uid--${deviceId()}"
        val merged = snapshot.documents.map { incoming ->
            val previous = local[incoming.id]
            val localWrapper = previous?.deviceWrappedKeys?.get(deviceKey)
            if (localWrapper.isNullOrBlank() || incoming.deviceWrappedKeys[deviceKey] != null) incoming
            else incoming.copy(
                name = previous.name,
                mimeType = previous.mimeType,
                ocrText = previous.ocrText,
                ocrConfidence = previous.ocrConfidence,
                ocrSuccessful = previous.ocrSuccessful,
                tags = previous.tags,
                deviceWrappedKeys = incoming.deviceWrappedKeys + (deviceKey to localWrapper),
            )
        }
        val saved = index.replace(
            uid,
            merged,
            snapshot.lastSyncedAt ?: clock(),
            preferredDeviceKey = deviceKey,
        )
        return DocumentListSnapshot(saved.documents, DocumentListSource.SERVER, saved.lastSyncedAt)
    }
}

/**
 * Computes snapshot for this indexed documents.
 *
 * @receiver The local document index to snapshot.
 */
private fun IndexedDocuments.snapshot() =
    DocumentListSnapshot(documents, DocumentListSource.LOCAL_INDEX, lastSyncedAt)
