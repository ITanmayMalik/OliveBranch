// The account owner's Home page: next step, main spaces, support tools and account rows.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.ui.users.user.account.profileCompleteness
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.*
import java.time.LocalTime

/**
 * The one hub of the private area. Each feature has a single place: the next step, four main spaces, support
 * and tools, optional safety steps, then the account list. Profile and Settings sit in the bar above.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile used for the optional safety steps.
 */
@Composable
internal fun SafeHomeScreen(session: SessionViewModel, profile: UserProfile) {
    val scroll = rememberScrollState()
    val open = session.navigation::openSafePage
    val uiText = rememberResourceText()
    val requested = session.staffSupport.requested
    val unread = session.messages.unreadCountForChatTab(false) + session.messages.unreadCountForChatTab(true)
    val plan by session.safetyPlans.uiState.collectAsState()
    val items = remember(plan.plan?.fields) {
        com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS.filterNot { it == "contacts" }.flatMap { section ->
            plan.plan?.fields?.get("primary_$section")?.let { com.olive.app.data.safety.readSafetyChecklist(it.value) }.orEmpty()
        }
    }
    val prepared = items.count { it.checked }
    val started = prepared in 1 until items.size
    val title = when {
        requested -> if (session.staffSupport.staffUid.isBlank()) R.string.support_looking_for_staff else R.string.support_staff_ready
        unread > 0 -> R.string.nav_unread
        started -> R.string.nav_plan_continue
        else -> remember { homeGreeting(LocalTime.now().hour) }
    }
    val destination = when {
        requested -> SafePage.StaffHelp
        unread > 0 -> SafePage.Messages
        started -> SafePage.SafetyPlan
        else -> SafePage.StaffHelp
    }
    Column(Modifier.fillMaxSize().testTag("safe_home_content").oliveScrollbar(scroll)
        .verticalScroll(scroll).padding(horizontal = OliveSpace.lg).padding(top = OliveSpace.xs, bottom = OlivePrivateLayout.FloatingActionClearance + OliveSpace.md),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xxl)) {
        val staff = destination == SafePage.StaffHelp
        val nextIcon = when (destination) {
            SafePage.Messages -> Icons.Outlined.ChatBubbleOutline
            SafePage.SafetyPlan -> Icons.Outlined.HealthAndSafety
            else -> Icons.Outlined.SupportAgent
        }
        OliveCard(Modifier.fillMaxWidth(), shape = oliveCorners(20.dp)) {
            Column(Modifier.padding(OliveSpace.xl), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                    OliveIconBadge(nextIcon, OliveTileColor.Sky, 56.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                        Text(uiText(title), Modifier.semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.headlineSmall)
                        val detail = when {
                            requested -> null
                            unread > 0 -> pluralStringResource(R.plurals.inbox_unread_chats, unread, unread)
                            started -> uiText(R.string.safety_prepared_count, prepared, items.size)
                            else -> null
                        }
                        if (detail != null) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                OliveButton(
                    onClick = { open(destination) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .then(if (staff) Modifier.testTag("home_talk_to_staff").walkthroughTarget("support_staff_help") else Modifier),
                ) {
                    Text(uiText(when (destination) {
                        SafePage.Messages -> R.string.messages
                        SafePage.SafetyPlan -> R.string.support_safety_plan
                        else -> R.string.home_support_staff
                    }), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        session.staffSupport.error?.let { OliveNotice(uiText(it), icon = Icons.Outlined.Info) }
        session.coverAccountId?.let { EmergencyReadinessCard(it, session.localMode) }
        Column(Modifier.walkthroughTarget("home_feature_grid"), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(uiText(R.string.nav_shortcuts), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            val planHint = if (items.isNotEmpty()) uiText(R.string.safety_prepared_count, prepared, items.size) else null
            val messagesHint = if (unread > 0) pluralStringResource(R.plurals.inbox_unread_chats, unread, unread) else null
            // A total that has not loaded yet shows nothing rather than zero.
            val notesHint = session.privateEntries.size
                .takeIf { it > 0 && !session.loadingHistory && !session.historyLoadFailed }
                ?.let { pluralStringResource(R.plurals.nav2_saved_count, it, it) }
            val vault = session.documents.state
            val filesHint = vault.files.count { it.ownerUid == session.coverAccountId }
                .takeIf { it > 0 && vault.ownerUid == session.coverAccountId && !vault.loading && vault.error == null }
                ?.let { pluralStringResource(R.plurals.nav2_saved_count, it, it) }
            val tiles = listOf(
                HomeShortcut(uiText(R.string.support_safety_plan), Icons.Outlined.HealthAndSafety, "safe_safety_plan", OliveTileColor.Leaf, subtitle = planHint) { open(SafePage.SafetyPlan) },
                HomeShortcut(uiText(R.string.messages), Icons.Outlined.ChatBubbleOutline, "safe_messages", OliveTileColor.Teal, subtitle = messagesHint, badge = unread) { open(SafePage.Messages) },
                HomeShortcut(uiText(R.string.notes_incidents), Icons.Outlined.Description, "safe_notes", OliveTileColor.Honey, subtitle = notesHint) { open(SafePage.Notes) },
                HomeShortcut(uiText(R.string.support_documents), Icons.Outlined.FolderOpen, "safe_documents", OliveTileColor.Plum, subtitle = filesHint) { open(SafePage.Documents) },
            )
            val count = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
            tiles.chunked(count).forEach { BentoTileRow(it, count, 120.dp) }
        }
        OliveSection(title = uiText(R.string.nav2_tools)) {
            // The hero already offers staff unless something more pressing took its place.
            if (destination != SafePage.StaffHelp) OliveRow(uiText(R.string.home_support_staff),
                Modifier.testTag("home_talk_to_staff").walkthroughTarget("support_staff_help"),
                icon = Icons.Outlined.SupportAgent, iconTint = OliveTileColor.Sky) { open(SafePage.StaffHelp) }
            OliveRow(uiText(R.string.support_hotlines), Modifier.testTag("support_hotlines"),
                icon = Icons.Outlined.PhoneInTalk,
                iconTint = OliveTileColor.Rose) { open(SafePage.Hotlines) }
            OliveRow(uiText(R.string.location_map), Modifier.testTag("support_location"),
                icon = Icons.Outlined.LocationOn,
                iconTint = OliveTileColor.Teal) { open(SafePage.Location) }
            OliveRow(uiText(R.string.safe_contacts), Modifier.testTag("support_contacts"),
                icon = Icons.Outlined.Contacts,
                iconTint = OliveTileColor.Honey) { open(SafePage.Contacts) }
            OliveRow(uiText(R.string.home_helper), Modifier.testTag("safe_helper").walkthroughTarget("safe_helper"),
                icon = Icons.Outlined.AutoAwesome,
                iconTint = OliveTileColor.Plum) { open(SafePage.Helper) }
            OliveRow(uiText(R.string.camera_title), Modifier.testTag("safe_camera"),
                subtitle = if (session.localMode) uiText(R.string.hub_camera_unavailable) else null,
                icon = Icons.Outlined.PhotoCamera, iconTint = OliveTileColor.Leaf, enabled = !session.localMode,
                divider = false) { open(SafePage.Camera) }
        }
        SafetyStepsCard(safetySteps(session, profile,
            planStarted = if (plan.plan == null) null else prepared > 0, open = open))
        OliveSection(
            Modifier.walkthroughTarget("home_profile_activity"),
            title = uiText(R.string.nav2_account),
            footer = uiText(R.string.leaving_the_app_locks_this_area_a_cover_app_does_not_make_olive_branch_impossible_to_discover),
        ) {
            OliveRow(uiText(R.string.account_activity), Modifier.testTag("safe_activity"),
                icon = Icons.Outlined.History,
                iconTint = OliveTileColor.Honey) { open(SafePage.Activity) }
            OliveRow(uiText(R.string.support_walkthrough), Modifier.testTag("support_walkthrough"),
                icon = Icons.AutoMirrored.Outlined.MenuBook,
                iconTint = OliveTileColor.Teal) { open(SafePage.Walkthrough) }
            OliveRow(uiText(R.string.sign_out_on_this_device), Modifier.testTag("sign_out"),
                icon = Icons.AutoMirrored.Outlined.Logout, enabled = !session.busy, divider = false,
                showChevron = false) { session.signOut() }
        }
        Status(session)
    }
}

/** Reads only what is already loaded. Anything not loaded stays unknown. */
private fun safetySteps(
    session: SessionViewModel, profile: UserProfile, planStarted: Boolean?, open: (SafePage) -> Unit,
): List<HomeStep> {
    fun state(done: Boolean?) = when (done) {
        true -> HomeStepState.Done
        false -> HomeStepState.Todo
        null -> HomeStepState.Unknown
    }
    val uid = session.coverAccountId
    val documents = session.documents.state
    val hasFile = documents.files.any { it.ownerUid == uid }
    val filesLoaded = documents.ownerUid == uid && !documents.loading && documents.error == null
    val notesLoaded = !session.loadingHistory && !session.historyLoadFailed
    val saved = when {
        session.privateEntries.isNotEmpty() || hasFile -> true
        notesLoaded && filesLoaded -> false
        else -> null
    }
    // The contact has its own step, so it does not hold the profile step open too.
    val profileFilled = profileCompleteness(profile).all { it.first == R.string.profile_field_contact || it.second }
    return listOf(
        HomeStep("plan", R.string.home_step_plan, Icons.Outlined.HealthAndSafety, state(planStarted)) { open(SafePage.SafetyPlan) },
        HomeStep("contact", R.string.home_step_contact, Icons.Outlined.PersonAdd, state(profile.contacts.isNotEmpty())) { open(SafePage.Contacts) },
        HomeStep("stay", R.string.home_step_stay, Icons.Outlined.Cottage, state(profile.contacts.any { it.safeToStay })) { open(SafePage.Contacts) },
        HomeStep("profile", R.string.home_step_profile, Icons.Outlined.PersonOutline, state(profileFilled)) { open(SafePage.Profile) },
        HomeStep("saved", R.string.home_step_saved, Icons.Outlined.Save, state(saved)) { open(SafePage.Notes) },
    )
}

private fun homeGreeting(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.home_good_morning
    in 12..17 -> R.string.home_good_afternoon
    else -> R.string.home_good_evening
}

private data class HomeShortcut(
    val title: String,
    val icon: ImageVector,
    val tag: String,
    val tint: Color,
    val subtitle: String? = null,
    val enabled: Boolean = true,
    val badge: Int = 0,
    val onClick: () -> Unit,
)

/** One row of shortcut cards on Home. */
@Composable
private fun BentoTileRow(row: List<HomeShortcut>, columns: Int, minHeight: androidx.compose.ui.unit.Dp) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        row.forEach { item ->
            OliveTile(
                title = item.title,
                icon = item.icon,
                onClick = item.onClick,
                modifier = Modifier.weight(1f).fillMaxHeight().testTag(item.tag),
                subtitle = item.subtitle,
                tint = item.tint,
                badge = item.badge,
                enabled = item.enabled,
                minHeight = minHeight,
                tintedSurface = false,
            )
        }
        if (columns == 2 && row.size == 1) Spacer(Modifier.weight(1f))
    }
}
