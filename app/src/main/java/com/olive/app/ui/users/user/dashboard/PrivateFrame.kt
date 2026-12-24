// The frame around every private User page: a small top bar, Quick Exit and the support menu.
package com.olive.app.ui.users.user.dashboard

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.ProfileAvatar
import com.olive.app.data.account.ProfileAvatarStore
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.onboarding.ProfilePhotoAvatar
import com.olive.app.ui.users.shared.onboarding.rememberProfilePhoto
import com.olive.app.ui.users.user.account.AvatarSymbol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bottom strip kept free for the two corner buttons while something else sits at the bottom edge. */
private val CornerButtonStrip = 72.dp

internal val LocalSettingsUp = compositionLocalOf<(((() -> Unit)?) -> Unit)?> { null }

/** The Safety, Vault and More hubs were merged into Home, so their old names open Home. */
internal fun SafePage.privatePage() = when (this) {
    SafePage.Safety, SafePage.Vault, SafePage.More -> SafePage.Home
    else -> this
}

/**
 * Draws the shared parts of the private User area. Pages that have their own back button keep it, so only
 * Home, Messages and Settings get a bar here. Quick Exit is drawn last, above the page and the open menu.
 *
 * @param session Shared session view model owning application state and actions.
 * @param exit Leaves the private area at once.
 * @param body The current page.
 */
@Composable
internal fun PrivateFrame(session: SessionViewModel, exit: () -> Unit, body: @Composable () -> Unit) {
    val page = session.page.privatePage()
    val chat = page == SafePage.Messages && session.messages.activeConversation != null
    // An open chat and the camera fill the screen and place their own Quick Exit.
    val hideChrome = chat || page == SafePage.Camera
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var settingsUp by remember { mutableStateOf<(() -> Unit)?>(null) }
    var quickMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(page, chat, session.coverReset) { quickMenuOpen = false }
    val register = remember { { value: (() -> Unit)? -> settingsUp = value } }
    // Messages keeps Quick Exit at the top end of its bar; every other page keeps it at the bottom end.
    val exitAtTop = page == SafePage.Messages
    // Large text can put the label on two lines, so everything above the button follows its real height.
    var exitHeight by remember { mutableIntStateOf(0) }
    val cornerStrip = if (exitAtTop) CornerButtonStrip else
        maxOf(CornerButtonStrip, with(LocalDensity.current) { exitHeight.toDp() } + OliveSpace.md + OliveSpace.xs)
    CompositionLocalProvider(LocalPrivateFrame provides true, LocalSettingsUp provides register) {
        EmergencyActions(session) { report, busy, result, dismiss ->
            val menuOpen = quickMenuOpen && !hideChrome
            // The sync or test strip and any notice. A page with its own bar draws them under that bar.
            val footer: @Composable () -> Unit = {
                if (page != SafePage.Location) PrivateStatus(session)
                if (result != null) {
                    Box(Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs)) {
                        OliveNotice(result, actions = {
                            OliveTextButton(onClick = dismiss) { Text(stringResource(R.string.ok)) }
                        })
                    }
                }
            }
            val ownBar = page.drawsOwnTopBar()
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Column(
                    Modifier.fillMaxSize()
                        .then(if (menuOpen) Modifier.clearAndSetSemantics {} else Modifier)
                        .then(if (hideChrome) Modifier else Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        )),
                ) {
                    if (!hideChrome) {
                        when (page) {
                            SafePage.Home -> HomeTopBar(session, busy, report)
                            SafePage.Messages -> PageTopBar(
                                stringResource(R.string.messages),
                                onBack = session.navigation::back,
                                // Room for the Quick Exit button at the top end.
                                endReserve = if (exitAtTop) QuickExitTopReserve else 0.dp,
                            )
                            SafePage.Settings -> PageTopBar(stringResource(R.string.settings)) {
                                settingsUp?.invoke() ?: session.navigation.back()
                            }
                            else -> Unit
                        }
                        if (!ownBar) footer()
                    }
                    // Notes keep a bar at the bottom, and the keyboard brings the edited field there. Both stay above Quick Exit.
                    val docked = typing || page == SafePage.Notes
                    val bottom = if (hideChrome) Modifier else Modifier
                        .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                        .padding(bottom = if (docked) cornerStrip else 0.dp)
                    Box(Modifier.weight(1f).fillMaxWidth().then(bottom)) {
                        CompositionLocalProvider(
                            LocalPrivateBarFooter provides if (!hideChrome && ownBar) footer else null,
                        ) { body() }
                    }
                }
                if (!hideChrome) {
                    OliveQuickMenuOverlay(
                        expanded = quickMenuOpen,
                        onExpanded = { quickMenuOpen = it },
                        toggleTag = "support_menu_toggle",
                        listTag = "support_action_list",
                        items = supportMenuItems(session, page, busy, report),
                        menuClearance = cornerStrip,
                    )
                    // Drawn last so it stays above the page and the open menu. Its tap closes the menu before it exits.
                    FloatingQuickExit(
                        onClick = { quickMenuOpen = false; exit() },
                        compact = exitAtTop,
                        modifier = if (exitAtTop) {
                            Modifier.align(Alignment.TopEnd)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                                .padding(end = OliveSpace.lg, top = OliveSpace.xs)
                                .accessibilityTraversal(AccessibilityTraversalOrder.PersistentActions)
                        } else {
                            // The start padding keeps a long label or enlarged text clear of the menu button.
                            Modifier.align(Alignment.BottomEnd)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                                .padding(start = 88.dp, end = OliveSpace.lg, bottom = OliveSpace.md)
                                .onSizeChanged { exitHeight = it.height }
                                .accessibilityTraversal(AccessibilityTraversalOrder.PersistentActions)
                        },
                    )
                }
            }
        }
    }
}

