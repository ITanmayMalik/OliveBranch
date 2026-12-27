// The frame around every private User page: a small top bar, Quick Exit and the support menu.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.users.user.location.MapSearchTyping
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.onboarding.ProfilePhotoAvatar
import com.olive.app.ui.users.shared.onboarding.rememberProfilePhoto

/** Bottom strip kept free for the menu button while a page docks its own bar at the bottom edge. */
private val MenuButtonStrip = 72.dp

/** Gap between the safe bottom edge and Quick Exit, so it lines up with the menu button. */
private val QuickExitBottomGap = OliveSpace.md

/** Smallest Quick Exit width, used until the button has been measured. */
private val QuickExitMinWidth = 56.dp

/** Width of the light and dark pull chain in the settings bar. */
private val PullChainWidth = 52.dp

internal val LocalSettingsUp = compositionLocalOf<(((() -> Unit)?) -> Unit)?> { null }

/**
 * Draws one page together with its own top bar. The page change then moves both as one, so the bar never jumps.
 * Outside the frame it only draws the page.
 */
internal val LocalPrivatePageChrome =
    compositionLocalOf<@Composable (SafePage, @Composable () -> Unit) -> Unit> { { _, content -> content() } }

/** The Safety, Vault and More hubs were merged into Home, so their old names open Home. */
internal fun SafePage.privatePage() = when (this) {
    SafePage.Safety, SafePage.Vault, SafePage.More -> SafePage.Home
    else -> this
}

/**
 * Draws the shared parts of the private User area. Pages that have their own back button keep it, so only
 * Home, Messages and Settings get a bar here. Quick Exit sits at the bottom end of every page and is drawn last,
 * above the page and the open menu.
 *
 * @param session Shared session view model owning application state and actions.
 * @param exit Leaves the private area at once.
 * @param barsInPages Whether [body] places each page's bar itself through [LocalPrivatePageChrome].
 * @param body The current page.
 */
