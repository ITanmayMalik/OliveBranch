// Safe Contact area: routing and the connection-focused home page.
package com.olive.app.ui.users.safecontact

import com.olive.app.ui.users.user.dashboard.SignOutConfirmDialog
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.Friend
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.ui.shared.Ink
import com.olive.app.ui.shared.LARGE_TEXT_SCALE
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveActionSurface
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveCountBadge
import com.olive.app.ui.shared.OliveFailure
import com.olive.app.ui.shared.OliveGold
import com.olive.app.ui.shared.OliveShapeIcon
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveEmptyState
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveHero
import com.olive.app.ui.shared.OliveQuickMenuItem
import com.olive.app.ui.shared.OliveQuickMenuOverlay
import com.olive.app.ui.shared.OliveRoleTopBar
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.oliveEaseIn
import com.olive.app.ui.shared.oliveFreshen
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.shared.rememberOliveMotion
import com.olive.app.ui.shared.rememberResourceText
import com.olive.app.ui.shared.roleHubInsets
import com.olive.app.ui.shared.roleSectionInsets
import com.olive.app.ui.users.shared.camera.CameraScreen
import com.olive.app.ui.users.shared.messaging.ConversationCallButtons
import com.olive.app.ui.users.shared.messaging.chatListTime
import com.olive.app.ui.users.shared.messaging.MessagesScreen
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.safetyplan.SafeContactSafetyPlansScreen
import com.olive.app.ui.users.shared.walkthrough.SafeWalkthroughScreen
import com.olive.app.ui.users.staff.safetyErrorText
import com.olive.app.ui.users.user.account.SettingsEditor
import com.olive.app.ui.users.user.documents.SafetyDocumentsScreen
import com.olive.app.ui.users.user.location.LocationMapScreen
import com.olive.app.ui.users.user.notes.PrivateNotes

/**
 * Safe contact accounts use a connection-focused dashboard and can open only records explicitly shared with them.
 *
 * @param session Shared session view model owning application state and actions.
 * @param exit Called to leave the safe contact area.
 * @param guideTopicId The optional walkthrough topic selected for this screen.
 */
@Composable
internal fun SafeContactArea(session: SessionViewModel, exit: () -> Unit, guideTopicId: String? = null) {
    val profile = session.profile ?: return
    LaunchedEffect(session.coverAccountId, session.coverUsername, session.localMode) {
        session.messages.ensureMessagingObservation()
        if (!session.localMode) {
            session.ensureSharedEntriesObservation()
            session.coverAccountId?.let { uid ->
                session.documents.load(uid, session.coverUsername, false)
            }
        }
    }
    val inActiveChat = session.page == SafePage.Messages && session.messages.activeConversation != null
    // Home already shows everything. Notes keeps its own bottom bar, and the other pages need their full height.
    val showQuickMenu = session.page == SafePage.SafetyPlan || session.page == SafePage.Documents ||
        (session.page == SafePage.Messages && !inActiveChat)
    var quickMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(session.page) { quickMenuOpen = false }
    val motion = rememberOliveMotion()
    val ltr = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr
    val scMenuItems = listOf(
        OliveQuickMenuItem(R.string.support_walkthrough, Icons.AutoMirrored.Outlined.MenuBook, "sc_menu_walkthrough", OliveTileColor.Sky) {
            session.navigation.openSafePage(SafePage.Walkthrough)
        },
        OliveQuickMenuItem(R.string.settings, Icons.Outlined.Settings, "sc_menu_settings", OliveTileColor.Plum) {
            session.navigation.openSafePage(SafePage.Settings)
        },
    )
    androidx.compose.runtime.CompositionLocalProvider(com.olive.app.ui.shared.LocalPrivateFrame provides true) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().then(if (quickMenuOpen) Modifier.clearAndSetSemantics {} else Modifier)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        session.page, label = "safe contact page",
                        transitionSpec = {
                            if (!motion) com.olive.app.ui.shared.OliveNoMove
                            else com.olive.app.ui.shared.olivePageMove(if ((targetState != SafePage.Home) == ltr) 1 else -1)
                        },
                    ) { page ->
                        // Opens the selected trusted contact dashboard section.
                        when (page) {
                            SafePage.Home -> SafeContactHome(session)
                            SafePage.Messages -> Box(Modifier.fillMaxSize().then(if (!inActiveChat) Modifier.roleSectionInsets() else Modifier)) {
                                MessagesScreen(session, exit)
                            }
                            SafePage.Notes -> Box(Modifier.fillMaxSize().roleSectionInsets()) { PrivateNotes(session) }
                            SafePage.Profile -> Box(Modifier.fillMaxSize().roleSectionInsets()) { SafeContactProfile(session, profile) }
                            SafePage.Settings -> Box(Modifier.fillMaxSize()) {
                                // Content runs under the pull chain; the chain hangs over it without taking space.
                                Box(Modifier.fillMaxSize().roleSectionInsets()) { SettingsEditor(session, profile) }
                                com.olive.app.ui.shared.AppearancePullChain(
                                    Modifier.align(Alignment.TopEnd)
                                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                        .padding(end = OliveSpace.lg),
                                )
                            }
                            SafePage.Location -> Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) { LocationMapScreen(session) }
                            SafePage.SafetyPlan -> Box(Modifier.fillMaxSize().roleSectionInsets()) { SafeContactSafetyPlansScreen(session) }
                            SafePage.Documents -> Box(Modifier.fillMaxSize().roleSectionInsets()) { SafetyDocumentsScreen(session) }
                            SafePage.Camera -> CameraScreen(session)
                            SafePage.Walkthrough -> Box(Modifier.fillMaxSize().roleSectionInsets()) { SafeWalkthroughScreen(session, guideTopicId) }
                            else -> SafeContactHome(session)
                        }
                    }
                }
            }
            if (showQuickMenu) {
                OliveQuickMenuOverlay(
                    expanded = quickMenuOpen,
                    onExpanded = { quickMenuOpen = it },
                    toggleTag = "sc_quick_menu_toggle",
                    listTag = "sc_quick_menu_list",
                    items = scMenuItems,
                )
            }
        }
    }
    if (session.viewedSharedEntry != null) SharedEntryViewer(session)
}

