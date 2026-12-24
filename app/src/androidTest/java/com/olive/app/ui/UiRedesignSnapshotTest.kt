package com.olive.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.AdminAccountSummary
import com.olive.app.data.account.CoverType
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.account.UserProfile
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.ChatMessage
import com.olive.app.data.messaging.Friend
import com.olive.app.data.messaging.VoipInvitation
import com.olive.app.data.messaging.VoipMedia
import com.olive.app.data.messaging.VoipParticipantStatus
import com.olive.app.data.messaging.VoipRemoteParticipant
import com.olive.app.data.messaging.VoipSessionState
import com.olive.app.data.messaging.VoipVideoFeed
import com.olive.app.data.messaging.VoipVideoState
import com.olive.app.data.messaging.VoipVideoView
import com.olive.app.security.DeviceEnrollment
import com.olive.app.ui.covers.fitness.FitnessCover
import com.olive.app.ui.covers.news.NewsCover
import com.olive.app.ui.shared.OliveTheme
import com.olive.app.ui.users.admin.AdminAccounts
import com.olive.app.ui.users.admin.AdminPortal
import com.olive.app.ui.users.admin.EmergencyResponseScreen
import com.olive.app.ui.users.safecontact.SafeContactArea
import com.olive.app.ui.users.shared.auth.Credentials
import com.olive.app.ui.users.shared.messaging.ActiveCallDialog
import com.olive.app.ui.users.shared.messaging.IncomingCallDialog
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.navigation.OliveRoot
import com.olive.app.ui.users.shared.walkthrough.WalkthroughVisits
import com.olive.app.data.network.sha256Hex
import com.olive.app.ui.users.shared.onboarding.ProfileSetup
import com.olive.app.ui.users.staff.StaffPortal
import com.olive.app.ui.users.user.dashboard.SafeArea
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.Locale

