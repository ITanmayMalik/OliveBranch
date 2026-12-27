// Shows and shares the account's own invite, and reads the invite codes people type or paste.
package com.olive.app.ui.users.shared.messaging

import com.olive.app.data.errors.errorWithReason
import android.content.ClipData
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.FriendInvite
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.LocalSafeSystemLauncher
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val INVITE_DIGITS = 8
private const val INVITE_GROUP = 4
// Eight or more characters covers new codes and every earlier one. Six or seven must be a new code.
private val InviteCodePattern =
    Regex("[A-Za-z0-9_-]{8,32}|(?=.*[A-Z])(?=.*[a-z])(?=.*[0-9])[A-Za-z0-9]{6,7}")

/** Whether a code could be real. New codes are 6 to 8 letters and digits, and older codes still count. */
internal fun isInviteCode(code: String): Boolean = InviteCodePattern.matches(code)

/** Writes an earlier eight digit code as two groups. Other codes stay as one piece. */
internal fun groupedInviteCode(code: String): String =
    if (code.length == INVITE_DIGITS && code.all { it in '0'..'9' }) {
        code.take(INVITE_GROUP) + " " + code.drop(INVITE_GROUP)
    } else code

/** Takes the code out of typed text or a pasted invite link, without spaces and with plain digits. */
internal fun cleanInviteCode(input: String): String {
    val link = input.substringAfter("invite=", "")
    val value = if (link.isEmpty()) input else link.takeWhile { !it.isWhitespace() && it != '&' && it != '#' }
    return buildString {
        value.forEach { char ->
            when {
                char.isWhitespace() || char.category == CharCategory.FORMAT -> Unit
                char.isDigit() -> append(char.digitToInt())
                else -> append(char)
            }
        }
    }
}

/** Groups a complete eight digit code while it is in the field. The space is never part of the code. */
internal object InviteCodeGrouping : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val code = text.text
        if (code.length != INVITE_DIGITS || !code.all { it in '0'..'9' }) {
            return TransformedText(text, OffsetMapping.Identity)
        }
        return TransformedText(
            AnnotatedString(code.take(INVITE_GROUP) + " " + code.drop(INVITE_GROUP)),
            object : OffsetMapping {
                override fun originalToTransformed(offset: Int) = if (offset <= INVITE_GROUP) offset else offset + 1
                override fun transformedToOriginal(offset: Int) = if (offset <= INVITE_GROUP) offset else offset - 1
            },
        )
    }
}

/**
 * Lets the user copy, share, or refresh their invite and indicates when it becomes unavailable.
 *
 * @param uid The account that owns the invite.
 * @param createInvite Loads or creates an invite. A refresh requests a replacement code.
 * @param observeUnavailable Subscribes to changes that invalidate the displayed code.
 * @param onDismiss Closes the dialog.
 * @param inWindow Whether the dialog is hosted in the current window.
 * @param cachedInvite An active invite that can be shown at once.
 */
@Composable
internal fun FriendInviteDialog(
    uid: String,
    createInvite: suspend (refresh: Boolean) -> FriendInvite,
    observeUnavailable: (String, () -> Unit) -> ChatSubscription,
    onDismiss: () -> Unit,
    inWindow: Boolean = false,
    cachedInvite: FriendInvite? = null,
) {
    val inviteLabel = stringResource(R.string.friend_invite)
    // Read here because the sheet opens its own window with a separate clipboard owner.
    val clipboard = LocalClipboard.current
    InviteSheet(inviteLabel, onDismiss, if (inWindow) "friend_invite_dialog" else null) {
        FriendInviteContent(
            uid, createInvite, observeUnavailable, Modifier.weight(1f, fill = false), clipboard, cachedInvite,
            sample = inWindow,
        )
        OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.friend_invite_done)) }
    }
}

@Composable
internal fun InviteSheet(
    title: String,
    onDismiss: () -> Unit,
    target: String?,
    body: @Composable ColumnScope.() -> Unit,
) {
    if (target == null) InboxSheet(title, onDismiss, body)
    else {
        val quickExit = LocalInboxQuickExit.current?.let { exit -> { onDismiss(); exit() } }
        WalkthroughInWindowBottomSheet(target, onDismiss, title, quickExit, body)
    }
}

