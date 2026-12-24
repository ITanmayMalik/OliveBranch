// Shows whether live location is being shared, with whom, and the stop control.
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor

/**
 * Card stating the live sharing state in plain words, with a full width stop button while sharing.
 *
 * @param active Whether live location is currently being shared.
 * @param names Display names of the people receiving the location; may be empty while friends load.
 * @param expiresAt Sharing end time as epoch milliseconds.
 * @param onStop Stops live sharing.
 * @param modifier Modifier applied to the card.
 */
@Composable
internal fun LocationSharingStatus(
    active: Boolean,
    names: List<String>,
    expiresAt: Long,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OliveSection(modifier.testTag("location_sharing_status")) {
        Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            LocationSharingSummary(active, names, expiresAt)
            if (active) LocationStopSharingButton(onStop, Modifier.fillMaxWidth())
        }
    }
}

/**
 * Says whether the location is shared, with whom, and until when.
 *
 * @param active Whether live location is currently being shared.
 * @param names Display names of the people receiving the location; may be empty while friends load.
 * @param expiresAt Sharing end time as epoch milliseconds.
 * @param modifier Modifier applied to the row.
 */
@Composable
internal fun LocationSharingSummary(
    active: Boolean,
    names: List<String>,
    expiresAt: Long,
    modifier: Modifier = Modifier,
) {
    val title = when {
        !active -> stringResource(R.string.maps_not_sharing)
        names.isEmpty() -> stringResource(R.string.maps_sharing_live)
        else -> stringResource(R.string.maps_sharing_with, names.joinToString(stringResource(R.string.maps_name_separator)))
    }
    Row(
        modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        OliveIconBadge(
            icon = if (active) Icons.Filled.LocationOn else Icons.Outlined.LocationOff,
            tint = if (active) OliveTileColor.Leaf else Muted,
            size = 36.dp,
            filled = active,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                if (active) stringResource(R.string.location_sharing_until, formatShareTime(expiresAt))
                else stringResource(R.string.maps_not_sharing_help),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            )
        }
    }
}

/**
 * Stops live sharing in one tap.
 *
 * @param onStop Stops live sharing.
 * @param modifier Modifier that sizes the button.
 */
@Composable
internal fun LocationStopSharingButton(onStop: () -> Unit, modifier: Modifier = Modifier) {
    OliveButton(
        onClick = onStop,
        modifier = modifier.heightIn(min = 48.dp).testTag("stop_location_sharing"),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
    ) { Text(stringResource(R.string.stop_sharing_location), textAlign = TextAlign.Center) }
}