/** Finds a page a Safe Contact can open; other names are ignored instead of falling back to Home. */
internal fun safeContactPage(name: String): SafePage? = when (val page = SafePage.entries.firstOrNull { it.name == name }) {
    SafePage.Home, SafePage.Messages, SafePage.Notes, SafePage.Profile, SafePage.Settings, SafePage.Location,
    SafePage.SafetyPlan, SafePage.Documents, SafePage.Camera, SafePage.Walkthrough -> page
    SafePage.Safety, SafePage.Vault, SafePage.More, SafePage.Contacts, SafePage.Activity, SafePage.Hotlines, SafePage.StaffHelp,
    SafePage.FakeCall, SafePage.CheckIn, null -> null
}

/**
 * The hub follows what a supporter needs: what is new, places to go, who they are here for,
 * what they can see, how to help without taking over, then account items.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun SafeContactHome(session: SessionViewModel) {
    val uiText = rememberResourceText()
    val open: (SafePage) -> Unit = { session.navigation.openSafePage(it) }
    val unread = session.messages.pendingActionCount
    val notes = session.sharedPrivateEntries.size
    val plans = session.safetyPlans.sharedPlans.size
    val documents = session.documents.state.files.count { it.ownerUid != session.coverAccountId }
    // Calls start from this page too, so a denied microphone or failed call must be explained here.
    session.calls.message?.let { message ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = session.calls::clearMessage,
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = session.calls::clearMessage) { Text(stringResource(R.string.ui_okay)) }
            },
        )
    }
    Column(Modifier.fillMaxSize()) {
        OliveRoleTopBar(
            title = stringResource(R.string.safe_contact),
            actions = {
                SafeAppUpdateReminder()
                IconButton(
                    onClick = { open(SafePage.Camera) }, enabled = !session.localMode,
                    modifier = Modifier.testTag("safe_contact_camera"),
                ) { Icon(Icons.Outlined.PhotoCamera, stringResource(R.string.camera_title)) }
                IconButton(
                    onClick = { open(SafePage.Settings) }, modifier = Modifier.testTag("safe_contact_settings"),
                ) { Icon(Icons.Outlined.Settings, uiText(R.string.account_settings)) }
                IconButton(
                    onClick = { open(SafePage.Profile) }, modifier = Modifier.testTag("safe_contact_profile"),
                ) { Icon(Icons.Outlined.AccountCircle, stringResource(R.string.my_profile)) }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth().roleHubInsets()) { FormColumn {
            val newItems = listOf(
                unread to R.string.contact_attention_messages,
                plans to R.string.contact_attention_plans,
                notes to R.string.contact_attention_entries,
                documents to R.string.contact_attention_files,
            ).filter { (count, _) -> count > 0 }
            val nothingNew = newItems.isEmpty()
            OliveHero(Modifier.testTag("safe_contact_attention").oliveAppear(0)) {
                Text(
                    stringResource(if (nothingNew) R.string.contact_attention_none else R.string.contact_attention_title),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    stringResource(if (nothingNew) R.string.contact_attention_none_help else R.string.contact_home_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = OliveGold.body.copy(alpha = .92f),
                )
                // The tiles below open each of these, so the counts here are words only.
                if (newItems.isNotEmpty()) {
                    val summary = newItems.joinToString("\n") { (count, label) -> "${countLabel(count)} ${uiText(label)}" }
                    Text(
                        summary,
                        modifier = Modifier.oliveFreshen(summary),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
            }
            SafeAppUpdateError()
            ModeNotice(session)

            SafeContactPeople(session, Modifier.oliveAppear(1))

            SafeContactTiles(
                listOf(
                    SafeTile(
                        R.string.messages, Icons.Outlined.ChatBubbleOutline,
                        OliveTint.Sky, "safe_contact_messages", badge = unread,
                    ) { open(SafePage.Messages) },
                    SafeTile(
                        R.string.support_safety_plan, Icons.Outlined.HealthAndSafety,
                        OliveTint.Olive, "safe_contact_safety_plan", badge = plans,
                    ) { open(SafePage.SafetyPlan) },
                    SafeTile(
                        R.string.support_documents, Icons.Outlined.FolderOpen,
                        OliveTint.Plum, "safe_contact_documents", badge = documents,
                    ) { open(SafePage.Documents) },
                    SafeTile(
                        R.string.notes_incidents, Icons.Outlined.Description,
                        OliveTint.Clay, "safe_contact_notes", badge = notes,
                    ) { open(SafePage.Notes) },
                    SafeTile(
                        R.string.location_map, Icons.Outlined.LocationOn,
                        OliveTint.Teal, "safe_contact_location",
                    ) { open(SafePage.Location) },
                ),
                title = stringResource(R.string.contact_places_title),
                modifier = Modifier.oliveAppear(2),
            )

            SafeContactSharedPlansBlock(session, Modifier.oliveAppear(3))
            SafeContactRecentChatsBlock(session, Modifier.oliveAppear(4))
            SafeContactEmergencyBlock(Modifier.oliveAppear(5))

            SafeSection(stringResource(R.string.contact_visibility_title), Modifier.oliveAppear(6)) {
                OliveRow(
                    stringResource(R.string.contact_can_see),
                    icon = Icons.Outlined.Visibility,
                    iconTint = OliveTileColor.Leaf,
                    subtitle = stringResource(R.string.contact_can_see_help),
                )
                OliveRow(
                    stringResource(R.string.contact_cannot_see),
                    icon = Icons.Outlined.VisibilityOff,
                    iconTint = OliveTileColor.Rose,
                    subtitle = stringResource(R.string.contact_cannot_see_help), divider = false,
                )
            }

            SafeSection(stringResource(R.string.contact_help_title), Modifier.oliveAppear(7)) {
                OliveRow(
                    stringResource(R.string.contact_help_listen),
                    icon = Icons.Outlined.Hearing,
                    iconTint = OliveTileColor.Teal,
                    subtitle = stringResource(R.string.contact_help_listen_detail),
                )
                OliveRow(
                    stringResource(R.string.contact_help_believe),
                    icon = Icons.Outlined.FavoriteBorder,
                    iconTint = OliveTileColor.Rose,
                    subtitle = stringResource(R.string.contact_help_believe_detail),
                )
                OliveRow(
                    stringResource(R.string.contact_help_no_confront),
                    icon = Icons.Outlined.Shield,
                    iconTint = OliveTileColor.Plum,
                    subtitle = stringResource(R.string.contact_help_no_confront_detail),
                )
                OliveRow(
                    stringResource(R.string.contact_help_follow),
                    icon = Icons.Outlined.People,
                    iconTint = OliveTileColor.Sky,
                    subtitle = stringResource(R.string.contact_help_follow_detail), divider = false,
                )
            }

            if (session.pendingSync) OliveNotice(
                stringResource(R.string.safe_contact_changes_waiting),
                modifier = Modifier.oliveEaseIn(),
                icon = Icons.Outlined.CloudUpload,
                tint = OliveTileColor.Honey,
                actions = {
                    TextButton(onClick = session::sync, enabled = !session.busy) {
                        Text(stringResource(R.string.sync_changes))
                    }
                },
            )
            SafeSection(stringResource(R.string.staff_account_title), Modifier.oliveAppear(8)) {
                SafeContactActionCard(
                    stringResource(R.string.support_walkthrough), stringResource(R.string.v4_wt_subtitle),
                    Icons.AutoMirrored.Outlined.MenuBook, "safe_contact_walkthrough", 0, { open(SafePage.Walkthrough) },
                    iconTint = OliveTileColor.Sky, divider = false)
            }
            Status(session)
            var confirmSignOut by remember { mutableStateOf(false) }
            if (confirmSignOut) SignOutConfirmDialog(session::signOut) { confirmSignOut = false }
            OutlinedButton(
                onClick = { confirmSignOut = true },
                enabled = !session.busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sign_out"),
            ) { Text(stringResource(R.string.sign_out_on_this_device)) }
        } }
    }
}

/** Caps large counts so a row stays readable. */
private fun countLabel(count: Int): String = if (count > 99) "99+" else count.toString()

