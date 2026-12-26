// The Safe Contact's own profile page and the row components shared with the home page.
package com.olive.app.ui.users.safecontact

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTopBar
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel

/**
 * Shows the trusted contact's own profile and account actions.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Account profile details.
 */
@Composable
internal fun SafeContactProfile(session: SessionViewModel, profile: UserProfile) {
    val uiText = rememberResourceText()
    Column(Modifier.fillMaxSize()) {
        OliveTopBar(
            title = {},
            leading = {
                IconButton(
                    onClick = session.navigation::back,
                    modifier = Modifier.testTag("safe_contact_profile_back"),
                ) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiText(R.string.ui_previous_safe_page))
                }
            },
        )
        FormColumn {
            OliveLargeTitle(stringResource(R.string.my_profile))
            Column(Modifier.fillMaxWidth().oliveAppear(0)) {
                SafeContactIdentityCard(profile) { session.navigation.openSafePage(SafePage.Settings) }
            }
            OliveSection(Modifier.oliveAppear(1)) {
                SafeContactProfileRow(uiText(R.string.username), profile.username, Icons.Outlined.AlternateEmail, iconTint = OliveTileColor.Sky)
                SafeContactProfileRow(uiText(R.string.date_of_birth), profile.dob, Icons.Outlined.Cake, iconTint = OliveTileColor.Honey)
                SafeContactProfileRow(
                    uiText(R.string.region_city_state), profile.region, Icons.Outlined.LocationOn,
                    iconTint = OliveTileColor.Teal, divider = false,
                )
            }
            Button(
                onClick = { session.navigation.openSafePage(SafePage.Settings) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).oliveAppear(2).testTag("safe_contact_edit_profile"),
            ) {
                Icon(Icons.Outlined.Edit, null)
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(R.string.safe_contact_edit_profile))
            }
        }
    }
}

/**
 * Shows the trusted contact's profile summary and opens account settings.
 *
 * @param profile Account profile details.
 * @param onClick Callback invoked when the control is activated.
 */
@Composable
internal fun SafeContactIdentityCard(profile: UserProfile, onClick: () -> Unit) {
    val avatarSize = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 52.dp else 64.dp
    OliveBlock(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("safe_contact_identity"),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveAvatar(profile.fullName.ifBlank { profile.username }, size = avatarSize)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(
                    profile.fullName.ifBlank { profile.username },
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    "@${profile.username}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    stringResource(R.string.safe_contact),
                    style = MaterialTheme.typography.labelLarge,
                    color = OliveTint.Olive.solid
                )
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                stringResource(R.string.my_profile),
                tint = Muted,
            )
        }
    }
}

/**
 * One navigation row on the Safe Contact home page.
 *
 * @param label Accessible label or display caption.
 * @param description Short explanation of the destination.
 * @param icon Leading icon.
 * @param tag Test tag of the row.
 * @param badgeCount Count of new items, hidden when zero.
 * @param onClick Callback invoked when the control is activated.
 * @param modifier Compose modifier applied to the root layout.
 * @param divider Whether to draw the separator below the row.
 */
@Composable
internal fun SafeContactActionCard(
    label: String, description: String, icon: ImageVector, tag: String, badgeCount: Int,
    onClick: () -> Unit, modifier: Modifier = Modifier, divider: Boolean = true,
    iconTint: Color = OliveTileColor.Leaf,
) {
    OliveRow(
        title = label,
        modifier = modifier.testTag(tag),
        subtitle = description,
        icon = icon,
        iconTint = iconTint,
        value = if (badgeCount > 99) "99+" else badgeCount.takeIf { it > 0 }?.toString(),
        divider = divider,
        onClick = onClick,
    )
}

/**
 * One read only account detail.
 *
 * @param label Accessible label or display caption.
 * @param value Stored value, replaced with a placeholder when blank.
 * @param icon Leading icon.
 * @param divider Whether to draw the separator below the row.
 */
@Composable
internal fun SafeContactProfileRow(
    label: String,
    value: String,
    icon: ImageVector,
    divider: Boolean = true,
    iconTint: Color = OliveTileColor.Leaf,
) {
    OliveRow(
        title = label,
        subtitle = value.ifBlank { stringResource(R.string.not_provided) },
        icon = icon,
        iconTint = iconTint,
        divider = divider,
    )
}
