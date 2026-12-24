// Shows admin tools, dashboard portal, and account totals.
package com.olive.app.ui.users.admin

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import com.olive.app.ui.users.user.helper.OliveHelperScreen
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountCounts
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.data.messaging.SUPPORT_TAG_NEEDS_ADMIN
import com.olive.app.ui.session.EmergencyAlert
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.safecontact.SharedEntryViewer
import com.olive.app.ui.users.shared.messaging.MessagesScreen
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.organization.*
import com.olive.app.ui.users.staff.SafetyConsultations

private enum class AdminPage { Dashboard, Accounts, StaffManagement, Settings, Map, SafetyPlans, Messages, Emergencies, Helper }

/**
 * Admin dashboard shows this admin portal view so the user can view its details and use its actions.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun AdminPortal(session: SessionViewModel) {
    val uiText = rememberResourceText()
    LaunchedEffect(session.coverAccountId) { session.messages.ensureMessagingObservation() }
    var page by remember { mutableStateOf(AdminPage.Dashboard) }
    var createOpen by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<AdminAccountSummary?>(null) }
    val (emergencies, emergencyError) = observeEmergencyAlerts(session)
    val context = LocalContext.current
    val alertPreferences = remember { context.getSharedPreferences("emergency_alerts", android.content.Context.MODE_PRIVATE) }
    val acknowledgementKey = "acknowledged_${session.coverAccountId}"
    var acknowledged by remember(session.coverAccountId) {
        mutableStateOf(alertPreferences.getStringSet(acknowledgementKey, emptySet())!!.toSet())
    }
    /**
     * Acknowledges the target.
     */
    fun acknowledge(id: String) {
        acknowledged = acknowledged + id
        alertPreferences.edit().putStringSet(acknowledgementKey, acknowledged).apply()
    }
    var trackingUid by remember { mutableStateOf<String?>(null) }
    val alert = emergencies.orEmpty().firstOrNull { it.resolvedAt == 0L && it.id !in acknowledged }
    val showDashboard = {
        // A chat left open behind the hub would keep marking new messages as read.
        if (session.messages.activeConversation != null) session.messages.closeConversation()
        trackingUid = null
        page = AdminPage.Dashboard
    }
    val back = rememberOliveBack(enabled = page != AdminPage.Dashboard, onBack = showDashboard)
    val inActiveChat = page == AdminPage.Messages && session.messages.activeConversation != null
    // The hub already shows everything, and settings, the map, and the helper use the whole page.
    val showQuickMenu = page in setOf(
        AdminPage.Accounts, AdminPage.StaffManagement, AdminPage.SafetyPlans, AdminPage.Emergencies,
    ) || (page == AdminPage.Messages && !inActiveChat)
    var quickMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(page) { quickMenuOpen = false }
    val adminMenuItems = listOf(
        OliveQuickMenuItem(R.string.helper_title, Icons.AutoMirrored.Outlined.HelpOutline, "admin_menu_helper", OliveTileColor.Leaf) {
            page = AdminPage.Helper
        },
        OliveQuickMenuItem(R.string.account_settings, Icons.Outlined.Settings, "admin_menu_settings", OliveTileColor.Sky) {
            page = AdminPage.Settings
        },
    )
    CompositionLocalProvider(LocalPrivateFrame provides true) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().then(if (quickMenuOpen) Modifier.clearAndSetSemantics {} else Modifier)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    OliveRouteEntrance(page, back) {
                        // Opens the selected admin dashboard section.
                        when (page) {
                            AdminPage.Dashboard -> AdminDashboard(
                                session,
                                emergencies = emergencies,
                                emergencyError = emergencyError,
                                onAccounts = { page = AdminPage.Accounts },
                                onStaffManagement = { page = AdminPage.StaffManagement },
                                onSettings = { page = AdminPage.Settings },
                                onMap = { page = AdminPage.Map },
                                onSafetyPlans = { page = AdminPage.SafetyPlans },
                                onMessages = { page = AdminPage.Messages },
                                onEmergencies = { page = AdminPage.Emergencies },
                                onHelper = { page = AdminPage.Helper },
                            )
                            AdminPage.Accounts -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                AdminAccounts(
                                    session,
                                    onBack = showDashboard,
                                    onCreate = { createOpen = true },
                                    onDelete = { deleteTarget = it },
                                )
                            }
                            AdminPage.StaffManagement -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                StaffManagement(session = session, onBack = showDashboard)
                            }
                            AdminPage.Settings -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                OrganizationSettings(session, onBack = showDashboard)
                            }
                            AdminPage.Map -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                                OrganizationMap(session, onBack = showDashboard, initialFollowUid = trackingUid)
                            }
                            AdminPage.Emergencies -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                EmergencyResponseScreen(
                                    session, emergencies, emergencyError,
                                    onBack = showDashboard,
                                    onTrack = { trackingUid = it; page = AdminPage.Map },
                                )
                            }
                            AdminPage.SafetyPlans -> Box(Modifier.fillMaxSize().roleSectionInsets()) {
                                SafetyConsultations(session, onBack = showDashboard)
                            }
                            AdminPage.Messages -> Box(Modifier.fillMaxSize().then(if (!inActiveChat) Modifier.roleSectionInsets() else Modifier)) {
                                MessagesScreen(
                                    session,
                                    exit = showDashboard,
                                    initialSupportFilter = SUPPORT_TAG_NEEDS_ADMIN,
                                )
                            }
                            AdminPage.Helper -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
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
                    toggleTag = "admin_quick_menu_toggle",
                    listTag = "admin_quick_menu_list",
                    items = adminMenuItems,
                )
            }
        }
    }
    if (alert != null) EmergencyAlertDialog(
        session = session,
        alert = alert,
        onDismiss = { acknowledge(alert.id) },
        onTrack = {
            acknowledge(alert.id)
            trackingUid = alert.ownerUid
            page = AdminPage.Map
        },
        onOpenResponse = {
            acknowledge(alert.id)
            page = AdminPage.Emergencies
        },
    )
    if (session.viewedSharedEntry != null) SharedEntryViewer(session)
    // Open the protected-account form and close it when the admin dismisses it.
    if (createOpen) CreateAccountDialog(session, onDismiss = { createOpen = false })
    deleteTarget?.let { account ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(uiText(R.string.ui_delete_value, account.username)) },
            text = { Text(uiText(R.string.delete_managed_account_warning, account.role.localizedTitle(uiText))) },
            confirmButton = {
                Button(
                    onClick = {
                        session.deleteManagedAccount(account)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.delete_account)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

/**
 * Admin hub: urgent work first, then real totals, then a tile for each section and account items.
 *
 * @param session Shared session view model owning application state and actions.
 * @param emergencies Loaded emergency alerts, or null while loading.
 * @param emergencyError Message shown when alerts could not be loaded.
 * @param onAccounts Called when accounts is triggered.
 * @param onStaffManagement Called when staff management is triggered.
 * @param onSettings Called when the user opens organization settings.
 * @param onMap Called when map is triggered.
 * @param onSafetyPlans Called when safety plans is triggered.
 * @param onMessages Called when messages is triggered.
 * @param onEmergencies Called when emergencies is triggered.
 * @param onHelper Opens the on-phone helper.
 */
@Composable
private fun AdminDashboard(
    session: SessionViewModel,
    emergencies: List<EmergencyAlert>?,
    emergencyError: String?,
    onAccounts: () -> Unit,
    onStaffManagement: () -> Unit,
    onSettings: () -> Unit,
    onMap: () -> Unit,
    onSafetyPlans: () -> Unit,
    onMessages: () -> Unit,
    onEmergencies: () -> Unit,
    onHelper: () -> Unit,
) {
    val uiText = rememberResourceText()
    val dashboard by session.dashboardState.collectAsState()
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        OliveRoleTopBar(
            title = stringResource(R.string.olive_tree),
            actions = {
                SafeAppUpdateReminder()
                IconButton(onClick = onSettings) {
                    Icon(Icons.Outlined.Settings, uiText(R.string.account_settings))
                }
            },
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).roleHubInsets().verticalScroll(scroll)
                .padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.xxl),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xl),
        ) {
            OliveLargeTitle(
                title = uiText(R.string.admin_panel),
                subtitle = uiText(R.string.ui_signed_in_as_value, session.coverUsername),
            )
            SafeAppUpdateError()
            AdminAttention(session, emergencies, emergencyError, onEmergencies, onMessages)
            if (dashboard.adminSummaryOwner == session.coverAccountId && dashboard.adminSummaryOwner != null || session.localMode) {
                Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                    Text(
                        stringResource(R.string.admin_overview),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() },
                    )
                    TicketCountGrid(dashboard.adminCounts)
                    AccountCountGrid(dashboard.adminCounts)
                }
            } else if (session.busy || session.message == null) {
                LoadingSkeleton(SkeletonLayout.DashboardCounts)
            } else Status(session)
            OliveRoleTileGrid(
                listOf(
                    RoleHubTile(
                        R.string.accounts, R.string.admin_accounts_description,
                        Icons.Outlined.ManageAccounts, OliveTileColor.Sky, "admin_tab_manage", onClick = onAccounts,
                    ),
                    RoleHubTile(
                        R.string.admin_staff_management, R.string.admin_staff_management_description,
                        Icons.Outlined.Badge, OliveTileColor.Plum, "admin_menu_staff", onClick = onStaffManagement,
                    ),
                    RoleHubTile(
                        R.string.safety_inbox, R.string.admin_safety_plans_description,
                        Icons.Outlined.HealthAndSafety, OliveTileColor.Teal, "admin_menu_plans", onClick = onSafetyPlans,
                    ),
                    RoleHubTile(
                        R.string.organization_live_map, R.string.organization_live_map_admin_description,
                        Icons.Outlined.LocationOn, OliveTileColor.Rose, "admin_tab_map", onClick = onMap,
                    ),
                ),
                title = stringResource(R.string.admin_manage),
            )
            OliveSection(title = stringResource(R.string.staff_account_title)) {
                OliveRow(
                    title = stringResource(R.string.helper_title),
                    subtitle = stringResource(R.string.helper_greeting),
                    icon = Icons.AutoMirrored.Outlined.HelpOutline,
                    iconTint = OliveTileColor.Leaf,
                    divider = false,
                    onClick = onHelper,
                    modifier = Modifier.testTag("safe_helper"),
                )
            }
            Status(session)
            OutlinedButton(
                onClick = session::signOut,
                enabled = !session.busy,
                modifier = Modifier.fillMaxWidth().testTag("sign_out"),
            ) { Text(stringResource(R.string.sign_out)) }
        }
    }
}

