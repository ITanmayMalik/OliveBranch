// Shows admin tools, dashboard portal, and account totals.
package com.olive.app.ui.users.admin

import com.olive.app.ui.users.user.dashboard.SignOutConfirmDialog
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.olive.app.ui.users.shared.organization.*
import com.olive.app.ui.users.shared.safetyplan.SafetyPlanScreen
import com.olive.app.ui.users.staff.SafetyConsultations

private enum class AdminPage { Dashboard, Accounts, StaffManagement, Settings, Map, SafetyPlans, Messages, Emergencies }

/**
 * Admin dashboard shows this admin portal view so the user can view its details and use its actions.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun AdminPortal(session: SessionViewModel) {
    val uiText = rememberResourceText()
    LaunchedEffect(session.coverAccountId) { session.messages.ensureMessagingObservation() }
    var page by rememberSaveable { mutableStateOf(AdminPage.Dashboard) }
    var createOpen by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<AdminAccountSummary?>(null) }
    val (emergencies, emergencyError) = observeEmergencyAlerts(session)
    val assignments = observeEmergencyAssignments(session)
    val context = LocalContext.current
    val alertPreferences = remember { context.getSharedPreferences("emergency_alerts", android.content.Context.MODE_PRIVATE) }
    val acknowledgementKey = "acknowledged_${session.coverAccountId}"
    var acknowledged by remember(session.coverAccountId) {
        mutableStateOf(alertPreferences.getStringSet(acknowledgementKey, emptySet())!!.toSet())
    }
    val popup = emergencies.orEmpty().filter { it.resolvedAt == 0L }.firstNotNullOfOrNull { alert ->
        emergencyPopupKey(alert.id, assignments.byAlert?.get(alert.id), session.coverAccountId, acknowledged)?.let { alert to it }
    }
    /**
     * Hides the shown round of this alert on this phone only.
     */
    fun acknowledge() {
        val (alert, key) = popup ?: return
        acknowledged = acknowledged + alert.id + key
        alertPreferences.edit().putStringSet(acknowledgementKey, acknowledged).apply()
    }
    var trackingUid by remember { mutableStateOf<String?>(null) }
    // The safety plan opened from an open emergency. Leaving it returns to the emergencies.
    var emergencyPlan by remember { mutableStateOf<EmergencyAlert?>(null) }
    val alert = popup?.first
    val showDashboard = {
        // A chat left open behind the hub would keep marking new messages as read.
        if (session.messages.activeConversation != null) session.messages.closeConversation()
        trackingUid = null
        page = AdminPage.Dashboard
        // Totals change as accounts and tickets do, so coming back to the dashboard reloads them.
        session.refreshAdminSummary()
    }
    val back = rememberOliveBack(enabled = page != AdminPage.Dashboard) {
        if (emergencyPlan != null) emergencyPlan = null else showDashboard()
    }
    val inActiveChat = page == AdminPage.Messages && session.messages.activeConversation != null
    // The hub already shows everything, and settings and the map use the whole page.
    val showQuickMenu = page in setOf(
        AdminPage.Accounts, AdminPage.StaffManagement, AdminPage.SafetyPlans, AdminPage.Emergencies,
    ) || (page == AdminPage.Messages && !inActiveChat)
    var quickMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(page) { quickMenuOpen = false }
    val adminMenuItems = listOf(
        OliveQuickMenuItem(R.string.account_settings, Icons.Outlined.Settings, "admin_menu_settings", OliveTileColor.Plum) {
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
                                emergencyPlan?.let { open ->
                                    SafetyPlanScreen(session, open.ownerUid, open.ownerName, onBack = { emergencyPlan = null })
                                } ?: EmergencyResponseScreen(
                                    session, emergencies, emergencyError,
                                    onBack = showDashboard,
                                    onTrack = { trackingUid = it; page = AdminPage.Map },
                                    assignments = assignments,
                                    onOpenPlan = { emergencyPlan = it },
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
        assignments = assignments,
        onDismiss = { acknowledge() },
        onTrack = {
            acknowledge()
            trackingUid = alert.ownerUid
            page = AdminPage.Map
        },
        onOpenResponse = {
            acknowledge()
            page = AdminPage.Emergencies
        },
    )
    if (session.viewedSharedEntry != null) SharedEntryViewer(session)
    // Open the protected-account form and close it when the admin dismisses it.
    if (createOpen) CreateAccountDialog(session, onDismiss = { createOpen = false })
    deleteTarget?.let { account ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = RaisedPaper,
            shape = oliveBlockShape(),
            icon = { OliveShapeIcon(Icons.Outlined.DeleteForever, OliveTint.Clay) },
            title = { Text(uiText(R.string.ui_delete_value, account.username)) },
            text = { Text(uiText(R.string.delete_managed_account_warning, account.role.localizedTitle(uiText))) },
            confirmButton = {
                Button(
                    onClick = {
                        session.deleteManagedAccount(account)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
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
) {
    val uiText = rememberResourceText()
    val dashboard by session.dashboardState.collectAsState()
    val scroll = rememberScrollState()
    // Totals change as accounts and tickets do, so each visit to the dashboard reloads them.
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
            Box(Modifier.oliveAppear(0)) {
                AdminAttention(session, emergencies, emergencyError, onEmergencies, onMessages)
            }
            if (dashboard.adminSummaryOwner == session.coverAccountId && dashboard.adminSummaryOwner != null || session.localMode) {
                Column(Modifier.oliveAppear(1), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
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
                        R.string.accounts,
                        Icons.Outlined.ManageAccounts, OliveTileColor.Plum, "admin_tab_manage", onClick = onAccounts,
                    ),
                    RoleHubTile(
                        R.string.admin_staff_management,
                        Icons.Outlined.Badge, OliveTileColor.Sky, "admin_menu_staff", onClick = onStaffManagement,
                    ),
                    RoleHubTile(
                        R.string.safety_inbox,
                        Icons.Outlined.HealthAndSafety, OliveTileColor.Leaf, "admin_menu_plans", onClick = onSafetyPlans,
                    ),
                    RoleHubTile(
                        R.string.organization_live_map,
                        Icons.Outlined.LocationOn, OliveTileColor.Teal, "admin_tab_map", onClick = onMap,
                    ),
                ),
                title = stringResource(R.string.admin_manage),
                modifier = Modifier.oliveAppear(2),
            )
            Status(session)
            var confirmSignOut by remember { mutableStateOf(false) }
            if (confirmSignOut) SignOutConfirmDialog(session::signOut) { confirmSignOut = false }
            OutlinedButton(
                onClick = { confirmSignOut = true },
                enabled = !session.busy,
                modifier = Modifier.fillMaxWidth().oliveAppear(4).heightIn(min = 48.dp).testTag("sign_out"),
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
        val colors = MaterialTheme.colorScheme
        val heroShape = oliveBlockShape()
        val content = if (urgent) Color.White else colors.onSurface
        OliveActionSurface(
            onClick = onEmergencies,
            modifier = Modifier.fillMaxWidth().testTag("admin_tab_emergencies").semantics {
                contentDescription = emergencyDescription
                stateDescription = status
            },
            shape = heroShape,
            // Only an open request turns the card solid red; otherwise it is a calm card.
            color = if (urgent) OliveDepth.emergencyStart else ElevatedPaper,
            contentColor = content,
            border = null,
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .padding(OliveSpace.lg).clearAndSetSemantics { },
                verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    val icon = when {
                        urgent -> Icons.Outlined.WarningAmber
                        emergencyError != null -> Icons.Outlined.CloudOff
                        emergencies == null -> Icons.Outlined.HourglassEmpty
                        else -> Icons.Outlined.CheckCircle
                    }
                    // Calm green when nothing is open; the white burst is only for a real request.
                    if (urgent) Box(
                        Modifier.adminPop(open).size(56.dp).background(Color.White, OliveShapes.Burst),
                        contentAlignment = Alignment.Center,
                    ) { Icon(icon, null, Modifier.size(32.dp), tint = OliveDepth.emergencyStart) }
                    else OliveShapeIcon(
                        icon,
                        if (emergencyError != null || emergencies == null) OliveTint.Gold else OliveTint.Olive,
                        size = 56.dp,
                        solid = true,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                        Text(uiText(R.string.admin_emergency_response), style = MaterialTheme.typography.titleLarge, color = content)
                        Text(
                            status,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (urgent) content else colors.onSurfaceVariant,
                        )
                    }
                    if (urgent) Text(
                        adminCount(open).toString(),
                        style = MaterialTheme.typography.displayMedium,
                        color = content,
                    ) else Icon(
                        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                        null,
                        Modifier.size(24.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
                if (urgent) Button(
                    onClick = onEmergencies,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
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
        listOf(
            Icons.Outlined.Forum to OliveTileColor.Honey,
            Icons.Outlined.CheckCircle to OliveTileColor.Leaf,
        ),
    )
}

/**
 * Totals side by side, or stacked when enlarged text needs the full width.
 *
 * @param styles Icon and accent for each total, in the same order.
 */
@Composable
internal fun AdminStatRow(totals: List<Pair<String, Int>>, styles: List<Pair<ImageVector, Color>> = emptyList()) {
    if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
            totals.forEachIndexed { index, (label, count) ->
                AdminStatTile(count, label, Modifier.fillMaxWidth(), styles.getOrNull(index))
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            totals.forEachIndexed { index, (label, count) ->
                AdminStatTile(count, label, Modifier.weight(1f).fillMaxHeight(), styles.getOrNull(index))
            }
        }
    }
}

/**
 * One total reads as a single TalkBack item instead of separate count and label items.
 * A total with a known accent family shows its icon in that tint above a big number.
 */
@Composable
internal fun AdminStatTile(count: Int, label: String, modifier: Modifier = Modifier, style: Pair<ImageVector, Color>? = null) {
    val family = style?.second?.let(::oliveTintOf)
    if (style != null && family != null) {
        Column(
            modifier.fillMaxWidth()
                .oliveCardFace()
                .padding(OliveSpace.lg)
                .clearAndSetSemantics { contentDescription = "$count $label" },
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                OliveShapeIcon(style.first, family, modifier = Modifier.adminPop(count), size = 48.dp, solid = true)
                Text(
                    adminCount(count).toString(),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val tileShape = oliveBlockShape()
    Surface(
        modifier = modifier.oliveLayer(OliveLevel.Card, tileShape).clearAndSetSemantics { contentDescription = "$count $label" },
        shape = tileShape,
        color = ElevatedPaper,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = null,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            if (style != null) OliveIconBadge(style.first, style.second, 40.dp)
            Text(count.toString(), style = MaterialTheme.typography.headlineMedium)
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
