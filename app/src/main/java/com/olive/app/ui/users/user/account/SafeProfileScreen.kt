// Shows a person's own account: who they are in the app, how it is protected, and what it has saved.
package com.olive.app.ui.users.user.account

import android.content.ClipData
import android.os.PersistableBundle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.ProfileAvatar
import com.olive.app.data.account.ProfileAvatarStore
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveHero
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.users.shared.onboarding.ProfilePhotoAvatar
import com.olive.app.ui.users.shared.onboarding.ProfilePhotoControls
import com.olive.app.ui.users.shared.onboarding.rememberProfilePhoto
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.localizedTitle
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.shared.systemLocale
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.dashboard.HomeProgressRing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The account page: picture and name, how complete it is, a security check-up, shortcuts, then saved details.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile whose private details are shown.
 * @param onOpenPage Opens another private page.
 */
@Composable
internal fun SafeProfileScreen(
    session: SessionViewModel,
    profile: UserProfile,
    onOpenPage: (SafePage) -> Unit = session.navigation::openSafePage,
) {
    /** Opens Settings on the tab that holds the chosen item. */
    fun openSettings(tab: SettingsCategory) {
        SettingsTabRequest.set(tab)
        onOpenPage(SafePage.Settings)
    }
    val titleFocus = remember { FocusRequester() }
    // Moves TalkBack to the title when the page opens, like the other private pages.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        titleFocus.requestFocusSafely()
    }
    FormColumn {
        SafeBack(session)
        OliveLargeTitle(
            stringResource(R.string.my_profile),
            Modifier.focusRequester(titleFocus).focusable(),
            subtitle = stringResource(R.string.profile_title_hint),
        )
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            ProfileHero(session, session.coverAccountId, profile) { openSettings(SettingsCategory.Profile) }
            ProfileCompleteness(profile)
            ProfileSecurityCheckup(session, profile, ::openSettings)
            ProfileLinks(profile.role, onOpenPage)
            ProfileDetails(profile)
            if (profile.role == AccountRole.USER) PrivateDetails(profile)
        }
    }
}

/**
 * Shows the avatar, name, username and role, with the avatar picker behind the picture.
 *
 * @param session Shared session, used while the system photo picker is in front.
 * @param uid Account that owns the avatar, or null when none is signed in.
 * @param profile Profile shown in the card.
 * @param onEdit Opens the profile form.
 */
@Composable
private fun ProfileHero(session: SessionViewModel, uid: String?, profile: UserProfile, onEdit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val uiText = rememberResourceText()
    val store = remember(context) { ProfileAvatarStore(context) }
    val displayName = profile.fullName.ifBlank { profile.username }
    val photo = rememberProfilePhoto(uid)
    var avatar by remember(uid) { mutableStateOf(ProfileAvatar()) }
    var choosing by remember(uid) { mutableStateOf(false) }
    var saving by remember(uid) { mutableStateOf(false) }
    var failed by remember(uid) { mutableStateOf(false) }
    LaunchedEffect(uid, store) {
        // An unreadable file only costs the picture, so fall back to the automatic one.
        if (uid != null) avatar = withContext(Dispatchers.IO) {
            runCatching { store.read(uid) }.getOrDefault(ProfileAvatar())
        }
    }
    OliveHero(Modifier.walkthroughTarget("profile_summary_cards").testTag("profile_hero")) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                Modifier.clip(MaterialTheme.shapes.large)
                    .clickable(enabled = uid != null, role = Role.Button) {
                        failed = false
                        choosing = true
                    }
                    .testTag("profile_avatar_edit").padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ProfilePhotoAvatar(
                    photo.image,
                    displayName,
                    size = 96.dp,
                    paletteIndex = avatar.colour,
                    symbol = AvatarSymbol.fromKey(avatar.symbol)?.icon,
                )
                Text(stringResource(R.string.profile_edit_avatar), style = MaterialTheme.typography.labelLarge)
            }
            Text(
                displayName,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            UsernameWithCopy(profile.username)
            OliveChip(
                profile.role.localizedTitle(uiText),
                icon = Icons.Outlined.VerifiedUser,
                tint = androidx.compose.ui.graphics.Color.White,
            )
            com.olive.app.ui.shared.OliveButton(onClick = onEdit, modifier = Modifier.testTag("profile_edit")) {
                Text(stringResource(R.string.profile_edit_details))
            }
        }
    }
    ProfilePhotoControls(session, photo)
    if (choosing && uid != null) ProfileAvatarPicker(
        name = displayName,
        saved = avatar,
        failed = failed,
        saving = saving,
        onSave = { chosen ->
            saving = true
            failed = false
            scope.launch {
                // Finish writing even when the person leaves the page straight away.
                val result = withContext(NonCancellable + Dispatchers.IO) { runCatching { store.save(uid, chosen) } }
                saving = false
                failed = result.isFailure
                if (result.isSuccess) {
                    avatar = chosen
                    choosing = false
                }
            }
        },
        onDismiss = { choosing = false },
    )
}

