// Shows the user’s main safe app actions.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.OliveFloatingActionButton as FloatingActionButton
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.data.location.DeviceLocation
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.users.safecontact.SharedEntryViewer
import com.olive.app.ui.users.shared.camera.CameraScreen
import com.olive.app.ui.users.shared.messaging.MessagesScreen
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.safetyplan.*
import com.olive.app.ui.users.shared.walkthrough.SafeWalkthroughScreen
import com.olive.app.ui.users.user.account.*
import com.olive.app.ui.users.user.documents.EmergencyReportLocation
import com.olive.app.ui.users.user.documents.SafetyDocumentsScreen
import com.olive.app.ui.users.user.helper.OliveHelperScreen
import com.olive.app.ui.users.user.helper.rememberUserHelperSession
import com.olive.app.ui.users.user.location.LocationMapScreen
import com.olive.app.ui.users.user.notes.PrivateNotes
import kotlinx.coroutines.launch

/**
 * Route account-owner pages to focused screen files. Safe Contacts use their separate workspace. SafeHomeScreen owns the feature tiles. Individual screens own their layout and accessibility semantics.
 *
 * @param session Shared session view model owning application state and actions.
 * @param exit Called when the user leaves the safe area.
 * @param guideTopicId The optional walkthrough topic selected for this screen.
 */
@Composable
internal fun SafeArea(
    session: SessionViewModel, exit: () -> Unit, guideTopicId: String? = null,
) {
    val profile = session.profile ?: return
    val uid = session.coverAccountId ?: return
    val context = LocalContext.current
    LaunchedEffect(uid) {
        val username = session.coverUsername
        val localMode = session.localMode
        session.messages.ensureMessagingObservation()
        launch { session.documents.load(uid, username, localMode) }
        launch { session.runtime.history.refreshHistory(uid) }
        val defaults = safetyDefaults(context, !profile.affectedNames.isNullOrBlank(), profile.safetyIntake)
        launch { session.safetyPlans.open(uid, profile.fullName.ifBlank { profile.username }, defaults, "safe_area_warmup") }
        launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.olive.app.data.safety.HotlineDirectory.readBundled(context) } }
        launch { runCatching { android.webkit.WebView(context).destroy() } }
    }
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val motion = remember(context) { isMotionEnabled(context) }
    PrivateFrame(session, exit) {
    AnimatedContent(
        targetState = session.page.privatePage(), label = "safe page",
        transitionSpec = {
            if (!motion) EnterTransition.None togetherWith ExitTransition.None else (fadeIn(tween(180)) + slideInHorizontally(tween(180)) { it / 12 })
                .togetherWith(fadeOut(tween(120)) + slideOutHorizontally(tween(120)) { -it / 16 })
        }) { targetPage ->
        // Opens the selected user Safe App feature.
        saved.SaveableStateProvider("$uid:${session.coverReset}:$targetPage") {
        when (targetPage) {
            SafePage.Home, SafePage.Safety, SafePage.Vault, SafePage.More -> SafeHomeScreen(session, profile)
            SafePage.Profile -> SafeProfileScreen(session, profile)
            SafePage.Notes -> PrivateNotes(session)
            SafePage.Messages -> MessagesScreen(session, exit)
            SafePage.Settings -> SettingsEditor(session, profile)
            SafePage.Contacts -> ContactEditor(session, profile)
            SafePage.Activity -> ActivityHistory(session)
            SafePage.Hotlines -> SafeResourcesScreen(session, profile)
            SafePage.SafetyPlan -> SafetyPlanScreen(session)
            SafePage.StaffHelp -> StaffHelpScreen(session)
            SafePage.Documents -> SafetyDocumentsScreen(session)
            SafePage.Camera -> CameraScreen(session)
            SafePage.Location -> LocationMapScreen(session)
            SafePage.Walkthrough -> SafeWalkthroughScreen(session, guideTopicId)
            SafePage.Helper -> OliveHelperScreen(
                role = session.accountRole,
                onOpenPage = { name ->
                    SafePage.entries.firstOrNull { it.name == name }?.let(session.navigation::openSafePage)
                },
                onBack = session.navigation::back,
                region = profile.address.province.ifBlank { null },
                session = rememberUserHelperSession(session),
            )
        }
    }
    }
    }
    if (session.viewedSharedEntry != null) SharedEntryViewer(session)
}