/** Bold heading above a group of cards. */
@Composable
private fun SafeHeading(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = OliveSpace.xs).semantics { heading() },
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground,
    )
}

/** A bold heading with its rows underneath. */
@Composable
private fun SafeSection(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        SafeHeading(title)
        OliveSection(content = content)
    }
}

/** A raised topic card. Its bold heading carries the topic's colour. */
@Composable
private fun SafeTopicBlock(
    tint: OliveTint,
    tag: String,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    OliveBlock(tint = tint, modifier = modifier.testTag(tag)) {
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = tint.solid,
        )
        content()
    }
}

/** One large feature on Home: a shaped icon on a soft colour wash, a bold title and a count when there is one. */
private class SafeTile(
    val titleRes: Int,
    val icon: ImageVector,
    val tint: OliveTint,
    val tag: String,
    val badge: Int = 0,
    val onClick: () -> Unit,
)

/** The feature grid, two across, or one per line when text is enlarged. */
@Composable
private fun SafeContactTiles(tiles: List<SafeTile>, title: String, modifier: Modifier = Modifier) {
    val columns = if (LocalDensity.current.fontScale >= LARGE_TEXT_SCALE) 1 else 2
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        SafeHeading(title)
        tiles.chunked(columns).forEach { row ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
            ) {
                row.forEach { tile -> SafeTileCard(tile, Modifier.weight(1f).fillMaxHeight()) }
                if (row.size < columns) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The whole tile is the button. Its colour wash and icon use the feature's own tint. */
@Composable
private fun SafeTileCard(tile: SafeTile, modifier: Modifier) {
    OliveActionSurface(
        onClick = tile.onClick,
        modifier = modifier.heightIn(min = 124.dp).testTag(tile.tag).semantics { role = Role.Button },
        shape = oliveBlockShape(),
        color = tile.tint.soft,
        contentColor = Ink,
    ) {
        Column(
            Modifier.fillMaxSize().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                OliveShapeIcon(tile.icon, tile.tint, size = 52.dp, solid = true)
                Spacer(Modifier.weight(1f))
                if (tile.badge > 0) OliveCountBadge(tile.badge)
            }
            Text(
                stringResource(tile.titleRes),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = OliveSpace.md),
            )
        }
    }
}

