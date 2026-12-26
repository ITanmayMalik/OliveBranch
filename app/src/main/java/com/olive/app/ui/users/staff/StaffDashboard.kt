// Shows staff who needs them now, their shift, and the tools they use during it.
package com.olive.app.ui.users.staff

import com.olive.app.ui.users.user.dashboard.SignOutConfirmDialog
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.PhoneInTalk
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.safety.SafetyConsultation
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.safecontact.SharedEntryViewer
import com.olive.app.ui.users.shared.messaging.MessagesScreen
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.organization.OrganizationMap
import com.olive.app.ui.users.shared.organization.OrganizationSettings
import com.olive.app.ui.users.user.account.SettingsCategory
import com.olive.app.ui.users.user.dashboard.SafeResourcesScreen
import com.olive.app.ui.users.user.helper.OliveHelperScreen
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import java.time.Instant
import java.time.ZoneId

private enum class StaffPage { Dashboard, Settings, SafetyPlans, Messages, Map, Resources, Helper }

/**
 * Shows the staff workspace with the queue, shift, consultations, chats, map, resources, and settings.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun StaffPortal(session: SessionViewModel) {
    val plans = session.safetyPlans
    LaunchedEffect(session.coverAccountId) {
        session.messages.ensureMessagingObservation()
        session.staffShift.refresh()
        plans.observeAccess()
        plans.refreshConsultations(force = false)
    }
    // The portal keeps the consultation list between pages and clears it when staff leave.
    DisposableEffect(session.coverAccountId) {
        onDispose { plans.close(preserveAdminIndex = session.accountRole == AccountRole.ADMIN) }
    }
    var page by remember { mutableStateOf(StaffPage.Dashboard) }
    var queuedChat by remember { mutableStateOf<ChatConversation?>(null) }
    var queuedPlanOwner by remember { mutableStateOf<String?>(null) }
    var settingsTab by remember { mutableStateOf(SettingsCategory.Profile) }
    val showDashboard = {
        // A chat left open behind the dashboard would keep marking new messages as read.
        if (session.messages.activeConversation != null) session.messages.closeConversation()
        queuedChat = null
        queuedPlanOwner = null
        page = StaffPage.Dashboard
    }
    val back = rememberOliveBack(enabled = page != StaffPage.Dashboard, onBack = showDashboard)
    val inActiveChat = page == StaffPage.Messages && session.messages.activeConversation != null
    // The hub already shows everything, and settings, the map, and the helper use the whole page.
    val showQuickMenu = page == StaffPage.SafetyPlans || page == StaffPage.Resources ||
        (page == StaffPage.Messages && !inActiveChat)
    var quickMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(page) { quickMenuOpen = false }
    val staffMenuItems = listOf(
        OliveQuickMenuItem(R.string.helper_title, Icons.Outlined.AutoAwesome, "staff_menu_helper", OliveTileColor.Honey) {
            page = StaffPage.Helper
        },
        OliveQuickMenuItem(R.string.account_settings, Icons.Outlined.Settings, "staff_menu_settings", OliveTileColor.Plum) {
            settingsTab = SettingsCategory.Profile
            page = StaffPage.Settings
        },
    )
    CompositionLocalProvider(LocalPrivateFrame provides true) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().then(if (quickMenuOpen) Modifier.clearAndSetSemantics {} else Modifier)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    OliveRouteEntrance(page, back) {
                        // Opens the selected staff dashboard section.
                        when (page) {
                            StaffPage.Dashboard -> StaffDashboard(
                                session,
                                onSettings = { tab ->
                                    settingsTab = tab
                                    page = StaffPage.Settings
                                },
                                onSafetyPlans = { page = StaffPage.SafetyPlans },
                                onPlan = { consultation ->
                                    queuedPlanOwner = consultation.ownerUid
                                    page = StaffPage.SafetyPlans
                                },
                                onMessages = { page = StaffPage.Messages },
                                onChat = { conversation ->
                                    queuedChat = conversation
                                    session.messages.openConversation(conversation)
                                    page = StaffPage.Messages
                                },
                                onMap = { page = StaffPage.Map },
                                onResources = { page = StaffPage.Resources },
                                onHelper = { page = StaffPage.Helper },
                            )
                            StaffPage.Settings -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                OrganizationSettings(session, onBack = showDashboard, initialTab = settingsTab)
                            }
                            StaffPage.SafetyPlans -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                SafetyConsultations(
                                    session,
                                    onBack = showDashboard,
                                    initialOwnerUid = queuedPlanOwner,
                                    keepListOnExit = true,
                                )
                            }
                            StaffPage.Messages -> Box(Modifier.fillMaxSize().then(if (!inActiveChat) Modifier.roleSectionInsets() else Modifier)) {
                                StaffMessages(session, queuedChat, onExit = showDashboard)
                            }
                            StaffPage.Map -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                OrganizationMap(session, onBack = showDashboard)
                            }
                            StaffPage.Resources -> session.profile?.let { profile ->
                                Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                    SafeResourcesScreen(session, profile, onBack = showDashboard)
                                }
                            }
                            StaffPage.Helper -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                OliveHelperScreen(session.accountRole, onOpenPage = {}, onBack = showDashboard)
                            }
                        }
                    }
                }
            }
            if (showQuickMenu) {
                OliveQuickMenuOverlay(
                    expanded = quickMenuOpen,
                    onExpanded = { quickMenuOpen = it },
                    toggleTag = "staff_quick_menu_toggle",
                    listTag = "staff_quick_menu_list",
                    items = staffMenuItems,
                )
            }
        }
    }
    if (session.viewedSharedEntry != null) SharedEntryViewer(session)
}

/**
 * Opens support chats. A chat opened from the queue returns to the queue when it closes.
 *
 * @param session Shared session view model owning application state and actions.
 * @param queuedChat Chat chosen in the queue, or null when staff opened the full list.
 * @param onExit Returns to the dashboard.
 */