/**
 * Shows the username with a copy button. The clipboard label is empty and the preview is hidden, so nothing
 * outside the app reveals where the text came from.
 *
 * @param username Username without the at sign.
 */
@Composable
private fun UsernameWithCopy(username: String) {
    if (username.isBlank()) return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(username) { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.profile_username_at, username),
            modifier = Modifier.weight(1f, fill = false),
            // Keeps the at sign in front of the name in right-to-left languages.
            style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
        )
        IconButton(
            onClick = {
                scope.launch {
                    try {
                        val clip = ClipData.newPlainText("", username)
                        clip.description.extras = PersistableBundle().apply {
                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                        }
                        clipboard.setClipEntry(ClipEntry(clip))
                        copied = true
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        copied = false
                    }
                }
            },
            modifier = Modifier.testTag("profile_copy_username"),
        ) { Icon(Icons.Outlined.ContentCopy, stringResource(R.string.profile_copy_username)) }
    }
    if (copied) Text(
        stringResource(R.string.profile_username_copied),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodySmall,
    )
}

/**
 * Lists the profile items that count towards completeness. Details about the situation are never requested here.
 *
 * @param profile Profile to measure.
 * @return Each item's label with whether it is filled in.
 */
internal fun profileCompleteness(profile: UserProfile): List<Pair<Int, Boolean>> = buildList {
    add(R.string.profile_field_name to profile.fullName.isNotBlank())
    add(R.string.profile_field_birthday to profile.dob.isNotBlank())
    if (profile.role == AccountRole.USER) {
        add(R.string.profile_field_city to profile.address.city.isNotBlank())
        add(R.string.profile_field_contact to profile.contacts.isNotEmpty())
    }
    add(R.string.profile_field_email to profile.email.isNotBlank())
}

/**
 * Shows how much of the profile is filled in and names what is missing, without pressure to add it.
 *
 * @param profile Profile to measure.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileCompleteness(profile: UserProfile) {
    val uiText = rememberResourceText()
    val items = remember(profile) { profileCompleteness(profile) }
    val done = items.count { it.second }
    val missing = items.filterNot { it.second }.map { uiText(it.first) }
    OliveSection(Modifier.testTag("profile_completeness"), title = stringResource(R.string.profile_complete_title)) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp).semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            HomeProgressRing(done, items.size, Icons.Outlined.VerifiedUser, size = 96.dp)
            Text(
                stringResource(R.string.profile_complete_count, done, items.size),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            // The sentence below names what is missing, so screen readers skip these badges.
            FlowRow(
                Modifier.fillMaxWidth().clearAndSetSemantics {},
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                items.forEach { (label, filled) ->
                    OliveChip(
                        uiText(label),
                        icon = if (filled) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                        tint = if (filled) OliveTileColor.Leaf else Muted,
                    )
                }
            }
            Text(
                if (missing.isEmpty()) stringResource(R.string.profile_complete_done)
                else stringResource(
                    R.string.profile_complete_missing,
                    missing.joinToString(stringResource(R.string.profile_list_separator)),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = Muted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private data class ProfileLink(
    val page: SafePage,
    val label: Int,
    val icon: ImageVector,
    val tint: androidx.compose.ui.graphics.Color,
)

/**
 * Lists shortcuts to the pages people open most from their account.
 *
 * @param role Account role. Contacts and account activity only exist for users.
 * @param onOpenPage Opens the chosen page.
 */
