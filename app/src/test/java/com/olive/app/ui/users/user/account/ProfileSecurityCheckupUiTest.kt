// The safety check-up reports only what it knows, counts what needs attention, and rereads phone settings.
package com.olive.app.ui.users.user.account

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ProfileSecurityCheckupUiTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private val staff = UserProfile(username = "staff_fixture", fullName = "Staff Fixture", role = AccountRole.STAFF)

    private fun text(id: Int, vararg values: Any) = context.getString(id, *values)

    private fun notifications(enabled: Boolean) =
        shadowOf(context.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(enabled)

    private fun assertLine(id: String, part: String) =
        compose.onNodeWithTag("profile_check_$id").assertTextContains(part, substring = true)

    @Test
    fun otherRolesGetOnlyTheChecksThatApplyAndRecoveryNeverClaimsMoreThanItKnows() {
        notifications(true)
        createUiTestSession(role = AccountRole.STAFF, localMode = true).use { handle ->
            handle.session.runtime.state.passwordRecoveryEnrolled = null
            compose.setContent { OliveUiTestHost { ProfileSecurityCheckup(handle.session, staff) {} } }

            listOf("pin", "biometrics", "cover", "captures").forEach {
                compose.onNodeWithTag("profile_check_$it").assertDoesNotExist()
            }
            assertLine("recovery", text(R.string.profile_status_unknown))
            assertLine("recovery", text(R.string.profile_recovery_unknown))
            compose.onNodeWithTag("profile_check_attention").assertDoesNotExist()

            compose.runOnIdle { handle.session.runtime.state.passwordRecoveryEnrolled = false }
            assertLine("recovery", text(R.string.profile_status_attention))
            compose.onNodeWithText(text(R.string.profile_check_attention_count, 1)).assertExists()
            compose.onNodeWithText(text(R.string.profile_check_clear)).assertDoesNotExist()

            compose.runOnIdle { handle.session.runtime.state.passwordRecoveryEnrolled = true }
            assertLine("recovery", text(R.string.profile_status_good))
            compose.onNodeWithTag("profile_check_attention").assertDoesNotExist()
            compose.onNodeWithText(text(R.string.profile_check_clear)).assertExists()
        }
    }

    @Test
    fun blockedNotificationsAndMissingRecoveryAreBothCounted() {
        notifications(false)
        createUiTestSession(role = AccountRole.STAFF, localMode = true).use { handle ->
            handle.session.runtime.state.passwordRecoveryEnrolled = false
            compose.setContent { OliveUiTestHost { ProfileSecurityCheckup(handle.session, staff) {} } }

            assertLine("notifications", text(R.string.profile_notifications_off))
            compose.onNodeWithText(text(R.string.profile_check_attention_count, 2)).assertExists()
        }
    }

    @Test
    fun permissionsChangedInPhoneSettingsShowAfterReturning() {
        shadowOf(context).denyPermissions(
            Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
            override val lifecycle: Lifecycle get() = registry
        }
        createUiTestSession(role = AccountRole.STAFF, localMode = true).use { handle ->
            compose.setContent {
                OliveUiTestHost {
                    CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                        ProfileSecurityCheckup(handle.session, staff) {}
                    }
                }
            }
            assertLine("permissions", text(R.string.profile_permissions_count, 0, 3))

            compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
            // An approximate location alone counts as location access.
            shadowOf(context).grantPermissions(
                Manifest.permission.CAMERA, Manifest.permission.ACCESS_COARSE_LOCATION,
            )
            compose.runOnIdle { owner.registry.currentState = Lifecycle.State.RESUMED }
            assertLine("permissions", text(R.string.profile_permissions_count, 2, 3))
        }
    }
}