/** Captures synthetic offline redesign snapshots across slices without touching FLAG_SECURE. */
class UiRedesignSnapshotTest {
    private companion object {
        const val LOG_TAG = "UiRedesignSnapshot"
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private data class SnapshotSpec(
        val fileName: String,
        val dark: Boolean = false,
        val scrollTo: String? = null,
        val menuOpen: Boolean = false,
        val compact: Boolean = false,
        val largeText: Boolean = false,
        val arabic: Boolean = false,
    )

    private enum class SliceTarget {
        HOME,
        AUTH_SIGNIN,
        SAFETY_PLAN,
        NOTES,
        MESSAGES,
        VOICE_CALL,
        HOTLINES,
        HELPER,
        SETTINGS,
        CONTACTS,
        ACTIVITY,
        STAFF_HELP,
        WALKTHROUGH,
        COVER_NEWS,
        COVER_FITNESS,
        SAFE_CONTACT,
        STAFF,
        ADMIN,
        STAFF_ON_SHIFT,
        ADMIN_EMERGENCY,
        ADMIN_EMERGENCY_RESOLVED,
        ADMIN_ACCOUNTS,
        SUPPORT_CHAT_STAFF_AWAY,
        VIDEO_CALL,
        INCOMING_CALL,
        DOCUMENTS,
        CAMERA_PERMISSION,
        LOCATION,
        PROFILE,
        ONBOARDING,
        NUTRITION,
        GOALS,
        COACH,
        OUTDOOR_WORKOUT,
    }

    /** Appearance applied on top of a screen list. Each non-light variant saves into its own folder. */
    private data class Variant(
        val folder: String = "",
        val dark: Boolean = false,
        val largeText: Boolean = false,
        val arabic: Boolean = false,
    ) {
        val compact: Boolean get() = largeText || arabic
    }

    /** Stands in for a camera picture with a flat colour, so no camera is ever opened. */
    private class SolidVideoFeed(private val color: Int) : VoipVideoFeed {
        override fun open(context: Context): VoipVideoView = object : VoipVideoView {
            override val view: View = View(context).apply { setBackgroundColor(color) }
            override fun setMirrored(mirrored: Boolean) = Unit
            override fun close() = Unit
        }
    }

    private val selfFeed = SolidVideoFeed(android.graphics.Color.rgb(96, 116, 104))
    private val remoteFeed = SolidVideoFeed(android.graphics.Color.rgb(58, 72, 84))

    private data class SliceSnapshotSpec(
        val fileName: String,
        val target: SliceTarget,
        val role: AccountRole = AccountRole.USER,
        val page: SafePage = SafePage.Home,
        val screen: SessionScreen = SessionScreen.Safe,
        val dark: Boolean = false,
        val settleMs: Long = 700L,
    )

    private var activeSpec by mutableStateOf<SnapshotSpec?>(null)
    private var activeSliceSpec by mutableStateOf<SliceSnapshotSpec?>(null)
    private var activeSession by mutableStateOf<SessionViewModel?>(null)
    private val stores = mutableListOf<ViewModelStore>()

    @Test
    fun captureHomeSnapshots() {
        val base = compose.activity
        val appearance = base.getSharedPreferences("olive_appearance", Context.MODE_PRIVATE)
        val previousAppearance = appearance.getString("appearance", null)
        val outputDir = File(base.getExternalFilesDir(null), "redesign_snapshots").apply { mkdirs() }
        val specs = listOf(
            SnapshotSpec("home_light.png"),
            SnapshotSpec("home_dark.png", dark = true),
            SnapshotSpec("home_support_light.png", scrollTo = "support_contacts"),
            SnapshotSpec("home_account_light.png", scrollTo = "sign_out"),
            SnapshotSpec("home_menu_light.png", menuOpen = true),
            SnapshotSpec("home_compact_large_text.png", compact = true, largeText = true),
            SnapshotSpec("home_arabic_rtl.png", compact = true, arabic = true),
        )
        compose.setContent {
            val spec = activeSpec ?: return@setContent
            val session = activeSession ?: return@setContent
            val config = Configuration(base.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (spec.dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
                fontScale = if (spec.largeText) 2f else 1f
                if (spec.compact) screenWidthDp = 360
                if (spec.arabic) setLocale(Locale.forLanguageTag("ar"))
            }
            val localized = ContextThemeWrapper(base, 0).apply { applyOverrideConfiguration(config) }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides config,
                LocalDensity provides Density(density.density, config.fontScale),
                LocalLayoutDirection provides if (spec.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                key(spec.fileName) {
                    OliveTheme {
                        val outerMod = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                        val innerMod = if (spec.compact) {
                            Modifier.widthIn(max = 360.dp).fillMaxSize()
                        } else {
                            Modifier.fillMaxSize()
                        }
                        Box(outerMod) {
                            Box(innerMod) {
                                OliveRoot(session)
                            }
                        }
                    }
                }
            }
        }
        val visits = WalkthroughVisits(base, "snapshot-user")
        val wasSeen = visits.hasSeenInitialTour()
        visits.markInitialTourSeen()
        try {
            for (spec in specs) {
                val session = createOfflineSession(base, appearance, spec.dark)
                compose.runOnUiThread {
                    configureSession(session, AccountRole.USER, SessionScreen.Safe, SafePage.Home)
                    activeSession = session
                    activeSpec = spec
                }
                compose.waitForIdle()
                spec.scrollTo?.let { compose.onNodeWithTag(it).performScrollTo() }
                if (spec.menuOpen) compose.onNodeWithTag("support_menu_toggle").performClick()
                compose.waitForIdle()
                // Allow entrance and support menu animations to settle before capturing.
                android.os.SystemClock.sleep(600)
                compose.waitForIdle()
                val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
                File(outputDir, spec.fileName).outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }
        } finally {
            cleanupSnapshots(appearance, previousAppearance)
            if (!wasSeen) base.getSharedPreferences("olive_walkthrough_visits", Context.MODE_PRIVATE)
                .edit().remove(sha256Hex("walkthrough:initial:snapshot-user")).commit()
        }
    }

    @Test
    fun captureAllSlicesSnapshots() = captureScreens(originalScreens(), Variant())

    @Test
    fun captureAdditionalScreensSnapshots() = captureScreens(additionalScreens(), Variant())

    @Test
    fun captureAllScreensDarkSnapshots() =
        captureScreens(originalScreens() + additionalScreens(), Variant(folder = "dark", dark = true))

    @Test
    fun captureAllScreensLargeTextSnapshots() =
        captureScreens(originalScreens() + additionalScreens(), Variant(folder = "large_text", largeText = true))

    @Test
    fun captureAllScreensArabicSnapshots() =
        captureScreens(originalScreens() + additionalScreens(), Variant(folder = "arabic_rtl", arabic = true))

    @Test fun captureHomeMessagesSettingsLightSnapshots() = captureApproval(Variant(folder = "comparison/light"))
    @Test fun captureHomeMessagesSettingsDarkSnapshots() = captureApproval(Variant(folder = "comparison/dark", dark = true))
    @Test fun captureHomeMessagesSettingsLargeTextSnapshots() =
        captureApproval(Variant(folder = "comparison/large_text", largeText = true))
    @Test fun captureHomeMessagesSettingsArabicSnapshots() =
        captureApproval(Variant(folder = "comparison/arabic_rtl", arabic = true))

    /** Captures the approval screens in the same root frame used by the application. */
    private fun captureApproval(variant: Variant) {
        val screens = listOf(
            SliceSnapshotSpec("home_light.png", SliceTarget.HOME),
            SliceSnapshotSpec("messages_light.png", SliceTarget.MESSAGES, page = SafePage.Messages),
            SliceSnapshotSpec("settings_light.png", SliceTarget.SETTINGS, page = SafePage.Settings),
        )
        captureScreens(screens, variant, productionFrame = true)
    }

    private fun originalScreens() = listOf(
        SliceSnapshotSpec("auth_signin_light.png", SliceTarget.AUTH_SIGNIN, screen = SessionScreen.ReturningCredentials),
        SliceSnapshotSpec("safety_plan_light.png", SliceTarget.SAFETY_PLAN, page = SafePage.SafetyPlan, settleMs = 1_000L),
        SliceSnapshotSpec("notes_light.png", SliceTarget.NOTES, page = SafePage.Notes),
        SliceSnapshotSpec("messages_light.png", SliceTarget.MESSAGES, page = SafePage.Messages),
        SliceSnapshotSpec("voice_call_dark.png", SliceTarget.VOICE_CALL, dark = true, settleMs = 500L),
        SliceSnapshotSpec("hotlines_light.png", SliceTarget.HOTLINES, page = SafePage.Hotlines, settleMs = 1_000L),
        SliceSnapshotSpec("helper_light.png", SliceTarget.HELPER, page = SafePage.Helper),
        SliceSnapshotSpec("settings_light.png", SliceTarget.SETTINGS, page = SafePage.Settings),
        SliceSnapshotSpec("cover_news_light.png", SliceTarget.COVER_NEWS, screen = SessionScreen.Cover, settleMs = 1_100L),
        SliceSnapshotSpec("cover_fitness_light.png", SliceTarget.COVER_FITNESS, screen = SessionScreen.Cover, settleMs = 900L),
        SliceSnapshotSpec("safecontact_light.png", SliceTarget.SAFE_CONTACT, role = AccountRole.SAFE_CONTACT),
        SliceSnapshotSpec("staff_light.png", SliceTarget.STAFF, role = AccountRole.STAFF, screen = SessionScreen.Portal),
        SliceSnapshotSpec("admin_light.png", SliceTarget.ADMIN, role = AccountRole.ADMIN, screen = SessionScreen.Portal),
    )

    /** Fitness screens stay last because the step counter may raise a system permission prompt. */
    private fun additionalScreens(): List<SliceSnapshotSpec> {
        fun portal(name: String, target: SliceTarget, role: AccountRole) =
            SliceSnapshotSpec(name, target, role = role, screen = SessionScreen.Portal)
        fun safe(name: String, target: SliceTarget, page: SafePage, settleMs: Long = 700L) =
            SliceSnapshotSpec(name, target, page = page, settleMs = settleMs)
        fun fitness(name: String, target: SliceTarget) =
            SliceSnapshotSpec(name, target, screen = SessionScreen.Cover, settleMs = 900L)
        return listOf(
            portal("staff_on_shift_light.png", SliceTarget.STAFF_ON_SHIFT, AccountRole.STAFF),
            portal("admin_emergency_light.png", SliceTarget.ADMIN_EMERGENCY, AccountRole.ADMIN),
            portal("admin_emergency_resolved_light.png", SliceTarget.ADMIN_EMERGENCY_RESOLVED, AccountRole.ADMIN),
            portal("admin_accounts_light.png", SliceTarget.ADMIN_ACCOUNTS, AccountRole.ADMIN),
            safe("support_chat_staff_away_light.png", SliceTarget.SUPPORT_CHAT_STAFF_AWAY, SafePage.Messages),
            SliceSnapshotSpec("video_call_dark.png", SliceTarget.VIDEO_CALL, dark = true),
            SliceSnapshotSpec("incoming_call_dark.png", SliceTarget.INCOMING_CALL, dark = true),
            safe("documents_light.png", SliceTarget.DOCUMENTS, SafePage.Documents),
            safe("camera_permission_light.png", SliceTarget.CAMERA_PERMISSION, SafePage.Camera),
            safe("location_light.png", SliceTarget.LOCATION, SafePage.Location, settleMs = 2_500L),
            safe("profile_light.png", SliceTarget.PROFILE, SafePage.Profile),
            safe("home_hub_light.png", SliceTarget.HOME, SafePage.Home),
            safe("contacts_light.png", SliceTarget.CONTACTS, SafePage.Contacts),
            safe("activity_light.png", SliceTarget.ACTIVITY, SafePage.Activity),
            safe("staff_help_light.png", SliceTarget.STAFF_HELP, SafePage.StaffHelp),
            safe("walkthrough_light.png", SliceTarget.WALKTHROUGH, SafePage.Walkthrough),
            SliceSnapshotSpec("onboarding_light.png", SliceTarget.ONBOARDING, screen = SessionScreen.ProfileSetup),
            fitness("fitness_nutrition_light.png", SliceTarget.NUTRITION),
            fitness("fitness_goals_light.png", SliceTarget.GOALS),
            fitness("fitness_coach_light.png", SliceTarget.COACH),
            fitness("fitness_outdoor_workout_light.png", SliceTarget.OUTDOOR_WORKOUT),
        )
    }

    /**
     * Captures every screen in one variant. A failing screen is recorded and the rest still run;
     * the test then fails and names each one.
     */
    @Suppress("DEPRECATION") // Updating resources is the only way call dialogs pick up locale and text size.
    private fun captureScreens(
        specs: List<SliceSnapshotSpec>,
        variant: Variant,
        productionFrame: Boolean = false,
    ) {
        val base = compose.activity
        val appearance = base.getSharedPreferences("olive_appearance", Context.MODE_PRIVATE)
        val previousAppearance = appearance.getString("appearance", null)
        val previousConfiguration = Configuration(base.resources.configuration)
        val root = File(base.getExternalFilesDir(null), "redesign_snapshots")
        val outputDir = (if (variant.folder.isEmpty()) root else File(root, variant.folder)).apply { mkdirs() }
        val failures = mutableListOf<String>()
        fun configurationFor(dark: Boolean) = Configuration(previousConfiguration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            fontScale = if (variant.largeText) 2f else 1f
            if (variant.compact) screenWidthDp = 360
            if (variant.arabic) setLocale(Locale.forLanguageTag("ar"))
        }
        compose.setContent {
            val spec = activeSliceSpec ?: return@setContent
            val session = activeSession ?: return@setContent
            val config = configurationFor(variant.dark || spec.dark)
            val localized = ContextThemeWrapper(base, 0).apply { applyOverrideConfiguration(config) }
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides config,
                LocalDensity provides Density(density.density, config.fontScale),
                LocalLayoutDirection provides if (variant.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                key(spec.fileName) {
                    OliveTheme {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            val content = if (variant.compact) Modifier.widthIn(max = 360.dp).fillMaxSize()
                                else Modifier.fillMaxSize()
                            Box(content) {
                                if (productionFrame) OliveRoot(session) else SnapshotScreen(spec.target, session)
                            }
                        }
                    }
                }
            }
        }
        val visits = WalkthroughVisits(base, "snapshot-user")
        val wasSeen = visits.hasSeenInitialTour()
        if (productionFrame || specs.any { it.target == SliceTarget.HOME }) visits.markInitialTourSeen()
        try {
            for (spec in specs) {
                // The permission page exists only while the camera is not granted. Never open the camera.
                if (spec.target == SliceTarget.CAMERA_PERMISSION &&
                    base.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                ) {
                    Log.w(LOG_TAG, "Skipped ${spec.fileName}: camera permission is already granted")
                    continue
                }
                val fileName = if (variant.folder.isEmpty()) spec.fileName
                    else spec.fileName.replace("_light.png", ".png")
                try {
                    val dark = variant.dark || spec.dark
                    if (variant.folder.isNotEmpty()) compose.runOnUiThread {
                        base.resources.updateConfiguration(configurationFor(dark), base.resources.displayMetrics)
                    }
                    captureScreen(spec, dark, File(outputDir, fileName))
                } catch (failure: Throwable) {
                    Log.e(LOG_TAG, "Could not capture $fileName", failure)
                    failures += "$fileName (${failure.javaClass.simpleName}: ${failure.message?.lineSequence()?.firstOrNull()})"
                } finally {
                    // A fresh composition and session for the next screen, even after a failure.
                    runCatching {
                        compose.runOnUiThread {
                            activeSliceSpec = null
                            activeSession = null
                        }
                        compose.waitForIdle()
                    }
                    runCatching {
                        compose.runOnUiThread {
                            stores.forEach { it.clear() }
                            stores.clear()
                        }
                    }
                }
            }
        } finally {
            compose.runOnUiThread {
                base.resources.updateConfiguration(previousConfiguration, base.resources.displayMetrics)
            }
            cleanupSnapshots(appearance, previousAppearance)
            if (!wasSeen) base.getSharedPreferences("olive_walkthrough_visits", Context.MODE_PRIVATE)
                .edit().remove(sha256Hex("walkthrough:initial:snapshot-user")).commit()
        }
        assertTrue("Screens not captured: ${failures.joinToString("; ")}", failures.isEmpty())
    }

    private fun captureScreen(spec: SliceSnapshotSpec, dark: Boolean, output: File) {
        val appearance = compose.activity.getSharedPreferences("olive_appearance", Context.MODE_PRIVATE)
        val session = createOfflineSession(compose.activity, appearance, dark)
        compose.runOnUiThread {
            configureSession(session, spec.role, spec.screen, spec.page)
            if (spec.target == SliceTarget.COVER_NEWS) {
                session.runtime.state.coverType = CoverType.NEWS
                session.runtime.state.deliveryAddress = DeliveryAddress(city = "Toronto", province = "ON")
            } else if (spec.screen == SessionScreen.Cover) {
                session.runtime.state.coverType = CoverType.FITNESS
            }
            activeSession = session
            activeSliceSpec = spec
        }
        compose.waitForIdle()
        android.os.SystemClock.sleep(spec.settleMs)
        compose.waitForIdle()
        seedPostLaunchSyntheticState(session, spec.target)
        openRequestedSection(spec.target)
        compose.waitForIdle()
        android.os.SystemClock.sleep(350)
        compose.waitForIdle()
        val dialog = spec.target in setOf(SliceTarget.VOICE_CALL, SliceTarget.VIDEO_CALL, SliceTarget.INCOMING_CALL)
        val node = if (dialog) compose.onNode(isDialog()) else compose.onRoot()
        val bitmap = node.captureToImage().asAndroidBitmap()
        output.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    }

    @Composable
    private fun SnapshotScreen(target: SliceTarget, session: SessionViewModel) {
        when (target) {
            SliceTarget.AUTH_SIGNIN -> Credentials(session, create = false)
            SliceTarget.HOME -> OliveRoot(session)
            SliceTarget.SAFETY_PLAN,
            SliceTarget.NOTES,
            SliceTarget.MESSAGES,
            SliceTarget.HOTLINES,
            SliceTarget.HELPER,
            SliceTarget.SETTINGS,
            SliceTarget.SUPPORT_CHAT_STAFF_AWAY,
            SliceTarget.DOCUMENTS,
            SliceTarget.CAMERA_PERMISSION,
            SliceTarget.LOCATION,
            SliceTarget.PROFILE,
            SliceTarget.CONTACTS,
            SliceTarget.ACTIVITY,
            SliceTarget.STAFF_HELP,
            SliceTarget.WALKTHROUGH,
            -> SafeArea(session, exit = {})
            SliceTarget.VOICE_CALL -> ActiveCallDialog(
                state = VoipSessionState.Active(
                    call = syntheticCall(VoipMedia.AUDIO),
                    microphoneMuted = false,
                    speakerEnabled = false,
                    remoteParticipantCount = 1,
                ),
                currentUid = "caller-1",
                onMute = {}, onSpeaker = {}, onFinish = {}, onMinimize = {}, onQuickExit = {},
            )
            SliceTarget.VIDEO_CALL -> ActiveCallDialog(
                state = VoipSessionState.Active(
                    call = syntheticCall(VoipMedia.VIDEO),
                    microphoneMuted = false,
                    speakerEnabled = true,
                    remoteParticipantCount = 1,
                    video = VoipVideoState(
                        cameraEnabled = true,
                        canFlip = true,
                        local = selfFeed,
                        remote = listOf(VoipRemoteParticipant("user-2", remoteFeed)),
                    ),
                ),
                currentUid = "caller-1",
                onMute = {}, onSpeaker = {}, onFinish = {}, onMinimize = {}, onQuickExit = {},
                onCamera = {},
            )
            SliceTarget.INCOMING_CALL -> IncomingCallDialog(
                invitation = VoipInvitation(
                    callId = "snapshot-call-2",
                    callerId = "caller-1",
                    name = "Safe Contact",
                    status = VoipParticipantStatus.PENDING,
                    media = VoipMedia.VIDEO,
                ),
                onAccept = {},
                onDecline = {},
                onQuickExit = {},
                onAcceptAudioOnly = {},
            )
            SliceTarget.COVER_NEWS -> NewsCover(session)
            SliceTarget.COVER_FITNESS,
            SliceTarget.NUTRITION,
            SliceTarget.GOALS,
            SliceTarget.COACH,
            SliceTarget.OUTDOOR_WORKOUT,
            -> FitnessCover(session)
            SliceTarget.SAFE_CONTACT -> SafeContactArea(session, exit = {})
            SliceTarget.STAFF, SliceTarget.STAFF_ON_SHIFT -> StaffPortal(session)
            SliceTarget.ADMIN -> AdminPortal(session)
            // The offline portal never loads alerts, so the response screen receives synthetic ones.
            SliceTarget.ADMIN_EMERGENCY, SliceTarget.ADMIN_EMERGENCY_RESOLVED -> EmergencyResponseScreen(
                session = session,
                alerts = syntheticAlerts,
                error = null,
                onBack = {},
                onTrack = {},
            )
            SliceTarget.ADMIN_ACCOUNTS -> AdminAccounts(session, onBack = {}, onCreate = {}, onDelete = {})
            SliceTarget.ONBOARDING -> ProfileSetup(session)
        }
    }

    /** Taps through to screens that are only reachable from inside another screen. */
    private fun openRequestedSection(target: SliceTarget) {
        fun text(id: Int) = compose.activity.getString(id)
        fun openTab(id: Int) {
            // The tab bar only scrolls at large text sizes.
            compose.onNodeWithContentDescription(text(id)).apply { runCatching { performScrollTo() } }.performClick()
            compose.waitForIdle()
        }
        when (target) {
            SliceTarget.NUTRITION -> openTab(R.string.nutrition)
            SliceTarget.COACH -> openTab(R.string.fitness_coach_tab)
            SliceTarget.OUTDOOR_WORKOUT -> {
                openTab(R.string.activity)
                compose.onNodeWithTag("fitness_activity")
                    .performScrollToNode(hasText(text(R.string.fitness_start_outdoor_workout)))
            }
            SliceTarget.GOALS -> {
                val edit = hasText(text(R.string.edit_fitness_goals))
                compose.onNodeWithTag("fitness_home").performScrollToNode(edit)
                compose.onNode(edit and hasClickAction()).performClick()
            }
            SliceTarget.ADMIN_EMERGENCY_RESOLVED ->
                compose.onNode(hasText(text(R.string.emergency_response_resolved)) and hasClickAction()).performClick()
            else -> Unit
        }
    }

    private fun createOfflineSession(
        base: ComponentActivity,
        appearance: android.content.SharedPreferences,
        dark: Boolean,
    ): SessionViewModel {
        lateinit var session: SessionViewModel
        compose.runOnUiThread {
            appearance.edit().putString("appearance", if (dark) "DARK" else "LIGHT").commit()
            val store = ViewModelStore().also { stores += it }
            val factory = object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    SessionViewModel(base.application, localMode = true) as T
            }
            session = ViewModelProvider(store, factory)[SessionViewModel::class.java]
        }
        compose.waitUntil(15_000) {
            var ready = false
            compose.runOnUiThread { ready = !session.busy }
            ready
        }
        return session
    }

