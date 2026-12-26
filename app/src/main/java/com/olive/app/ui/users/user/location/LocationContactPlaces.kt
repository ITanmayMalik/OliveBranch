// Saved contacts on the map: what the contacts page asks for, and the safe to stay places being shared.
package com.olive.app.ui.users.user.location

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.olive.app.R
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton

/**
 * A saved contact to open on the map.
 *
 * @property uid Linked chat account whose shared location is wanted, or blank.
 * @property address Saved address to look up with the map search, or blank to use the shared location.
 * @property directions Whether to ask for directions once the address is found.
 */
internal data class ContactPlaceRequest(val uid: String = "", val address: String = "", val directions: Boolean = false)

/**
 * Lists safe to stay contacts and lets the ones sharing a location be shown.
 *
 * @param names Contact names by linked account, for safe to stay contacts only.
 * @param points Locations currently shared with this account.
 * @param onShow Receives the shared location the user picked.
 */
@Composable
internal fun SafeToStayPlaces(
    names: Map<String, String>,
    points: List<MapLocationPoint>,
    onShow: (MapLocationPoint) -> Unit,
) {
    if (names.isEmpty()) return
    Text(
        stringResource(R.string.safe_to_stay),
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.semantics { heading() },
    )
    names.forEach { (uid, name) ->
        val point = points.firstOrNull { it.uid == uid }
        Row(
            Modifier.fillMaxWidth().testTag("safe_stay_place_$uid"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (point == null) Text(
                stringResource(R.string.contacts_fb_not_shared),
                style = MaterialTheme.typography.bodySmall,
                color = Muted,
            ) else OliveTextButton(
                onClick = { onShow(point) },
                modifier = Modifier.testTag("safe_stay_show_$uid"),
            ) { Text(stringResource(R.string.contacts_fb_map)) }
        }
    }
}