@Composable
private fun StaffMessages(session: SessionViewModel, queuedChat: ChatConversation?, onExit: () -> Unit) {
    val active = session.messages.activeConversation
    var chatWasOpen by remember { mutableStateOf(false) }
    val returning = queuedChat != null && chatWasOpen && active == null
    LaunchedEffect(active?.id) {
        if (active != null) chatWasOpen = true else if (returning) onExit()
    }
    if (!returning) MessagesScreen(session, exit = onExit, initialSupportFilter = queuedChat?.supportTag)
}

/**
 * Draws the hub: greeting, shift, and queue first, then a tile for each section, then account items.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onSettings Opens account settings on the given tab.
 * @param onSafetyPlans Opens the consultation list.
 * @param onPlan Opens one consultation.
 * @param onMessages Opens all support chats.
 * @param onChat Opens one chat.
 * @param onMap Opens the live map.
 * @param onResources Opens the hotline directory.
 * @param onHelper Opens the on-phone helper.
 */
@Composable
private fun StaffDashboard(
    session: SessionViewModel,
    onSettings: (SettingsCategory) -> Unit,
    onSafetyPlans: () -> Unit,
    onPlan: (SafetyConsultation) -> Unit,
    onMessages: () -> Unit,
    onChat: (ChatConversation) -> Unit,
    onMap: () -> Unit,
    onResources: () -> Unit,
    onHelper: () -> Unit,
) = OlivePrivateDesign {
    val shift by session.staffShift.uiState.collectAsState()
    val messaging by session.messages.state.collectAsState()
    val plans = session.safetyPlans
    val staffUid = session.coverAccountId.orEmpty()
    val now = rememberShiftClock(shift.shiftEndsAt)
    val phase = staffShiftPhase(shift.loaded, shift.shiftEndsAt, shift.clockedOutAt, now)
    // Starting or ending a shift also changes availability on the server.
    var seenShift by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    LaunchedEffect(shift.loaded, shift.shiftEndsAt, shift.clockedOutAt) {
        if (!shift.loaded) return@LaunchedEffect
        val current = shift.shiftEndsAt to shift.clockedOutAt
        val changed = seenShift != null && seenShift != current
        seenShift = current
        if (changed) plans.refreshConsultations()
    }
    val queue = staffQueue(
        conversations = messaging.conversations,
        consultations = plans.consultations,
        staffUid = staffUid,
        archivedIds = messaging.archivedConversationIds,
        isUnread = session.messages::isUnread,
    )
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        OliveRoleTopBar(
            title = stringResource(R.string.staff_panel),
            actions = {
                SafeAppUpdateReminder()
                IconButton(onClick = { onSettings(SettingsCategory.Profile) }) {
                    Icon(Icons.Outlined.Settings, stringResource(R.string.account_settings))
                }
            },
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().roleHubInsets().verticalScroll(scroll)
                .padding(horizontal = OliveSpace.lg).padding(top = OliveSpace.sm, bottom = OliveSpace.xxl),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xl),
        ) {
            StaffHeader(session, now, phase)
            SafeAppUpdateError()
            StaffShiftCard(
                state = shift,
                now = now,
                waitingForReturn = peopleWaitingForReturn(messaging.conversations, staffUid),
                onStart = session.staffShift::startShift,
                onClockOut = session.staffShift::clockOut,
                onRefresh = session.staffShift::refresh,
                availability = { StaffAvailabilityRow(session) },
            )
            // Totals are shown only once the chats have loaded, so a zero is never a guess.
            if (!session.messages.loadingIndex && !messaging.conversationLoadFailed && !session.messages.needsReconnect) {
                val open = messaging.conversations.filter {
                    it.type == "SUPPORT" && it.closedAt == 0L && staffUid in it.participantIds &&
                        !(it.id in messaging.archivedConversationIds &&
                            !(isWaitingForStaffReply(it, staffUid) && session.messages.isUnread(it)))
                }
                StaffHomeSummary(
                    items = queue,
                    openTickets = open.size,
                    answered = open.count { !isWaitingForStaffReply(it, staffUid) },
                    plansLoaded = !plans.loadingAccess,
                    onChat = onChat,
                )
            }
            StaffQueueSection(
                items = queue,
                now = now,
                loading = session.messages.loadingIndex,
                loadFailed = messaging.conversationLoadFailed,
                // A failed listener stays registered, so only a full restart loads the chats again.
                onRetry = { session.runtime.messaging.startMessaging() },
                disconnected = session.messages.needsReconnect,
                onReconnect = onMessages,
                onChat = onChat,
                onPlan = onPlan,
            )
            plans.error?.let {
                AccessibleMessage(safetyErrorText(it, plans.errorReason), color = MaterialTheme.colorScheme.error)
            }
            OliveRoleTileGrid(
                listOf(
                    RoleHubTile(
                        R.string.support_conversations,
                        Icons.Outlined.Forum, OliveTileColor.Sky, "staff_tab_messages",
                        badge = session.messages.pendingActionCount, onClick = onMessages,
                    ),
                    RoleHubTile(
                        R.string.safety_inbox,
                        Icons.Outlined.HealthAndSafety, OliveTileColor.Leaf, "staff_tab_plans", onClick = onSafetyPlans,
                    ),
                    RoleHubTile(
                        R.string.support_hotlines,
                        Icons.Outlined.PhoneInTalk, OliveTileColor.Rose, "staff_tab_resources",
                        enabled = session.profile != null, onClick = onResources,
                    ),
                    RoleHubTile(
                        R.string.organization_live_map,
                        Icons.Outlined.LocationOn, OliveTileColor.Teal, "staff_tab_map", onClick = onMap,
                    ),
                ),
            )
            StaffAccountSection(session, onSettings, onHelper)
            Status(session)
            var confirmSignOut by remember { mutableStateOf(false) }
            if (confirmSignOut) SignOutConfirmDialog(session::signOut) { confirmSignOut = false }
            OutlinedButton(
                onClick = { confirmSignOut = true },
                enabled = !session.busy,
                modifier = Modifier.fillMaxWidth().testTag("sign_out"),
            ) { Text(stringResource(R.string.sign_out)) }
        }
    }
}

