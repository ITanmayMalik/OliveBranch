// Shows the user’s main safe app actions.
package com.olive.app.ui.users.user.dashboard

import com.olive.app.ui.shared.failureText
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.location.DeviceLocation
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.safecontact.SharedEntryViewer
import com.olive.app.ui.users.shared.camera.CameraScreen
import com.olive.app.ui.users.shared.messaging.MessagesScreen
import com.olive.app.ui.users.shared.messaging.newestStaffTicket
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.safetyplan.*
import com.olive.app.ui.users.shared.walkthrough.SafeWalkthroughScreen
import com.olive.app.ui.users.user.account.*
import com.olive.app.ui.users.user.documents.EmergencyReportLocation
import com.olive.app.ui.users.user.documents.SafetyDocumentsScreen
import com.olive.app.ui.users.user.location.LocationMapScreen
import com.olive.app.ui.users.user.notes.PrivateNotes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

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
        launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.olive.app.data.safety.HotlineDirectory.readBundled(context) } }
        launch { runCatching { android.webkit.WebView(context).destroy() } }
        // Frees the space of the language model an earlier version could download.
        launch(kotlinx.coroutines.Dispatchers.IO) { java.io.File(context.noBackupFilesDir, "resources").deleteRecursively() }
    }
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val motion = remember(context) { isMotionEnabled(context) }
    val ltr = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Ltr
    PrivateFrame(session, exit, barsInPages = true) {
    AnimatedContent(
        targetState = session.page.privatePage(), label = "safe page",
        transitionSpec = {
            // Home is the root, so returning to it moves the other way. Right-to-left languages mirror both.
            val forward = targetState != SafePage.Home
            if (!motion) com.olive.app.ui.shared.OliveNoMove
            else com.olive.app.ui.shared.olivePageMove(if (forward == ltr) 1 else -1)
        }) { targetPage ->
        // The page and its top bar arrive together.
        val chrome = LocalPrivatePageChrome.current
        chrome(targetPage) {
        // Opens the selected user Safe App feature.
        saved.SaveableStateProvider("$uid:${session.coverReset}:$targetPage") {
        com.olive.app.ui.shared.StartAtTop {
        when (targetPage) {
            SafePage.Home, SafePage.Safety, SafePage.Vault, SafePage.More -> SafeHomeScreen(session, profile)
            SafePage.Profile -> SafeProfileScreen(session, profile)
            SafePage.Notes -> PrivateNotes(session)
            SafePage.Messages -> MessagesScreen(session, exit)
            SafePage.Settings -> SettingsEditor(session, profile)
            SafePage.Contacts -> ContactEditor(session, profile)
            SafePage.Activity -> ActivityHistory(session)
            SafePage.Hotlines -> SafeResourcesScreen(session, profile)
            SafePage.FakeCall -> com.olive.app.ui.users.user.fakecall.FakeCallScreen(session)
            SafePage.CheckIn -> com.olive.app.ui.users.user.checkin.CheckInScreen(session)
            SafePage.SafetyPlan -> SafetyPlanScreen(session)
            SafePage.StaffHelp -> StaffHelpScreen(session)
            SafePage.Documents -> SafetyDocumentsScreen(session)
            SafePage.Camera -> CameraScreen(session)
            SafePage.Location -> LocationMapScreen(session)
            SafePage.Walkthrough -> SafeWalkthroughScreen(session, guideTopicId)
        }
        }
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
    // A ticket just created may not be in the list yet, so it is read directly.
    var created by remember(session.coverAccountId) { mutableStateOf<ChatConversation?>(null) }
    val newest = newestStaffTicket(
        session.messages.conversations + listOfNotNull(
            created?.takeIf { made -> session.messages.conversations.none { it.id == made.id } },
        ),
        session.coverAccountId.orEmpty(),
    )
    val currentNewest by rememberUpdatedState(newest)
    LaunchedEffect(session.coverAccountId) {
        session.messages.ensureMessagingObservation()
        // Ask for staff only once the chat list shows there is no open ticket already.
        if (!session.localMode) {
            withTimeoutOrNull(10_000L) {
                snapshotFlow { currentNewest != null || session.messages.conversationIndexLoaded }.first { it }
            }
        }
        if (currentNewest == null) controller.requestHelp()
    }
    LaunchedEffect(controller.conversationId, session.messages.conversations) {
        created = session.messages.conversations.firstOrNull { it.id == controller.conversationId }
            ?: session.messages.findRequestedConversation(controller.conversationId)
    }
    PrivateFormPage(
        stringResource(R.string.support_staff_help), session.navigation::back, "staff_help_back",
        stringResource(R.string.support_staff_search_help),
    ) {
        // The sky block keeps the status and its actions together.
        OliveBlock(OliveTint.Sky) {
            val assigned = newest?.staffUid?.isNotBlank() == true || controller.staffUid.isNotBlank()
            val searching = !assigned
            if (searching && controller.error == null) Surface(
                shape = oliveCorners(28.dp), color = ElevatedPaper, modifier = Modifier.fillMaxWidth(),
            ) {
                LoadingSkeleton(SkeletonLayout.SupportAssignment, Modifier.fillMaxWidth().padding(OliveSpace.lg))
            }
            // An error replaces the searching status, so nobody waits for help that is not coming.
            if (!searching || controller.error == null) Text(
                if (!assigned) stringResource(R.string.support_looking_for_staff)
                else stringResource(R.string.chat_staff_assigned),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            controller.error?.let { OliveNotice(stringResource(it), icon = Icons.Outlined.Info) }
            if (assigned && newest != null) Button(
                onClick = {
                    session.navigation.back()
                    session.navigation.openSafePage(SafePage.Messages)
                    session.messages.openConversation(newest)
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control).testTag("open_staff_ticket"),
            ) { Text(stringResource(R.string.chat_open_ticket, newest.ticketNumber())) }
            if (controller.requested) OutlinedButton(
                onClick = {
                    controller.cancelRequest()
                    session.navigation.back()
                },
                enabled = controller.saving == 0,
                modifier = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control).testTag("cancel_staff_help"),
            ) { Text(stringResource(R.string.support_cancel_staff_request)) }
        }
        // Plain hint lines, so nothing here looks tappable.
        OliveHint(
            listOf(
                R.string.staff_idea_plan, R.string.staff_idea_stay, R.string.staff_idea_next, R.string.staff_idea_help,
            ).map { stringResource(it) }.joinToString(" · "),
        )
    }
}

internal data class EmergencyResult(val saved: Boolean, val message: String)

@Composable
internal fun EmergencyActions(
    session: SessionViewModel,
    content: @Composable (report: () -> Unit, busy: Boolean, result: EmergencyResult?, dismiss: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val requestLocation = LocalEmergencyLocationPermissionRequest.current
    var result by remember(session.coverAccountId, session.coverReset, session.screen) { mutableStateOf<EmergencyResult?>(null) }
    var busy by remember(session.coverAccountId, session.coverReset, session.screen) { mutableStateOf(false) }

    fun createEmergencyReport() {
        if (busy || session.screen != SessionScreen.Safe) return
        val profile = session.profile ?: return
        val ownerUid = session.coverAccountId ?: return
        fun stillOpen() = scope.isActive && session.screen == SessionScreen.Safe && session.coverAccountId == ownerUid
        fun startLocation() {
            if (!session.localMode) runCatching {
                com.olive.app.location.AdminLocationService.start(context, ownerUid, profile.fullName)
            }
        }
        busy = true
        startLocation()
        session.documents.createEmergencyReport(
            identity = AccountIdentity(ownerUid, session.coverUsername),
            profile = profile,
            entries = session.privateEntries,
            // The controller sends the alert before asking for this optional location.
            location = {
                try {
                    // Only someone still in the private area is asked. After a Quick Exit a place already allowed is still used.
                    if (stillOpen() && requestLocation() && stillOpen()) startLocation()
                    DeviceLocation.currentCoordinates(context)?.let {
                        EmergencyReportLocation(it.latitude, it.longitude, it.accuracy, it.timestamp)
                    }
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    null
                }
            },
        ) { outcome ->
            busy = false
            if (stillOpen()) {
                val message = outcome.fold({ context.getString(R.string.emergency_report_saved) }) { error ->
                    if (error is com.olive.app.data.media.MediaDeviceVerificationException)
                        context.getString(R.string.emergency_report_device_verification_failed)
                    else context.failureText(R.string.ft_emergency_failed, error)
                }
                result = EmergencyResult(outcome.isSuccess, message)
            }
        }
    }

    content(::createEmergencyReport, busy, result) { result = null }
}
