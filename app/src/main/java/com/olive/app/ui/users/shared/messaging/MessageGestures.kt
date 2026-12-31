// Reply, reactions and copy for chat messages, plus the swipe that starts a reply.
package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.parseReply
import com.olive.app.data.messaging.withoutRequestMark
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton
import kotlin.math.abs

/** The reactions offered on a message. The code is what gets stored. */
internal enum class Reaction(val code: String, val icon: ImageVector, val label: Int) {
    Like("like", Icons.Outlined.ThumbUp, R.string.chat_react_like),
    Love("love", Icons.Outlined.FavoriteBorder, R.string.chat_react_love),
    Happy("happy", Icons.Outlined.SentimentSatisfied, R.string.chat_react_happy),
    Sad("sad", Icons.Outlined.SentimentDissatisfied, R.string.chat_react_sad),
}

/** What a reply shows for [chat]: the typed text, or the kind of card. */
@Composable
internal fun quoteLabel(chat: ChatMessage): String = when (chat.body.substringBefore(':')) {
    "SHARED_VOICE" -> stringResource(R.string.chat_quote_voice)
    "SHARED_MEDIA" -> stringResource(R.string.chat_quote_attachment)
    "SHARED_LOCATION" -> stringResource(R.string.chat_quote_location)
    "SHARED_SAFETY_PLAN" -> stringResource(R.string.chat_quote_plan)
    "SHARED_NOTE", "SHARED_INCIDENT" -> stringResource(R.string.chat_quote_note)
    else -> withoutRequestMark(parseReply(chat.body).text)
}

/** Only typed text can be copied. Cards hold private references. */
internal fun copyableText(chat: ChatMessage): String? =
    chat.body.takeUnless { chat.unsent || it.startsWith("SHARED_") }?.let { withoutRequestMark(parseReply(it).text) }

/** Copies private text and asks Android not to show it in the clipboard preview. */
internal fun copyPrivateText(context: Context, text: String) {
    val clip = ClipData.newPlainText("", text)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) clip.description.extras = PersistableBundle().apply {
        putBoolean(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE
            else "android.content.extra.IS_SENSITIVE",
            true,
        )
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

/**
 * The long press menu of one message.
 *
 * @param ownReaction This account's current reaction code.
 * @param onReply Null when the chat cannot be answered.
 * @param onReact Null when reactions are not possible. Passing null to it removes the reaction.
 * @param onUnsend Null for messages that are not yours.
 */
@Composable
internal fun MessageActionsMenu(
    expanded: Boolean, chat: ChatMessage, ownReaction: String?, onDismiss: () -> Unit,
    onReply: (() -> Unit)?, onReact: ((String?) -> Unit)?, onUnsend: (() -> Unit)?,
) {
    val context = LocalContext.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        containerColor = RaisedPaper,
        shadowElevation = 10.dp,
        border = if (LocalOliveDark.current) BorderStroke(1.dp, OliveHairline) else null,
    ) {
        if (onReact != null) Row(
            Modifier.padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Reaction.entries.forEachIndexed { index, reaction ->
                val chosen = ownReaction == reaction.code
                val name = stringResource(reaction.label)
                IconButton(
                    onClick = { onDismiss(); onReact(if (chosen) null else reaction.code) },
                    modifier = Modifier.size(48.dp).olivePop(Unit, onEntry = true, delayMillis = index * 35)
                        .background(if (chosen) OliveTint.Olive.soft else Color.Transparent, CircleShape)
                        .testTag("react_${reaction.code}"),
                ) {
                    Icon(
                        reaction.icon, name,
                        tint = if (chosen) MaterialTheme.colorScheme.primary else Muted,
                    )
                }
            }
        }
        if (onReply != null) DropdownMenuItem(
            text = { Text(stringResource(R.string.chat_reply)) },
            leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Reply, null) },
            onClick = { onDismiss(); onReply() },
            modifier = Modifier.testTag("message_reply"),
        )
        copyableText(chat)?.let { text ->
            DropdownMenuItem(
                text = { Text(stringResource(R.string.chat_copy)) },
                leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                onClick = { onDismiss(); copyPrivateText(context, text) },
                modifier = Modifier.testTag("message_copy"),
            )
        }
        if (onUnsend != null) DropdownMenuItem(
            text = { Text(stringResource(R.string.unsend_message)) },
            leadingIcon = { Icon(Icons.Outlined.Delete, null) },
            onClick = { onDismiss(); onUnsend() },
        )
    }
}

