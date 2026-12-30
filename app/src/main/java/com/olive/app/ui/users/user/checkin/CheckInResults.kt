// Says who can be reached by a check-in alert, and what was really sent to each person after the time ran out.
package com.olive.app.ui.users.user.checkin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.checkin.CheckInResult
import com.olive.app.data.messaging.Friend
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.oliveAppear

/**
 * Warns while people are being chosen. It never says why someone cannot be notified, because that is private to them.
 *
 * @param reach Answer for each person: null when it could not be checked, no entry while it is being checked.
 */
@Composable
internal fun CheckInReachWarning(chosen: List<Friend>, reach: Map<String, Boolean?>) {
    val unreachable = chosen.filter { reach[it.uid] == false }
    val unchecked = chosen.filter { it.uid in reach && reach[it.uid] == null }
    val modifier = Modifier.padding(OliveSpace.sm).semantics { liveRegion = LiveRegionMode.Polite }
    if (unreachable.isNotEmpty()) OliveNotice(
        if (unreachable.size == chosen.size) stringResource(R.string.checkin_reach_nobody)
        else stringResource(R.string.checkin_reach_some, unreachable.joinToString(", ") { it.username }),
        modifier.testTag("check_in_unreachable"), Icons.Outlined.WarningAmber, OliveTileColor.Rose,
    )
    if (unchecked.isNotEmpty()) OliveNotice(
        stringResource(R.string.checkin_reach_unchecked, unchecked.joinToString(", ") { it.username }),
        modifier.testTag("check_in_reach_unchecked"), Icons.Outlined.Info, OliveTileColor.Honey,
    )
}

private val REACHED = listOf(
    CheckInResult.BOTH to R.string.checkin_result_both,
    CheckInResult.PUSH to R.string.checkin_result_push,
    CheckInResult.EMAIL to R.string.checkin_result_email,
)

/** The page after the time ran out. [outcomes] holds the names of the people behind each result. */
@Composable
internal fun CheckInSent(
    outcomes: Map<CheckInResult, String>,
    busy: Boolean,
    onHotlines: () -> Unit,
    onTellOk: () -> Unit,
    onClose: () -> Unit,
) {
    val reached = REACHED.mapNotNull { (result, text) -> outcomes[result]?.let { stringResource(text, it) } }
    val open = listOfNotNull(
        outcomes[CheckInResult.TRYING]?.let { stringResource(R.string.checkin_result_trying, it) },
        outcomes[CheckInResult.UNKNOWN]?.let { stringResource(R.string.checkin_result_unknown, it) },
    )
    val nobody = reached.isEmpty() && open.isEmpty()
    val failed = listOfNotNull(outcomes[CheckInResult.NONE], outcomes[CheckInResult.FAILED]).joinToString(", ")
    val missed = listOfNotNull(
        failed.takeIf { it.isNotEmpty() }?.let { stringResource(R.string.checkin_result_failed, it) },
        outcomes[CheckInResult.NOT_CONNECTED]?.let { stringResource(R.string.fb_checkin_sent_missed, it) },
    )
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    OliveNotice(
        if (nobody) stringResource(R.string.checkin_result_nobody)
        else (reached + open + stringResource(R.string.checkin_result_not_seen)).joinToString("\n\n"),
        live.oliveAppear(0).testTag("check_in_sent"), Icons.Outlined.WarningAmber, OliveTileColor.Rose,
        title = stringResource(if (nobody) R.string.checkin_result_nobody_title else R.string.checkin_result_title),
    )
    if (missed.isNotEmpty()) OliveNotice(
        missed.joinToString("\n\n"), live.oliveAppear(1).testTag("check_in_missed"), Icons.Outlined.Info, OliveTileColor.Honey,
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (reached.isEmpty()) OutlinedButton(
            onHotlines, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_in_hotlines"),
        ) { Text(stringResource(R.string.handover_open_hotlines)) }
        if (outcomes.keys.any { it != CheckInResult.NOT_CONNECTED }) Button(
            onTellOk, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("check_in_tell_ok"), enabled = !busy,
        ) { Text(stringResource(R.string.fb_checkin_tell_ok), fontWeight = FontWeight.SemiBold) }
        OutlinedButton(onClose, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("check_in_close"), enabled = !busy) {
            Text(stringResource(R.string.close))
        }
    }
}
