// The account owner's Home page: greeting, priority, support, 2x2 hub grid, tools and account rows.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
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
import com.olive.app.ui.users.shared.messaging.newestStaffTicket
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.user.helper.openHelperDialer
import java.time.LocalTime

/** The emergency number the dialer opens with. Nothing is called until the user presses call there. */
private const val EMERGENCY_NUMBER = "911"

/** One corner size and icon size for every card on Home. */
private val HomeCorner = 24.dp
private val HomeIconSize = 44.dp

/**
 * The one hub of the private area. Greeting first, optional priority action, support, the 2x2 hub grid
 * (Documents, Safety plan, Recent chats, Notes), tools and account rows.
 * Profile and Settings sit in the bar above.
 *
 * @param session Shared session view model owning application state and actions.
 * @param profile Profile used for the greeting and contact count.
 */
@Composable
internal fun SafeHomeScreen(session: SessionViewModel, profile: UserProfile) {
    val scroll = rememberScrollState()
    val open = session.navigation::openSafePage
    val uiText = rememberResourceText()
    val context = LocalContext.current
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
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
    val greetingHour = remember { LocalTime.now().hour }
    val firstName = remember(profile.fullName) { homeFirstName(profile.fullName) }
    val greetingText = if (firstName.isNotBlank()) {
        uiText(homeGreetingWithName(greetingHour), firstName)
    } else {
        uiText(homeGreeting(greetingHour))
    }
    val ticket = newestStaffTicket(messaging.conversations, uid)?.takeIf { requested && it.staffUid.isNotBlank() }
    val hasPriority = requested || unread > 0 || started
    val priorityTitle = when {
        requested -> if (ticket == null && session.staffSupport.staffUid.isBlank()) R.string.support_looking_for_staff
            else R.string.chat_staff_assigned
        unread > 0 -> R.string.nav_unread
        else -> R.string.nav_plan_continue
    }
    val destination = when {
        requested -> SafePage.StaffHelp
        unread > 0 -> SafePage.Messages
        else -> SafePage.SafetyPlan
    }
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
    var confirmSignOut by remember { mutableStateOf(false) }
    if (confirmSignOut) SignOutConfirmDialog(session::signOut) { confirmSignOut = false }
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
            .padding(top = OliveSpace.xs, bottom = LocalPrivateBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        Text(
            greetingText,
            Modifier
                .then(if (!hasPriority) Modifier.testTag("home_priority") else Modifier)
                .semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        SafeAppUpdateError()
        // Only show the priority card when there is an active action to open.
        if (hasPriority) {
            Surface(
                modifier = Modifier.fillMaxWidth().testTag("home_priority"),
                shape = oliveCorners(HomeCorner),
                color = OliveTint.Sky.soft,
                contentColor = Ink,
            ) {
                Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
                        OliveShapeIcon(nextIcon, OliveTint.Sky, OliveShapes.Cookie, size = HomeIconSize, solid = true)
                        Column(Modifier.weight(1f)) {
                            Text(uiText(priorityTitle), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                            priorityDetail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    OliveButton(
                        onClick = {
                            if (ticket == null) open(destination) else {
                                open(SafePage.Messages)
                                session.messages.openConversation(ticket)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Text(
                            if (ticket != null) uiText(R.string.chat_open_ticket, ticket.ticketNumber()) else uiText(
                                when (destination) {
                                    SafePage.Messages -> R.string.messages
                                    SafePage.SafetyPlan -> R.string.list_homeplan_open_safety_plan
                                    else -> R.string.home_support_staff
                                },
                            ),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
        session.staffSupport.error?.let { OliveNotice(uiText(it), icon = Icons.Outlined.Info) }
        session.coverAccountId?.let { EmergencyReadinessCard(it, session.localMode) }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = oliveCorners(HomeCorner),
            color = OliveTint.Rose.soft,
            contentColor = Ink,
        ) {
            Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(uiText(R.string.home_support_title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Text(uiText(R.string.home_support_body), style = MaterialTheme.typography.bodyMedium)
                OliveButton(
                    onClick = { open(SafePage.StaffHelp) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .testTag("home_talk_to_staff").walkthroughTarget("support_staff_help"),
                ) { Text(uiText(R.string.home_support_staff), style = MaterialTheme.typography.labelLarge) }
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    OutlinedButton(
                        onClick = { dialFailed = !openHelperDialer(context, EMERGENCY_NUMBER) },
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp).testTag("home_call_911"),
                    ) { Text(uiText(R.string.home_call_911), style = MaterialTheme.typography.labelLarge) }
                    OutlinedButton(
                        onClick = { open(SafePage.Hotlines) },
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp).testTag("support_hotlines"),
                    ) {
                        Text(
                            uiText(R.string.support_hotlines), style = MaterialTheme.typography.labelLarge,
                            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (dialFailed) Text(uiText(R.string.helper_call_failed), style = MaterialTheme.typography.bodySmall)
            }
        }
        // Core 2x2 hub grid (stacks into one column at large text): Documents, Safety plan, Recent chats, Notes.
        val documentsTile: @Composable (Modifier) -> Unit = { tileModifier ->
            HomeGridTile(
                title = uiText(R.string.support_documents),
                icon = Icons.Outlined.FolderOpen,
                tint = OliveTint.Sky,
                iconShape = OliveShapes.Square,
                onClick = { open(SafePage.Documents) },
                modifier = tileModifier.testTag("safe_documents"),
            ) {
                filesCount?.let {
                    Text(
                        pluralStringResource(R.plurals.nav2_saved_count, it, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink,
                    )
                }
            }
        }
        val safetyPlanTile: @Composable (Modifier) -> Unit = { tileModifier ->
            HomeGridTile(
                title = uiText(R.string.support_safety_plan),
                icon = Icons.Outlined.HealthAndSafety,
                tint = OliveTint.Mint,
                iconShape = OliveShapes.Flower,
                onClick = { open(SafePage.SafetyPlan) },
                modifier = tileModifier.testTag("safe_safety_plan"),
            ) {
                planHint?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = Ink)
                }
                if (items.isNotEmpty()) {
                    PlanProgressBar(prepared, items.size, OliveTint.Mint)
                }
            }
        }
        val recentChatsTile: @Composable (Modifier) -> Unit = { tileModifier ->
            HomeGridTile(
                title = uiText(R.string.home_recent_chats),
                icon = Icons.Outlined.ChatBubbleOutline,
                tint = OliveTint.Lilac,
                iconShape = OliveShapes.Cookie,
                onClick = { open(SafePage.Messages) },
                modifier = tileModifier.testTag("safe_messages"),
                badge = unread,
            ) {
                if (recent.isEmpty()) {
                    Text(
                        uiText(R.string.home_recent_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink,
                    )
                } else if (!showChats) {
                    // Names stay hidden until asked for, so a glance at Home never shows who the user talks to.
                    CompactTilePillButton(
                        label = uiText(R.string.helper_v4_show_chats),
                        tint = OliveTint.Lilac,
                        onClick = { showChats = true },
                        modifier = Modifier.testTag("home_show_chats"),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                        recent.forEach { chat ->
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
                        CompactTilePillButton(
                            label = uiText(R.string.list_homeplan_hide_chats),
                            tint = OliveTint.Lilac,
                            onClick = { showChats = false },
                        )
                    }
                }
            }
        }
        val quickNotesTile: @Composable (Modifier) -> Unit = { tileModifier ->
            // Note bodies stay hidden on Home; only the saved count is shown.
            HomeGridTile(
                title = uiText(R.string.notes_incidents),
                icon = Icons.Outlined.Edit,
                tint = OliveTint.Sun,
                iconShape = OliveShapes.Burst,
                onClick = { open(SafePage.Notes) },
                modifier = tileModifier.testTag("safe_notes"),
            ) {
                notesCount?.let {
                    Text(
                        pluralStringResource(R.plurals.nav2_saved_count, it, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink,
                    )
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().walkthroughTarget("home_feature_grid"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            if (largeText) {
                documentsTile(Modifier.fillMaxWidth())
                safetyPlanTile(Modifier.fillMaxWidth())
                recentChatsTile(Modifier.fillMaxWidth())
                quickNotesTile(Modifier.fillMaxWidth())
            } else {
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    documentsTile(Modifier.weight(1f).fillMaxHeight())
                    safetyPlanTile(Modifier.weight(1f).fillMaxHeight())
                }
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    recentChatsTile(Modifier.weight(1f).fillMaxHeight())
                    quickNotesTile(Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
        OliveSection(title = uiText(R.string.nav2_tools)) {
            OliveRow(
                uiText(R.string.safe_contacts),
                Modifier.testTag("support_contacts"),
                icon = Icons.Outlined.Contacts,
                iconTint = OliveTileColor.Honey,
                value = profile.contacts.size.takeIf { it > 0 }
                    ?.let { pluralStringResource(R.plurals.nav2_saved_count, it, it) },
            ) { open(SafePage.Contacts) }
            OliveRow(uiText(R.string.location_map), Modifier.testTag("support_location"),
                icon = Icons.Outlined.LocationOn,
                iconTint = OliveTileColor.Teal) { open(SafePage.Location) }
            OliveRow(uiText(R.string.fb_checkin_title), Modifier.testTag("safe_check_in"),
                icon = Icons.Outlined.Timer,
                iconTint = OliveTileColor.Sky) { open(SafePage.CheckIn) }
            OliveRow(uiText(R.string.fb_fakecall_title), Modifier.testTag("safe_fake_call"),
                icon = Icons.Outlined.RingVolume,
                iconTint = OliveTileColor.Rose) { open(SafePage.FakeCall) }
            OliveRow(uiText(R.string.home_helper), Modifier.testTag("safe_helper").walkthroughTarget("safe_helper"),
                icon = Icons.Outlined.AutoAwesome,
                iconTint = OliveTileColor.Plum) { open(SafePage.Helper) }
            OliveRow(uiText(R.string.camera_title), Modifier.testTag("safe_camera"),
                subtitle = if (session.localMode) uiText(R.string.hub_camera_unavailable) else null,
                icon = Icons.Outlined.PhotoCamera, iconTint = OliveTileColor.Leaf, enabled = !session.localMode,
                divider = false) { open(SafePage.Camera) }
        }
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
                showChevron = false) { confirmSignOut = true }
        }
        Status(session)
    }
}

/** Extracts the person's first name from their full name, never falling back to a username. */
internal fun homeFirstName(fullName: String): String =
    fullName.trim().split(Regex("\\s+")).firstOrNull().orEmpty()

private fun homeGreeting(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.home_good_morning
    in 12..17 -> R.string.home_good_afternoon
    else -> R.string.home_good_evening
}

private fun homeGreetingWithName(hour: Int): Int = when (hour) {
    in 4..11 -> R.string.list_homeplan_greeting_morning_name
    in 12..17 -> R.string.list_homeplan_greeting_afternoon_name
    else -> R.string.list_homeplan_greeting_evening_name
}

/** One equal coloured tile in Home's 2x2 hub grid. The whole tile is the button. */
@Composable
private fun HomeGridTile(
    title: String,
    icon: ImageVector,
    tint: OliveTint,
    iconShape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: Int = 0,
    detail: @Composable ColumnScope.() -> Unit,
) {
    OliveActionSurface(
        onClick = onClick,
        modifier = modifier.semantics { role = Role.Button },
        shape = oliveCorners(HomeCorner),
        color = tint.soft,
        contentColor = Ink,
    ) {
        Column(
            Modifier.fillMaxSize().heightIn(min = 128.dp).padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = OliveSpace.xs),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OliveShapeIcon(icon, tint, iconShape, size = HomeIconSize, solid = true)
                if (badge > 0) OliveCountBadge(badge)
            }
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            detail()
        }
    }
}

/** Compact pill button inside a Home grid tile with a full 48dp touch area. */
@Composable
private fun CompactTilePillButton(
    label: String,
    tint: OliveTint,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) {
        Surface(
            shape = OlivePill,
            color = ElevatedPaper,
        ) {
            Text(
                label,
                Modifier.padding(horizontal = OliveSpace.md, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = tint.solid,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Thin bar of the plan's progress, read by the count next to it. */
@Composable
private fun PlanProgressBar(done: Int, total: Int, tint: OliveTint) {
    val fraction = if (total <= 0) 0f else done.toFloat() / total
    Box(Modifier.fillMaxWidth().height(8.dp).clip(OlivePill).background(ElevatedPaper).clearAndSetSemantics {}) {
        if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(tint.solid))
    }
}

/** A recent chat by name and time only. The row opens Messages, where the chat itself is opened. */
@Composable
private fun RecentChatRow(name: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = oliveCorners(16.dp),
        color = ElevatedPaper,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Column(
            Modifier.padding(horizontal = OliveSpace.md, vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
