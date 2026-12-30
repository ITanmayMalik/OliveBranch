// Shares a person's profile picture with the other members of their own chats.
package com.olive.app.data.messaging

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.olive.app.security.EncryptionUtils
import java.util.Base64
import javax.crypto.SecretKey
import kotlinx.coroutines.tasks.await

/** Matches the size limit in the Firestore rules. */
private const val MAX_AVATAR_CIPHERTEXT = 60_000

/**
 * One small picture per member, stored under the chat and locked with that chat's own key, so only its
 * members can open it. Support tickets never hold pictures, and the rules refuse them there.
 */
internal class ChatAvatarRepository(
    private val firestore: () -> FirebaseFirestore = { FirebaseFirestore.getInstance() },
) {
    private fun avatars(conversationId: String) =
        firestore().collection("conversations").document(conversationId).collection("avatars")

    /** Saves [picture] as this member's avatar in one chat, or removes it when null. */
    suspend fun publish(conversationId: String, uid: String, roomKey: SecretKey, picture: ByteArray?) {
        val document = avatars(conversationId).document(uid)
        if (picture == null) {
            document.delete().await()
            return
        }
        val sealed = EncryptionUtils.encryptText(Base64.getEncoder().encodeToString(picture), roomKey)
        require(sealed.length <= MAX_AVATAR_CIPHERTEXT) { "Picture is too large" }
        document.set(mapOf("ciphertext" to sealed, "keyGeneration" to roomKey.chatGeneration, "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    /** Reads the pictures of one chat by member uid. A picture that cannot be opened is left out. */
    suspend fun load(conversationId: String, roomKey: SecretKey): Map<String, ByteArray> =
        avatars(conversationId).get().await().documents.mapNotNull { row ->
            val sealed = row.getString("ciphertext") ?: return@mapNotNull null
            runCatching {
                row.id to Base64.getDecoder().decode(EncryptionUtils.decryptText(sealed, roomKey.atGeneration(row.getLong("keyGeneration") ?: 0L)))
            }.getOrNull()
        }.toMap()
}
