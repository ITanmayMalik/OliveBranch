// Page title shared by the support directory and activity pages.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.semantics
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.requestFocusSafely

/**
 * Large page title that also receives TalkBack focus when the page or category changes.
 *
 * @param title Page title.
 * @param subtitle Optional short line shown under the title.
 */
@Composable
internal fun SupportPageTitle(title: String, subtitle: String? = null) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(title) {
        withFrameNanos { }
        focusRequester.requestFocusSafely()
    }
    // Merged so TalkBack reads the title and subtitle when focus lands on the row.
    OliveLargeTitle(
        title,
        Modifier.focusRequester(focusRequester).focusable().semantics(mergeDescendants = true) {},
        subtitle = subtitle,
    )
}
