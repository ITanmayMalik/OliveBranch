// All safe app roles, routes each account role to its allowed screen.
package com.olive.app.ui.users.shared.navigation

import androidx.compose.ui.layout.onSizeChanged

import androidx.compose.ui.platform.LocalConfiguration

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.*
import android.view.View
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountIdentity
import com.olive.app.R
import com.olive.app.ui.covers.text
import com.olive.app.ui.covers.fitness.FitnessCover
import com.olive.app.ui.covers.news.NewsCover
import com.olive.app.ui.covers.games.GamesCover
import com.olive.app.ui.covers.park.ParkCover
import com.olive.app.ui.covers.zen.ZenCover
import com.olive.app.ui.users.admin.AdminPortal
import com.olive.app.ui.users.safecontact.SafeContactArea
import com.olive.app.ui.users.shared.auth.*
import com.olive.app.ui.users.shared.onboarding.ProfileSetup
import com.olive.app.ui.users.shared.organization.OrganizationProfileSetup
import com.olive.app.ui.users.shared.walkthrough.LocalWalkthroughSettingsTab
import com.olive.app.ui.users.shared.walkthrough.LocalWalkthroughTour
import com.olive.app.ui.users.shared.walkthrough.WalkthroughCoachmarkOverlay
import com.olive.app.ui.users.shared.walkthrough.WalkthroughVisits
import com.olive.app.ui.users.shared.walkthrough.firstWalkthroughStepForTopic
import com.olive.app.ui.users.shared.walkthrough.walkthroughTourStepsForRole
import com.olive.app.ui.users.staff.StaffPortal
import com.olive.app.ui.users.user.account.TriggerSetup
import com.olive.app.ui.users.user.dashboard.SafeArea
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.ui.users.shared.messaging.ActiveCallDialog
import com.olive.app.ui.users.shared.messaging.CallOutcomeDialog
import com.olive.app.ui.users.shared.messaging.CallScreenVisibility
import com.olive.app.ui.users.shared.messaging.DraggableCallBubble
import com.olive.app.ui.users.shared.messaging.IncomingCallDialog
import com.olive.app.ui.users.shared.messaging.callParticipantName
import com.olive.app.ui.users.shared.messaging.rememberCallPermissions
import com.olive.app.ui.users.shared.messaging.StaffClockedOutPopup
import java.security.MessageDigest
import java.util.Base64
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.data.account.UserProfile
import com.olive.app.security.SafeEntryMethod
import com.olive.app.security.allowsAppPin
import com.olive.app.ui.session.SessionRuntime


/**
 * Keep the chosen cover loaded under the safe flow so Quick exit can reveal it fast.
 *
 * @return True when the app should compose cover.
 */
internal fun shouldComposeCover(usesCover: Boolean) = usesCover

/** Screens where an account is created or signed in to. Quick Exit sits at their top, away from Next. */
private val accountSetupScreens = setOf(
    SessionScreen.Welcome, SessionScreen.NewCredentials, SessionScreen.ReturningCredentials, SessionScreen.ProfileSetup,
    SessionScreen.TriggerSetup, SessionScreen.OrganizationProfileSetup, SessionScreen.DevicePin,
)

internal val LocalQuickExit = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * Chooses the account, cover, onboarding, or Safe App root screen.
 *
 * @param session Shared session view model owning application state and actions.
 * @param closeApp Action or callback executed for close app.
 */
