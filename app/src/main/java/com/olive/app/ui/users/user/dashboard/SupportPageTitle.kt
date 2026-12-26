// Page title shared by the support directory and activity pages.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.OliveIconButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTopBar
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.users.shared.navigation.FormColumn

/**
 * Compact page title that also receives TalkBack focus when the page or category changes.
 *
 * @param title Page title.
 * @param subtitle Optional short line shown under the title.
 * @param modifier Modifier applied to the title block.
 * @param subtitleLiveRegion Whether subtitle updates announce politely to assistive technology.
 */
@Composable
internal fun SupportPageTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    subtitleLiveRegion: Boolean = false,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(title) {
        withFrameNanos { }
        focusRequester.requestFocusSafely()
    }
    // Merged so TalkBack reads the title and subtitle when focus lands on the row.
    Column(
        modifier
            .focusRequester(focusRequester)
            .focusable()
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                modifier = if (subtitleLiveRegion) {
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                } else Modifier,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * Private page with the back button and title pinned at the top and a scrolling form below.
 *
 * @param title Page title.
 * @param onBack Leaves the page.
 * @param backTag Test tag on the back button.
 * @param subtitle Optional short explanation at the start of the form.
 * @param content Page sections.
 */
@Composable
internal fun PrivateFormPage(
    title: String,
    onBack: () -> Unit,
    backTag: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        OliveTopBar(
            title = { SupportPageTitle(title) },
            leading = {
                // Lines the arrow up with the other private pages.
                OliveIconButton(onBack, Modifier.offset(x = -OliveSpace.sm).testTag(backTag)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
                }
            },
        )
        FormColumn(topPadding = OliveSpace.xs) {
            if (!subtitle.isNullOrBlank()) Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            content()
        }
    }
}
