package com.olive.app.ui.users.user.account

import com.olive.app.ui.users.user.dashboard.HomeToolRow
import com.olive.app.ui.users.user.dashboard.HomeToolGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.user.dashboard.QuickMenuChoices
import com.olive.app.ui.users.user.dashboard.featureColor
import com.olive.app.ui.users.user.dashboard.quickMenuChoices
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.onboarding.ProfilePhotoAvatar
import com.olive.app.ui.users.shared.onboarding.rememberProfilePhoto

/** Icon and tint that identify a settings group, in the list and on its own page. */
internal fun SettingsCategory.look(): Pair<ImageVector, OliveTint> = when (this) {
    SettingsCategory.Profile -> Icons.Outlined.PersonOutline to OliveTint.Sky
    SettingsCategory.Password -> Icons.Outlined.Key to OliveTint.Plum
    SettingsCategory.Privacy -> Icons.Outlined.LockClock to OliveTint.Teal
    SettingsCategory.Permissions -> Icons.Outlined.Tune to OliveTint.Gold
}

/**
 * Lists the private User settings groups directly under the page title.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile shown in the header card.
 * @param choose Called with the settings tab the user opens.
 */
@Composable
internal fun SettingsGroups(session: SessionViewModel, profile: UserProfile, choose: (SettingsCategory) -> Unit) {
    val text = rememberResourceText()
    val timeout = session.idleTimeoutSeconds()
    val duration = if (timeout % 60 == 0) text(R.string.idle_lock_minutes, timeout / 60)
        else text(R.string.idle_lock_minutes_seconds, timeout / 60, timeout % 60)
    val entryMethod = text(
        if (session.account.usesDeviceLock) R.string.entry_device_lock else R.string.profile_pin_title,
    )
    val uid = session.coverAccountId
    var showMenu by remember(uid) { mutableStateOf(false) }
    if (showMenu && uid != null) QuickMenuSheet(uid) { showMenu = false }
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().oliveScrollbar(scroll).verticalScroll(scroll)
            .padding(horizontal = OliveSpace.lg)
            .padding(top = OliveSpace.xs, bottom = com.olive.app.ui.shared.LocalPrivateBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        @Composable
        fun group(tab: SettingsCategory, info: String, first: Boolean = false, last: Boolean = false) {
            val (icon, tint) = tab.look()
            HomeToolRow(
                text(tab.label), icon, tint,
                Modifier.testTag(tab.tag).walkthroughTarget(tab.tag),
                subtitle = info, first = first, last = last,
            ) { choose(tab) }
        }
        SettingsProfileCard(session, profile)
        UpdateAppSection()
        HomeToolGroup(text(R.string.nav_groups)) {
            group(SettingsCategory.Profile, session.coverType.localizedTitle(text) + " · " + entryMethod, first = true)
            group(SettingsCategory.Password, text(R.string.settings_password_info), last = true)
        }
        HomeToolGroup(text(R.string.nav_device), Modifier.padding(top = OliveSpace.xs)) {
            group(SettingsCategory.Privacy, text(R.string.settings_lock_after, duration), first = true)
            HomeToolRow(
                text(R.string.fb_quick_menu), Icons.Outlined.Tune, OliveTint.Olive,
                Modifier.testTag("settings_quick_menu"), subtitle = text(R.string.fb_choose_shortcuts),
            ) { showMenu = true }
            group(SettingsCategory.Permissions, text(R.string.settings_permissions_info), last = true)
        }
        AppVersionFooter()
    }
}

@Composable
private fun QuickMenuSheet(uid: String, dismiss: () -> Unit) {
    val context = LocalContext.current
    val choices = remember(context, uid) { QuickMenuChoices(context, uid) }
    var selected by remember(choices) { mutableStateOf(choices.read()) }
    OliveSheet(onDismiss = dismiss, title = stringResource(R.string.fb_quick_menu), quickExit = LocalQuickExit.current) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.fb_emergency_first), Modifier.padding(bottom = OliveSpace.md))
            quickMenuChoices.forEachIndexed { index, choice ->
                val page = choice.page
                SettingsSwitchRow(
                    title = stringResource(choice.label),
                    icon = choice.icon,
                    tint = page.featureColor(),
                    checked = page in selected,
                    tag = "quick_menu_choice_${page.name.lowercase()}",
                    divider = index < quickMenuChoices.lastIndex,
                ) { checked ->
                    selected = if (checked) selected + page else selected - page
                    choices.save(selected)
                }
            }
        }
    }
}

/** Header card with the person's picture and name. Tapping it opens My profile. */
@Composable
private fun SettingsProfileCard(session: SessionViewModel, profile: UserProfile) {
    val photo = rememberProfilePhoto(session.coverAccountId)
    val name = profile.fullName.ifBlank { profile.username }
    // The card at the top of the page. The pull chain hangs over its end; only the ball takes the tap.
    OliveActionSurface(
        onClick = { session.navigation.openSafePage(SafePage.Profile) },
        modifier = Modifier.fillMaxWidth().testTag("settings_profile_card"),
        shape = oliveBlockShape(),
        contentColor = Ink,
    ) {
        Row(
            Modifier.fillMaxWidth().oliveWash(OliveTint.Olive).padding(OliveSpace.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            Box(Modifier.border(2.5.dp, OliveTint.Olive.solid, CircleShape).padding(4.dp)) {
                ProfilePhotoAvatar(photo.image, name, 64.dp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.my_profile), style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
            // Room for the chain, so it never covers the name.
            Spacer(Modifier.width(SettingsChainReserve - OliveSpace.xxl))
        }
    }
}
