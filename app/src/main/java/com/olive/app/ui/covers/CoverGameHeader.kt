// The top row of the game covers: back, the page's name with its quiet way in, and settings.
package com.olive.app.ui.covers

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveIconButton as IconButton

/**
 * The way in is the same double tap as on the olive. Holding the name does nothing, because holding the olive sends
 * an emergency alert. Only the words themselves take the double tap, so a stray tap beside a button does not count.
 * It has no spoken label or action: a screen reader reads a plain heading, and its users open the olive in Settings.
 *
 * @param tag Start of the test tags, such as "park".
 * @param sos The hidden SOS gesture, on pages where the name has no double tap.
 * @param onDoubleTap Runs after a double tap on the name, or null when a double tap does nothing.
 * @param extra More buttons, placed before Settings.
 */
@Composable
internal fun CoverGameHeader(
    title: String,
    tag: String,
    focus: FocusRequester,
    enabled: Boolean,
    onBack: (() -> Unit)?,
    onDoubleTap: (() -> Unit)?,
    onSettings: () -> Unit,
    sos: Modifier = Modifier,
    extra: @Composable RowScope.() -> Unit = {},
) {
    val open by rememberUpdatedState(onDoubleTap)
    val opens = enabled && onDoubleTap != null
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = OliveSpace.sm),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(onBack, Modifier.size(48.dp).testTag("${tag}_back"), enabled) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
        } else Spacer(Modifier.width(OliveSpace.xs))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Box(
                Modifier.heightIn(min = 48.dp).pointerInput(opens) {
                    // A hold is swallowed, so letting go after one never counts as a tap.
                    if (opens) detectTapGestures(onDoubleTap = { open?.invoke() }, onLongPress = {})
                }.then(if (onDoubleTap == null) sos else Modifier),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    title,
                    Modifier.testTag("${tag}_page_title").focusRequester(focus).focusable(enabled).semantics {
                        heading()
                        paneTitle = title
                    },
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                )
            }
        }
        extra()
        IconButton(onSettings, Modifier.size(48.dp).testTag("${tag}_account_settings"), enabled) {
            Icon(Icons.Outlined.Settings, stringResource(R.string.settings), Modifier.size(24.dp))
        }
    }
}
