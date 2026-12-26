package com.olive.app.ui

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.scrollClearOfCornerButtons
import com.olive.app.security.DeviceEnrollment
import com.olive.app.ui.shared.OliveTheme
import com.olive.app.ui.users.admin.AdminPortal
import com.olive.app.ui.users.safecontact.SafeContactArea
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.staff.StaffPortal
import com.olive.app.ui.users.user.dashboard.SafeArea
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Runs only synthetic, offline sessions on the emulator. */
class UiRefreshRoleSmokeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var current by mutableStateOf<SessionViewModel?>(null)
    private val stores = mutableListOf<ViewModelStore>()

    private fun runRoles(dark: Boolean = false, small: Boolean = false, large: Boolean = false, arabic: Boolean = false) {
        val base = compose.activity
        val config = Configuration(base.resources.configuration).apply {
            if (dark) uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            else uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
            fontScale = if (large) 2f else 1f
            if (small) screenWidthDp = 360
            if (arabic) setLocale(Locale("ar"))
        }
        // Keep the Activity in the context chain so Compose can find its result registry and back owner.
        val localized = android.view.ContextThemeWrapper(base, 0).apply { applyOverrideConfiguration(config) }
        val appearance = base.getSharedPreferences("olive_appearance", android.content.Context.MODE_PRIVATE)
        val previousAppearance = appearance.getString("appearance", null)
        appearance.edit().putString("appearance", if (dark) "DARK" else "LIGHT").commit()
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides config,
                LocalDensity provides Density(density.density, config.fontScale),
                LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                OliveTheme {
                    Box(Modifier.widthIn(max = if (small) 360.dp else 640.dp)) {
                        current?.let { session ->
                            key(session) {
                                when (session.accountRole) {
                                    AccountRole.USER -> SafeArea(session, {})
                                    AccountRole.SAFE_CONTACT -> SafeContactArea(session, {})
                                    AccountRole.STAFF -> StaffPortal(session)
                                    AccountRole.ADMIN -> AdminPortal(session)
                                }
                            }
                        }
                    }
                }
            }
        }
        try {
            for (role in AccountRole.entries) {
                lateinit var session: SessionViewModel
                compose.runOnUiThread {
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
                compose.runOnUiThread {
                    val uid = "smoke-${role.name.lowercase()}"
                    session.runtime.enrollment = DeviceEnrollment(uid, "", role)
                    session.runtime.state.accountRole = role
                    session.runtime.pinAuthorizedUid = uid
                    session.runtime.pinAuthorizedEpoch = session.runtime.epoch
                    session.runtime.state.coverUsername = "sample_user"
                    session.runtime.state.profile = UserProfile(username = "sample_user", fullName = "Sample Person", role = role)
                    session.runtime.state.screen = if (role == AccountRole.USER || role == AccountRole.SAFE_CONTACT) SessionScreen.Safe else SessionScreen.Portal
                    session.runtime.state.page = SafePage.Home
                    current = session
                }
                compose.waitForIdle()
                fun clickTag(tag: String) {
                    compose.scrollClearOfCornerButtons(compose.onNodeWithTag(tag)).assertHasClickAction().performClick()
                    compose.waitForIdle()
                }
                fun visit(tag: String, page: SafePage) {
                    clickTag(tag)
                    compose.runOnIdle { assertEquals(page, session.page) }
                    if (role == AccountRole.USER) {
                        compose.onNodeWithTag("safe_home_content").assertDoesNotExist()
                        compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertHasClickAction()
                    }
                    compose.runOnIdle { session.navigation.back() }
                    compose.waitForIdle()
                    compose.runOnIdle { assertEquals(SafePage.Home, session.page) }
                    if (role == AccountRole.USER) compose.onNodeWithTag("safe_home_content").assertIsDisplayed()
                }
                fun clickLabel(id: Int) {
                    compose.onNodeWithText(localized.getString(id)).performScrollTo().assertHasClickAction().performClick()
                    // Register the destination's back handler before dispatching a system Back.
                    compose.waitForIdle()
                    val dashboardMarker = if (role == AccountRole.STAFF) "staff_shift_status" else "admin_tab_map"
                    compose.onNodeWithTag(dashboardMarker).assertDoesNotExist()
                    compose.runOnUiThread { base.onBackPressedDispatcher.onBackPressed() }
                    compose.waitForIdle()
                    compose.onNodeWithTag(dashboardMarker).assertExists()
                }
                when (role) {
                    AccountRole.USER -> {
                        compose.onNodeWithTag("quick_exit").assertIsDisplayed().assertHasClickAction()
                        compose.onNodeWithTag("support_emergency").assertIsEnabled()
                        compose.onNodeWithTag("safe_home_content").assertIsDisplayed()
                        visit("safe_safety_plan", SafePage.SafetyPlan)
                        visit("support_hotlines", SafePage.Hotlines)
                        visit("safe_notes", SafePage.Notes)
                        visit("safe_documents", SafePage.Documents)
                        visit("safe_messages", SafePage.Messages)
                        visit("safe_profile", SafePage.Profile)
                        visit("home_settings_row", SafePage.Settings)
                        clickTag("support_menu_toggle")
                        compose.onNodeWithTag("support_action_list").assertIsDisplayed()
                        compose.onNodeWithTag("support_emergency").assertIsEnabled()
                        visit("support_contacts", SafePage.Contacts)
                    }
                    AccountRole.SAFE_CONTACT -> {
                        for ((tag, page) in listOf("notes" to SafePage.Notes, "messages" to SafePage.Messages,
                            "safety_plan" to SafePage.SafetyPlan, "documents" to SafePage.Documents)) {
                            visit("safe_contact_$tag", page)
                        }
                    }
                    AccountRole.STAFF -> {
                        compose.onNodeWithTag("staff_shift_status").performScrollTo().assertExists()
                        clickLabel(R.string.safety_inbox)
                        clickLabel(R.string.support_conversations)
                        clickLabel(R.string.organization_live_map)
                    }
                    AccountRole.ADMIN -> {
                        clickLabel(R.string.safety_inbox)
                        clickLabel(R.string.accounts)
                        clickLabel(R.string.admin_staff_management)
                        clickLabel(R.string.organization_live_map)
                    }
                }
            }
        } finally {
            compose.runOnUiThread {
                current = null
                stores.forEach { it.clear() }
                stores.clear()
                appearance.edit().apply {
                    if (previousAppearance == null) remove("appearance") else putString("appearance", previousAppearance)
                }.commit()
            }
        }
    }

    @Test fun light() = runRoles()
    @Test fun dark() = runRoles(dark = true)
    @Test fun smallWithLargeText() = runRoles(small = true, large = true)
    @Test fun arabicRtl() = runRoles(small = true, arabic = true)
}
