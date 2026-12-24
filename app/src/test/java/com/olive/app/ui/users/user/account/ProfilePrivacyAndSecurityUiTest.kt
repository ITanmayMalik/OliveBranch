package com.olive.app.ui.users.user.account

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ProfilePrivacyAndSecurityUiTest {
    @get:Rule val compose = createComposeRule()

    private val profile = UserProfile(
        username = "fixture_user", fullName = "Sample Person", dob = "1994-03-02",
        email = "sample@example.invalid", affectedNames = "Private Name A", abuserName = "Private Name B",
        situation = "Private situation", address = DeliveryAddress(line1 = "1 Example Road", city = "Halifax", province = "NS"),
        contacts = listOf(SafeContact(id = "contact", name = "Sample Contact")), role = AccountRole.USER,
    )

    @Test
    fun completenessUsesOnlyFieldsRelevantToEachRole() {
        val full = profileCompleteness(profile)
        assertEquals(5, full.size)
        assertEquals(true, full.all { it.second })
        val blank = profileCompleteness(UserProfile())
        assertEquals(5, blank.size)
        assertEquals(false, blank.any { it.second })
        val partial = profileCompleteness(profile.copy(email = " ", contacts = emptyList()))
        assertEquals(false, partial.toMap()[R.string.profile_field_email])
        assertEquals(false, partial.toMap()[R.string.profile_field_contact])
        for (role in listOf(AccountRole.SAFE_CONTACT, AccountRole.STAFF, AccountRole.ADMIN)) {
            val fields = profileCompleteness(profile.copy(role = role)).toMap()
            assertEquals(setOf(R.string.profile_field_name, R.string.profile_field_birthday, R.string.profile_field_email), fields.keys)
        }
    }

    @Test
    fun privateDetailsHideOnRequestPauseAndPageRecreation() {
        createUiTestSession(localMode = true).use { handle ->
            val owner = object : LifecycleOwner {
                private val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
                override val lifecycle: Lifecycle get() = registry
            }
            var showPage by mutableStateOf(true)
            compose.setContent {
                OliveUiTestHost {
                    CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                        if (showPage) SafeProfileScreen(handle.session, profile, {})
                    }
                }
            }
            fun assertHidden() {
                compose.onNodeWithText("Private Name A", useUnmergedTree = true).assertDoesNotExist()
                compose.onNodeWithText("Private situation", useUnmergedTree = true).assertDoesNotExist()
            }
            fun reveal() {
                compose.onNodeWithTag("profile_private_show").performScrollTo().performClick()
                compose.onNodeWithText("Private Name A", useUnmergedTree = true).assertExists()
                compose.onNodeWithText("Private situation", useUnmergedTree = true).assertExists()
            }
            assertHidden()
            reveal()
            compose.onNodeWithTag("profile_private_hide").performScrollTo().performClick()
            assertHidden()
            reveal()
            compose.runOnIdle { (owner.lifecycle as LifecycleRegistry).currentState = Lifecycle.State.STARTED }
            assertHidden()
            compose.runOnIdle { (owner.lifecycle as LifecycleRegistry).currentState = Lifecycle.State.RESUMED }
            reveal()
            compose.runOnIdle { showPage = false }
            compose.runOnIdle { showPage = true }
            assertHidden()
            compose.onNodeWithTag("profile_private_show").assertExists()
        }
    }

    @Test
    fun checkupLinksOpenTheRelevantSettingsTabs() {
        createUiTestSession(localMode = true).use { handle ->
            var page by mutableStateOf<SafePage?>(null)
            compose.setContent {
                OliveUiTestHost {
                    SafeProfileScreen(handle.session, profile, { page = it })
                }
            }
            val links = mapOf(
                "pin" to SettingsCategory.Password,
                "biometrics" to SettingsCategory.Profile,
                "recovery" to SettingsCategory.Password,
                "cover" to SettingsCategory.Profile,
                "captures" to SettingsCategory.Privacy,
                "notifications" to SettingsCategory.Permissions,
                "permissions" to SettingsCategory.Permissions,
            )
            for ((id, tab) in links) {
                compose.onNodeWithTag("profile_check_$id").performScrollTo().performClick()
                compose.runOnIdle {
                    assertEquals(SafePage.Settings, page)
                    assertEquals(tab, SettingsTabRequest.take())
                    assertEquals(null, SettingsTabRequest.take())
                    page = null
                }
            }
        }
    }
}
