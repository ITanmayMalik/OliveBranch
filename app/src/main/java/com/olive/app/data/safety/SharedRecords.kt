// Safe app users and support staff, the records that shared entries and safety plans are listed with.
package com.olive.app.data.safety

import com.google.firebase.firestore.FirebaseFirestoreException
import com.olive.app.data.account.PrivateEntry
import com.olive.app.security.AccountKeysetWrappedKey

internal data class SharedPrivateEntry(
    val entry: PrivateEntry,
    val ownerUid: String,
)

internal data class PrivateEntriesSnapshot(
    val sharedWithMe: List<SharedPrivateEntry> = emptyList(),
    val ownedSharedRecipients: Map<String, List<String>> = emptyMap(),
)

internal data class SafetyConsultation(
    val ownerUid: String,
    val ownerName: String,
    val conversationId: String = "",
    val staffUid: String = "",
    val staffName: String = "",
    val ticketNumber: Long = -1L,
    /** Whether the signed in account may open this plan. */
    val assigned: Boolean = false,
)
internal data class SharedSafetyPlan(
    val ownerUid: String,
    val ownerName: String,
    val updatedAt: Long = 0
)


internal fun parseAccountWrappedKeys(raw: Any?): Map<String, AccountKeysetWrappedKey> =
    (raw as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
        val uid = (k as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val map = v as? Map<*, *> ?: return@mapNotNull null
        runCatching { uid to AccountKeysetWrappedKey.fromMap(map) }.getOrNull()
    }?.toMap().orEmpty()

/** The rules refuse to read a record that does not exist, so both answers mean that there is none. */
internal val FirebaseFirestoreException.meansNoRecord
    get() = code == FirebaseFirestoreException.Code.PERMISSION_DENIED || code == FirebaseFirestoreException.Code.NOT_FOUND
