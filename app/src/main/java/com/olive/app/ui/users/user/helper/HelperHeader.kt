// The helper's chat header: back, who is talking, then the chat controls, with room left for Quick Exit.
package com.olive.app.ui.users.user.helper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.olive.app.R
import com.olive.app.ui.shared.LocalPrivateBarFooter
import com.olive.app.ui.shared.LocalTopEndReserve
import com.olive.app.ui.shared.OliveHeaderHeight
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveIconButton as IconButton

/** Narrower than this, beside Quick Exit, New chat moves into the overflow so the name stays readable. */
private val INLINE_NEW_CHAT_WIDTH = 290.dp

/**
 * @param scrolled Kept for the screen; the header keeps the page background as messages run under it.
 * @param onSettings Opens the helper settings, or null where this phone has none.
 */
@Composable
internal fun HelperHeader(
    scrolled: Boolean,
    onBack: () -> Unit,
    onNewChat: () -> Unit,
    onHistory: () -> Unit,
    onSettings: (() -> Unit)?,
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            BoxWithConstraints(
                Modifier.fillMaxWidth()
                    .padding(start = OliveSpace.xs, end = maxOf(OliveSpace.xs, LocalTopEndReserve.current)),
            ) {
                val inline = maxWidth >= INLINE_NEW_CHAT_WIDTH
                val narrow = maxWidth < 260.dp
                Row(
                    Modifier.fillMaxWidth().heightIn(min = OliveHeaderHeight),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("helper_back")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                    }
                    HelperLeafAvatar(32.dp)
                    Text(
                        stringResource(R.string.home_helper),
                        Modifier.weight(1f).padding(start = OliveSpace.sm).semantics { heading() },
                        style = if (narrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (inline) {
                        IconButton(onClick = onNewChat, modifier = Modifier.size(48.dp).testTag("helper_new_chat")) {
                            Icon(Icons.Outlined.Add, stringResource(R.string.helper_v4_new_chat))
                        }
                    }
                    HelperHistoryButton(onHistory)
                    if (!inline || onSettings != null) HelperOverflow(onNewChat.takeUnless { inline }, onSettings)
                }
            }
            LocalPrivateBarFooter.current?.invoke()
        }
    }
}

@Composable
private fun HelperOverflow(onNewChat: (() -> Unit)?, onSettings: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        IconButton(onClick = { open = !open }, modifier = Modifier.size(48.dp).testTag("helper_more")) {
            Icon(Icons.Outlined.MoreVert, stringResource(R.string.helperui_more))
        }
        // Not focusable, so one tap on Quick Exit still leaves while the menu is open. Back is handled here instead.
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, properties = PopupProperties(focusable = false)) {
            if (onNewChat != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.helper_v4_new_chat)) },
                    leadingIcon = { Icon(Icons.Outlined.Add, null) },
                    onClick = {
                        open = false
                        onNewChat()
                    },
                    modifier = Modifier.testTag("helper_new_chat"),
                )
            }
            if (onSettings != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.helper_settings_title)) },
                    leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                    onClick = {
                        open = false
                        onSettings()
                    },
                    modifier = Modifier.testTag("helper_settings"),
                )
            }
        }
    }
    BackHandler(enabled = open) { open = false }
}
