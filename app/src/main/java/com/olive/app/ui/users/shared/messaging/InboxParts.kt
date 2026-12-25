package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.SyncProblem
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.SUPPORT_TAG_NEEDS_ADMIN
import com.olive.app.data.messaging.SUPPORT_TAG_PLAN_CONSULT
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.Field
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.util.Locale

internal val LocalInboxQuickExit = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun InboxHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onBackground,
    )
}

/** Tints and shapes that person-avatars rotate through. The same name always gets the same pair. */
private val InboxAvatarTints = listOf(OliveTint.Mint, OliveTint.Sun, OliveTint.Rose, OliveTint.Sky, OliveTint.Lilac)
private val InboxAvatarShapes = listOf(
    OliveShapes.Flower, OliveShapes.Cookie, OliveShapes.Burst, OliveShapes.Clover, OliveShapes.Circle, OliveShapes.Square,
)

/**
 * Coloured playful shape with the person's letters, or the symbol of a support or group chat.
 * Chats and friends have no photo here, so the shape always carries the colour.
 *
 * @param solid Fills the shape with the strong colour for unread or highlighted chats, and a soft wash otherwise.
 */
@Composable
internal fun InboxShapeAvatar(
    name: String,
    size: Dp,
    modifier: Modifier = Modifier,
    solid: Boolean = false,
    symbol: ImageVector? = null,
) {
    val hash = name.trim().lowercase(Locale.ROOT).hashCode()
    val tint = InboxAvatarTints[Math.floorMod(hash, InboxAvatarTints.size)]
    val shape = InboxAvatarShapes[Math.floorMod(hash / InboxAvatarTints.size, InboxAvatarShapes.size)]
    val ink = if (solid) tint.onSolid else tint.solid
    Box(
        modifier.size(size).background(if (solid) tint.solid else tint.soft, shape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        if (symbol != null || oliveInitials(name).isEmpty()) {
            Icon(symbol ?: Icons.Outlined.Person, null, Modifier.size(size * .5f), tint = ink)
        } else {
            val fontSize = with(LocalDensity.current) { (size * .38f).toSp() }
            Text(
                oliveInitials(name),
                color = ink,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = fontSize, lineHeight = fontSize),
            )
        }
    }
}

/**
 * Coloured empty state: a big playful shape, one bold title and one short line on a block of colour.
 *
 * @param tint The block colour, chosen for the kind of empty list.
 */
@Composable
internal fun InboxEmptyBlock(
    icon: ImageVector,
    title: String,
    message: String,
    tint: OliveTint,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    OliveBlock(tint = tint, modifier = modifier) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveShapeIcon(icon, tint, OliveShapes.Flower, size = 88.dp, solid = true)
            Text(
                title,
                Modifier.padding(top = OliveSpace.sm).semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center,
            )
            Text(message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if (action != null) Box(Modifier.padding(top = OliveSpace.sm)) { action() }
        }
    }
}

@Composable
internal fun SupportInboxFilters(session: SessionViewModel, selected: String, onSelect: (String) -> Unit) {
    if (session.accountRole == AccountRole.ADMIN) return
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        visibleSupportTags(session.accountRole).forEach { tag ->
            InboxPill(
                label = stringResource(
                    when (tag) {
                        SUPPORT_TAG_PLAN_CONSULT -> R.string.support_filter_plan_consults
                        SUPPORT_TAG_NEEDS_ADMIN -> R.string.support_filter_needs_admin
                        else -> R.string.support_filter_support
                    },
                ),
                count = session.messages.unreadCountForSupportTag(tag),
                selected = selected == tag,
                modifier = Modifier.testTag("support_filter_$tag"),
                onClick = { onSelect(tag) },
            )
        }
    }
}

/**
 * Friendly placeholder for each kind of empty list.
 *
 * @param hasContacts Whether the rail already offers someone to message.
 * @param onAdd Opens the add sheet from the empty direct message list.
 */
