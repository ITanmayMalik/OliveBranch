// Shows whether live location is being shared, with whom, for how long, and the stop control.
package com.olive.app.ui.users.user.location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.location.LastKnownPlace
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay

/**
 * Live sharing details shown at the bottom of the map.
 *
 * @property names Display names of the people receiving the location; may be empty while friends load.
 * @property expiresAt Sharing end time as epoch milliseconds.
 * @property onStop Stops live sharing.
 * @property active Whether live location is currently being shared.
 * @property onShare Opens the sharing choices, offered while not sharing.
 * @property lastKnown What contacts can still see while not sharing.
 * @property always Contacts who get the location without an end.
 */
internal class FullScreenSharing(
    val names: List<String>,
    val expiresAt: Long,
    val onStop: () -> Unit,
    val active: Boolean = true,
    val onShare: () -> Unit = {},
    val lastKnown: LastKnownPlace = LastKnownPlace.NONE,
    val always: List<AlwaysLine> = emptyList(),
) {
    /** True while any contact can see a place. */
    val visibleToOthers get() = active || lastKnown != LastKnownPlace.NONE || always.isNotEmpty()
}

/**
 * One line that says whether the location is shared, with whom and for how long, with one button.
 *
 * @param sharing Current sharing details.
 * @param modifier Modifier applied to the line.
 */
@Composable
internal fun LocationSharingBar(sharing: FullScreenSharing, modifier: Modifier = Modifier) {
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val title = when {
        !sharing.active && sharing.lastKnown == LastKnownPlace.VISIBLE -> stringResource(R.string.location_kept_visible)
        !sharing.active && sharing.lastKnown == LastKnownPlace.REMOVING -> stringResource(R.string.location_kept_removing)
        !sharing.active -> stringResource(R.string.maps_not_sharing)
        sharing.names.isEmpty() -> stringResource(R.string.maps_sharing_live)
        else -> stringResource(
            R.string.maps_sharing_with, sharing.names.joinToString(stringResource(R.string.maps_name_separator)),
        )
    }
    val details: @Composable (Modifier) -> Unit = { slot ->
        Row(
            slot.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            OliveIconBadge(
                icon = if (sharing.active) Icons.Filled.LocationOn else Icons.Outlined.LocationOff,
                tint = if (sharing.active) OliveTileColor.Leaf else Muted,
                size = 40.dp,
            )
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
    }
    val keptPlace = !sharing.active && sharing.lastKnown == LastKnownPlace.VISIBLE
    OliveBlock(OliveTint.Olive, modifier.testTag("location_sharing_status")) {
        sharing.always.forEach { AlwaysSharingLine(it) }
        if (sharing.always.isNotEmpty() && !sharing.active && sharing.lastKnown == LastKnownPlace.NONE) {
            // "Not sharing" would be wrong here, so only the way to share with others stays.
            ShareButton(sharing, Modifier.fillMaxWidth())
        } else if (keptPlace) {
            details(Modifier.fillMaxWidth())
            SharingButton(sharing, Modifier.fillMaxWidth())
            ShareButton(sharing, Modifier.fillMaxWidth())
        } else if (stacked) {
            details(Modifier.fillMaxWidth())
            if (sharing.active) SharingTimeLeft(sharing.expiresAt)
            SharingButton(sharing, Modifier.fillMaxWidth())
        } else Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Column(Modifier.weight(1f)) {
                details(Modifier.fillMaxWidth())
                // Lines up with the title, past the 40dp badge and its gap.
                if (sharing.active) SharingTimeLeft(sharing.expiresAt, Modifier.padding(start = 56.dp))
            }
            SharingButton(sharing)
        }
    }
}

/** Counts down outside the live region above, so TalkBack does not announce every minute. */
@Composable
private fun SharingTimeLeft(expiresAt: Long, modifier: Modifier = Modifier) {
    val now by produceState(System.currentTimeMillis(), expiresAt) {
        while (true) {
            value = System.currentTimeMillis()
            delay(5.seconds)
        }
    }
    val (hours, minutes) = shareTimeLeft(expiresAt, now)
    Text(
        when {
            hours > 0 -> stringResource(R.string.map4_left_hours, hours, minutes)
            minutes > 0 -> stringResource(R.string.map4_left_minutes, minutes)
            else -> stringResource(R.string.map4_left_moment)
        },
        modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = Muted,
    )
}

/**
 * Splits the remaining sharing time into whole hours and minutes.
 *
 * @param expiresAt Sharing end time as epoch milliseconds.
 * @param now Current time as epoch milliseconds.
 */
internal fun shareTimeLeft(expiresAt: Long, now: Long): Pair<Int, Int> {
    val minutes = ((expiresAt - now).coerceAtLeast(0L) / 60_000L).toInt()
    return minutes / 60 to minutes % 60
}

/** Stops sharing or removes the last place in one tap, or opens the sharing choices. */
@Composable
private fun SharingButton(sharing: FullScreenSharing, modifier: Modifier = Modifier) {
    if (sharing.active) {
        val label = stringResource(R.string.stop_sharing_location)
        OliveButton(
            onClick = sharing.onStop,
            modifier = modifier.heightIn(min = 48.dp).testTag("stop_location_sharing").semantics { contentDescription = label },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Text(stringResource(R.string.map4_stop), fontWeight = FontWeight.SemiBold) }
    } else if (sharing.lastKnown == LastKnownPlace.VISIBLE) {
        val label = stringResource(R.string.location_kept_remove_description)
        OliveButton(
            onClick = sharing.onStop,
            modifier = modifier.heightIn(min = 48.dp).testTag("remove_last_known_place").semantics { contentDescription = label },
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) { Text(stringResource(R.string.location_kept_remove), fontWeight = FontWeight.SemiBold) }
    } else ShareButton(sharing, modifier)
}

/** Opens the sharing choices. */
@Composable
private fun ShareButton(sharing: FullScreenSharing, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.map4_share_location)
    OliveButton(
        onClick = sharing.onShare,
        modifier = modifier.heightIn(min = 48.dp).testTag("open_location_sharing").semantics { contentDescription = label },
    ) { Text(stringResource(R.string.map4_share), fontWeight = FontWeight.SemiBold) }
}