@Composable
internal fun PrivateFrame(
    session: SessionViewModel, exit: () -> Unit, barsInPages: Boolean = false, body: @Composable () -> Unit,
) {
    val page = session.page.privatePage()
    val demo = LocalWalkthroughDirective.current?.action?.startsWith("messages_demo_chat") == true
    fun openChat(shown: SafePage) = shown == SafePage.Messages && (demo || session.messages.activeConversation != null)
    val chat = openChat(page)
    // An open chat and the camera fill the screen and place their own Quick Exit.
    val hideChrome = chat || page == SafePage.Camera
    val density = LocalDensity.current
    val typing = WindowInsets.ime.getBottom(density) > 0
    // While a map destination is being typed, the results take the full width and Quick Exit steps aside.
    val mapTyping = page == SafePage.Location && MapSearchTyping.active
    var settingsUp by remember { mutableStateOf<(() -> Unit)?>(null) }
    var quickMenuOpen by remember { mutableStateOf(false) }
    LaunchedEffect(page, chat, session.coverReset) { quickMenuOpen = false }
    val register = remember { { value: (() -> Unit)? -> settingsUp = value } }
    // The label makes the button wider in some languages, so docked bars leave room for its real width.
    var exitWidth by remember { mutableIntStateOf(0) }
    val exitReserve = maxOf(QuickExitMinWidth, with(density) { exitWidth.toDp() }) + OliveSpace.lg + OliveSpace.sm
    val navigationBar = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
    val clearance = if (typing) OliveSpace.lg else navigationBar + OlivePrivateLayout.FloatingActionClearance + OliveSpace.md
    // Quick Exit moves up only while typing.
    val exitAtTop = typing && !mapTyping
    CompositionLocalProvider(
        LocalPrivateFrame provides true,
        LocalSettingsUp provides register,
        LocalPrivateBottomClearance provides clearance,
    ) {
        EmergencyActions(session) { report, busy, result, dismiss ->
            // The secondary features belong to Home only; other screens keep to their own actions.
            val hasMenu = page == SafePage.Home
            val menuOpen = quickMenuOpen && hasMenu
            val footer: @Composable (SafePage) -> Unit = { shown ->
                if (shown != SafePage.Location) PrivateStatus(session)
            }
            // During a page change the old page keeps its own bar and space until it is gone.
            val chrome: @Composable (SafePage, @Composable () -> Unit) -> Unit = { shown, content ->
                val fullScreen = shown == SafePage.Camera || openChat(shown)
                val topExit = typing && !(shown == SafePage.Location && MapSearchTyping.active)
                val ownBar = shown.drawsOwnTopBar()
                // A second tap on a bar that is already leaving must not go back twice.
                val whenOpen: (() -> Unit) -> Unit = { action -> if (session.page.privatePage() == shown) action() }
                CompositionLocalProvider(
                    LocalBottomEndReserve provides if (fullScreen || topExit) 0.dp else exitReserve,
                    LocalTopEndReserve provides if (topExit && !fullScreen) exitReserve else 0.dp,
                ) {
                    Column(
                        Modifier.fillMaxSize().then(if (fullScreen) Modifier else Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        )),
                    ) {
                        if (!fullScreen) {
                            when (shown) {
                                SafePage.Home -> HomeTopBar(session, busy, report)
                                SafePage.Messages -> PageTopBar(stringResource(R.string.messages), LocalTopEndReserve.current) {
                                    whenOpen { session.navigation.back() }
                                }
                                // The pull chain hangs beside the title.
                                SafePage.Settings -> PageTopBar(
                                    stringResource(R.string.settings),
                                    maxOf(PullChainWidth + OliveSpace.xs, LocalTopEndReserve.current),
                                ) { whenOpen { settingsUp?.invoke() ?: session.navigation.back() } }
                                else -> Unit
                            }
                            if (!ownBar) footer(shown)
                        }
                        // Pages draw to the bottom edge, so the floating buttons sit over the page instead of on a strip.
                        val barFooter: (@Composable () -> Unit)? = if (!fullScreen && ownBar) { { footer(shown) } } else null
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            CompositionLocalProvider(LocalPrivateBarFooter provides barFooter) { content() }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                val exitLabelled = density.fontScale < LARGE_TEXT_SCALE && maxWidth >= 320.dp && !exitAtTop
                Box(Modifier.fillMaxSize().then(if (menuOpen) Modifier.clearAndSetSemantics {} else Modifier)) {
                    if (barsInPages) CompositionLocalProvider(LocalPrivatePageChrome provides chrome) { body() }
                    else chrome(page, body)
                }
                if (!hideChrome) {
                    val topEnd = Modifier.align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    if (page == SafePage.Settings && !typing) AppearancePullChain(
                        topEnd.padding(end = OliveSpace.lg)
                            .then(if (menuOpen) Modifier.clearAndSetSemantics {} else Modifier),
                    )
                    if (hasMenu) OliveQuickMenuOverlay(
                        expanded = quickMenuOpen,
                        onExpanded = { quickMenuOpen = it },
                        toggleTag = "support_menu_toggle",
                        listTag = "support_action_list",
                        items = supportMenuItems(session, busy, report),
                    )
                    // Drawn last so it stays above the page and the open menu. Its tap closes the menu before it exits.
                    val sheetExit = LocalWalkthroughTargets.current?.bounds?.get(TourSheetExit)
                    if (!mapTyping && (sheetExit == null || sheetExit.isEmpty)) FloatingQuickExit(
                        onClick = { quickMenuOpen = false; exit() },
                        compact = !exitLabelled,
                        // Beside the keyboard it could be tapped instead of Enter, so it moves to the top while typing.
                        modifier = (if (exitAtTop) topEnd.padding(end = OliveSpace.lg, top = OliveSpace.xs)
                        else Modifier.align(Alignment.BottomEnd)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                            .padding(end = OliveSpace.lg, bottom = QuickExitBottomGap))
                            .onSizeChanged { exitWidth = it.width }
                            .accessibilityTraversal(AccessibilityTraversalOrder.PersistentActions),
                    )
                }
            }
            if (result != null && session.screen == SessionScreen.Safe) {
                EmergencyResultSheet(result, dismiss, session)
            }
        }
    }
}

@Composable
internal fun EmergencyResultSheet(result: EmergencyResult, dismiss: () -> Unit, session: SessionViewModel) {
    OliveSheet(
        onDismiss = dismiss,
        title = stringResource(if (result.saved) R.string.fb_pdf_saved else R.string.fb_pdf_failed),
        quickExit = LocalQuickExit.current,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
            Text(result.message)
            if (result.saved && session.page != SafePage.Documents) {
                OliveButton(
                    onClick = {
                        dismiss()
                        session.navigation.openSafePage(SafePage.Documents)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("emergency_open_documents"),
                ) { Text(stringResource(R.string.fb_open_documents)) }
            }
            OliveOutlinedButton(
                onClick = dismiss,
                modifier = Modifier.fillMaxWidth().testTag("emergency_result_ok"),
            ) { Text(stringResource(R.string.ok)) }
        }
    }
}

/** For a screen with a toolbar at its bottom edge: keeps that toolbar above Quick Exit, which moves up while typing. */
@Composable
internal fun Modifier.aboveQuickExit(): Modifier {
    if (!LocalPrivateFrame.current) return this
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    return windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
        .padding(bottom = if (typing) 0.dp else MenuButtonStrip)
}

/** Pages whose body draws its own OliveTopBar. The frame's status strip goes under that bar there. */
private fun SafePage.drawsOwnTopBar() =
    this != SafePage.Home && this != SafePage.Messages && this != SafePage.Settings &&
        this != SafePage.Location && this != SafePage.Camera

@Composable
private fun supportMenuItems(session: SessionViewModel, busy: Boolean, report: () -> Unit): List<OliveQuickMenuItem> {
    val context = LocalContext.current
    val uid = session.coverAccountId.orEmpty()
    val pages = remember(context, uid) { QuickMenuChoices(context, uid).read() }
    return quickMenuItems(pages, busy, MaterialTheme.colorScheme.error, report, session.navigation::openSafePage)
}

/** Home's bar: profile picture, title and Settings. Emergency has its own row, or joins the bar when there is room. */
@Composable
private fun HomeTopBar(session: SessionViewModel, emergencyBusy: Boolean, onEmergency: () -> Unit) {
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg),
    ) {
        val exitReserve = LocalTopEndReserve.current
        val roomForTitle = maxWidth - exitReserve
        val inline = !largeText && roomForTitle >= 600.dp
        Column(Modifier.fillMaxWidth()) {
            val separateTitle = exitReserve > 0.dp && roomForTitle < 320.dp
            val homeTitle: @Composable (Modifier) -> Unit = { titleModifier ->
                Text(
                    stringResource(R.string.home),
                    titleModifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            if (separateTitle) {
                Box(
                    Modifier.fillMaxWidth().padding(end = exitReserve).heightIn(min = OliveHeaderHeight),
                    contentAlignment = Alignment.CenterStart,
                ) { homeTitle(Modifier) }
            }
            Row(
                Modifier.fillMaxWidth().padding(end = if (separateTitle) 0.dp else exitReserve)
                    .heightIn(min = OliveHeaderHeight).walkthroughTarget("home_header"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                ProfileButton(session)
                if (separateTitle) Spacer(Modifier.weight(1f)) else homeTitle(Modifier.weight(1f))
                if (inline) EmergencyTopButton(emergencyBusy, onEmergency)
                // Shows only while a newer version is waiting, right beside Settings.
                SafeAppUpdateReminder()
                // The camera saves to an online account, so it rests while there is none.
                OliveFilledTonalIconButton(
                    onClick = { session.navigation.openSafePage(SafePage.Camera) },
                    enabled = !session.localMode,
                    modifier = Modifier.size(OliveSpace.control).testTag("safe_camera"),
                    shape = CircleShape,
                ) { Icon(Icons.Outlined.PhotoCamera, stringResource(R.string.camera_title), Modifier.size(OliveSpace.xl)) }
                OliveFilledTonalIconButton(
                    onClick = { session.navigation.openSafePage(SafePage.Settings) },
                    modifier = Modifier.size(OliveSpace.control).testTag("home_settings_row"),
                    shape = CircleShape,
                ) { Icon(Icons.Outlined.Settings, stringResource(R.string.settings), Modifier.size(OliveSpace.xl)) }
            }
            if (!inline) EmergencyTopButton(
                emergencyBusy, onEmergency, Modifier.fillMaxWidth().padding(bottom = OliveSpace.sm),
            )
        }
    }
}

/** The chosen photo, or the initials avatar when there is none. Opens My profile. */
@Composable
private fun ProfileButton(session: SessionViewModel) {
    val profile = session.profile
    val label = stringResource(R.string.my_profile)
    val photo = rememberProfilePhoto(session.coverAccountId)
    val source = rememberOliveInteraction()
    Box(
        Modifier.size(OliveSpace.control).olivePress(source, depth = .08f).clip(CircleShape)
            .clickable(source, LocalIndication.current, role = Role.Button) { session.navigation.openSafePage(SafePage.Profile) }
            .testTag("safe_profile")
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        // The button already says "My profile", so the picture itself stays silent.
        Box(Modifier.clearAndSetSemantics {}) {
            ProfilePhotoAvatar(
                photo.image,
                profile?.fullName.orEmpty().ifBlank { profile?.username.orEmpty() },
                size = OliveSpace.chapter,
            )
        }
    }
}

/** Title and the single back button for pages that do not draw their own. */
@Composable
private fun PageTopBar(title: String, endReserve: Dp, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .padding(start = OliveSpace.sm, end = OliveSpace.lg + endReserve)
            .heightIn(min = OliveHeaderHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        OliveIconButton(onClick = onBack, modifier = Modifier.testTag("safe_home")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
        }
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun EmergencyTopButton(busy: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val emergency = stringResource(if (busy) R.string.emergency_report_creating else R.string.support_emergency)
    val source = rememberOliveInteraction()
    val pressed by source.collectIsPressedAsState()
    Surface(
        onClick = onClick,
        interactionSource = source,
        enabled = !busy,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = OlivePill,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error.copy(alpha = .55f)),
        modifier = modifier.olivePress(source, !busy, depth = .025f)
            .oliveLayer(OliveLevel.Group, OlivePill, pressed || busy, rim = false)
            .heightIn(min = OliveSpace.control)
            .walkthroughTarget("support_emergency")
            .testTag("support_emergency"),
    ) {
        Row(
            Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
        ) {
            Icon(Icons.Outlined.WarningAmber, null, Modifier.size(OliveSpace.xl))
            Text(emergency, style = MaterialTheme.typography.labelLarge)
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
            modifier = Modifier.fillMaxWidth().oliveLayer(OliveLevel.Group, shape).heightIn(min = OliveSpace.control),
        ) {
            Row(
                Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                val ink = MaterialTheme.colorScheme.onSurfaceVariant
                Icon(
                    if (sync) Icons.Outlined.CloudUpload else Icons.Outlined.CloudOff,
                    null,
                    Modifier.size(OliveSpace.lg),
                    tint = ink,
                )
                Text(
                    stringResource(if (sync) R.string.nav_sync else R.string.nav_test),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = ink,
                )
                Icon(Icons.Outlined.ExpandMore, null, Modifier.size(OliveSpace.lg), tint = ink)
            }
        }
    }
    if (details) OliveSheet(onDismiss = { details = false }, quickExit = LocalQuickExit.current) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
            if (sync) OliveNotice(
                stringResource(R.string.profile_changes_are_saved_on_this_device_and_awaiting_cloud_sync),
                actions = {
                    OliveTextButton(onClick = session::sync, enabled = !session.busy) {
                        Text(stringResource(R.string.sync_changes))
                    }
                },
            )
            if (session.localMode) Text(stringResource(R.string.nav_test_help), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