@Composable
internal fun InboxEmpty(
    queryActive: Boolean,
    unreadFiltered: Boolean,
    archived: Boolean,
    tickets: Boolean,
    organization: Boolean,
    clearQuery: () -> Unit,
    clearUnread: () -> Unit,
    hasContacts: Boolean = false,
    onAdd: (() -> Unit)? = null,
) {
    InboxEmptyBlock(
        icon = when {
            queryActive -> Icons.Outlined.Search
            unreadFiltered -> Icons.Outlined.TaskAlt
            archived -> Icons.Outlined.Archive
            tickets || organization -> Icons.Outlined.SupportAgent
            else -> Icons.Outlined.Forum
        },
        tint = when {
            queryActive -> OliveTint.Sky
            unreadFiltered -> OliveTint.Mint
            archived -> OliveTint.Lilac
            tickets || organization -> OliveTint.Rose
            else -> OliveTint.Sun
        },
        title = stringResource(when {
            queryActive -> R.string.chat_no_search_results
            unreadFiltered -> R.string.chat_all_read
            archived -> R.string.no_archived_chats
            tickets || organization -> R.string.support_no_conversations
            else -> R.string.inbox_rail_empty_title
        }),
        message = stringResource(when {
            queryActive -> R.string.chat_no_search_results_message
            unreadFiltered -> R.string.chat_all_read_message
            archived -> R.string.chat_empty_archived_message
            organization -> R.string.chat_empty_staff_message
            tickets -> R.string.chat_empty_tickets_message
            hasContacts -> R.string.inbox_rail_empty_contacts
            else -> R.string.inbox_rail_empty_message
        }),
        action = when {
            queryActive -> {
                { OliveTextButton(onClick = clearQuery) { Text(stringResource(R.string.clear_search)) } }
            }
            unreadFiltered -> {
                { OliveTextButton(onClick = clearUnread) { Text(stringResource(R.string.inbox_show_all)) } }
            }
            onAdd != null && !archived && !tickets && !organization && !hasContacts -> {
                {
                    OliveButton(onClick = onAdd, modifier = Modifier.testTag("inbox_empty_add")) {
                        Icon(Icons.Outlined.PersonAdd, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(OliveSpace.sm))
                        Text(stringResource(R.string.inbox_add_someone))
                    }
                }
            }
            else -> null
        },
    )
}

@Composable
internal fun InboxFailure(message: String, onDismiss: (() -> Unit)? = null, onRetry: (() -> Unit)? = null) {
    if (onRetry != null) OliveFailure(message, onRetry)
    else OliveNotice(
        message,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        icon = Icons.Outlined.ErrorOutline,
        tint = OliveTileColor.Honey,
        actions = onDismiss?.let { dismiss ->
            { OliveTextButton(onClick = dismiss) { Text(stringResource(R.string.close)) } }
        },
    )
}

@Composable
internal fun InboxReconnect(session: SessionViewModel, actionError: String?) {
    var password by remember(session.coverAccountId) { mutableStateOf("") }
    var validate by remember { mutableStateOf(false) }
    var shake by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    OliveCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            OliveNotice(
                stringResource(R.string.ui_your_local_olive_branch_account_is_locked_safely_but_firebase_nee),
                icon = Icons.Outlined.SyncProblem,
                tint = OliveTileColor.Honey,
                title = stringResource(R.string.ui_reconnect_your_account),
            )
            Box(Modifier.focusRequester(focus)) {
                Field(
                    stringResource(R.string.ui_account_password),
                    password,
                    "messaging_reconnect_password",
                    secret = true,
                    showSecretToggle = true,
                    enabled = !session.messages.busy,
                    error = if (validate && password.isBlank()) stringResource(R.string.enter_your_current_password) else null,
                    shakeTrigger = shake,
                ) {
                    password = it.take(128)
                    validate = false
                }
            }
            OliveButton(
                onClick = {
                    if (password.isBlank()) {
                        validate = true
                        shake += 1
                        focus.requestFocusSafely()
                    } else session.messages.reconnectMessaging(password) { password = "" }
                },
                enabled = !session.messages.busy,
                modifier = Modifier.testTag("messaging_reconnect"),
            ) {
                if (session.messages.busy) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(OliveSpace.sm))
                }
                Text(stringResource(R.string.reconnect))
            }
            actionError?.let { InboxFailure(it, onDismiss = { session.runtime.state.message = null }) }
        }
    }
}

@Composable
internal fun InboxSheet(title: String, onDismiss: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    val quickExit = LocalInboxQuickExit.current
    OliveSheet(onDismiss = onDismiss) {
        Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        // The body shrinks first, so tall content or the keyboard never pushes Quick Exit out of the sheet.
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) { body() }
        // Quick Exit sits at the bottom end of every sheet, where it is always in reach under the content.
        quickExit?.let { exit ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OliveFilledTonalButton(
                    onClick = { onDismiss(); exit() },
                    modifier = Modifier.testTag("inbox_sheet_quick_exit"),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ExitToApp, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.quick_exit))
                }
            }
        }
    }
}