/**
 * Lists what needs an admin now: open emergencies, then tickets escalated to admins.
 */
@Composable
private fun AdminAttention(
    session: SessionViewModel,
    emergencies: List<EmergencyAlert>?,
    emergencyError: String?,
    onEmergencies: () -> Unit,
    onMessages: () -> Unit,
) {
    val uiText = rememberResourceText()
    val open = emergencies.orEmpty().count { it.resolvedAt == 0L }
    val urgent = open > 0
    val status = when {
        // A failed refresh is still reported beside the last known count.
        urgent -> listOfNotNull(
            pluralStringResource(R.plurals.admin_open_emergencies, open, open),
            emergencyError,
        ).joinToString("\n")
        emergencyError != null -> emergencyError
        emergencies == null -> stringResource(R.string.admin_checking_emergencies)
        else -> stringResource(R.string.admin_no_open_emergencies)
    }
    val emergencyDescription = uiText(R.string.admin_emergency_response) + ". " + uiText(R.string.admin_emergency_response_help)
    val colors = MaterialTheme.colorScheme
    val content = if (urgent) colors.onErrorContainer else colors.onSurface
    val tickets = session.messages.conversations.count {
        it.type == "SUPPORT" && it.supportTag == SUPPORT_TAG_NEEDS_ADMIN && it.closedAt == 0L
    }
    val unread = session.messages.pendingActionCount
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        Text(
            stringResource(R.string.admin_needs_attention),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        val heroStart = if (urgent) OliveDepth.emergencyStart else OliveDepth.pine
        val heroMid = if (urgent) androidx.compose.ui.graphics.lerp(OliveDepth.emergencyStart, OliveDepth.emergencyEnd, .45f) else OliveDepth.petrol
        val heroEnd = if (urgent) OliveDepth.emergencyEnd else OliveDepth.teal
        val heroShape = oliveCorners(30.dp)
        Surface(
            onClick = onEmergencies,
            modifier = Modifier.fillMaxWidth().testTag("admin_tab_emergencies").oliveLayer(OliveLevel.Hero, heroShape).semantics {
                contentDescription = emergencyDescription
                stateDescription = status
            },
            shape = heroShape,
            color = androidx.compose.ui.graphics.Color.Transparent,
            contentColor = androidx.compose.ui.graphics.Color.White,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(heroStart, heroMid, heroEnd)))
                    .drawBehind {
                        val ltr = layoutDirection == LayoutDirection.Ltr
                        drawCircle(
                            androidx.compose.ui.graphics.Color.White.copy(alpha = .11f),
                            radius = size.minDimension * .85f,
                            center = Offset(if (ltr) size.width * .92f else size.width * .08f, size.height * .08f),
                        )
                        drawCircle(
                            androidx.compose.ui.graphics.Color(0xFFDCEBA8).copy(alpha = .11f),
                            radius = size.minDimension * .46f,
                            center = Offset(if (ltr) size.width * .78f else size.width * .22f, size.height * .95f),
                        )
                    }
                    .padding(OliveSpace.xl)
                    .clearAndSetSemantics { },
                verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = .18f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            when {
                                urgent -> Icons.Outlined.WarningAmber
                                emergencyError != null -> Icons.Outlined.CloudOff
                                emergencies == null -> Icons.Outlined.HourglassEmpty
                                else -> Icons.Outlined.Emergency
                            },
                            null,
                            Modifier.size(26.dp),
                            tint = androidx.compose.ui.graphics.Color.White,
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(uiText(R.string.admin_emergency_response), style = MaterialTheme.typography.titleLarge, color = androidx.compose.ui.graphics.Color.White)
                        Text(status, style = MaterialTheme.typography.bodyMedium, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .92f))
                    }
                    if (!urgent) Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        null,
                        Modifier.size(22.dp),
                        tint = androidx.compose.ui.graphics.Color.White.copy(alpha = .85f),
                    )
                }
                if (urgent) Button(
                    onClick = onEmergencies,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = androidx.compose.ui.graphics.Color.White,
                        contentColor = OliveDepth.emergencyStart,
                    ),
                ) { Text(stringResource(R.string.admin_review_now)) }
            }
        }
        OliveSection {
            val badge: (@Composable () -> Unit)? = if (unread > 0) {
                { OliveCountBadge(unread) }
            } else null
            OliveRow(
                title = stringResource(R.string.admin_escalation_chats),
                // A zero may only mean chats are still loading, so describe the page instead.
                subtitle = if (tickets > 0) pluralStringResource(R.plurals.admin_tickets_need_you, tickets, tickets)
                else stringResource(R.string.admin_escalation_chats_description),
                icon = Icons.Outlined.Forum,
                iconTint = OliveTileColor.Honey,
                divider = false,
                showChevron = true,
                trailing = badge,
                onClick = onMessages,
                modifier = Modifier.testTag("admin_tab_messages"),
            )
        }
    }
}