private const val HOME_PEOPLE_LIMIT = 5
private const val HOME_PLANS_LIMIT = 3
private const val HOME_CHATS_LIMIT = 4

/**
 * Safety plans the connected people have shared with this Safe Contact. Shows who and when, never plan text.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun SafeContactSharedPlansBlock(session: SessionViewModel, modifier: Modifier = Modifier) {
    val controller = session.safetyPlans
    val plans = controller.sharedPlans.sortedByDescending { it.updatedAt }.take(HOME_PLANS_LIMIT)
    LaunchedEffect(session.coverAccountId) {
        controller.observeAccess()
        controller.refreshSharedPlans()
    }
    SafeTopicBlock(
        tint = OliveTint.Plum,
        tag = "safe_contact_shared_plans",
        title = stringResource(R.string.contact_shared_plans_title),
        modifier = modifier,
    ) {
        val loading = controller.loadingAccess && !session.localMode
        val failure = controller.error?.let { safetyErrorText(it, controller.errorReason) }
        if (failure != null) OliveFailure(failure, onRetry = controller::refreshSharedPlans)
        if (plans.isEmpty()) {
            when {
                failure != null -> Unit
                loading -> LoadingSkeleton(SkeletonLayout.SharedPlans, rows = 1)
                else -> HomeInsetNote(stringResource(R.string.contact_no_shared_plans), OliveTint.Plum)
            }
        } else plans.forEach { plan ->
            HomeListCard(
                name = plan.ownerName.ifBlank { stringResource(R.string.contact_name) },
                detail = if (plan.updatedAt > 0L) chatListTime(plan.updatedAt) else null,
                tag = "safe_contact_plan_${plan.ownerUid}",
                tint = OliveTint.Plum,
                onClick = { session.navigation.openSafePage(SafePage.SafetyPlan) },
            )
        }
    }
}

/** What to do when someone is in danger. Stays on Home so it is never more than one tap away. */
@Composable
private fun SafeContactEmergencyBlock(modifier: Modifier = Modifier) {
    SafeTopicBlock(
        tint = OliveTint.Clay,
        tag = "safe_contact_emergency",
        title = stringResource(R.string.contact_emergency_title),
        modifier = modifier,
    ) {
        HomeInsetNote(stringResource(R.string.contact_emergency_help), OliveTint.Clay)
    }
}

