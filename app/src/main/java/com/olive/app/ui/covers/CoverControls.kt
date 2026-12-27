// Search submission and switches shared by the covers.
package com.olive.app.ui.covers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.OliveSegmented
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Runs at most one check for the same submitted text, so repeated presses never queue up slow work. */
private class CoverSearchSubmitter(private val scope: CoroutineScope) {
    private var job: Job? = null
    private var pending: String? = null

    /** Starts [check] at once unless the same text is already being checked. */
    fun submit(value: String, check: suspend () -> Unit) {
        if (job?.isActive == true && pending == value) return
        job?.cancel()
        pending = value
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            check()
            pending = null
        }
    }

    /** Drops a check that belongs to an earlier visit. */
    fun cancel() {
        job?.cancel()
        pending = null
    }
}

/**
 * Handles Enter or the search button in a cover. Typing alone never starts the check. Every submission
 * hides the keyboard and keeps the normal results on screen, whatever the outcome.
 *
 * @param interactive Whether the cover is in front. A check still running when it leaves is dropped.
 * @param onOpened Clears the field after the session has moved on.
 * @return Call with the submitted text.
 */
@Composable
internal fun rememberCoverSearchSubmit(
    session: SessionViewModel,
    interactive: Boolean,
    onOpened: () -> Unit,
): (String) -> Unit {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val opened by rememberUpdatedState(onOpened)
    val submitter = remember(scope) { CoverSearchSubmitter(scope) }
    LaunchedEffect(interactive, session.coverReset) { submitter.cancel() }
    return { value ->
        keyboard?.hide()
        submitter.submit(value) { if (session.account.interceptSearchAsync(value)) opened() }
    }
}

/**
 * Sliding switch whose options keep their own test tags.
 *
 * @param tags One test tag for each option, in the same order.
 * @param track Strip behind the options, or null for the colour every cover shares.
 */
@Composable
internal fun CoverSegmented(
    options: List<String>,
    tags: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    track: Color? = null,
) {
    // The shared switch stacks its options in the same case.
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE && options.size > 2
    Box(modifier) {
        // Empty tagged areas sit behind the matching options and never take a touch.
        if (stacked) Column(Modifier.matchParentSize().padding(4.dp)) {
            tags.forEach { Spacer(Modifier.weight(1f).fillMaxWidth().testTag(it)) }
        } else Row(Modifier.matchParentSize().padding(4.dp)) {
            tags.forEach { Spacer(Modifier.weight(1f).fillMaxHeight().testTag(it)) }
        }
        OliveSegmented(options, selectedIndex, onSelect, track = track)
    }
}