/**
 * Admin dashboard keeps open and closed support totals visible without opening the chat list.
 */
@Composable
private fun TicketCountGrid(counts: AccountCounts) {
    AdminStatRow(
        listOf(
            stringResource(R.string.admin_open_tickets) to counts.openTickets,
            stringResource(R.string.admin_closed_tickets) to counts.closedTickets,
        ),
    )
}

/** Totals side by side, or stacked when enlarged text needs the full width. */
@Composable
internal fun AdminStatRow(totals: List<Pair<String, Int>>) {
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            totals.forEach { (label, count) -> AdminStatTile(count, label, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            totals.forEach { (label, count) -> AdminStatTile(count, label, Modifier.weight(1f)) }
        }
    }
}

/**
 * One total reads as a single TalkBack item instead of separate count and label items.
 */
@Composable
internal fun AdminStatTile(count: Int, label: String, modifier: Modifier = Modifier) {
    Box(
        modifier.oliveGlass(oliveCorners(24.dp), 8.dp)
            .clearAndSetSemantics { contentDescription = "$count $label" },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Text(count.toString(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Compact top bar with Back, shared by the admin sub-pages. Each page shows its large title in its content.
 */
@Composable
internal fun AdminTopBar(
    backDescription: String,
    onBack: () -> Unit,
    scrolled: Boolean,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    OliveTopBar(
        title = {},
        scrolled = scrolled,
        leading = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, backDescription)
            }
        },
        actions = actions,
    )
}
