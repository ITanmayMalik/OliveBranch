// Plain data types shared by chats, friends and support tickets.
package com.olive.app.data.messaging

import com.olive.app.data.network.cloudStringMap
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.olive.app.security.EncryptionUtils
import com.olive.app.security.KeyManager
import com.olive.app.security.AccountKeysetWrappedKey
import com.olive.app.security.UnlockedAccountKeyset
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.SecretKey
import android.content.Context
import com.google.firebase.firestore.DocumentSnapshot
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.security.EncryptedVault
import com.olive.app.security.child
import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

data class DirectoryUser(val uid: String, val username: String, val publicKey: String = "")

data class FriendRequest(
    val id: String,
    val senderUid: String,
    val senderUsername: String,
    val recipientUid: String,
    val recipientUsername: String,
    val createdAt: Long,
)

data class Friend(val friendshipId: String, val uid: String, val username: String)

// A private note belongs only to the signed in account on this device.
data class PrivateContactNote(val uid: String, val username: String, val body: String)

data class SocialSnapshot(
    val friends: List<Friend> = emptyList(),
    val incoming: List<FriendRequest> = emptyList(),
    val outgoing: List<FriendRequest> = emptyList(),
)

enum class FriendRelationship { AddFriend, RequestSent, IncomingRequest, Friends }

internal enum class ChatMembershipAction {
    ADDED, REMOVED, ADMIN_HELP_REQUESTED, STAFF_CLOCKED_OUT, STAFF_RETURNED, STAFF_REPLACED,
}

internal data class ChatMembershipEvent(
    val id: String,
    val action: ChatMembershipAction,
    val actorUid: String,
    val actorName: String,
    val participantUid: String,
    val participantName: String,
    val createdAt: Long,
    // Set only when one staff member replaced another.
    val previousUid: String = "",
)

data class ChatConversation(
    val id: String,
    val friendshipId: String,
    val participantIds: List<String>,
    val participantUsernames: Map<String, String>,
    val lastMessage: String = "",
    val updatedAt: Long = 0L,
    val lastMessageId: String = "",
    val lastSenderUid: String = "",
    val type: String = "DIRECT",
    val ownerUid: String = "",
    val staffUid: String = "",
    val adminUid: String = "",
    val supportOrigin: String = "",
    val supportTag: String = "",
    val ticketSequence: Long = -1L,
    val closedAt: Long = 0L,
    // Written only by the server. Zero means the assigned staff member is on duty.
    val staffClockedOutAt: Long = 0L,
    val staffHandoverChoice: String = "",
    val createdAt: Long = 0L,
    val keyGeneration: Long = 0L,
    val roomKeyGeneration: Long = 0L,
    val keyHistory: String = "",
) {
    /**
     * Gives support staff an anonymous, stable label without exposing the user's account name.
     */
    fun ticketNumber(): String =
        if (ticketSequence >= 0L) "#$ticketSequence" else supportTicketNumber(id)

    /**
     * Keeps the header neutral until Firestore returns the real ticket number.
     */
    fun ticketDisplayName(): String =
        (when {
            supportTag == SUPPORT_TAG_NEEDS_ADMIN -> "Admin Ticket"
            supportOrigin == SUPPORT_TAG_PLAN_CONSULT || supportTag == SUPPORT_TAG_PLAN_CONSULT -> "Consult Ticket"
            else -> "Support Ticket"
        }) + if (ticketSequence >= 0L) " #$ticketSequence" else ""

    /**
     * Gives each personal participant a stable anonymous label inside organization support views. Chooses the private display name shown for this conversation.
     */
    fun displayName(
        currentUid: String,
        viewerRole: AccountRole,
        anonymousStaffName: String = "Your Olive Branch",
    ) = if (type == "SUPPORT") {
        ticketDisplayName()
    } else {
        participantIds.mapNotNull { uid ->
            participantUsernames[uid]?.takeIf { uid != currentUid }
        }.joinToString(", ").ifBlank { "Conversation" }
    }

    /**
     * Personal accounts see why the anonymous Olive Staff conversation was opened.
     */
    fun anonymousStaffDisplayName(
        staffName: String,
        consultationName: String,
        supportName: String,
        escalationName: String,
    ): String {
        return ticketDisplayName()
    }

    /**
     * Personal accounts see a role label instead of an organization member's account name. suppressing unused since linter believes viewerRole is never used, It is.
     *
     * @param uid Account to compare with the support admin.
     * @return True when is chat admin.
     */
    fun isChatAdmin(uid: String): Boolean = type == "SUPPORT" && adminUid.isNotBlank() && uid == adminUid

    /**
     * Computes sender display name.
     *
     * @param senderUid Account that sent the message.
     */
    fun senderDisplayName(
        senderUid: String,
        senderUsername: String,
        viewerRole: AccountRole,
        anonymousStaffName: String,
        anonymousAdminName: String,
    ) = when {
        isChatAdmin(senderUid) -> anonymousAdminName
        type == "SUPPORT" && viewerRole !in setOf(AccountRole.STAFF, AccountRole.ADMIN) &&
                staffUid.isNotBlank() && senderUid == staffUid -> anonymousStaffName
        type == "SUPPORT" && viewerRole in setOf(AccountRole.STAFF, AccountRole.ADMIN) &&
                senderUid !in setOf(staffUid, adminUid).filter { it.isNotBlank() } ->
            if (senderUid == ownerUid) "Ticket ${ticketNumber()}" else "Friend"
        else -> senderUsername
    }

}

/**
 * Builds the same short ticket label on every device from the unique support conversation ID.
 *
 * @param conversationId Support conversation used to derive the ticket number.
 */
internal fun supportTicketNumber(conversationId: String): String {
    val number = conversationId.hashCode().toUInt() % 1_000_000u
    return "#${number.toString().padStart(6, '0')}"
}

internal const val STAFF_HANDOVER_WAIT = "WAIT"
internal const val SUPPORT_TAG_PLAN_CONSULT = "PLAN_CONSULT"
internal const val SUPPORT_TAG_SUPPORT = "SUPPORT"
internal const val SUPPORT_TAG_NEEDS_ADMIN = "NEEDS_ADMIN"

// Represents one message in an encrypted conversation.
data class ChatMessage(
    val id: String,
    val senderUid: String,
    val senderUsername: String,
    val body: String,
    val sentAt: Long,
    val unsent: Boolean = false,
    val deliveryStatus: MessageDeliveryStatus = MessageDeliveryStatus.SENT,
    val deliveryFailureCode: String? = null,
    // Reaction code by member uid.
    val reactions: Map<String, String> = emptyMap(),
)

// Gives each screen one handle for stopping a live chat listener safely.
fun interface ChatSubscription {
    /**
     * Detaches the active chat snapshot listener and releases associated resources.
     */
    fun close()
}