/**
 * Requests a staff assignment, keeps the user informed, then opens the assigned support chat.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun StaffHelpScreen(session: SessionViewModel) {
    val controller = session.staffSupport
    LaunchedEffect(session.coverAccountId) {
        session.messages.ensureMessagingObservation()
        controller.requestHelp()
    }
    // Watch the support request until staff are assigned or the user cancels.
    LaunchedEffect(controller.conversationId, session.messages.conversations) {
        val chat = session.messages.conversations.firstOrNull {
            it.id == controller.conversationId
        } ?: session.messages.findRequestedConversation(controller.conversationId) ?: return@LaunchedEffect
        if (chat.staffUid.isBlank() || chat.closedAt > 0L) return@LaunchedEffect
        session.navigation.back()
        session.navigation.openSafePage(SafePage.Messages)
        session.messages.openConversation(chat)
    }
    FormColumn {
        IconButton(onClick = session.navigation::back, modifier = Modifier.testTag("staff_help_back")) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_previous_safe_page))
        }
        // The sky block holds the heading and the status. White action cards sit on top of it.
        OliveBlock(OliveTint.Sky, curve = OliveCurve.BottomEnd) {
            Heading(
                stringResource(R.string.support_staff_help),
                stringResource(R.string.support_staff_search_help)
            )
            val searching = controller.staffUid.isBlank()
            if (searching && controller.error == null) Surface(
                shape = oliveCorners(28.dp), color = ElevatedPaper, modifier = Modifier.fillMaxWidth(),
            ) {
                LoadingSkeleton(SkeletonLayout.SupportAssignment, Modifier.fillMaxWidth().padding(16.dp))
            }
            // An error replaces the searching status, so nobody waits for help that is not coming.
            if (!searching || controller.error == null) Text(
                if (controller.staffUid.isBlank()) stringResource(R.string.support_looking_for_staff)
                else stringResource(R.string.support_staff_ready),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            controller.error?.let { OliveNotice(stringResource(it), icon = Icons.Outlined.Info) }
            // Show the matching status after the user requests staff help.
            if (controller.requested) Surface(
                shape = oliveCorners(28.dp), color = ElevatedPaper, modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(OliveSpace.md)) {
                    OutlinedButton(
                        onClick = {
                            controller.cancelRequest()
                            session.navigation.back()
                        },
                        enabled = controller.saving == 0,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cancel_staff_help")
                    ) { Text(stringResource(R.string.support_cancel_staff_request)) }
                }
            }
        }
        OliveIdeas(
            title = stringResource(R.string.staff_ideas_title),
            ideas = listOf(
                OliveIdea(stringResource(R.string.staff_idea_plan), Icons.Outlined.HealthAndSafety, OliveTint.Mint, OliveShapes.Flower),
                OliveIdea(stringResource(R.string.staff_idea_stay), Icons.Outlined.Cottage, OliveTint.Sun, OliveShapes.Burst),
                OliveIdea(stringResource(R.string.staff_idea_next), Icons.Outlined.ChatBubbleOutline, OliveTint.Lilac, OliveShapes.Cookie),
                OliveIdea(stringResource(R.string.staff_idea_help), Icons.Outlined.PersonOutline, OliveTint.Rose, OliveShapes.Clover),
            ),
        )
        // Keeps the last idea clear of the Quick Exit and menu buttons.
        Spacer(Modifier.height(OlivePrivateLayout.FloatingActionClearance))
    }
}

@Composable
internal fun EmergencyActions(session: SessionViewModel,
    content: @Composable (report: () -> Unit, busy: Boolean, result: String?, dismiss: () -> Unit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var resultMessage by remember { mutableStateOf<String?>(null) }
    var emergencyExportBusy by remember { mutableStateOf(false) }
    val emergencySavedMessage = stringResource(R.string.emergency_report_saved)
    val emergencyFailureMessage = stringResource(R.string.emergency_report_failed)
    val emergencyVerificationFailureMessage = stringResource(R.string.emergency_report_device_verification_failed)

    /**
     * The emergency action adds the completed report to the user's encrypted Documents list.
     */
    fun createEmergencyReport() {
        if (emergencyExportBusy) return
        val profile = session.profile ?: return
        val ownerUid = session.coverAccountId ?: return
        emergencyExportBusy = true
        scope.launch {
            if (!session.localMode) {
                runCatching {
                    com.olive.app.location.AdminLocationService.start(context, ownerUid, profile.fullName)
                }
            }
            session.documents.createEmergencyReport(
                identity = AccountIdentity(ownerUid, session.coverUsername),
                profile = profile,
                entries = session.privateEntries,
                location = {
                    DeviceLocation.currentCoordinates(context)?.let {
                        EmergencyReportLocation(it.latitude, it.longitude, it.accuracy, it.timestamp)
                    }
                },
            ) { result ->
                emergencyExportBusy = false
                resultMessage = result.fold({ emergencySavedMessage }) { error ->
                    if (error is com.olive.app.data.media.MediaDeviceVerificationException)
                        emergencyVerificationFailureMessage else emergencyFailureMessage
                }
            }
        }
    }

    val requestLocationPermission = LocalLocationPermissionRequest.current
    /**
     * Starts emergency report.
     */
    fun beginEmergencyReport() {
        scope.launch {
            requestLocationPermission()
            if (session.screen == SessionScreen.Safe) createEmergencyReport()
        }
    }

    content(::beginEmergencyReport, emergencyExportBusy, resultMessage) { resultMessage = null }
}