/** Slides the message sideways in either direction and starts a reply past the threshold. */
@Composable
internal fun SwipeToReply(key: Any, onReply: (() -> Unit)?, content: @Composable () -> Unit) {
    if (onReply == null) {
        content()
        return
    }
    val reply by rememberUpdatedState(onReply)
    val haptics = LocalHapticFeedback.current
    var drag by remember(key) { mutableFloatStateOf(0f) }
    var dragging by remember(key) { mutableStateOf(false) }
    val shift by animateFloatAsState(drag, if (dragging) snap() else spring(), label = "Swipe to reply")
    Box(
        Modifier.fillMaxWidth().testTag("swipe_reply").pointerInput(key) {
            val threshold = 56.dp.toPx()
            detectHorizontalDragGestures(
                onDragStart = { dragging = true },
                onDragEnd = {
                    dragging = false
                    if (abs(drag) >= threshold) reply()
                    drag = 0f
                },
                onDragCancel = { dragging = false; drag = 0f },
            ) { change, amount ->
                change.consume()
                val before = abs(drag)
                drag = (drag + amount).coerceIn(-threshold * 1.4f, threshold * 1.4f)
                if (before < threshold && abs(drag) >= threshold) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            }
        },
    ) {
        if (shift != 0f) Icon(
            Icons.AutoMirrored.Outlined.Reply, null,
            Modifier.align(if (shift > 0f) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 4.dp),
            tint = Muted,
        )
        Box(Modifier.graphicsLayer { translationX = shift }) { content() }
    }
}

/**
 * The quoted message shown at the top of a reply bubble.
 *
 * @param author Who wrote the quoted message, or null when it is no longer loaded.
 */
@Composable
internal fun QuoteBlock(author: String?, quote: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = LocalContentColor.current.copy(alpha = .14f),
        contentColor = LocalContentColor.current,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.padding(bottom = OliveSpace.sm).heightIn(min = 48.dp).testTag("message_quote"),
    ) {
        Column(Modifier.padding(OliveSpace.sm), verticalArrangement = Arrangement.Center) {
            author?.let { Text(it, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold) }
            Text(quote, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The reactions under a bubble. Tapping your own removes it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReactionChips(
    reactions: Map<String, String>, currentUid: String, onRemove: (() -> Unit)?, initial: Set<String>? = null,
) {
    val own = reactions[currentUid]
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        modifier = Modifier.padding(top = OliveSpace.xs),
    ) {
        Reaction.entries.forEach { reaction ->
            val count = reactions.values.count { it == reaction.code }
            if (count == 0) return@forEach
            val mine = own == reaction.code
            val name = stringResource(reaction.label)
            val yours = if (mine) stringResource(R.string.chat_you) else ""
            Surface(
                shape = OlivePill,
                color = if (mine) OliveTint.Olive.soft else ElevatedPaper,
                // A reaction chosen while the chat is open pops; older ones stay still.
                modifier = Modifier.olivePop(count, onEntry = initial != null && reaction.code !in initial)
                    .oliveLayer(OliveLevel.Group, OlivePill, rim = !mine || LocalOliveDark.current)
                    .clip(OlivePill)
                    .testTag("reaction_${reaction.code}")
                    .then(if (mine && onRemove != null) {
                        Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(onClick = onRemove)
                    } else Modifier)
                    .semantics { contentDescription = name; stateDescription = yours },
            ) {
                Row(
                    Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        reaction.icon, null, Modifier.size(OliveSpace.lg),
                        tint = if (mine) MaterialTheme.colorScheme.primary else Muted,
                    )
                    if (count > 1) Text(" $count", style = MaterialTheme.typography.labelSmall, color = Muted)
                }
            }
        }
    }
}

/** Shows which message the composer is answering. */
@Composable
internal fun ReplyBanner(author: String, quote: String, onCancel: () -> Unit) {
    Surface(
        color = OliveTrack,
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = OliveSpace.sm).testTag("reply_banner"),
    ) {
        Row(Modifier.padding(start = OliveSpace.lg), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = OliveSpace.sm)) {
                Text(
                    stringResource(R.string.chat_replying_to, author),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    quote, style = MaterialTheme.typography.bodySmall, color = Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onCancel, modifier = Modifier.testTag("cancel_reply")) {
                Icon(Icons.Outlined.Close, stringResource(R.string.cancel))
            }
        }
    }
}
