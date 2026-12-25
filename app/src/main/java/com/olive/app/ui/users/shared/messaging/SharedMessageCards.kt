// Shared message card renderers for media, voice, location, safety plan, and private entries.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.media.MediaKind
import com.olive.app.data.media.OfflineMediaAvailability
import com.olive.app.data.media.pickerMediaKind
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.documents.BlurredDocumentPreviewSurface
import com.olive.app.ui.users.user.documents.NoteAttachmentPreviewStrip
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Shows text or the correct viewer button for one chat message.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onOpenMedia Called when open media is triggered.
 */
@Composable
internal fun ChatMessageBody(
    chat: ChatMessage,
    session: SessionViewModel,
    mine: Boolean,
    sender: String,
    onOpenMedia: (SafetyDocument, File) -> Unit,
) {
    val parts = chat.body.split(":", limit = 3)
    if (!chat.unsent && parts.firstOrNull() == "SHARED_VOICE" &&
        parts.getOrNull(1)?.matches(Regex("[A-Za-z0-9_-]{1,64}")) == true
    ) {
        if (!session.privacyBlackout) key(session.coverAccountId, chat.id) {
            VoiceMessageBubble(parts[1], parts.getOrNull(2).orEmpty(), session, mine)
        }
        return
    }
    if (!chat.unsent && parts.firstOrNull() == "SHARED_MEDIA" && parts.size >= 2) {
        SharedMediaMessage(parts[1], parts.getOrNull(2).orEmpty(), session, mine, onOpenMedia, sender)
        return
    }
    val senderDescription = stringResource(R.string.chat_attachment_sender, sender)
    val dark = LocalOliveDark.current
    val cardContainer = when {
        mine -> Color.White.copy(alpha = .16f)
        dark -> Color.White.copy(alpha = .08f)
        else -> ElevatedPaper
    }
    val cardBorder = when {
        mine -> BorderStroke(0.5.dp, Color.White.copy(alpha = .24f))
        else -> BorderStroke(0.5.dp, OliveHairline)
    }
    // An unsent location card can still be removed before it reaches the chat.
    if (!chat.unsent && parts.firstOrNull() == "SHARED_LOCATION") {
        val expiresAt = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val active = expiresAt > System.currentTimeMillis()
        val status = if (active) {
            stringResource(
                R.string.shared_location_active_until,
                DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochMilli(expiresAt)),
            )
        } else stringResource(R.string.shared_location_ended)
        Surface(
            onClick = { session.navigation.openSafePage(SafePage.Location) },
            shape = MaterialTheme.shapes.medium,
            color = cardContainer,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                .testTag("shared_live_location")
                .semantics { stateDescription = senderDescription },
        ) {
            Column {
                Surface(
                    color = if (mine) Color.Black.copy(alpha = .20f) else oliveTintWash(OliveTileColor.Teal, ElevatedPaper, 0.14f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        OliveIconBadge(Icons.Outlined.LocationOn, if (mine) OliveLight.SageGreen else OliveTileColor.Teal, 30.dp, filled = !mine)
                        Text(
                            stringResource(R.string.shared_live_location),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(status, style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(R.string.open_location_map),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        return
    }
    // An unsent safety plan card can still be removed before it reaches the chat.
    if (!chat.unsent && parts.firstOrNull() == "SHARED_SAFETY_PLAN") {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = cardContainer,
            border = cardBorder,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        ) {
            Row(
                Modifier.padding(OliveSpace.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                OliveIconBadge(Icons.Outlined.HealthAndSafety, if (mine) OliveLight.SageGreen else OliveTileColor.Leaf, 30.dp, filled = !mine)
                Text(stringResource(R.string.shared_safety_plan), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        return
    }
    val shared = parts.firstOrNull() in setOf("SHARED_NOTE", "SHARED_INCIDENT") && parts.size >= 2
    if (chat.unsent || !shared) {
        Text(
            when {
                chat.unsent -> stringResource(R.string.message_unsent)
                chat.body.isBlank() -> stringResource(R.string.encrypted_message_unavailable)
                else -> chat.body
            },
            fontStyle = if (chat.unsent) FontStyle.Italic else null,
            style = MaterialTheme.typography.bodyLarge,
        )
        return
    }
    val incident = parts[0] == "SHARED_INCIDENT"
    val title = parts.getOrNull(2).orEmpty().ifBlank { stringResource(R.string.docs_v4_private_file) }
    val matchingEntry = session.privateEntries.firstOrNull { it.id == parts[1] }
        ?: session.sharedPrivateEntries.firstOrNull { it.entry.id == parts[1] }?.entry
    Surface(
        onClick = { session.messages.openSharedPrivateEntry(parts[1]) },
        shape = MaterialTheme.shapes.medium,
        color = cardContainer,
        border = cardBorder,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .semantics { stateDescription = senderDescription },
    ) {
        Column(Modifier.padding(OliveSpace.md), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                OliveIconBadge(
                    icon = if (incident) Icons.Outlined.Warning else Icons.Outlined.Lock,
                    tint = when {
                        mine -> OliveLight.SageGreen
                        incident -> OliveTileColor.Rose
                        else -> OliveTileColor.Honey
                    },
                    size = 30.dp,
                    filled = !mine,
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(if (incident) R.string.shared_incident_report else R.string.shared_private_note),
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (matchingEntry?.attachmentIds?.isNotEmpty() == true) {
                NoteAttachmentPreviewStrip(
                    attachmentIds = matchingEntry.attachmentIds,
                    viewerUid = session.coverAccountId,
                    controller = session.documents,
                )
            }
        }
    }
}

/**
 * Shared safe app conversation screen shows this shared media message view so the user can view its details and use its actions.
 *
 * @param name Display name of the shared media file.
 * @param session Shared session view model owning application state and actions.
 * @param onOpen Called when the user opens the shared media.
 * @param onLightSurface Whether to use styling intended for a light background.
 */
@Composable
internal fun SharedMediaMessage(
    id: String,
    name: String,
    session: SessionViewModel,
    mine: Boolean,
    onOpen: (SafetyDocument, File) -> Unit,
    sender: String? = null,
    onLightSurface: Boolean = false,
) {
    val opening = id in session.documents.state.openingDocumentIds
    val document = session.documents.documentById(id)
    val offline = session.media?.offlineCopies?.get(id) ?: OfflineMediaAvailability.NOT_CACHED
    val error = session.documents.state.attachmentErrors[id]
    val senderDescription = sender?.let { stringResource(R.string.chat_attachment_sender, it) }
    LaunchedEffect(session.coverAccountId, id, document?.id) {
        val uid = session.coverAccountId ?: return@LaunchedEffect
        session.documents.requestPreviewById(uid, id)
    }
    val displayName = document?.name?.takeIf { it.isNotBlank() }
        ?: name.ifBlank { stringResource(R.string.docs_v4_private_file) }
    val resolvedMime = document?.mimeType.orEmpty()
    val isAudio = pickerMediaKind(resolvedMime) == MediaKind.AUDIO
    val offlineCached = offline in setOf(
        OfflineMediaAvailability.AVAILABLE,
        OfflineMediaAvailability.REVALIDATION_REQUIRED,
    )
    val openMedia: () -> Unit = {
        val uid = session.coverAccountId
        if (uid != null && !opening) {
            session.documents.openShared(uid, id) { doc, local -> onOpen(doc, local) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val mediaContent: @Composable () -> Unit = {
            if (!isAudio) {
                BlurredDocumentPreviewSurface(
                    document = document,
                    preview = session.documents.previewFor(id),
                    loading = session.documents.isPreviewLoading(id),
                    fallbackMimeType = resolvedMime,
                    fallbackName = displayName,
                    offlineCached = offlineCached,
                    opening = opening,
                    modifier = Modifier.fillMaxWidth().height(148.dp),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (opening && isAudio) SecureFileOpeningIndicator()
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onLightSurface) {
            Surface(
                onClick = openMedia,
                enabled = !opening,
                shape = MaterialTheme.shapes.medium,
                color = ElevatedPaper,
                contentColor = Ink,
                border = BorderStroke(0.5.dp, OliveHairline),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("shared_media_$id")
                    .semantics { if (senderDescription != null) stateDescription = senderDescription },
            ) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    mediaContent()
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !opening, onClick = openMedia)
                    .testTag("shared_media_$id")
                    .semantics { if (senderDescription != null) stateDescription = senderDescription },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                mediaContent()
            }
        }
        if (document?.objectKey?.isNotBlank() == true &&
            canManageSharedMediaOfflineCopy(session.accountRole)
        ) {
            val cached = offline in setOf(
                OfflineMediaAvailability.AVAILABLE,
                OfflineMediaAvailability.REVALIDATION_REQUIRED,
            )
            TextButton(
                onClick = {
                    if (cached) session.documents.removeOfflineCopy(document)
                    else session.documents.makeAvailableOffline(document)
                },
                enabled = offline != OfflineMediaAvailability.SAVING,
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                colors = if (mine && !onLightSurface) ButtonDefaults.textButtonColors(
                    contentColor = Paper,
                    disabledContentColor = OliveLight.PaleOlive,
                ) else ButtonDefaults.textButtonColors(),
                modifier = Modifier.defaultMinSize(minHeight = 32.dp).testTag("shared_media_offline_$id"),
            ) {
                Text(stringResource(when {
                    offline == OfflineMediaAvailability.SAVING -> R.string.documents_saving_offline
                    cached -> R.string.documents_remove_offline_copy
                    else -> R.string.documents_make_available_offline
                }))
            }
            if (offline == OfflineMediaAvailability.RECENT_AVAILABLE) Text(
                stringResource(R.string.documents_recently_cached),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        error?.let {
            Text(
                it,
                color = if (mine && !onLightSurface) OliveErrorContainer else MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("shared_media_error_$id"),
            )
        }
    }
}

/**
 * Checks whether the caller can manage shared media offline copy.
 *
 * @param role Account role determining workspace permissions.
 * @return True when can manage shared media offline copy.
 */
internal fun canManageSharedMediaOfflineCopy(role: AccountRole) =
    role == AccountRole.USER || role == AccountRole.SAFE_CONTACT
