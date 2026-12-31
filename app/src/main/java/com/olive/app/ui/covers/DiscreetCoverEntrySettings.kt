// Cover users, shows cover settings and handles discreet entry into the safe app.
package com.olive.app.ui.covers

import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.*
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import android.media.AudioAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.StringRes
import com.olive.app.location.AdminLocationService
import com.olive.app.ui.users.shared.navigation.SessionScreen
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.R
import com.olive.app.security.InputPolicy
import com.olive.app.ui.shared.AddressFields
import com.olive.app.ui.shared.OliveGreen
import com.olive.app.ui.session.CoverSendNotice
import com.olive.app.ui.users.shared.navigation.SessionViewModel


/**
 * A tiny olive gives every cover the same private entry shortcut without looking like a normal button. Sighted users double-tap it. TalkBack users activate it with TalkBack's normal double-tap gesture.
 *
 * @param enabled Whether the olive responds to taps and holds.
 * @param onOpen Called when the user double-taps the olive or activates it with TalkBack.
 * @param modifier Compose modifier applied to the root layout.
 * @param onEmergency Called after a two second hold, even while [enabled] is false. It must call the function it receives once
 * the request is saved, and only then does the phone vibrate.
 * @param onEmergencyFeedback Called to confirm the saved request, in place of the default vibration.
 */