/**
 * Open chats with the connected people, newest first. Names and times only, never message text.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun SafeContactRecentChatsBlock(session: SessionViewModel, modifier: Modifier = Modifier) {
    val uid = session.coverAccountId.orEmpty()
    val chats = session.messages.conversations
        .filter { it.type == "DIRECT" && it.closedAt == 0L && uid in it.participantIds }
        .sortedByDescending { it.updatedAt }
        .take(HOME_CHATS_LIMIT)
    SafeTopicBlock(
        tint = OliveTint.Sky,
        tag = "safe_contact_recent_chats",
        title = stringResource(R.string.contact_recent_chats),
        modifier = modifier,
    ) {
        if (chats.isEmpty()) {
            HomeInsetNote(stringResource(R.string.contact_no_chats), OliveTint.Sky)
        } else chats.forEach { chat ->
            val name = chat.participantIds.firstOrNull { it != uid }?.let { chat.participantUsernames[it] }.orEmpty()
            HomeListCard(
                name = name,
                detail = chatListTime(chat.updatedAt),
                tag = "safe_contact_chat_${chat.id}",
                tint = OliveTint.Sky,
                onClick = {
                    // The page must be Messages before a chat is allowed to open.
                    session.navigation.openSafePage(SafePage.Messages)
                    session.messages.openConversation(chat)
                },
            )
        }
    }
}

/** A quiet tinted inset inside a topic card, avoiding double shadows or nested outlines. */
@Composable
private fun HomeInsetNote(text: String, tint: OliveTint) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = tint.soft,
        contentColor = Ink,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(OliveSpace.lg))
    }
}

/** A tappable tinted row inside a topic card with a letter avatar, a name, one short detail line, and a chevron. */
@Composable
private fun HomeListCard(name: String, detail: String?, tag: String, tint: OliveTint, onClick: () -> Unit) {
    val source = rememberOliveInteraction()
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = tint.soft,
        contentColor = Ink,
        interactionSource = source,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).olivePress(source, depth = .018f).testTag(tag),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveAvatar(name, size = 40.dp)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = tint.solid,
            )
        }
    }
}

