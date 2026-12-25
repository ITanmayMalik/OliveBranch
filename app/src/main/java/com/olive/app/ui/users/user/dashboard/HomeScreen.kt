// The account owner's Home page: next step, support, plan, recent chats, quick note, shortcuts, tools and account rows.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.messaging.chatListTime
import com.olive.app.ui.users.shared.messaging.conversationTitle
import com.olive.app.ui.users.shared.messaging.isConversationArchived
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.safetyplan.safetySectionLabel
import com.olive.app.ui.users.user.account.profileCompleteness
import com.olive.app.ui.users.user.helper.openHelperDialer
import java.time.LocalTime

/** The emergency number the dialer opens with. Nothing is called until the user presses call there. */
private const val EMERGENCY_NUMBER = "911"

/**
 * The one hub of the private area. Priority first, then support, the plan, recent chats, a quick note,
 * shortcuts, tools, a few ideas and the account rows. Profile and Settings sit in the bar above.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile used for the optional safety steps.
 */
@Composable
internal fun SafeHomeScreen(session: SessionViewModel, profile: UserProfile) {
    val scroll = rememberScrollState()
    val open = session.navigation::openSafePage
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val requested = session.staffSupport.requested
    val messaging by session.messages.state.collectAsState()
    val unread = session.messages.unreadCountForChatTab(false) + session.messages.unreadCountForChatTab(true)
    val plan by session.safetyPlans.uiState.collectAsState()
    val uid = session.coverAccountId.orEmpty()
    val sections = remember(plan.plan?.fields) {
        SAFETY_CHECKLIST_SECTIONS.filterNot { it == "contacts" }.mapNotNull { section ->
            val items = plan.plan?.fields?.get("primary_$section")?.let { readSafetyChecklist(it.value) }.orEmpty()
            if (items.isEmpty()) null else section to items
        }
    }
    val items = sections.flatMap { it.second }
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
    val staff = destination == SafePage.StaffHelp
    val recent: List<ChatConversation> = remember(
        messaging.conversations, uid, messaging.archivedConversationIds, messaging.restoredClosedConversationIds,
    ) {
        messaging.conversations
            .filter { uid in it.participantIds && !isConversationArchived(it, messaging.archivedConversationIds, messaging.restoredClosedConversationIds) }
            .sortedByDescending { it.updatedAt }
            .take(3)
    }
    // A total that has not loaded yet shows nothing rather than zero.
    val notesCount = session.privateEntries.size
        .takeIf { it > 0 && !session.loadingHistory && !session.historyLoadFailed }
    val vault = session.documents.state
    val filesCount = vault.files.count { it.ownerUid == uid }
        .takeIf { it > 0 && vault.ownerUid == uid && !vault.loading && vault.error == null }
    var dialFailed by remember { mutableStateOf(false) }
    var showChats by remember { mutableStateOf(false) }
    val nextIcon = when (destination) {
        SafePage.Messages -> Icons.Outlined.ChatBubbleOutline
        SafePage.SafetyPlan -> Icons.Outlined.HealthAndSafety
        else -> Icons.Outlined.SupportAgent
    }
    val planHint = if (items.isNotEmpty()) uiText(R.string.safety_prepared_count, prepared, items.size) else null
    val priorityDetail = when {
        requested -> null
        unread > 0 -> pluralStringResource(R.plurals.inbox_unread_chats, unread, unread)
        started -> uiText(R.string.safety_prepared_count, prepared, items.size)
        else -> null
    }
    Column(
        Modifier.fillMaxSize().testTag("safe_home_content").oliveScrollbar(scroll)
            .verticalScroll(scroll).padding(horizontal = OliveSpace.lg)
            .padding(top = OliveSpace.xs, bottom = com.olive.app.ui.shared.LocalPrivateBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        // Priority: staff requested, unread chats, or a started plan. The staff block below holds the staff button.
        OliveBlock(OliveTint.Sky, modifier = Modifier.testTag("home_priority"), curve = OliveCurve.TopEnd) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                OliveShapeIcon(nextIcon, OliveTint.Sky, OliveShapes.Cookie, size = 56.dp, solid = true)
                Text(uiText(title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            }
            priorityDetail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            if (!staff) OliveButton(
                onClick = { open(destination) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(uiText(
                    if (destination == SafePage.Messages) R.string.messages else R.string.support_safety_plan,
                ), style = MaterialTheme.typography.labelLarge)
            }
        }
        session.staffSupport.error?.let { OliveNotice(uiText(it), icon = Icons.Outlined.Info) }
        session.coverAccountId?.let { EmergencyReadinessCard(it, session.localMode) }
        OliveBlock(OliveTint.Rose, curve = OliveCurve.BottomEnd) {
            Text(uiText(R.string.home_support_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(uiText(R.string.home_support_body), style = MaterialTheme.typography.bodyMedium)
            OliveButton(
                onClick = { open(SafePage.StaffHelp) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .testTag("home_talk_to_staff").walkthroughTarget("support_staff_help"),
            ) { Text(uiText(R.string.home_support_staff), style = MaterialTheme.typography.labelLarge) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = { dialFailed = !openHelperDialer(context, EMERGENCY_NUMBER) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("home_call_911"),
                ) { Text(uiText(R.string.home_call_911), style = MaterialTheme.typography.labelLarge) }
                OliveTextButton(
                    onClick = { open(SafePage.Hotlines) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("support_hotlines"),
                ) { Text(uiText(R.string.support_hotlines), maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            if (dialFailed) Text(uiText(R.string.helper_call_failed), style = MaterialTheme.typography.bodySmall)
        }
        OliveBlock(
            onClick = { open(SafePage.SafetyPlan) },
            tint = OliveTint.Mint,
            curve = OliveCurve.BottomEnd,
            modifier = Modifier.testTag("safe_safety_plan"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                OliveShapeIcon(Icons.Outlined.HealthAndSafety, OliveTint.Mint, OliveShapes.Flower, size = 64.dp, solid = true)
                Column(Modifier.weight(1f)) {
                    Text(uiText(R.string.support_safety_plan), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    planHint?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            if (items.isNotEmpty()) {
                PlanProgressBar(prepared, items.size, OliveTint.Mint)
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    sections.forEach { (section, list) ->
                        PlanChip(uiText(safetySectionLabel(section)), "${list.count { it.checked }}/${list.size}")
                    }
                }
            }
        }
        OliveBlock(OliveTint.Lilac, curve = OliveCurve.TopEnd) {
            Text(uiText(R.string.home_recent_chats), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            if (recent.isEmpty()) Text(uiText(R.string.home_recent_empty), style = MaterialTheme.typography.bodyMedium)
            // Names stay hidden until asked for, so a glance at Home never shows who the user talks to.
            else if (!showChats) OutlinedButton(
                onClick = { showChats = true },
                modifier = Modifier.heightIn(min = 48.dp).testTag("home_show_chats"),
            ) { Text(uiText(R.string.helper_v4_show_chats), style = MaterialTheme.typography.labelLarge) }
            if (showChats) recent.forEach { chat ->
                val unreadChat = session.messages.isUnread(chat)
                val subtitle = listOfNotNull(
                    uiText(R.string.chat_unread_state).takeIf { unreadChat },
                    chatListTime(chat.updatedAt),
                ).joinToString(" · ")
                RecentChatRow(
                    name = conversationTitle(chat, uid, session.accountRole, uiText),
                    subtitle = subtitle,
                    onClick = { open(SafePage.Messages) },
                )
            }
            OliveTextButton(onClick = { open(SafePage.Messages) }, modifier = Modifier.testTag("safe_messages")) {
                Text(uiText(R.string.home_all_chats))
            }
        }
        OliveBlock(OliveTint.Sun, curve = OliveCurve.BottomEnd) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
                OliveShapeIcon(Icons.Outlined.Edit, OliveTint.Sun, OliveShapes.Burst, size = 56.dp, solid = true)
                Column(Modifier.weight(1f)) {
                    Text(uiText(R.string.home_quick_note), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    Text(uiText(R.string.home_quick_note_body), style = MaterialTheme.typography.bodyMedium)
                    notesCount?.let { Text(pluralStringResource(R.plurals.nav2_saved_count, it, it), style = MaterialTheme.typography.bodySmall) }
                }
            }
            OliveButton(
                onClick = { open(SafePage.Notes) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("safe_notes"),
            ) { Text(uiText(R.string.notes_incidents), style = MaterialTheme.typography.labelLarge) }
        }
        Column(Modifier.walkthroughTarget("home_feature_grid"), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(uiText(R.string.nav_shortcuts), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            val tiles = listOf(
                HomeShortcut(
                    uiText(R.string.support_documents), Icons.Outlined.FolderOpen, "safe_documents", OliveTileColor.Plum,
                    subtitle = filesCount?.let { pluralStringResource(R.plurals.nav2_saved_count, it, it) },
                ) { open(SafePage.Documents) },
                HomeShortcut(
                    uiText(R.string.safe_contacts), Icons.Outlined.Contacts, "support_contacts", OliveTileColor.Honey,
                    subtitle = profile.contacts.size.takeIf { it > 0 }
                        ?.let { pluralStringResource(R.plurals.nav2_saved_count, it, it) },
                ) { open(SafePage.Contacts) },
            )
            val count = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
            tiles.chunked(count).forEach { BentoTileRow(it, count, 120.dp) }
        }
        OliveSection(title = uiText(R.string.nav2_tools)) {
            OliveRow(uiText(R.string.location_map), Modifier.testTag("support_location"),
                icon = Icons.Outlined.LocationOn,
                iconTint = OliveTileColor.Teal) { open(SafePage.Location) }
            OliveRow(uiText(R.string.home_helper), Modifier.testTag("safe_helper").walkthroughTarget("safe_helper"),
                icon = Icons.Outlined.AutoAwesome,
                iconTint = OliveTileColor.Plum) { open(SafePage.Helper) }
            OliveRow(uiText(R.string.camera_title), Modifier.testTag("safe_camera"),
                subtitle = if (session.localMode) uiText(R.string.hub_camera_unavailable) else null,
                icon = Icons.Outlined.PhotoCamera, iconTint = OliveTileColor.Leaf, enabled = !session.localMode,
                divider = false) { open(SafePage.Camera) }
        }
        OliveIdeas(
            title = uiText(R.string.home_good_to_know),
            ideas = listOf(
                OliveIdea(uiText(R.string.home_idea_quick_exit), Icons.AutoMirrored.Outlined.ExitToApp, OliveTint.Sun, OliveShapes.Burst),
                OliveIdea(uiText(R.string.home_idea_hidden), Icons.Outlined.Lock, OliveTint.Lilac, OliveShapes.Cookie),
            ),
        )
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

/** Thin bar of the plan's progress, read by the count next to it. */
@Composable
private fun PlanProgressBar(done: Int, total: Int, tint: OliveTint) {
    val fraction = if (total <= 0) 0f else done.toFloat() / total
    Box(Modifier.fillMaxWidth().height(12.dp).clip(OlivePill).background(ElevatedPaper).clearAndSetSemantics {}) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(tint.solid))
    }
}

/** One checklist section of the plan: its name and how many items are ticked. */
@Composable
private fun PlanChip(name: String, count: String) {
    Surface(
        shape = OlivePill,
        color = ElevatedPaper,
        modifier = Modifier.semantics(mergeDescendants = true) {},
    ) {
        Row(
            Modifier.heightIn(min = 40.dp).padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Text(name, style = MaterialTheme.typography.labelLarge)
            Text(count, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A recent chat by name and time only. The row opens Messages, where the chat itself is opened. */
@Composable
private fun RecentChatRow(name: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = oliveCorners(24.dp),
        color = ElevatedPaper,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Column(Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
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
