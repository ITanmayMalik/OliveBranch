// Profile pictures in chats. Admins see initials only, and staff see the ticket number.
package com.olive.app.ui.users.shared.messaging

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.core.content.edit
import androidx.core.graphics.scale
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.ProfilePhotoStore
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.ByteArrayOutputStream
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SHARED_SIDE = 192
private const val SHARED_QUALITY = 80

/** Only these accounts have a picture others may see. */
private val PICTURE_ROLES = setOf(AccountRole.USER, AccountRole.SAFE_CONTACT)

/** Who is looking at the chats. Null keeps the plain letters. */
internal val LocalChatViewer = staticCompositionLocalOf<AccountRole?> { null }

/** Opened pictures by member uid. Memory only, and only for the account that loaded them. */
internal object ChatPictures {
    private var owner = ""
    val byUid = mutableStateMapOf<String, ImageBitmap>()

    fun replace(ownerUid: String, pictures: Map<String, ImageBitmap>) {
        owner = ownerUid
        byUid.keys.retainAll(pictures.keys)
        byUid.putAll(pictures)
    }

    fun forOwner(ownerUid: String) {
        if (owner != ownerUid) byUid.clear()
        owner = ownerUid
    }
}

/** The other person in a one to one personal chat, or null for groups and tickets. */
internal fun pictureUid(conversation: ChatConversation, currentUid: String): String? =
    conversation.participantIds.takeIf { conversation.type != "SUPPORT" && it.size == 2 }
        ?.firstOrNull { it != currentUid }

/** The member of a one to one chat whose picture is loaded. This account's own picture never is. */
internal fun directPeer(conversation: ChatConversation): String? =
    conversation.participantIds.takeIf { conversation.type != "SUPPORT" && it.size == 2 }
        ?.firstOrNull { it in ChatPictures.byUid }

/** Whether this account's picture may be stored with the chat. Never with a staff ticket. */
internal fun maySharePicture(role: AccountRole, conversation: ChatConversation): Boolean =
    role in PICTURE_ROLES && conversation.type != "SUPPORT"

/** The number staff see in place of a picture, or null before the server has numbered the ticket. */
internal fun ticketAvatarText(conversation: ChatConversation): String? =
    conversation.ticketSequence.takeIf { it >= 0L }?.toString()

/**
 * The avatar for one chat or member, chosen by who is looking.
 *
 * @param peerUid Person the avatar stands for, or null for a group or ticket.
 * @param fallback Letters or symbol shown when there is no picture.
 */
@Composable
internal fun ChatAvatar(
    conversation: ChatConversation?,
    peerUid: String?,
    size: Dp,
    modifier: Modifier = Modifier,
    fallback: @Composable () -> Unit,
) {
    val viewer = LocalChatViewer.current
    val ticket = conversation?.takeIf { it.type == "SUPPORT" }
    when {
        viewer == AccountRole.STAFF && ticket != null -> TicketAvatar(ticket, size, modifier)
        viewer == AccountRole.ADMIN && ticket != null ->
            OliveAvatar(ticket.participantUsernames[ticket.ownerUid].orEmpty(), modifier, size = size)
        viewer !in PICTURE_ROLES -> fallback()
        else -> {
            val picture = peerUid?.let { ChatPictures.byUid[it] }
            if (picture == null) fallback() else Image(
                picture, null,
                modifier.size(size).clip(CircleShape).testTag("chat_picture_$peerUid"),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** The ticket number in a circle, so staff never see a picture or a name. */
@Composable
internal fun TicketAvatar(conversation: ChatConversation, size: Dp, modifier: Modifier = Modifier) {
    val number = ticketAvatarText(conversation)
    Box(
        modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
            .testTag("ticket_avatar_${conversation.id}").clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (number == null) {
            Icon(Icons.Outlined.SupportAgent, null, Modifier.size(size * .54f), tint = MaterialTheme.colorScheme.onPrimary)
        } else {
            // Sized from the circle, and smaller for long numbers, so it always fits.
            val fontSize = with(LocalDensity.current) { (size * if (number.length > 3) .28f else .36f).toSp() }
            Text(
                number,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = fontSize, lineHeight = fontSize),
            )
        }
    }
}

private fun decode(bytes: ByteArray): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

/** Shrinks the saved photo before it is shared. */
private fun sharedCopy(photo: ByteArray): ByteArray? {
    val full = BitmapFactory.decodeByteArray(photo, 0, photo.size) ?: return null
    val small = full.scale(SHARED_SIDE, SHARED_SIDE)
    return ByteArrayOutputStream().use { out ->
        small.compress(Bitmap.CompressFormat.JPEG, SHARED_QUALITY, out)
        out.toByteArray()
    }
}

/**
 * Loads the pictures for the chat list and keeps this account's own picture current in its personal
 * chats. Staff and admins load and publish nothing.
 */
@Composable
internal fun SyncChatPictures(session: SessionViewModel, currentUid: String) {
    val context = LocalContext.current.applicationContext
    ChatPictures.forOwner(currentUid)
    if (session.localMode || session.privacyBlackout || session.accountRole !in PICTURE_ROLES) return
    val chats = session.messages.conversations.filter { it.type != "SUPPORT" && currentUid in it.participantIds }
    val signature = chats.map { Triple(it.id, it.participantIds, it.closedAt) }.toSet()
    // Opening a chat can create its key, so look again once that has finished.
    val opened = session.messages.activeConversation?.id.takeUnless { session.messages.busy }
    LaunchedEffect(currentUid, signature, opened) {
        val secure = session.runtime.secureChatRepository ?: return@LaunchedEffect
        val repository = session.runtime.chatAvatarRepository ?: return@LaunchedEffect
        val mine = withContext(Dispatchers.IO) {
            runCatching { ProfilePhotoStore(context).read(currentUid)?.let(::sharedCopy) }.getOrNull()
        }
        val published = context.getSharedPreferences("chat-pictures", Context.MODE_PRIVATE)
        val found = mutableMapOf<String, ByteArray>()
        for (chat in chats) {
            try {
                val key = secure.existingRoomKey(chat.id, currentUid) ?: continue
                val pictures = repository.load(chat.id, key)
                found.putAll(pictures - currentUid)
                if (chat.closedAt != 0L || !maySharePicture(session.accountRole, chat)) continue
                val shared = pictures[currentUid]
                if (mine != null && !mine.contentEquals(shared)) {
                    repository.publish(chat.id, currentUid, key, mine)
                    published.edit { putBoolean(currentUid, true) }
                } else if (mine == null && shared != null && published.getBoolean(currentUid, false)) {
                    // Only a phone that shared the picture takes it down, never one that simply has none.
                    repository.publish(chat.id, currentUid, key, null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Letters stay in place until the next look.
            }
        }
        val images = withContext(Dispatchers.Default) {
            found.mapNotNull { (uid, bytes) -> decode(bytes)?.let { uid to it } }.toMap()
        }
        ChatPictures.replace(currentUid, images)
    }
}