/**
 * Invite code and sharing for the sheet and the guided walkthrough. The page is complete from the first
 * frame, and only the code itself waits for the server.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FriendInviteContent(
    uid: String,
    createInvite: suspend (refresh: Boolean) -> FriendInvite,
    observeUnavailable: (String, () -> Unit) -> ChatSubscription,
    modifier: Modifier = Modifier,
    clipboard: Clipboard = LocalClipboard.current,
    cachedInvite: FriendInvite? = null,
    sample: Boolean = false,
) {
    val context = LocalContext.current
    val openSystem = LocalSafeSystemLauncher.current
    val inviteLabel = stringResource(R.string.friend_invite)
    val scope = rememberCoroutineScope()
    var invite by remember(uid, sample) {
        mutableStateOf(if (sample) FriendInvite("SAMPLE22", "", System.currentTimeMillis() + 600_000) else cachedInvite)
    }
    var busy by remember(uid, sample) { mutableStateOf(!sample && cachedInvite == null) }
    var unavailable by remember(uid, sample) { mutableStateOf(false) }
    var failure by remember(uid, sample) { mutableStateOf<Exception?>(null) }
    var refreshing by remember(uid, sample) { mutableStateOf(false) }

    /** Loads an invite, or replaces it. No code stays visible while this runs or after it fails. */
    suspend fun generate(refresh: Boolean) {
        if (sample) return
        busy = true
        refreshing = refresh
        failure = null
        invite = null
        unavailable = false
        try {
            invite = createInvite(refresh)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = error
        } finally {
            busy = false
        }
    }
    LaunchedEffect(uid, sample) { if (!sample && invite == null) generate(false) }
    LaunchedEffect(invite, sample) {
        if (sample) return@LaunchedEffect
        invite?.let {
            delay((it.expiresAt - System.currentTimeMillis()).coerceAtLeast(0))
            unavailable = true
        }
    }
    DisposableEffect(uid, invite?.code, sample) {
        val subscription = invite?.takeUnless { sample }?.let { current ->
            observeUnavailable(current.code) {
                if (invite?.code == current.code) unavailable = true
            }
        }
        onDispose { subscription?.close() }
    }
    fun copy(value: String) {
        if (sample) return
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(inviteLabel, value))) }
    }
    val shown = invite?.takeUnless { unavailable }
    Column(
        modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        failure?.let { error -> InboxFailure(
            context.errorWithReason(R.string.fb_errchat_invite_create, error),
            onRetry = { scope.launch { generate(refreshing) } },
        ) }
        if (unavailable) Text(
            stringResource(R.string.friend_invite_unavailable),
            color = Muted,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (shown != null || busy) {
            InviteCodeCard(shown)
            OliveButton(
                onClick = {
                    shown?.takeUnless { sample }?.let { value ->
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, value.link)
                        }
                        openSystem(Intent.createChooser(intent, inviteLabel))
                    }
                },
                enabled = shown != null,
                modifier = Modifier.fillMaxWidth().padding(top = OliveSpace.lg),
            ) {
                Icon(Icons.Outlined.Share, null, Modifier.size(OliveSpace.xl))
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(R.string.friend_invite_share))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OliveOutlinedButton(onClick = { shown?.let { copy(it.code) } }, enabled = shown != null) {
                    Icon(Icons.Outlined.ContentCopy, null, Modifier.size(OliveSpace.xl))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.friend_invite_copy_code))
                }
                OliveOutlinedButton(onClick = { shown?.let { copy(it.link) } }, enabled = shown != null) {
                    Icon(Icons.Outlined.Link, null, Modifier.size(OliveSpace.xl))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.friend_invite_copy_link))
                }
            }
        }
        OliveOutlinedButton(
            onClick = { scope.launch { generate(true) } },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Outlined.Refresh, null, Modifier.size(OliveSpace.xl))
            Spacer(Modifier.width(OliveSpace.sm))
            Text(stringResource(R.string.friend_invite_refresh))
        }
        if (shown != null) Text(
            stringResource(R.string.friend_invite_once),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The code in large type with its expiry.
 *
 * @param invite The invite to show, or null while the code is still on its way.
 */
@Composable
private fun InviteCodeCard(invite: FriendInvite?) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val loading = stringResource(R.string.ui_loading)
    OliveCard(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Text(
                stringResource(R.string.friend_invite_code),
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurface,
            )
            Box(
                Modifier.fillMaxWidth().background(OliveTint.Gold.soft, MaterialTheme.shapes.large)
                    .heightIn(min = 64.dp).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.lg),
                contentAlignment = Alignment.Center,
            ) {
                if (invite == null) CircularProgressIndicator(
                    Modifier.size(OliveSpace.section).testTag("friend_invite_loading").semantics { contentDescription = loading },
                    strokeWidth = 3.dp,
                ) else SelectionContainer {
                    // TalkBack reads single characters instead of a word or a large number.
                    val spoken = invite.code.toList().joinToString(" ")
                    Text(
                        groupedInviteCode(invite.code),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = spoken },
                        color = scheme.onSurface,
                        // Left to right in every language, so Arabic never reorders the code.
                        style = MaterialTheme.typography.headlineMedium.copy(textDirection = TextDirection.Ltr),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (invite != null) {
                val expiresAt = remember(context, invite.expiresAt) {
                    val expiry = Date(invite.expiresAt)
                    "${DateFormat.getMediumDateFormat(context).format(expiry)} · ${DateFormat.getTimeFormat(context).format(expiry)}"
                }
                Text(
                    stringResource(R.string.friend_invite_expires, expiresAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
