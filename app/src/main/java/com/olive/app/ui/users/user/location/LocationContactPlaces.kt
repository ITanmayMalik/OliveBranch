// Saved contacts on the map: what the contacts page asks for, and the safe to stay places being shared.
package com.olive.app.ui.users.user.location

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.OliveTileColor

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
    val entries = names.entries.toList()
    OliveSection(title = stringResource(R.string.safe_to_stay)) {
        entries.forEachIndexed { index, (uid, name) ->
            val point = points.firstOrNull { it.uid == uid }
            OliveRow(
                title = name,
                modifier = Modifier.testTag("safe_stay_place_$uid"),
                icon = Icons.Outlined.LocationOn,
                iconTint = if (point != null) OliveTileColor.Teal else Muted,
                value = if (point == null) stringResource(R.string.contacts_fb_not_shared) else null,
                divider = index < entries.lastIndex,
                trailing = if (point == null) null else {
                    {
                        OliveTextButton(
                            onClick = { onShow(point) },
                            modifier = Modifier.testTag("safe_stay_show_$uid"),
                        ) { Text(stringResource(R.string.contacts_fb_map)) }
                    }
                },
            )
        }
    }
}