@Composable
internal fun DiscreetCoverEntry(
    enabled: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onEmergency: ((onSaved: () -> Unit) -> Unit)? = null,
    onEmergencyFeedback: (() -> Unit)? = null,
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val platformConfiguration = LocalViewConfiguration.current
    val holdConfiguration = remember(platformConfiguration) {
        object : ViewConfiguration by platformConfiguration { override val longPressTimeoutMillis = 2_000L }
    }
    // The vibration tells the person the request is safe on this phone, so it must not come first.
    val emergencyAction = onEmergency?.let { action -> {
        action {
            if (onEmergencyFeedback != null) onEmergencyFeedback()
            else if (!performEmergencyVibration(context)) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    } }
    val oliveLabel = stringResource(R.string.olive_icon)
    CompositionLocalProvider(LocalViewConfiguration provides holdConfiguration) {
        val drawSageGreen = SageGreen
        val drawPrimary = androidx.compose.material3.MaterialTheme.colorScheme.primary
        Canvas(
            modifier.size(48.dp)
                .testTag("discreet_cover_olive")
                .semantics {
                    contentDescription = oliveLabel
                    if (emergencyAction != null) onLongClick { emergencyAction(); true }
                    if (enabled) onClick {
                        onOpen()
                        true
                    }
                }
                .pointerInput(enabled, onOpen, emergencyAction) {
                    if (enabled || emergencyAction != null) detectTapGestures(
                        onDoubleTap = if (enabled) { _: Offset -> onOpen() } else null,
                        onLongPress = emergencyAction?.let { action -> { _: Offset -> action() } })
                }
        ) {
            val oliveWidth = 16.dp.toPx()
            val oliveHeight = 21.dp.toPx()
            val center = Offset(size.width * .58f, size.height * .58f)
            rotate(-18f, center) {
                drawOval(
                    color = drawPrimary,
                    topLeft = Offset(center.x - oliveWidth / 2f, center.y - oliveHeight / 2f),
                    size = Size(oliveWidth, oliveHeight),
                )
            }
            rotate(-35f, Offset(center.x - 3.dp.toPx(), center.y - 8.dp.toPx())) {
                drawOval(
                    color = drawSageGreen,
                    topLeft = Offset(center.x - 6.dp.toPx(), center.y - 11.dp.toPx()),
                    size = Size(8.dp.toPx(), 4.dp.toPx()),
                )
            }
        }
    }
}

/**
 * Fitness, Zen and Park Out use this page for cover-account settings and the discreet entry olive.
 *
 * @param session Shared session view model owning application state and actions.
 * @param onBack Callback invoked when the user navigates back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CoverSettingsPage(session: SessionViewModel, onBack: () -> Unit) {
    val scrollState = rememberScrollState()
    val back = rememberOliveBack(onBack = onBack)
    Box(Modifier.fillMaxSize().oliveBackPreview(back)) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.settings)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).oliveScrollbar(scrollState)
                    .verticalScroll(scrollState).padding(OliveSpace.lg),
                verticalArrangement = Arrangement.spacedBy(OliveSpace.xl),
            ) {
                CoverAccountPanel(session)
                AppVersionFooter()
            }
        }
        com.olive.app.ui.shared.AppearancePullChain(
            modifier = Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = OliveSpace.sm),
        )
    }
}

/**
 * Shows cover-account settings and the hidden olive used for private entry. Without a signed-in account,
 * or after the cover's own sign out, it is a plain local login page, so nothing on it can fail.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun CoverAccountPanel(session: SessionViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.lg)) {
        CoverGuestPanel(session.coverAccountId) { CoverProfileForm(session) }
        HorizontalDivider(Modifier.padding(top = OliveSpace.sm), thickness = 0.5.dp, color = OliveHairline)
        DiscreetCoverEntry(
            enabled = !session.busy,
            onOpen = session.account::beginDiscreetEntry,
            onEmergency = if (session.coverAccountId != null && session.accountRole == AccountRole.USER)
                session::sendCoverEmergency else null,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = OliveSpace.lg),
        )
    }
}

/**
 * The signed-in person's cover details.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
private fun ColumnScope.CoverProfileForm(session: SessionViewModel) {
    var fullName by remember(session.coverFullName) { mutableStateOf(session.coverFullName) }
    var birthday by rememberBirthdayInput(session.coverDob)
    var showCoverErrors by remember(session.coverAccountId, session.coverDob) { mutableStateOf(false) }
    var coverShake by remember(session.coverAccountId, session.coverDob) { mutableIntStateOf(0) }
    var address by remember(session.deliveryAddress) { mutableStateOf(session.deliveryAddress) }
    val nameMissing = showCoverErrors && fullName.isBlank()
    val nameShake = rememberFieldErrorShakeTrigger(
        if (nameMissing) stringResource(R.string.ui_name_required) else null,
        coverShake,
    )
    // Tall enough that the appearance cord ends beside this row and never over the name field.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(end = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        OliveAvatar(session.coverFullName.ifBlank { session.coverUsername }, size = 48.dp)
        Text("@${session.coverUsername}", style = MaterialTheme.typography.titleMedium)
    }
    OutlinedTextField(
        fullName,
        {
            fullName = it.take(120)
            showCoverErrors = false
        },
        label = { Text(stringResource(R.string.full_name)) },
        singleLine = true,
        enabled = !session.busy,
        isError = nameMissing,
        supportingText = if (nameMissing) ({ AccessibleMessage(stringResource(R.string.ui_name_required)) }) else null,
        colors = oliveTextFieldColors(),
        modifier = Modifier.fillMaxWidth().testTag("cover_full_name")
            .oliveErrorShake(nameShake)
            .onFocusChanged {
                if (it.isFocused) session.recordSettingsInteraction(
                    session.coverType.title,
                    "Focused full name"
                )
            }.keepVisibleWhileTyping()
    )
    BirthdayPicker(birthday, "cover_dob", !session.busy, showCoverErrors, shakeTrigger = coverShake) {
        birthday = it
        showCoverErrors = false
    }
    Text(stringResource(R.string.location), style = MaterialTheme.typography.titleMedium)
    AddressFields(
        address,
        cityOnlyRequired = true,
        cityError = if (showCoverErrors && !address.locationValid) stringResource(R.string.ui_city_required) else null,
        shakeTrigger = coverShake,
    ) {
        address = it
        showCoverErrors = false
    }
    Button(
        onClick = {
            val invalidDob = !InputPolicy.validDob(birthday)
            val invalid = fullName.isBlank() || invalidDob || !address.locationValid
            showCoverErrors = invalid
            if (invalid) {
                coverShake += 1
                if (!invalidDob) session.saveCoverSettings(fullName, birthday, address)
            } else {
                session.saveCoverSettings(fullName, birthday, address)
            }
        },
        enabled = !session.busy,
        modifier = Modifier.fillMaxWidth().testTag("cover_save_settings")
    ) {
        Text(stringResource(R.string.save_account_settings))
    }
    session.message?.let { AccessibleMessage(it) }
}

// Android reads launcher names/icons from aliases. Switch them here when the saved cover changes.
internal object CoverLauncher {
    /**
     * Keep Android Studio's Run target alive without touching the user's visible cover icon.
     *
     * @param context Context used to read and enable the Studio launcher alias.
     */
    fun ensureStudioLauncher(context: Context) {
        val manager = context.packageManager
        val component = ComponentName(context.packageName, "${context.packageName}.OliveLauncher")
        if (manager.getComponentEnabledSetting(component) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            manager.setComponentEnabledSetting(
                component,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
    }

    /**
     * Switches the visible launcher icon to the selected cover app.
     *
     * @param context Context used to save the cover and switch launcher aliases.
     * @param role Role that decides which launcher alias is shown.
     */
    fun apply(context: Context, selected: CoverType, role: AccountRole) {
        com.olive.app.notification.CoverNotificationIdentity.save(context, selected, role)
        val manager = context.packageManager
        val aliases = listOf(
            "NewsLauncher",
            "FitnessLauncher",
            "ZenLauncher",
            "PuzzleLauncher",
            "GamesLauncher",
            "BranchLauncher",
            "TreeLauncher"
        )
        val target = when (role) {
            AccountRole.SAFE_CONTACT -> "BranchLauncher"
            AccountRole.STAFF, AccountRole.ADMIN -> "TreeLauncher"
            AccountRole.USER -> when (selected) {
                CoverType.NEWS -> "NewsLauncher"
                CoverType.FITNESS -> "FitnessLauncher"
                CoverType.ZEN -> "ZenLauncher"
                CoverType.PUZZLE -> "PuzzleLauncher"
                CoverType.GAMES -> "GamesLauncher"
            }
        }
        // Only the active cover's widget is offered, so the widget list never names another app.
        val widget = if (role == AccountRole.USER) com.olive.app.ui.covers.widget.coverWidget(selected) else null
        val wanted = aliases.map { "${context.packageName}.$it" to (it == target) } +
            CoverType.entries.map { com.olive.app.ui.covers.widget.coverWidget(it) }.map { it.name to (it == widget) }
        val changes = wanted.map { (name, on) ->
            val component = ComponentName(context.packageName, name)
            val state =
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            component to state
        }.filter { (component, state) -> manager.getComponentEnabledSetting(component) != state }
        if (changes.isEmpty()) return
        // On Pixel's Android versions, change the aliases together so a launcher always stays enabled.
        if (Build.VERSION.SDK_INT >= 33) {
            manager.setComponentEnabledSettings(changes.map { (component, state) ->
                PackageManager.ComponentEnabledSetting(
                    component,
                    state,
                    PackageManager.DONT_KILL_APP
                )
            })
        } else {
            changes.sortedByDescending { it.second == PackageManager.COMPONENT_ENABLED_STATE_ENABLED }
                .forEach { (component, state) ->
                    manager.setComponentEnabledSetting(
                        component,
                        state,
                        PackageManager.DONT_KILL_APP
                    )
                }
        }
    }
}

/** What the cover shows for each outcome. Nothing here may say what was being sent. */
@get:StringRes
internal val CoverSendNotice.text: Int
    get() = when (this) {
        CoverSendNotice.DONE -> R.string.friend_invite_done
        CoverSendNotice.WAITING -> R.string.cover_send_waiting
        CoverSendNotice.NOBODY -> R.string.cover_send_nobody
        CoverSendNotice.NOT_SENT -> R.string.err_cover_send
    }

/**
 * Sends an explicitly requested alert without unlocking or exposing the Safe App on the cover.
 *
 * @receiver The active session that supplies the emergency action.
 * @param onSaved Called once the phone has stored the request, which is when the hold may be confirmed.
 */
internal fun SessionViewModel.sendCoverEmergency(onSaved: () -> Unit) {
    val uid = coverAccountId
    if (uid == null || accountRole != AccountRole.USER || screen != SessionScreen.Cover || busy) {
        return emergencies.showOnCover(CoverSendNotice.NOT_SENT)
    }
    emergencies.send(
        onSaved = {
            onSaved()
            runCatching { AdminLocationService.start(runtime.application, uid, coverFullName, emergency = true) }
        },
        // The report is never mentioned here. Its status waits in the private area.
        onAlert = emergencies::followOnCover,
    )
}

/**
 * Amplitude is a hardware request. Devices without amplitude control use their default strength.
 *
 * @param context Context used to access the vibrator service.
 * @param usage Audio usage, which decides whether Android allows it in the background.
 * @param pattern Off and on times for several pulses, or null for the usual single one.
 * @return True when perform emergency vibration.
 */
@Suppress("DEPRECATION")
internal fun performEmergencyVibration(
    context: Context,
    usage: Int = AudioAttributes.USAGE_ASSISTANCE_SONIFICATION,
    pattern: LongArray? = null,
): Boolean {
    val vibrator = if (Build.VERSION.SDK_INT >= 31)
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    else context.getSystemService(Vibrator::class.java)
    if (vibrator == null || !vibrator.hasVibrator()) return false
    val amplitude = if (vibrator.hasAmplitudeControl()) 179 else VibrationEffect.DEFAULT_AMPLITUDE
    val attributes = AudioAttributes.Builder().setUsage(usage)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    val effect = if (pattern == null) VibrationEffect.createOneShot(120, amplitude) else VibrationEffect.createWaveform(pattern, -1)
    vibrator.vibrate(effect, attributes)
    return true
}