/**
 * Greets the staff member and names their shift state.
 *
 * @param session Shared session view model owning application state and actions.
 * @param now Current time in epoch millis.
 * @param phase Current shift state.
 */
@Composable
private fun StaffHeader(session: SessionViewModel, now: Long, phase: StaffShiftPhase) {
    val name = session.profile?.fullName.orEmpty().trim().substringBefore(' ').ifBlank { session.coverUsername }
    val hour = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).hour
    val greeting = stringResource(
        when (hour) {
            in 5..11 -> R.string.staff_greeting_morning
            in 12..17 -> R.string.staff_greeting_afternoon
            else -> R.string.staff_greeting_evening
        }
    )
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        OliveLargeTitle(
            title = if (name.isBlank()) greeting else stringResource(R.string.staff_greeting_name, greeting, name),
        )
        staffShiftStatus(phase)?.let {
            val (icon, tint) = when (phase) {
                StaffShiftPhase.OnShift, StaffShiftPhase.ClockOutOpen -> Icons.Outlined.CheckCircle to OliveTileColor.Leaf
                StaffShiftPhase.Overtime -> Icons.Outlined.Schedule to OliveTileColor.Honey
                StaffShiftPhase.ClockedOut -> Icons.Outlined.PauseCircle to OliveTileColor.Plum
                else -> Icons.Outlined.Schedule to Muted
            }
            OliveChip(
                text = stringResource(it),
                icon = icon,
                tint = tint,
                modifier = Modifier.testTag("staff_shift_status"),
            )
        }
    }
}

/**
 * Opens the staff member's own profile, password, and permissions.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onSettings Opens account settings on the given tab.
 * @param onHelper Opens the on-phone helper.
 */
@Composable
private fun StaffAccountSection(
    session: SessionViewModel, onSettings: (SettingsCategory) -> Unit, onHelper: () -> Unit,
) {
    OliveSection(title = stringResource(R.string.staff_account_title)) {
        OliveRow(
            title = stringResource(R.string.ui_profile),
            subtitle = stringResource(R.string.ui_signed_in_as_value, session.coverUsername),
            icon = Icons.Outlined.PersonOutline,
            iconTint = OliveTileColor.Plum,
            onClick = { onSettings(SettingsCategory.Profile) },
            modifier = Modifier.testTag("staff_profile"),
        )
        OliveRow(
            title = stringResource(R.string.password),
            icon = Icons.Outlined.Lock,
            iconTint = OliveTileColor.Plum,
            onClick = { onSettings(SettingsCategory.Password) },
        )
        OliveRow(
            title = stringResource(R.string.app_permissions_tab),
            icon = Icons.Outlined.Tune,
            iconTint = OliveTileColor.Plum,
            onClick = { onSettings(SettingsCategory.Permissions) },
        )
        OliveRow(
            title = stringResource(R.string.helper_title),
            icon = Icons.AutoMirrored.Outlined.HelpOutline,
            iconTint = OliveTileColor.Honey,
            divider = false,
            onClick = onHelper,
            modifier = Modifier.testTag("safe_helper"),
        )
    }
}
