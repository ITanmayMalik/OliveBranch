package com.olive.app.ui.users.staff

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.safety.SafetyConsultation
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class StaffDashboardUiDeepTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun staffPortalNavigatesSafetyConsultationsAndAvailability() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.STAFF, screen = SessionScreen.Safe, localMode = true).use { handle ->
            val session = handle.session
            session.safetyPlans.consultations = listOf(
                SafetyConsultation(
                    ownerUid = "user-1",
                    ownerName = "Riley",
                    conversationId = "conv-1",
                    staffUid = session.coverAccountId ?: "staff-1",
                    staffName = "Jordan",
                    ticketNumber = 7L,
                ),
                SafetyConsultation(
                    ownerUid = "user-2",
                    ownerName = "Morgan",
                    conversationId = "",
                    staffUid = "",
                    staffName = "",
                    ticketNumber = -1L,
                ),
            )

            compose.setContent {
                OliveUiTestHost {
                    StaffPortal(session)
                }
            }
            compose.mainClock.advanceTimeBy(250)

            compose.mainClock.autoAdvance = true
            compose.onNodeWithText(context.getString(R.string.safety_inbox)).performScrollTo()
            compose.mainClock.autoAdvance = false
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithText(context.getString(R.string.safety_inbox)).performClick()
            compose.mainClock.advanceTimeBy(300)

            compose.onNodeWithTag("safety_staff_available").assertExists()
            compose.onNodeWithTag("safety_staff_available").performClick()
            compose.mainClock.advanceTimeBy(200)

            compose.onNodeWithText("Consult Ticket #7").assertExists()
            compose.onNodeWithTag("safety_consultation_user-1").performClick()
            compose.mainClock.advanceTimeBy(300)

            compose.onNodeWithTag("complete_safety_consultation").performClick()
            compose.mainClock.advanceTimeBy(200)
            compose.onNodeWithText(context.getString(R.string.cancel)).performClick()
            compose.mainClock.advanceTimeBy(200)
        }
    }

    @Test
    fun staffHubOpensSectionsFromTilesAndKeepsTheMenuOffTheHub() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.STAFF, screen = SessionScreen.Portal, localMode = true).use { handle ->
            compose.setContent { OliveUiTestHost { StaffPortal(handle.session) } }
            compose.mainClock.advanceTimeBy(250)
            compose.onNodeWithTag("staff_quick_menu_toggle").assertDoesNotExist()
            listOf("staff_tab_messages", "staff_tab_resources", "staff_tab_map").forEach {
                compose.onNodeWithTag(it).assertExists()
            }

            compose.mainClock.autoAdvance = true
            compose.onNodeWithTag("staff_tab_plans").performScrollTo()
            compose.mainClock.autoAdvance = false
            compose.onNodeWithTag("staff_tab_plans").performClick()
            compose.mainClock.advanceTimeBy(300)
            // No tab bar follows staff into a section: Back is the way to the hub.
            compose.onNodeWithTag("staff_tab_messages").assertDoesNotExist()
            compose.onNodeWithTag("staff_quick_menu_toggle").performClick()
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("staff_menu_helper").assertExists()
            compose.onNodeWithTag("staff_menu_settings").assertExists()
            compose.onNodeWithTag("staff_menu_messages").assertDoesNotExist()
            compose.onNodeWithTag("staff_quick_menu_toggle").performClick()
            compose.mainClock.advanceTimeBy(300)

            compose.onNodeWithText(context.getString(R.string.safety_back)).performClick()
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("staff_tab_plans").assertExists()
        }
    }

    @Test
    fun adminRoleShowsAssignedAndWaitingConsultationGroups() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.ADMIN, screen = SessionScreen.Safe, localMode = true).use { handle ->
            val session = handle.session
            session.safetyPlans.consultations = listOf(
                SafetyConsultation("u1", "A", "c1", "s1", "Alex Staff", 11L),
                SafetyConsultation("u2", "B", "c2", "", "", 12L),
            )
            compose.setContent {
                OliveUiTestHost {
                    SafetyConsultations(session, onBack = {})
                }
            }
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithText("Consult Ticket #11").assertExists()
            compose.onNodeWithText("Consult Ticket #12").assertExists()
        }
    }

    @Test
    fun failedChatLoadOffersRetryInsteadOfCaughtUp() {
        var retries = 0
        compose.setContent {
            OliveUiTestHost {
                StaffQueueSection(
                    items = emptyList(), now = 0L, loading = false, disconnected = false,
                    onReconnect = {}, onChat = {}, onPlan = {}, loadFailed = true, onRetry = { retries++ },
                )
            }
        }
        compose.onNodeWithText(context.getString(R.string.staff_queue_empty_title)).assertDoesNotExist()
        compose.onNodeWithTag("staff_queue_retry").performClick()
        assertEquals(1, retries)
    }

    @Test
    fun loadingQueueNeverClaimsToBeCaughtUp() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OliveUiTestHost {
                StaffQueueSection(
                    items = emptyList(), now = 0L, loading = true, disconnected = false,
                    onReconnect = {}, onChat = {}, onPlan = {},
                )
            }
        }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText(context.getString(R.string.staff_queue_empty_title)).assertDoesNotExist()
    }

    @Test
    fun unreadMarkStaysAsTextWhenTextIsLarge() {
        val chat = ChatConversation(
            id = "c1", friendshipId = "c1", participantIds = listOf("owner", "staff"),
            participantUsernames = emptyMap(), type = "SUPPORT",
        )
        compose.setContent {
            OliveUiTestHost {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                    StaffQueueSection(
                        items = listOf(
                            StaffQueueItem("c1", StaffQueueReason.WaitingForReply, chat, unread = true),
                        ),
                        now = 0L, loading = false, disconnected = false,
                        onReconnect = {}, onChat = {}, onPlan = {},
                    )
                }
            }
        }
        compose.onNodeWithText(
            context.getString(R.string.staff_queue_unread), substring = true, useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun availabilitySwitchIsHiddenWhileClockedOut() {
        compose.mainClock.autoAdvance = false
        createUiTestSession(role = AccountRole.STAFF, screen = SessionScreen.Safe, localMode = true).use { handle ->
            val session = handle.session
            session.staffShift.startShift(System.currentTimeMillis() + 5 * 60_000L)
            session.staffShift.clockOut()
            assertTrue(session.staffShift.uiState.value.clockedOutAt > 0L)
            compose.setContent {
                OliveUiTestHost {
                    SafetyConsultations(session, onBack = {}, keepListOnExit = true)
                }
            }
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithTag("safety_staff_available").assertDoesNotExist()
        }
    }
}
