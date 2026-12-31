package com.olive.app.ui.users.user.account

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.olive.app.data.account.AccountDevice
import com.olive.app.data.account.AccountRole
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class AccountDevicesUiTest {
    @get:Rule
    val compose = createComposeRule()
    private val here = AccountDevice("here", "Pixel 9", "APP", thisDevice = true)
    private val new = AccountDevice("new", "Chrome on Windows", "WEB", warn = true)

    @Test
    fun theListMarksThisDeviceAndOffersRemovalOnlyForOthers() {
        createUiTestSession(screen = SessionScreen.Safe).use { handle ->
            val state = handle.session.runtime.accountDevices
            state.devices = listOf(here, new, AccountDevice("key", keyOnly = true))
            compose.setContent { OliveUiTestHost { Column { AccountDevicesSection(handle.session) } } }
            compose.onNodeWithText("This device", substring = true).assertExists()
            compose.onNodeWithText("Unknown device", substring = true).assertExists()
            compose.onNodeWithTag("devices_remove_here").assertDoesNotExist()
            compose.onNodeWithTag("devices_remove_new").assertHeightIsAtLeast(48.dp)
                .assert(hasContentDescription("Remove Chrome on Windows"))
            compose.onNodeWithTag("devices_remove_new").performClick()
            assertEquals(new, state.removing)
        }
    }

    @Test
    fun theQuestionOpensOnlyOverTheOpenAppAndCanWait() {
        createUiTestSession(screen = SessionScreen.Cover, localMode = false).use { handle ->
            val session = handle.session
            val state = session.runtime.accountDevices
            state.devices = listOf(here, new)
            compose.setContent { OliveUiTestHost { AccountDeviceDialogs(session) } }
            compose.onNodeWithTag("devices_yes").assertDoesNotExist()
            compose.runOnIdle {
                session.runtime.pinAuthorizedUid = "owner"
                session.runtime.pinAuthorizedEpoch = session.runtime.epoch
                session.runtime.state.screen = SessionScreen.Safe
            }
            compose.waitForIdle()
            compose.onNodeWithTag("devices_yes").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            compose.onNodeWithText("Chrome on Windows", substring = true).assertIsDisplayed()
            compose.onNodeWithTag("devices_later").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("devices_yes").assertDoesNotExist()
            assertNull(state.question)
        }
    }

    @Test
    fun theLimitsAreSaidBeforeRemovalAndOnlyAUserIsToldAboutSos() {
        compose.setContent {
            OliveUiTestHost {
                Column {
                    RemoveDeviceText(AccountRole.USER)
                    SignedOutText(true, AccountRole.USER)
                }
            }
        }
        compose.onNodeWithText("must sign in again too", substring = true).assertExists()
        compose.onNodeWithText("cannot send an SOS", substring = true).assertExists()
        compose.onNodeWithText("may keep messages, files and chat keys", substring = true).assertExists()
        compose.onNodeWithText("could not sign in again", substring = true).assertExists()
    }

    @Test
    fun staffTextDoesNotMentionSos() {
        compose.setContent { OliveUiTestHost { Column { RemoveDeviceText(AccountRole.STAFF) } } }
        compose.onNodeWithText("SOS", substring = true).assertDoesNotExist()
    }
}
