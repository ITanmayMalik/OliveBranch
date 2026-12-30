// Asks inside the private area if staff and admins may see where the person is, and lets them turn it off again.
package com.olive.app.ui.users.user.dashboard

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.location.AdminLocationService
import com.olive.app.location.StaffLocationChoice
import com.olive.app.location.StaffLocationSharing
import com.olive.app.location.StaffLocationState
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.account.SettingsSwitchRow
import com.olive.app.ui.users.user.location.BackgroundLocationPermissionDialog
import kotlinx.coroutines.launch

/** The account that can be asked, or null for other roles and for a phone without an online account. */
private fun SessionViewModel.staffLocationUid() =
    coverAccountId?.takeIf { !localMode && accountRole == AccountRole.USER }

@Composable
private fun rememberStaffLocation(uid: String): StaffLocationState {
    val context = LocalContext.current.applicationContext
    val states = remember(uid) { StaffLocationSharing.follow(context, uid) }
    return states.collectAsState(remember(uid) { StaffLocationSharing.state(context, uid) }).value
}

/**
 * What an answer needs: saving it, saying when that failed, and only after a saved yes the phone's own permission
 * for location at all times.
 */
private class StaffLocationAnswer(
    val saving: Boolean, val failed: Boolean, val agree: () -> Unit, val notNow: () -> Unit,
)

@Composable
private fun rememberStaffLocationAnswer(uid: String, onAnswered: () -> Unit = {}): StaffLocationAnswer {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val requestBackground = LocalBackgroundLocationPermissionRequest.current
    val answered by rememberUpdatedState(onAnswered)
    var saving by remember(uid) { mutableStateOf(false) }
    var failed by remember(uid) { mutableStateOf(false) }
    var explainPermission by remember(uid) { mutableStateOf(false) }
    if (explainPermission && requestBackground != null) BackgroundLocationPermissionDialog(
        onDismiss = { explainPermission = false },
        onContinue = { explainPermission = false; scope.launch { requestBackground() } },
    )
    return StaffLocationAnswer(
        saving, failed,
        agree = {
            if (!saving) {
                saving = true
                failed = false
                scope.launch {
                    val saved = StaffLocationSharing.agree(context, uid)
                    saving = false
                    failed = !saved
                    if (saved) {
                        explainPermission = true
                        answered()
                    }
                }
            }
        },
        notNow = {
            failed = false
            StaffLocationSharing.notNow(context, uid)
            answered()
        },
    )
}

/**
 * Shows the question in place of Home until it is answered. The frame around it keeps Quick Exit and the emergency
 * button. It waits while an emergency alert is open and while the guide shows Home.
 */
@Composable
internal fun StaffLocationQuestion(session: SessionViewModel, content: @Composable () -> Unit) {
    val uid = session.staffLocationUid()
    if (uid == null) {
        content()
        return
    }
    val state = rememberStaffLocation(uid)
    val answer = rememberStaffLocationAnswer(uid)
    val free = !state.emergency && session.emergencies.status == null && LocalWalkthroughDirective.current == null
    if (!free || !(state.shouldAsk || answer.saving || answer.failed)) {
        content()
        return
    }
    val scroll = rememberScrollState()
    Column(
        Modifier.fillMaxSize().testTag("staff_location_question").oliveScrollbar(scroll)
            .verticalScroll(scroll).padding(horizontal = OliveSpace.lg)
            .padding(top = OliveSpace.sm, bottom = LocalPrivateBottomClearance.current),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
    ) {
        Text(
            stringResource(R.string.staff_location_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        OliveSection { StaffLocationFacts(Modifier.padding(OliveSpace.lg)) }
        StaffLocationChoices(answer)
    }
}

/** Who sees the location, when, what an emergency alert does anyway, and how to turn it off. */
@Composable
private fun StaffLocationFacts(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
        for (line in listOf(
            R.string.staff_location_who, R.string.staff_location_when, R.string.staff_location_emergency,
            R.string.staff_location_nothing, R.string.staff_location_off_how,
        )) Text(stringResource(line), style = MaterialTheme.typography.bodyLarge)
    }
}

/** Both answers look the same, so neither is suggested. */
@Composable
private fun StaffLocationChoices(answer: StaffLocationAnswer) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
        if (answer.saving || answer.failed) Text(
            stringResource(if (answer.saving) R.string.staff_location_saving else R.string.staff_location_not_saved),
            Modifier.testTag("staff_location_result").semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
        val size = Modifier.fillMaxWidth().heightIn(min = OliveSpace.control)
        OliveOutlinedButton(answer.agree, size.testTag("staff_location_agree"), enabled = !answer.saving) {
            Text(stringResource(R.string.staff_location_agree))
        }
        OliveOutlinedButton(answer.notNow, size.testTag("staff_location_not_now"), enabled = !answer.saving) {
            Text(stringResource(R.string.staff_location_not_now))
        }
    }
}

@StringRes
private fun StaffLocationState.settingText(canSend: Boolean): Int = when (choice) {
    StaffLocationChoice.UNKNOWN -> R.string.staff_location_setting_unknown
    StaffLocationChoice.ON -> if (canSend) R.string.staff_location_setting_on else R.string.staff_location_setting_on_blocked
    StaffLocationChoice.REMOVING ->
        if (emergency) R.string.staff_location_setting_emergency else R.string.staff_location_setting_removing
    StaffLocationChoice.OFF ->
        if (emergency) R.string.staff_location_setting_emergency else R.string.staff_location_setting_off
}

/** The switch in the private settings. Off works at once. On shows the same question again before anything changes. */
@Composable
internal fun StaffLocationSetting(session: SessionViewModel) {
    val uid = session.staffLocationUid() ?: return
    val context = LocalContext.current
    val state = rememberStaffLocation(uid)
    var asking by remember(uid) { mutableStateOf(false) }
    val answer = rememberStaffLocationAnswer(uid) { asking = false }
    // The request is there only while Android does not allow location at all times yet.
    val requestBackground = LocalBackgroundLocationPermissionRequest.current
    val canSend = remember(state, requestBackground) { AdminLocationService.canStart(context) }
    OliveSection {
        SettingsSwitchRow(
            title = stringResource(R.string.staff_location_setting),
            icon = Icons.Outlined.LocationOn,
            tint = OliveTileColor.Sky,
            checked = state.choice == StaffLocationChoice.ON,
            tag = "staff_location_switch",
            subtitle = stringResource(state.settingText(canSend)),
            enabled = state.choice != StaffLocationChoice.UNKNOWN && !answer.saving,
            divider = false,
        ) { on -> if (on) asking = true else StaffLocationSharing.turnOff(context, uid) }
    }
    if (asking) OliveSheet(
        onDismiss = { asking = false }, title = stringResource(R.string.staff_location_title), quickExit = LocalQuickExit.current,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
            StaffLocationFacts()
            StaffLocationChoices(answer)
        }
    }
}