@Composable
private fun ProfileLinks(role: AccountRole, onOpenPage: (SafePage) -> Unit) {
    val links = buildList {
        if (role == AccountRole.USER) add(ProfileLink(SafePage.Contacts, R.string.safe_contacts, Icons.Outlined.Contacts, OliveTileColor.Teal))
        add(ProfileLink(SafePage.SafetyPlan, R.string.support_safety_plan, Icons.Outlined.Checklist, OliveTileColor.Leaf))
        add(ProfileLink(SafePage.Documents, R.string.support_documents, Icons.Outlined.Folder, OliveTileColor.Sky))
        if (role == AccountRole.USER) add(ProfileLink(SafePage.Activity, R.string.account_activity, Icons.Outlined.History, OliveTileColor.Honey))
        add(ProfileLink(SafePage.Walkthrough, R.string.support_walkthrough, Icons.AutoMirrored.Outlined.MenuBook, OliveTileColor.Plum))
        add(ProfileLink(SafePage.Settings, R.string.settings, Icons.Outlined.Settings, OliveTileColor.Rose))
    }
    OliveSection(title = stringResource(R.string.profile_links_title)) {
        links.forEachIndexed { index, link ->
            OliveRow(
                title = stringResource(link.label),
                modifier = Modifier.testTag("profile_link_${link.page.name.lowercase()}"),
                icon = link.icon,
                iconTint = link.tint,
                divider = index < links.lastIndex,
                onClick = { onOpenPage(link.page) },
            )
        }
    }
}

/**
 * Shows the everyday account details that are safe to leave on screen.
 *
 * @param profile Profile whose details are shown.
 */
@Composable
private fun ProfileDetails(profile: UserProfile) {
    val locale = systemLocale()
    OliveSection(title = stringResource(R.string.profile_about_title)) {
        DetailRow(stringResource(R.string.date_of_birth), profile.dob)
        DetailRow(stringResource(R.string.preferred_language), locale.getDisplayLanguage(locale))
        DetailRow(stringResource(R.string.region_city_state), profile.region, divider = false)
    }
    if (profile.role in setOf(AccountRole.USER, AccountRole.SAFE_CONTACT)) {
        OliveSection(title = stringResource(R.string.profile_contact_title)) {
            val hasEmail = profile.email.isNotBlank()
            DetailRow(stringResource(R.string.ui_email), profile.email, divider = hasEmail)
            if (hasEmail) DetailRow(
                stringResource(R.string.email_notifications_label),
                stringResource(
                    if (profile.emailCommunicationConsent) R.string.email_notifications_enabled
                    else R.string.email_notifications_disabled
                ),
                divider = false,
            )
        }
    }
}

/**
 * Keeps names, the situation and the address hidden until the person asks for them. They hide again when the
 * page closes, the app is paused or the screen is rebuilt, so the choice is never saved.
 *
 * @param profile Profile whose private details are shown.
 */
@Composable
private fun PrivateDetails(profile: UserProfile) {
    var revealed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        onPauseOrDispose { revealed = false }
    }
    OliveSection(
        Modifier.testTag("profile_private_section"),
        title = stringResource(R.string.profile_private_title),
        footer = stringResource(R.string.profile_private_footer),
    ) {
        if (revealed) {
            val address = with(profile.address) {
                listOf(line1, line2, city, province, postalCode, country).filter { it.isNotBlank() }.joinToString(", ")
            }
            DetailRow(stringResource(R.string.people_experiencing_abuse), profile.affectedNames)
            DetailRow(stringResource(R.string.abuser_s_name), profile.abuserName)
            DetailRow(stringResource(R.string.situation), profile.situation)
            DetailRow(stringResource(R.string.delivery_address), address)
            TextButton(
                onClick = { revealed = false },
                modifier = Modifier.fillMaxWidth().testTag("profile_private_hide"),
            ) { Text(stringResource(R.string.profile_private_hide)) }
        } else {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.profile_private_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                OutlinedButton(
                    onClick = { revealed = true },
                    modifier = Modifier.fillMaxWidth().testTag("profile_private_show"),
                ) { Text(stringResource(R.string.profile_private_show)) }
            }
        }
    }
}

/**
 * Shows a small label above its value so long or enlarged text can wrap.
 *
 * @param label Name of the detail.
 * @param value Saved value. A blank value reads as not provided.
 * @param divider Whether a line separates this row from the next one.
 */
@Composable
private fun DetailRow(label: String, value: String, divider: Boolean = true) {
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}
            .padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = Muted)
        Text(value.ifBlank { stringResource(R.string.not_provided) }, style = MaterialTheme.typography.bodyLarge)
    }
    if (divider) HorizontalDivider(
        Modifier.padding(start = OliveSpace.lg),
        thickness = 0.5.dp,
        color = OliveHairline,
    )
}