/**
 * Lists accepted connections with one tap message and call actions.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun SafeContactPeople(session: SessionViewModel, modifier: Modifier = Modifier) {
    val friends = session.messages.friends
    SafeSection(stringResource(R.string.contact_people_title), modifier) {
        if (friends.isEmpty()) {
            OliveEmptyState(
                Icons.Outlined.People, stringResource(R.string.contact_people_empty),
                stringResource(R.string.contact_people_empty_help),
                action = {
                    OliveButton(
                        onClick = { session.navigation.openSafePage(SafePage.Messages) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.contact_people_add)) }
                },
            )
        } else {
            val shown = friends.take(HOME_PEOPLE_LIMIT)
            shown.forEachIndexed { index, friend ->
                SafeContactPerson(session, friend)
                if (index < shown.lastIndex || friends.size > shown.size) HorizontalDivider(
                    Modifier.padding(start = OliveSpace.lg), thickness = 0.5.dp, color = OliveHairline,
                )
            }
            if (friends.size > shown.size) OliveRow(
                stringResource(R.string.contact_people_all), divider = false,
                onClick = { session.navigation.openSafePage(SafePage.Messages) },
            )
        }
    }
}

/**
 * One connected person. Calls appear only where the chat itself would offer them.
 *
 * @param session Shared session view model owning application state and actions.
 * @param friend Accepted connection shown on this row.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SafeContactPerson(session: SessionViewModel, friend: Friend) {
    val uid = session.coverAccountId.orEmpty()
    val callState by session.calls.state.collectAsState()
    val conversation = session.messages.conversations.firstOrNull {
        it.type == "DIRECT" && it.closedAt == 0L && friend.uid in it.participantIds && uid in it.participantIds
    }
    // Group only items this sender explicitly authorized for this Safe Contact.
    val sharedPlans = session.safetyPlans.sharedPlans.count { it.ownerUid == friend.uid }
    val sharedNotes = session.sharedPrivateEntries.count { it.ownerUid == friend.uid }
    val sharedFiles = session.documents.state.files.count { it.ownerUid == friend.uid }
    val stacked = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val hasUnread = conversation != null && session.messages.isUnread(conversation)
    val hasBadges = hasUnread || sharedPlans > 0 || sharedNotes > 0 || sharedFiles > 0
    val badges: @Composable () -> Unit = {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            if (hasUnread) {
                OliveChip(
                    stringResource(R.string.contact_new_message),
                    icon = Icons.Outlined.MarkChatUnread,
                    tint = OliveTileColor.Sky,
                )
            }
            if (sharedPlans > 0) OliveChip(
                "${stringResource(R.string.support_safety_plan)} ($sharedPlans)",
                icon = Icons.Outlined.HealthAndSafety,
                tint = OliveTileColor.Leaf,
            )
            if (sharedNotes > 0) OliveChip(
                "${stringResource(R.string.notes_incidents)} ($sharedNotes)",
                icon = Icons.Outlined.Description,
                tint = OliveTileColor.Honey,
            )
            if (sharedFiles > 0) OliveChip(
                "${stringResource(R.string.support_documents)} ($sharedFiles)",
                icon = Icons.Outlined.FolderOpen,
                tint = OliveTileColor.Plum,
            )
        }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveAvatar(friend.username, size = if (stacked) 48.dp else 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(friend.username, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                if (hasBadges && !stacked) badges()
            }
        }
        if (hasBadges && stacked) badges()
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveButton(
                onClick = {
                    // The page must be Messages before a chat is allowed to open.
                    session.navigation.openSafePage(SafePage.Messages)
                    if (conversation != null) session.messages.openConversation(conversation)
                    else session.messages.startConversation(friend)
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("safe_contact_message_${friend.uid}"),
            ) {
                Icon(Icons.Outlined.ChatBubbleOutline, null)
                Spacer(Modifier.width(OliveSpace.sm))
                Text(stringResource(R.string.contact_message_action))
            }
            if (conversation != null &&
                canCallFromConversation(session.accountRole, conversation, uid, session.calls.available)
            ) {
                ConversationCallButtons(session, conversation, uid, enabled = callState == VoipSessionState.Idle)
            }
        }
    }
}