@Composable
internal fun OliveRoot(
    session: SessionViewModel,
    locationPermissionVersion: Int = 0,
    closeApp: () -> Unit = {},
) {
    val uiText = rememberResourceText()
    val navigation by session.navigationState.collectAsState()
    val realCallState by session.calls.state.collectAsState()
    // A call can be answered and ended over the app lock, but it shows nobody's name there.
    val locked = navigation.screen == SessionScreen.Locked
    val callState = if (locked) callWithoutNames(realCallState) else realCallState
    val callAccountId = session.coverAccountId.orEmpty()
    var callMinimized by remember(callAccountId) { mutableStateOf(false) }
    val incomingCall = session.calls.invitations.firstOrNull()?.let {
        if (locked) it.copy(name = "")
        else resolveIncomingCaller(it, session.messages.conversations, callAccountId)
    }
    val callOverlayVisible = shouldShowCallOverlay(navigation.screen, session.accountRole) &&
        (incomingCall != null || shouldShowActiveCall(callState))
    val context = LocalContext.current
    val callPermissions = rememberCallPermissions(session)
    LaunchedEffect(callAccountId, session.accountRole) {
        // A blank id stops the polling after sign-out.
        session.calls.observeInvitations(callAccountId, session.accountRole)
    }
    val fullActiveCallVisible = shouldShowCallOverlay(navigation.screen, session.accountRole) &&
        shouldShowActiveCall(callState) && !callMinimized
    LaunchedEffect(fullActiveCallVisible) {
        if (fullActiveCallVisible) session.pauseIdleTimerForCall()
        else session.resumeIdleTimerAfterCall()
    }
    LaunchedEffect(callState) {
        if (!shouldShowActiveCall(callState)) callMinimized = false
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val isCover = navigation.screen == SessionScreen.Cover
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(navigation.screen, imeVisible) {
        if (!isCover && navigation.screen != SessionScreen.Pin && !locked && imeWasVisible && !imeVisible) focus.clearFocus()
        imeWasVisible = !isCover && imeVisible
    }
    val view = LocalView.current
    val accessibilityRoot = (view.parent as? ComposeView) ?: view
    val privacyHidden = navigation.privacyBlackout
    val privateArea = navigation.screen == SessionScreen.Safe || navigation.screen == SessionScreen.Portal
    val recovery = session.encryptedAccessRecoveryState
    val recoveryDocumentSignature = session.documents.state.files.joinToString("|") {
        "${it.id}:${it.createdAt}:${it.ciphertextSha256}:${it.deviceWrappedKeys.size}"
    }
    val recoveryConversationSignature = session.messages.conversations.joinToString("|") {
        "${it.id}:${it.updatedAt}"
    }
    LaunchedEffect(privateArea, privacyHidden, callAccountId, session.coverUsername, session.accountRole) {
        if (privateArea && !privacyHidden && session.accountRole == AccountRole.USER &&
            callAccountId.isNotBlank() && session.coverUsername.isNotBlank()
        ) {
            session.documents.load(callAccountId, session.coverUsername, session.localMode)
        }
    }
    LaunchedEffect(
        privateArea,
        privacyHidden,
        callAccountId,
        recoveryDocumentSignature,
        recoveryConversationSignature,
    ) {
        if (privateArea && !privacyHidden && callAccountId.isNotBlank()) {
            session.evaluateEncryptedAccess()
        }
    }
    if (privateArea && !privacyHidden && (recovery.promptVisible || recovery.restoring)) {
        AlertDialog(
            onDismissRequest = { if (!recovery.restoring) session.dismissEncryptedAccess() },
            title = { Text(stringResource(R.string.restore_encrypted_access_title)) },
            text = {
                if (recovery.restoring) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(stringResource(R.string.restoring_encrypted_access))
                    }
                } else {
                    Text(stringResource(R.string.restore_encrypted_access_body))
                }
            },
            confirmButton = {
                if (!recovery.restoring) {
                    TextButton(onClick = {
                        session.noteInteraction()
                        session.restoreEncryptedAccess()
                    }) { Text(stringResource(R.string.restore_access)) }
                }
            },
            dismissButton = {
                if (!recovery.restoring) {
                    TextButton(onClick = session::dismissEncryptedAccess) {
                        Text(stringResource(R.string.later))
                    }
                } else if (session.accountRole == AccountRole.USER) {
                    // This dialog cannot be closed while it works, so it needs its own way out.
                    com.olive.app.ui.shared.OliveSheetQuickExit(session::quickExit)
                }
            },
        )
    }
    if (privateArea && !privacyHidden && recovery.notice != null) {
        AlertDialog(
            onDismissRequest = session::clearEncryptedAccessNotice,
            title = { Text(stringResource(R.string.encrypted_access_result_title)) },
            text = {
                Text(
                    recovery.noticeMessage ?: stringResource(
                        when (checkNotNull(recovery.notice)) {
                            EncryptedAccessRecoveryNotice.SUCCESS -> R.string.encrypted_access_restored
                            EncryptedAccessRecoveryNotice.PARTIAL -> R.string.encrypted_access_partially_restored
                            EncryptedAccessRecoveryNotice.FAILED -> R.string.encrypted_access_restore_failed
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = session::clearEncryptedAccessNotice) {
                    Text(stringResource(R.string.ok))
                }
            },
        )
    }
    val systemLaunchers = rememberSafeSystemLaunchers(session)
    val update = rememberSafeAppUpdate(
        enabled = privateArea && !privacyHidden && !session.localMode,
        launch = systemLaunchers.open,
    )
    SideEffect {
        accessibilityRoot.importantForAccessibility =
            if (privacyHidden) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }
    val exit: () -> Unit = {
        callPermissions.cancel()
        keyboard?.hide()
        focus.clearFocus(force = true)
        if (session.screen in setOf(SessionScreen.Loading, SessionScreen.StorageError)) {
            closeApp()
        } else {
            session.quickExit()
            if (!session.usesCover) closeApp()
        }
    }
    val coverTitle = session.coverType.localizedTitle(uiText)
    var completedUnlockAnimation by remember { mutableIntStateOf(navigation.unlockAnimationVersion) }
    val showPinAnimation = shouldShowPinSafeAnimation(
        navigation.screen,
        navigation.unlockAnimationVersion,
        completedUnlockAnimation,
    )
    LaunchedEffect(navigation.screen, navigation.unlockAnimationVersion) {
        if (navigation.screen != SessionScreen.Safe) {
            completedUnlockAnimation = navigation.unlockAnimationVersion
        }
    }
    val inActiveChat = navigation.page == SafePage.Messages && session.messages.activeConversation != null
    val safeUser = navigation.screen == SessionScreen.Safe && session.accountRole == AccountRole.USER
    val chatHasQuickExit = navigation.screen == SessionScreen.Safe && inActiveChat
    val userQuickExit = session.accountRole == AccountRole.USER
    // The camera draws Quick Exit inside its own controls.
    val cameraOwnsQuickExit = safeUser && !showPinAnimation && navigation.page == SafePage.Camera && session.profile != null
    val showQuickExit = userQuickExit && !isCover && !chatHasQuickExit && !cameraOwnsQuickExit &&
        (!safeUser || showPinAnimation || session.profile == null)
    // Quick Exit floats over setup and PIN pages with no strip of its own. On account setup it sits at the top end,
    // beside the heading, far from Next. Anywhere it moves there while typing, away from Enter.
    val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val exitAtTop = typing || navigation.screen in accountSetupScreens
    val exitCompact = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE ||
        (exitAtTop && LocalConfiguration.current.screenWidthDp < 360)
    var exitWidth by remember { mutableIntStateOf(0) }
    val exitReserve = with(LocalDensity.current) { exitWidth.toDp() } + OliveSpace.sm
    val floatsOnSetup = showQuickExit && !safeUser
    val activeTourStep = remember(session.accountRole, navigation.walkthroughTourStepId) {
        walkthroughTourStepsForRole(session.accountRole).firstOrNull { it.id == navigation.walkthroughTourStepId }
    }
    val startTour: (String) -> Unit = { targetId ->
        val steps = walkthroughTourStepsForRole(session.accountRole)
        val step = steps.firstOrNull { it.id == targetId }
            ?: firstWalkthroughStepForTopic(session.accountRole, targetId)
        if (step != null) session.runtime.navigation.startWalkthroughTour(step.id, step.tourPage)
    }
    // Tells the ticket owner that their staff member finished, but never over the cover, PIN, call or tour.
    if (privateArea && !privacyHidden && !showPinAnimation && !callOverlayVisible && activeTourStep == null) {
        StaffClockedOutPopup(session)
    }
    LaunchedEffect(callAccountId, navigation.screen, showPinAnimation) {
        if (navigation.screen == SessionScreen.Safe && !showPinAnimation && callAccountId.isNotBlank()) {
            val visits = WalkthroughVisits(context, callAccountId)
            if (!visits.hasSeenInitialTour()) {
                visits.markInitialTourSeen()
                walkthroughTourStepsForRole(session.accountRole).firstOrNull()?.let { firstStep ->
                    session.runtime.navigation.startWalkthroughTour(firstStep.id, firstStep.tourPage)
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().then(if (isCover) Modifier else Modifier.imePadding())) {
        // User accounts keep their cover loaded underneath. The other roles never create a cover screen.
        Box(
            if (isCover && !navigation.privacyBlackout) Modifier.fillMaxSize().testTag("cover_root")
                .semantics { paneTitle = coverTitle } else Modifier.fillMaxSize()
                .clearAndSetSemantics { }) {
            Box(Modifier.fillMaxSize()) {
                if (shouldComposeCover(session.usesCover)) {
                    // Keep the user's selected cover alive underneath private screens.
                    key(session.coverAccountId ?: "guest") {
                        // Covers keep their own look so nothing hints at the private design.
                        OliveCoverDesign {
                            when (session.coverType) {
                                CoverType.NEWS -> NewsCover(
                                    session,
                                    locationPermissionVersion,
                                    isCover && !navigation.privacyBlackout
                                )

                                CoverType.FITNESS -> FitnessCover(session, isCover)

                                CoverType.ZEN -> ZenCover(session, isCover && !navigation.privacyBlackout)

                                CoverType.PUZZLE -> ParkCover(session, isCover && !navigation.privacyBlackout)
                                CoverType.GAMES -> GamesCover(session, isCover && !navigation.privacyBlackout)
                            }
                        }
                    }
                }
            }
            // Return TalkBack focus to the cover after a privacy exit finishes.
            if (isCover && !navigation.privacyBlackout && navigation.accessibilityExitVersion > 0) {
                key(navigation.accessibilityExitVersion) {
                    AccessibleMessage(
                        uiText(R.string.a11y_returned_to_cover, coverTitle),
                        Modifier.align(Alignment.CenterStart).size(1.dp), showText = false
                    )
                }
            }
        }
        if (!isCover) {
            val backProgress = rememberOliveBack(
                preview = privateArea && !privacyHidden && !showPinAnimation &&
                    navigation.page != SafePage.Camera,
            ) {
                keyboard?.hide()
                focus.clearFocus(force = true)
                session.navigation.back()
            }
            val screenBackground = MaterialTheme.colorScheme.background
            // Keeps unsent text while the app lock replaces the page. Another account starts with nothing.
            val privatePages = key(callAccountId) { rememberSaveableStateHolder() }
            Surface(Modifier.fillMaxSize(), color = screenBackground) {
                OliveUndoOverlay(
                    scopeKey = Triple(callAccountId, navigation.screen, navigation.page),
                    enabled = privateArea && !privacyHidden && !showPinAnimation,
                    // An open chat keeps Quick Exit in its header, so an undo message only has to clear the composer.
                    bottomClearance = when {
                        chatHasQuickExit && userQuickExit -> 72.dp
                        showQuickExit || safeUser -> OlivePrivateLayout.FloatingActionClearance
                        else -> 12.dp
                    },
                ) {
                    val walkthroughTargets = remember { WalkthroughTargetRegistry() }
                    CompositionLocalProvider(LocalWalkthroughTargets provides walkthroughTargets) {
                        Box(Modifier.fillMaxSize().accessibilityTraversalGroup()) {
                        Scaffold(
                            containerColor = screenBackground,
                            contentColor = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.testTag("session_screen_content")
                                .accessibilityTraversal(AccessibilityTraversalOrder.ScreenContent)
                                .oliveBackPreview(backProgress)
                                .then(if (showPinAnimation) Modifier.clearAndSetSemantics {} else Modifier),
                            contentWindowInsets = if (
                                navigation.screen == SessionScreen.Safe ||
                                navigation.screen == SessionScreen.Portal
                            ) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
                        ) { padding ->
                            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                                AnimatedContent(
                                    targetState = navigation.screen, label = "session screen",
                                    transitionSpec = {
                                        if (initialState == SessionScreen.Locked || targetState == SessionScreen.Locked)
                                            EnterTransition.None.togetherWith(ExitTransition.None)
                                        // Security boundaries replace old controls immediately, without an outgoing PIN/private screen.
                                        else if (initialState in setOf(
                                                SessionScreen.Pin,
                                                SessionScreen.Safe, SessionScreen.Portal
                                            ) || targetState in setOf(
                                                SessionScreen.Pin,
                                                SessionScreen.Safe, SessionScreen.Portal
                                            )
                                        )
                                            EnterTransition.None.togetherWith(ExitTransition.None)
                                        else (fadeIn(tween(240)) + scaleIn(
                                            tween(340, easing = OliveArrive),
                                            initialScale = .965f
                                        ))
                                            .togetherWith(fadeOut(tween(140)))
                                    }) { targetScreen ->
                                    val pane = when (targetScreen) {
                                        SessionScreen.Pin -> uiText(if (session.account.usesDeviceLock || !session.account.canUseAppPin) R.string.entry_device_lock else R.string.enter_pin)
                                        SessionScreen.Safe -> when (navigation.page) {
                                            SafePage.Home, SafePage.Safety, SafePage.Vault, SafePage.More ->
                                                uiText(R.string.home)
                                            SafePage.Notes -> uiText(
                                                R.string.ui_notes
                                            )

                                            SafePage.Messages -> uiText(R.string.messages)
                                            SafePage.Profile -> uiText(R.string.ui_profile)
                                            SafePage.Contacts -> uiText(
                                                R.string.ui_contacts
                                            )

                                            SafePage.Settings -> uiText(R.string.settings)
                                            SafePage.Activity -> uiText(
                                                R.string.ui_activity
                                            )

                                            SafePage.Hotlines -> uiText(R.string.support_hotlines)
                                            SafePage.SafetyPlan -> uiText(
                                                R.string.support_safety_plan
                                            )
                                            SafePage.StaffHelp -> uiText(R.string.support_staff_help)

                                            SafePage.Documents -> uiText(R.string.support_documents)
                                            SafePage.Camera -> uiText(R.string.camera_title)
                                            SafePage.Location -> uiText(
                                                R.string.location_map
                                            )
                                            SafePage.Walkthrough -> uiText(R.string.support_walkthrough)
                                            SafePage.FakeCall -> uiText(R.string.fb_fakecall_title)
                                            SafePage.CheckIn -> uiText(R.string.fb_checkin_title)
                                        }

                                        SessionScreen.Loading -> uiText(R.string.ui_loading)
                                        SessionScreen.Welcome -> uiText(R.string.welcome)
                                        SessionScreen.NewCredentials -> uiText(R.string.create_account)
                                        SessionScreen.ReturningCredentials -> uiText(R.string.sign_in)
                                        SessionScreen.ProfileSetup, SessionScreen.OrganizationProfileSetup -> uiText(
                                            R.string.your_profile
                                        )

                                        SessionScreen.TriggerSetup -> uiText(R.string.ui_set_your_private_entry)
                                        SessionScreen.DevicePin -> uiText(R.string.secure_this_device)
                                        SessionScreen.Portal -> uiText(R.string.ui_organization_portal)
                                        SessionScreen.StorageError -> uiText(R.string.unable_to_open_local_storage)
                                        SessionScreen.Cover -> session.coverType.localizedTitle(uiText)
                                        SessionScreen.Locked -> uiText(session.appLock.stage.title)
                                    }
                                    CompositionLocalProvider(
                                        LocalAccessibilityMessagesVisible provides (targetScreen == navigation.screen),
                                        LocalQuickExit provides if (userQuickExit) exit else null,
                                        LocalWalkthroughTour provides startTour,
                                        LocalWalkthroughSettingsTab provides activeTourStep?.settingsTabTag,
                                        LocalWalkthroughDirective provides activeTourStep?.let {
                                            WalkthroughDirective(it.id, it.targetId, it.action, it.settingsTabTag)
                                        },
                                        LocalSafeSystemLauncher provides systemLaunchers.open,
                                        LocalSafePermissionActions provides systemLaunchers.permissions,
                                        LocalSafeUpdateReminder provides update,
                                        LocalTopEndReserve provides if (floatsOnSetup && exitAtTop) exitReserve else 0.dp,
                                        LocalSetupBottomClearance provides if (floatsOnSetup && !exitAtTop) 96.dp else 40.dp,
                                    ) {
                                        // Entry setup owns its pane title because choosing New PIN changes its local screen.
                                        Box((if (targetScreen == SessionScreen.DevicePin) Modifier else Modifier.semantics {
                                            paneTitle = pane
                                        }).then(if (targetScreen != navigation.screen) Modifier.clearAndSetSemantics {} else Modifier)) {
                                            // Opens the cover, account entry, onboarding, or Safe App for the current session.
                                            when (targetScreen) {
                                                SessionScreen.Loading -> Box(
                                                    Modifier.fillMaxSize(),
                                                    contentAlignment = Alignment.Center
                                                ) { LoadingSkeleton(SkeletonLayout.Action, Modifier.widthIn(max = 180.dp).fillMaxWidth()) }

                                                SessionScreen.Welcome -> Welcome(session)
                                                SessionScreen.NewCredentials -> Credentials(
                                                    session,
                                                    true
                                                )

                                                SessionScreen.ReturningCredentials -> Credentials(
                                                    session,
                                                    false
                                                )

                                                SessionScreen.ProfileSetup -> ProfileSetup(session)
                                                SessionScreen.TriggerSetup -> TriggerSetup(session)
                                                SessionScreen.OrganizationProfileSetup -> OrganizationProfileSetup(
                                                    session
                                                )

                                                SessionScreen.DevicePin -> DevicePin(session)
                                                SessionScreen.Pin -> PinPrompt(session)
                                                SessionScreen.Safe -> if (session.accountRole == AccountRole.SAFE_CONTACT) {
                                                    privatePages.SaveableStateProvider("safe") {
                                                        key(session.coverReset) { SafeContactArea(session, exit) }
                                                    }
                                                } else SafeArea(session, exit)

                                                SessionScreen.Portal -> privatePages.SaveableStateProvider("portal") {
                                                    key(session.coverReset) {
                                                        when (session.accountRole) {
                                                            AccountRole.ADMIN -> AdminPortal(session)
                                                            AccountRole.STAFF -> StaffPortal(session)
                                                            else -> Unit
                                                        }
                                                    }
                                                }
                                                SessionScreen.Locked -> AppLockScreen(session)
                                                SessionScreen.StorageError -> FormColumn {
                                                    Heading(
                                                        uiText(R.string.unable_to_open_local_storage),
                                                        uiText(R.string.access_remains_locked_your_existing_data_has_not_been_replaced)
                                                    )
                                                    Button(
                                                        onClick = session.account::load,
                                                        enabled = !session.busy
                                                    ) { Text(stringResource(R.string.retry)) }
                                                }

                                                SessionScreen.Cover -> Unit
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (showPinAnimation) key(navigation.unlockAnimationVersion) {
                            PinSafeOliveTransition(
                                backgroundColor = screenBackground,
                                modifier = Modifier.fillMaxSize().testTag("pin_safe_animation")
                                    .pointerInput(Unit) {
                                        awaitPointerEventScope {
                                            while (true) awaitPointerEvent().changes.forEach { it.consume() }
                                        }
                                    },
                                onAnimationEnd = { completedUnlockAnimation = navigation.unlockAnimationVersion },
                            )
                        }
                        if (showQuickExit) Box(Modifier.fillMaxSize()) {
                            FloatingQuickExit(
                                exit,
                                // At the top it lines up with the heading; at the bottom with PrivateFrame's button.
                                Modifier.align(if (exitAtTop) Alignment.TopEnd else Alignment.BottomEnd)
                                    .windowInsetsPadding(WindowInsets.safeDrawing)
                                    .padding(horizontal = OliveSpace.lg, vertical = if (exitAtTop) OliveSpace.lg else 12.dp)
                                    .onSizeChanged { exitWidth = it.width },
                                compact = exitCompact,
                            )
                        }
                        if (navigation.screen == SessionScreen.Safe && session.profile != null &&
                            activeTourStep != null && !privacyHidden && !showPinAnimation &&
                            !callOverlayVisible && navigation.idleCountdownSeconds == null &&
                            (!activeTourStep.openSupportMenu)
                        ) {
                            WalkthroughCoachmarkOverlay(
                                role = session.accountRole,
                                activeStepId = activeTourStep.id,
                                showBottomControls = showQuickExit || safeUser,
                                onAdvance = { nextId ->
                                    if (nextId == null) session.runtime.navigation.completeWalkthroughTour()
                                    else startTour(nextId)
                                },
                                onOpenContents = {
                                    session.runtime.navigation.dismissWalkthroughTour()
                                    session.navigation.openSafePage(SafePage.Walkthrough)
                                },
                                onSkip = {
                                    session.runtime.navigation.completeWalkthroughTour()
                                },
                                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                            )
                        }
                    }
                    }
                }
            }
            navigation.idleCountdownSeconds?.let { seconds ->
                if (navigation.screen == SessionScreen.Safe && session.accountRole == AccountRole.USER) {
                    IdleLockWarningDialog(
                        seconds = seconds,
                        usesCover = session.usesCover,
                        currentTimeoutSeconds = session.idleTimeoutSeconds(),
                        onStayHere = session::noteInteraction,
                        onExtendTimeout = session::setIdleTimeoutSeconds,
                        onQuickExit = exit,
                    )
                }
            }
        }
        val coverNotice = session.emergencies.coverNotice?.takeIf { it.first == session.coverAccountId }?.second
        if (isCover && !navigation.privacyBlackout && coverNotice != null) {
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp)
                    .widthIn(min = 160.dp, max = 280.dp).testTag("cover_send_notice"),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 4.dp,
            ) {
                Text(stringResource(coverNotice.text),
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                        .semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (navigation.privacyBlackout) Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .testTag("privacy_blackout"))
        if (shouldShowCallOverlay(navigation.screen, session.accountRole)) {
            incomingCall?.takeIf { callState == VoipSessionState.Idle && !navigation.privacyBlackout }?.let { invitation ->
                val answer: (Boolean) -> Unit = { video ->
                    session.calls.hide(invitation)
                    callPermissions.request(video) { cameraAllowed ->
                        session.calls.accept(invitation, callAccountId, session.accountRole, video = cameraAllowed)
                        if (video && !cameraAllowed) session.calls.reportCameraDenied()
                    }
                }
                IncomingCallDialog(
                    invitation = invitation,
                    onAccept = { answer(invitation.media == VoipMedia.VIDEO) },
                    onAcceptAudioOnly = { answer(false) },
                    onDecline = {
                        session.calls.decline(invitation, callAccountId, session.accountRole)
                    },
                    onQuickExit = if (userQuickExit) ({
                        session.calls.decline(invitation, callAccountId, session.accountRole)
                        exit()
                    }) else null,
                )
            }
            // A blackout hides the call window too, not only the page under it.
            val showFullCall = shouldShowActiveCall(callState) && !callMinimized && !navigation.privacyBlackout
            CallScreenVisibility(showFullCall, session.calls::setCallScreenVisible)
            if (showFullCall) ActiveCallDialog(
                state = callState,
                currentUid = callAccountId,
                onMute = session.calls::setMuted,
                onSpeaker = session.calls::setSpeakerEnabled,
                onFinish = { session.calls.finish(callAccountId) },
                onMinimize = { callMinimized = true },
                onQuickExit = if (userQuickExit) exit else null,
                onCamera = { enabled ->
                    if (enabled) callPermissions.request(video = true) { cameraAllowed ->
                        if (cameraAllowed) session.calls.setCameraEnabled(true)
                        else session.calls.reportCameraDenied()
                    } else session.calls.setCameraEnabled(false)
                },
                onFlipCamera = session.calls::flipCamera,
                cameraBusy = session.calls.cameraBusy,
                cameraNotice = session.calls.cameraNotice,
                onCameraNoticeShown = session.calls::clearCameraNotice,
                participantName = { uid ->
                    if (locked) null else callParticipantName(uid, callState, session.messages.conversations)
                },
                latestCall = (callState as? VoipSessionState.Active)?.call?.callId
                    ?.let { id -> session.calls.callHistory.firstOrNull { it.callId == id } },
            )
            if (shouldShowActiveCall(callState) && callMinimized) DraggableCallBubble(
                state = callState,
                onOpen = { callMinimized = false },
            )
            if (!locked) CallOutcomeDialog(
                state = callState,
                calls = session.calls.callHistory,
                currentUid = callAccountId,
                minimized = callMinimized,
                onQuickExit = if (userQuickExit) exit else null,
            )
        }
    }
}

/**
 * Returns whether the PIN-to-Safe unlock reveal animation still needs to play for the current screen state.
 *
 * @param screen The current app screen.
 * @param unlockAnimationVersion The sequence number of the latest successful unlock animation.
 * @param completedUnlockAnimation The most recent unlock animation sequence already completed.
 * @return True when the unlock animation for the current PIN challenge still needs to play.
 */
internal fun shouldShowPinSafeAnimation(
    screen: SessionScreen,
    unlockAnimationVersion: Int,
    completedUnlockAnimation: Int,
): Boolean = screen == SessionScreen.Safe && unlockAnimationVersion > completedUnlockAnimation

internal enum class SessionScreen { Loading, Welcome, NewCredentials, ReturningCredentials, ProfileSetup, TriggerSetup, OrganizationProfileSetup, DevicePin, Cover, Pin, Safe, Portal, StorageError, Locked }
internal enum class SafePage { Home, Safety, Vault, More, Notes, Messages, Profile, Contacts, Settings, Activity, Hotlines, SafetyPlan, StaffHelp, Documents, Camera, Location, Walkthrough, FakeCall, CheckIn }
internal enum class ActivityCategory { Settings, Triggers, PinAttempts, Privacy }
internal enum class CredentialFieldError { InvalidUsername, InvalidPassword, UsernameTaken, IncorrectPassword }

/**
 * Creates the messaging identity used after account sign in.
 *
 * @param identity Authenticated account identity containing UID and username.
 * @param publicKey Raw public key byte array.
 */
internal fun messagingIdentityMarker(identity: AccountIdentity, publicKey: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(publicKey)
    val keyId = Base64.getUrlEncoder().withoutPadding().encodeToString(digest).take(16)
    return "secure-v2:${identity.uid}:${identity.username.lowercase()}:$keyId"
}

/**
 * Registers an encryption identity before opening secure messaging.
 *
 * @param identity Authenticated account identity containing UID and username.
 * @param publicKey Raw public key byte array.
 * @return True when the app should register messaging identity.
 */
internal fun shouldRegisterMessagingIdentity(
    savedMarker: String?,
    identity: AccountIdentity,
    publicKey: ByteArray
) =
    savedMarker != messagingIdentityMarker(identity, publicKey)

// Keeps account-entry state and sign in actions in one place.

internal class SessionAccountEntry(private val runtime: SessionRuntime) {
    val role get() = runtime.state.accountRole
    val busy get() = runtime.state.busy
    val message get() = runtime.state.message
    val credentialFieldError get() = runtime.state.credentialFieldError
    val inputErrorVersion get() = runtime.state.inputErrorVersion
    val creatingAccount get() = runtime.state.creatingAccount
    val setupUsername get() = runtime.setupUsername
    val setupProfile get() = runtime.setupProfile
    val configured get() = runtime.configured
    val preferredEntryMethod get() = runtime.enrollment?.entryMethod ?: SafeEntryMethod.APP_PIN
    val hasAppPin get() = runtime.enrollment?.hasAppPin == true
    val appPinLength get() = runtime.enrollment?.pinLength
    val phoneHasLock get() = runtime.deviceSecure
    val usesDeviceLock get() = preferredEntryMethod == SafeEntryMethod.DEVICE_LOCK && phoneHasLock
    val canUseAppPin get() = runtime.enrollment?.allowsAppPin() == true

    /**
     * Restores the account and private entry state saved on this device.
     */
    fun load() = runtime.accountSession.load()
    /**
     * Selects whether the person is a user, trusted contact, staff member, or admin.
     *
     * @param role Account role determining workspace permissions.
     */
    fun selectRole(role: AccountRole) = runtime.accountSession.selectRole(role)
    /**
     * Opens the new-account path on the account entry screen.
     */
    fun chooseNew() = runtime.accountSession.chooseNew()
    /**
     * Opens the returning-account sign in path.
     */
    fun chooseReturning() = runtime.accountSession.chooseReturning()
    /**
     * Starts profile setup after a new account signs in successfully.
     */
    fun openAccountSetup() = runtime.accountSession.openAccountSetup()
    /**
     * Clears the username or password error when the user edits the form.
     */
    fun clearCredentialError() = runtime.accountSession.clearCredentialError()
    /**
     * Signs in with Firebase, or creates the Firebase account when requested.
     *
     * @param username Username used to sign in or create the account.
     * @param password Password used to sign in or create the account.
     */
    fun authenticate(username: String, password: String, create: Boolean) =
        runtime.accountSignIn.authenticate(username, password, create)

    /**
     * Saves the profile collected during account setup.
     */
    fun saveSetupProfile(value: UserProfile) = runtime.accountSession.saveSetupProfile(value)
    /**
     * Checks both PIN fields before saving the first private entry PIN.
     *
     * @param pin New device PIN entered by the user.
     */
    fun createDevicePin(pin: String, confirmation: String) =
        runtime.accountSession.createDevicePin(pin, confirmation)

    /**
     * Saves the hidden phrase chosen during first time setup.
     */
    fun saveProvisionedTrigger(trigger: String) = runtime.accountSession.saveProvisionedTrigger(trigger)

    /**
     * Shows a specific account-entry error on the current screen.
     *
     * @param text Error message shown to the user.
     */
    fun showError(text: String) {
        runtime.state.failInput(text)
    }

    /**
     * Checks again whether Android currently has a secure device lock.
     */
    fun refreshDeviceSecurity() {
        runtime.deviceSecure = runtime.phoneSecure()
    }

    /**
     * Changes whether this user prefers Android lock or the app PIN.
     */
    fun setSafeEntryMethod(method: SafeEntryMethod, currentPin: String) =
        runtime.entrySettings.select(method, currentPin)

    /**
     * Saves or replaces the user's backup app PIN.
     *
     * @param pin New PIN to save for safe entry.
     * @param usePin Whether the PIN is enabled for safe entry.
     */
    fun saveSafeEntryPin(currentPin: String, pin: String, confirmation: String, usePin: Boolean) =
        runtime.entrySettings.savePin(currentPin, pin, confirmation, usePin)

    /**
     * Opens Android device authentication for entry or first time enrolment.
     */
    fun authenticateDeviceLock(enroll: Boolean = false) = runtime.deviceAccess.authenticate(enroll)
    /**
     * Confirms device authentication before changing the hidden trigger phrase.
     */
    fun changeDeviceLockTrigger(trigger: String) = runtime.deviceAccess.authenticate(false, trigger)

    /**
     * Checks whether cover-app search text matches the saved hidden phrase.
     *
     * @return True when intercept search.
     */
    fun interceptSearch(value: String): Boolean = runtime.access.interceptSearch(value)
    /**
     * Computes intercept search async.
     *
     * @return True when intercept search async.
     */
    suspend fun interceptSearchAsync(value: String): Boolean = runtime.access.interceptSearchAsync(value)
    /**
     * Opens private authentication after the hidden olive is double-tapped.
     */
    fun beginDiscreetEntry(source: String = "Cover olive") = runtime.access.beginDiscreetEntry(source)
    /**
     * Checks the entered app PIN against the current private entry challenge.
     *
     * @param pin PIN entered by the user to verify.
     */
    fun submitPin(pin: String, challenge: Int = runtime.state.pinChallengeVersion) =
        runtime.access.submitPin(pin, challenge)

}
