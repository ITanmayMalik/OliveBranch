// Account copies of helper chats, locked with the same keys and code as private entries before upload.
package com.olive.app.data.helper

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.safety.SecureDocumentRepository
import com.olive.app.security.EncryptedVault
import com.olive.app.security.KeyManager
import com.olive.app.security.UnlockedAccountKeyset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Keeps these records apart from shared notes. Only the owner is ever allowed to read them.
private const val DOCUMENT_PREFIX = "helperchat-"

private var sharedVault: HelperChatVault? = null

/** One vault object for the process, stored in its own encrypted file. */
@Synchronized
internal fun helperChatVault(context: Context): HelperChatVault =
    sharedVault ?: HelperChatVault(EncryptedVault(context.applicationContext, "helper")).also { sharedVault = it }

/** @param keyset Opens a chat written on another phone, without ever asking the person for anything. */
internal class FirebaseHelperChatRemote(
    private val documents: SecureDocumentRepository,
    private val keyset: suspend (String) -> UnlockedAccountKeyset?,
) : HelperChatRemote {
    private val firestore by lazy { FirebaseFirestore.getInstance() }

    // A change queued before sign-out must not run as nobody, or as the next account.
    private fun signedInAs(uid: String) = check(FirebaseAuth.getInstance().currentUser?.uid == uid)

    override suspend fun list(uid: String): Map<String, Long> {
        signedInAs(uid)
        // Only the server's answer may say a chat is gone.
        return firestore.collection("privateEntries").whereArrayContains("allowedUsers", uid).get(Source.SERVER).await()
            .documents
            .filter { it.id.startsWith(DOCUMENT_PREFIX) && it.getString("ownerUid") == uid }
            .associate { it.id.removePrefix(DOCUMENT_PREFIX) to (it.getTimestamp("updatedAt")?.toDate()?.time ?: 0L) }
    }

    override suspend fun fetch(uid: String, id: String): HelperChatRecord = withContext(Dispatchers.IO) {
        val entry = documents.loadAndDecryptEntry(DOCUMENT_PREFIX + id, uid, keyset)
        HelperChatRecord.fromJson(JSONObject(entry.body)).also { check(it.id == id) }
    }

    override suspend fun upload(uid: String, record: HelperChatRecord) = withContext(Dispatchers.IO) {
        signedInAs(uid)
        // One write replaces the whole copy with new keys, so an interrupted upload leaves the old copy in place.
        documents.saveMultiRecipientEntry(
            PrivateEntry(
                id = DOCUMENT_PREFIX + record.id, timestamp = record.createdAt, updatedAt = record.updatedAt,
                body = record.toJson().toString(),
            ),
            uid,
            mapOf(uid to KeyManager.getOrCreatePublicKey()),
            freshKeys = true,
        )
    }

    override suspend fun delete(uid: String, id: String) {
        signedInAs(uid)
        try {
            firestore.collection("privateEntries").document(DOCUMENT_PREFIX + id).delete().await()
        } catch (refused: FirebaseFirestoreException) {
            // The rules also refuse a copy that no longer exists. Only the server's list can say that it is gone.
            if (refused.code != FirebaseFirestoreException.Code.PERMISSION_DENIED || id in list(uid)) throw refused
        }
    }
}