    private fun configureSession(
        session: SessionViewModel,
        role: AccountRole,
        screen: SessionScreen,
        page: SafePage,
    ) {
        val uid = "snapshot-${role.name.lowercase()}"
        session.runtime.enrollment = DeviceEnrollment(uid, "", role)
        session.runtime.state.accountRole = role
        session.runtime.pinAuthorizedUid = uid
        session.runtime.pinAuthorizedEpoch = session.runtime.epoch
        session.runtime.state.coverUsername = "sample_user"
        session.runtime.state.profile = UserProfile(
            username = "sample_user",
            fullName = "Sample Person",
            role = role,
            address = DeliveryAddress(city = "Toronto", province = "ON"),
        )
        session.runtime.state.screen = screen
        session.runtime.state.page = page
    }

    private fun seedPostLaunchSyntheticState(session: SessionViewModel, target: SliceTarget) {
        val now = System.currentTimeMillis()
        when (target) {
            SliceTarget.NOTES -> compose.runOnUiThread {
                session.runtime.state.privateEntries = listOf(
                    PrivateEntry(
                        id = "snapshot-note-1",
                        timestamp = now - 3_600_000L,
                        updatedAt = now - 1_800_000L,
                        kind = PrivateEntryKind.Note,
                        title = "Emergency folder checklist",
                        body = "Synthetic private details kept hidden on summary cards.",
                        pinned = true,
                    ),
                    PrivateEntry(
                        id = "snapshot-incident-1",
                        timestamp = now - 86_400_000L,
                        updatedAt = now - 86_400_000L,
                        kind = PrivateEntryKind.Incident,
                        title = "Evening check-in record",
                        body = "Synthetic incident description for offline preview testing.",
                        incidentDate = "2026-12-22",
                        incidentTime = "19:30",
                        incidentLocation = "Toronto, ON",
                    ),
                )
            }
            SliceTarget.MESSAGES -> compose.runOnUiThread {
                val uid = "snapshot-user"
                session.runtime.state.friends = listOf(
                    Friend(friendshipId = "friend-1", uid = "contact-1", username = "alex_safe"),
                )
                session.runtime.state.conversations = listOf(
                    ChatConversation(
                        id = "conv-direct-1",
                        friendshipId = "friend-1",
                        participantIds = listOf(uid, "contact-1"),
                        participantUsernames = mapOf(uid to "sample_user", "contact-1" to "alex_safe"),
                        lastMessage = "Checking in safely",
                        updatedAt = now - 600_000L,
                        lastSenderUid = "contact-1",
                        type = "DIRECT",
                    ),
                    ChatConversation(
                        id = "conv-support-1",
                        friendshipId = "",
                        participantIds = listOf(uid, "staff-1"),
                        participantUsernames = mapOf(uid to "sample_user", "staff-1" to "support_staff"),
                        lastMessage = "Support specialist connected",
                        updatedAt = now - 3_600_000L,
                        lastSenderUid = "staff-1",
                        type = "SUPPORT",
                        ownerUid = uid,
                        staffUid = "staff-1",
                        ticketSequence = 14L,
                    ),
                )
            }
            SliceTarget.SAFE_CONTACT -> compose.runOnUiThread {
                session.runtime.state.friends = listOf(
                    Friend(friendshipId = "sc-friend-1", uid = "owner-1", username = "maya_user"),
                )
            }
            SliceTarget.STAFF, SliceTarget.STAFF_ON_SHIFT -> compose.runOnUiThread {
                if (target == SliceTarget.STAFF_ON_SHIFT) session.staffShift.startShift(now + 8 * 3_600_000L)
                val uid = "snapshot-staff"
                session.runtime.state.conversations = listOf(
                    ChatConversation(
                        id = "staff-ticket-1",
                        friendshipId = "",
                        participantIds = listOf("user-1", uid),
                        participantUsernames = mapOf("user-1" to "case_user", uid to "sample_user"),
                        lastMessage = "Waiting for guidance",
                        updatedAt = now - 900_000L,
                        lastSenderUid = "user-1",
                        type = "SUPPORT",
                        ownerUid = "user-1",
                        staffUid = uid,
                        ticketSequence = 42L,
                    ),
                )
            }
            SliceTarget.ADMIN_ACCOUNTS -> compose.runOnUiThread {
                session.runtime.state.adminAccounts = listOf(
                    syntheticAccount("account-1", "sample_user", AccountRole.USER, "Sample Person"),
                    syntheticAccount("account-2", "sample_contact", AccountRole.SAFE_CONTACT, "Sample Contact"),
                    syntheticAccount("account-3", "sample_staff", AccountRole.STAFF, "Sample Staff"),
                    syntheticAccount("account-4", "sample_admin", AccountRole.ADMIN, "Sample Admin"),
                )
            }
            SliceTarget.SUPPORT_CHAT_STAFF_AWAY -> {
                val uid = "snapshot-user"
                val chat = ChatConversation(
                    id = "conv-support-away",
                    friendshipId = "",
                    participantIds = listOf(uid, "staff-1"),
                    participantUsernames = mapOf(uid to "sample_user", "staff-1" to "support_staff"),
                    lastMessage = "I will be back tomorrow",
                    updatedAt = now - 900_000L,
                    lastSenderUid = "staff-1",
                    type = "SUPPORT",
                    ownerUid = uid,
                    staffUid = "staff-1",
                    ticketSequence = 15L,
                    staffClockedOutAt = now - 600_000L,
                )
                compose.runOnUiThread {
                    session.runtime.state.conversations = listOf(chat)
                    session.messages.openConversation(chat)
                }
                compose.waitForIdle()
                compose.runOnUiThread {
                    session.runtime.state.chatMessages = listOf(
                        ChatMessage("snapshot-message-1", uid, "sample_user", "Can we talk about my plan?", now - 1_200_000L),
                        ChatMessage("snapshot-message-2", "staff-1", "support_staff", "I will be back tomorrow", now - 900_000L),
                    )
                    session.runtime.state.chatQuickExitHintVisible = false
                }
            }
            else -> Unit
        }
    }

    private fun syntheticAccount(uid: String, username: String, role: AccountRole, fullName: String) =
        AdminAccountSummary(
            uid = uid,
            username = username,
            role = role,
            fullName = fullName,
            email = "$username@example.test",
            phone = "",
            profileComplete = true,
            protected = false,
        )

    private fun cleanupSnapshots(
        appearance: android.content.SharedPreferences,
        previousAppearance: String?,
    ) {
        compose.runOnUiThread {
            activeSpec = null
            activeSliceSpec = null
            activeSession = null
            stores.forEach { it.clear() }
            stores.clear()
            appearance.edit().apply {
                if (previousAppearance == null) remove("appearance") else putString("appearance", previousAppearance)
            }.commit()
        }
    }
}