/** Pages whose body draws its own OliveTopBar. The frame's status strip goes under that bar there. */
private fun SafePage.drawsOwnTopBar() =
    this == SafePage.Documents || this == SafePage.Notes || this == SafePage.SafetyPlan || this == SafePage.Helper

/** Width kept free at the end of the Messages bar for the compact Quick Exit button. */
private val QuickExitTopReserve = 72.dp

/** Emergency first, then the secondary features. The page already open, and Home's own staff button, are left out. */
@Composable
private fun supportMenuItems(
    session: SessionViewModel,
    page: SafePage,
    emergencyBusy: Boolean,
    onEmergency: () -> Unit,
): List<OliveQuickMenuItem> {
    val emergency = OliveQuickMenuItem(
        if (emergencyBusy) R.string.emergency_report_creating else R.string.support_emergency,
        Icons.Outlined.WarningAmber, "support_emergency", MaterialTheme.colorScheme.error,
        emergency = true, enabled = !emergencyBusy, onClick = onEmergency,
    )
    fun link(target: SafePage, label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String,
        tint: androidx.compose.ui.graphics.Color) =
        target to OliveQuickMenuItem(label, icon, tag, tint) { session.navigation.openSafePage(target) }
    val links = listOf(
        link(SafePage.StaffHelp, R.string.support_staff_help, Icons.Outlined.SupportAgent, "support_staff_help", OliveTileColor.Sky),
        link(SafePage.Location, R.string.location_map, Icons.Outlined.LocationOn, "support_location", OliveTileColor.Teal),
        link(SafePage.Hotlines, R.string.support_hotlines, Icons.Outlined.PhoneInTalk, "support_hotlines", OliveTileColor.Rose),
        link(SafePage.Contacts, R.string.safe_contacts, Icons.Outlined.Contacts, "support_contacts", OliveTileColor.Honey),
        link(SafePage.Helper, R.string.home_helper, Icons.AutoMirrored.Outlined.HelpOutline, "support_helper", OliveTileColor.Plum),
        link(SafePage.Walkthrough, R.string.support_walkthrough, Icons.AutoMirrored.Outlined.MenuBook, "support_walkthrough", OliveTileColor.Leaf),
    )
    return listOf(emergency) + links
        .filter { (target, _) -> target != page && !(page == SafePage.Home && target == SafePage.StaffHelp) }
        .map { it.second }
}

