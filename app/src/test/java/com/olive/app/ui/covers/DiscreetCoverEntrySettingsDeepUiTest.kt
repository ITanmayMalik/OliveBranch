package com.olive.app.ui.covers

import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onNodeWithText
import com.olive.app.R
import android.app.Application
import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.CoverType
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class DiscreetCoverEntrySettingsDeepUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun coverSettingsAndDiscreetOliveHandleValidationSaveEntryAndEmergency() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Cover, localMode = true).use { handle ->
            val session = handle.session
            session.runtime.state.coverFullName = "Jordan Cover"
            session.runtime.state.coverDob = "1992-03-14"
            session.runtime.state.deliveryAddress = DeliveryAddress(city = "Edmonton")
            var backed = 0
            var opened = 0
            var emergency = 0

            compose.setContent {
                OliveUiTestHost(privateDesign = false) {
                    CoverSettingsPage(session, onBack = { backed++ })
                    DiscreetCoverEntry(
                        enabled = true,
                        onOpen = { opened++ },
                        onEmergency = { emergency++ },
                        onEmergencyFeedback = {},
                    )
                }
            }
            compose.mainClock.advanceTimeBy(250)

            // Trigger validation shake on blank full name, then fill valid name and save
            compose.onNodeWithTag("cover_full_name").performTextReplacement("")
            compose.onNodeWithTag("cover_save_settings").performClick()
            compose.mainClock.advanceTimeBy(150)

            compose.onNodeWithTag("cover_full_name").performTextReplacement("Updated Cover Name")
            compose.onNodeWithTag("cover_save_settings").performClick()
            compose.mainClock.advanceTimeBy(200)

            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("discreet_cover_olive"))[0]
                .performSemanticsAction(SemanticsActions.OnClick)
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag("discreet_cover_olive"))[1]
                .performSemanticsAction(SemanticsActions.OnLongClick)
            compose.mainClock.advanceTimeBy(150)

            CoverLauncher.ensureStudioLauncher(context)
            CoverLauncher.apply(context, CoverType.NEWS, AccountRole.USER)
            CoverLauncher.apply(context, CoverType.FITNESS, AccountRole.USER)
            CoverLauncher.apply(context, CoverType.ZEN, AccountRole.USER)
            for ((alias, expected) in mapOf(
                "ZenLauncher" to PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                "NewsLauncher" to PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                "FitnessLauncher" to PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            )) assertEquals(
                alias, expected,
                context.packageManager.getComponentEnabledSetting(
                    ComponentName(context.packageName, "${context.packageName}.$alias"),
                ),
            )
            CoverLauncher.apply(context, CoverType.NEWS, AccountRole.SAFE_CONTACT)
            CoverLauncher.apply(context, CoverType.NEWS, AccountRole.ADMIN)
            performEmergencyVibration(context)

            assertEquals(1, emergency)
        }
    }

    @Test
    fun signedOutCoverShowsALocalOnlyLoginThatNeverStoresThePassword() {
        context.getSharedPreferences("cover_guest", 0).edit().clear().commit()
        compose.setContent { OliveUiTestHost(privateDesign = false) { CoverGuestPanel() } }

        compose.onNodeWithTag("cover_guest_submit").performClick()
        compose.onNodeWithTag("cover_guest_profile").assertDoesNotExist()
        compose.onNodeWithTag("cover_guest_mode_create", useUnmergedTree = true).assertExists()
        compose.onNodeWithText(context.getString(R.string.create_account)).performClick()
        compose.onNodeWithTag("cover_guest_name").performTextInput("Jordan Lee")
        compose.onNodeWithTag("cover_guest_email").performTextInput("jordan@example.com")
        compose.onNodeWithTag("cover_guest_password").performTextInput("not-kept-123")
        compose.onNodeWithTag("cover_guest_submit").performClick()

        compose.onNodeWithTag("cover_guest_profile").assertExists()
        val saved = context.getSharedPreferences("cover_guest", 0).all.values
        assertEquals(setOf("Jordan Lee", "jordan@example.com"), saved.toSet())
        compose.onNodeWithTag("cover_guest_sign_out").performClick()
        compose.onNodeWithTag("cover_guest_sign_out_cancel").performClick()
        compose.onNodeWithTag("cover_guest_profile").assertExists()
        compose.onNodeWithTag("cover_guest_sign_out").performClick()
        compose.onNodeWithTag("cover_guest_sign_out_confirm").performClick()
        compose.onNodeWithTag("cover_guest_profile").assertDoesNotExist()
        compose.onNodeWithTag("cover_guest_submit").assertExists()

        // Signing back in with the same email brings the name back and still keeps no password.
        compose.onNodeWithTag("cover_guest_email").performTextReplacement("jordan@example.com")
        compose.onNodeWithTag("cover_guest_password").performTextInput("anything")
        compose.onNodeWithTag("cover_guest_submit").performClick()
        compose.onNodeWithText("Jordan Lee").assertExists()
        assertEquals(
            setOf("Jordan Lee", "jordan@example.com"),
            context.getSharedPreferences("cover_guest", 0).all.values.toSet(),
        )
    }

    @Test
    fun newCoverAccountNeedsAValidEmailAndALongEnoughPassword() {
        context.getSharedPreferences("cover_guest", 0).edit().clear().commit()
        compose.setContent { OliveUiTestHost(privateDesign = false) { CoverGuestPanel() } }

        compose.onNodeWithText(context.getString(R.string.create_account)).performClick()
        compose.onNodeWithTag("cover_guest_name").performTextInput("Jordan Lee")
        compose.onNodeWithTag("cover_guest_email").performTextInput("jordan")
        compose.onNodeWithTag("cover_guest_password").performTextInput("short")
        compose.onNodeWithTag("cover_guest_submit").performClick()

        compose.onNodeWithTag("cover_guest_profile").assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.cover_acct_email_error)).assertExists()
        compose.onNodeWithText(context.getString(R.string.cover_acct_password_short)).assertExists()
        assertEquals(emptyMap<String, Any>(), context.getSharedPreferences("cover_guest", 0).all)
    }

    @Test
    fun signingOutOfACoverAccountOnlyHidesItUntilSignedInAgain() {
        context.getSharedPreferences("cover_guest", 0).edit().clear().commit()
        compose.setContent {
            OliveUiTestHost(privateDesign = false) {
                CoverGuestPanel("uid-1") { androidx.compose.material3.Text("Account details") }
            }
        }

        compose.onNodeWithText("Account details").assertExists()
        compose.onNodeWithTag("cover_guest_sign_out").performClick()
        compose.onNodeWithTag("cover_guest_sign_out_confirm").performClick()
        compose.onNodeWithText("Account details").assertDoesNotExist()

        compose.onNodeWithTag("cover_guest_email").performTextInput("jordan@example.com")
        compose.onNodeWithTag("cover_guest_password").performTextInput("anything")
        compose.onNodeWithTag("cover_guest_submit").performClick()
        compose.onNodeWithText("Account details").assertExists()
        assertEquals(emptyMap<String, Any>(), context.getSharedPreferences("cover_guest", 0).all
            .filterKeys { it != "signed_out" })
    }
}