/** Home's bar: profile picture, title, Emergency and Settings. Emergency takes its own row when space is short. */
@Composable
private fun HomeTopBar(session: SessionViewModel, emergencyBusy: Boolean, onEmergency: () -> Unit) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val updateReady = LocalSafeUpdateReminder.current != null
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
    ) {
        val stacked = largeText || updateReady || maxWidth < 356.dp
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).walkthroughTarget("home_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                ProfileButton(session)
                Text(
                    stringResource(R.string.home),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = if (largeText) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!stacked) EmergencyTopButton(emergencyBusy, onEmergency)
                SafeAppUpdateReminder(tonal = true)
                OliveFilledTonalIconButton(
                    onClick = { session.navigation.openSafePage(SafePage.Settings) },
                    modifier = Modifier.size(48.dp).testTag("home_settings_row"),
                    shape = CircleShape,
                ) { Icon(Icons.Outlined.Settings, stringResource(R.string.settings)) }
            }
            if (stacked) EmergencyTopButton(emergencyBusy, onEmergency, Modifier.fillMaxWidth())
        }
    }
}

/** The chosen photo, or the initials avatar when there is none. Opens My profile. */
@Composable
private fun ProfileButton(session: SessionViewModel) {
    val context = LocalContext.current
    val uid = session.coverAccountId
    val profile = session.profile
    val label = stringResource(R.string.my_profile)
    val photo = rememberProfilePhoto(uid)
    val avatar by produceState(ProfileAvatar(), context, uid) {
        if (uid != null) value = withContext(Dispatchers.IO) {
            runCatching { ProfileAvatarStore(context).read(uid) }.getOrDefault(ProfileAvatar())
        }
    }
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .clickable(role = Role.Button) { session.navigation.openSafePage(SafePage.Profile) }
            .testTag("safe_profile")
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // The button already says "My profile", so the picture itself stays silent.
        Box(Modifier.clearAndSetSemantics {}) {
            ProfilePhotoAvatar(
                photo.image,
                profile?.fullName.orEmpty().ifBlank { profile?.username.orEmpty() },
                size = 44.dp,
                paletteIndex = avatar.colour,
                symbol = AvatarSymbol.fromKey(avatar.symbol)?.icon,
            )
        }
    }
}

/** Title and the single back button for pages that do not draw their own. */
@Composable
private fun PageTopBar(title: String, endReserve: Dp = 0.dp, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .padding(start = OliveSpace.sm, end = OliveSpace.sm + endReserve, top = OliveSpace.xs, bottom = OliveSpace.xs)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        OliveIconButton(onClick = onBack, modifier = Modifier.testTag("safe_home")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
        }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun EmergencyTopButton(busy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val emergency = stringResource(if (busy) R.string.emergency_report_creating else R.string.support_emergency)
    Surface(
        onClick = onClick,
        enabled = !busy,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = OlivePill,
        shadowElevation = 3.dp,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = .55f)),
        modifier = modifier.heightIn(min = 48.dp)
            .walkthroughTarget("support_emergency")
            .testTag("support_emergency"),
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Outlined.WarningAmber, null, Modifier.size(20.dp))
            Text(emergency, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun PrivateStatus(session: SessionViewModel) {
    if (!session.localMode && !session.pendingSync) return
    var details by remember { mutableStateOf(false) }
    val sync = session.pendingSync
    val dark = LocalOliveDark.current
    val shape = OlivePill
    Box(Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs)) {
        Surface(
            onClick = { details = true },
            shape = shape,
            color = if (dark) OliveDepth.slate else OliveDepth.pearl,
            border = null,
            modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, shape).heightIn(min = 48.dp),
        ) {
            Row(
                Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                val ink = MaterialTheme.colorScheme.onSurfaceVariant
                Icon(
                    if (sync) Icons.Outlined.CloudUpload else Icons.Outlined.CloudOff,
                    null,
                    Modifier.size(18.dp),
                    tint = ink,
                )
                Text(
                    stringResource(if (sync) R.string.nav_sync else R.string.nav_test),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = ink,
                )
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(20.dp), tint = ink)
            }
        }
    }
    if (details) OliveSheet(onDismiss = { details = false }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            if (sync) OliveNotice(
                stringResource(R.string.profile_changes_are_saved_on_this_device_and_awaiting_cloud_sync),
                actions = {
                    OliveTextButton(onClick = session::sync, enabled = !session.busy) {
                        Text(stringResource(R.string.sync_changes))
                    }
                },
            )
            if (session.localMode) Text(stringResource(R.string.nav_test_help))
        }
    }
}
