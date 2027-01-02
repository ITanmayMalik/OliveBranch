package com.olive.app.ui.users.shared.safetyplan

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.safety.SafetyConsultation
import com.olive.app.data.safety.OpenedPlanSection
import com.olive.app.data.safety.PLAN_EMERGENCY_READ
import com.olive.app.data.safety.PlanAccessEntry
import com.olive.app.data.safety.SafetyChecklistItem
import com.olive.app.data.safety.SafetyField
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.SafetyPlanRepository
import com.olive.app.data.safety.writeSafetyChecklist
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.session.EmergencyAlert
import com.olive.app.ui.session.OrganizationPlanView
import com.olive.app.ui.users.admin.EmergencyResponseScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class PlanAccessLogUiTest {
    @get:Rule
    val compose = createComposeRule()

    private fun text(id: Int, vararg values: Any) = RuntimeEnvironment.getApplication().getString(id, *values)

    @Test
    fun theOwnerSeesWhoOpenedWhichSectionAndWhy() {
        var entries by mutableStateOf<List<PlanAccessEntry>?>(null)
        var failed by mutableStateOf(false)
        var retried = 0
        compose.setContent {
            OliveUiTestHost {
                PlanAccessLogContent(entries, failed, count = 3, onOlder = {}, onRetry = { retried++ }, onBack = {})
            }
        }
        failed = true
        compose.onNodeWithTag("plan_access_log").performScrollToNode(hasText(text(R.string.plan_access_retry)))
        compose.onNodeWithText(text(R.string.plan_access_retry)).performClick()
        assertEquals(1, retried)
        failed = false
        entries = emptyList()
        compose.onNodeWithTag("plan_access_log").performScrollToNode(hasText(text(R.string.plan_access_empty)))
        entries = listOf(
            PlanAccessEntry("3", "ada_admin", true, PLAN_EMERGENCY_READ, listOf("primary_travel"), "Checking the safe place", 9_000),
            PlanAccessEntry("2", "sam_staff", false, "EDIT", listOf("backup_grab"), "", 8_000),
            PlanAccessEntry("1", "sam_staff", false, "EDIT", listOf("backup_grab"), "", 7_000),
        )
        val list = compose.onNodeWithTag("plan_access_log")
        list.performScrollToNode(hasText(text(R.string.plan_access_reason, "Checking the safe place"), substring = true))
        list.performScrollToNode(hasTestTag("plan_access_2"))
        val bag = text(R.string.plan_access_section, text(R.string.safety_grab_heading), text(R.string.safety_backup))
        compose.onNodeWithText(text(R.string.plan_access_edit_times, bag, 2), substring = true).assertExists()
        compose.onNodeWithTag("plan_access_1").assertDoesNotExist()
        list.performScrollToNode(hasText(text(R.string.plan_access_older)))
    }

    @Test
    fun theEmergencyNoticeNamesTheAdministratorAndCanBeDismissed() {
        var dismissed = 0
        compose.setContent {
            OliveUiTestHost {
                EmergencyReadNoticeContent(
                    PlanAccessEntry("1", "ada_admin", true, PLAN_EMERGENCY_READ, listOf("primary_travel"), "Checking the safe place", 9_000),
                ) { dismissed++ }
            }
        }
        compose.onNodeWithText("ada_admin", substring = true).assertExists()
        compose.onNodeWithText("Checking the safe place", substring = true).assertExists()
        compose.onNodeWithText(text(R.string.plan_access_dismiss)).performClick()
        assertEquals(1, dismissed)
    }

    @Test
    fun anUnassignedAdministratorTypesAReasonOfTenLettersOrMore() {
        var reason = ""
        compose.setContent {
            OliveUiTestHost { Column { OrganizationPlanNotice(OrganizationPlanView(reasonNeeded = true), false) { reason = it } } }
        }
        val submit = compose.onNodeWithTag("plan_access_reason_submit")
        compose.onNodeWithTag("plan_access_reason").performTextInput("  short  ")
        submit.assertIsNotEnabled()
        compose.onNodeWithTag("plan_access_reason").performTextInput("but now long enough ")
        submit.assertIsEnabled().performClick()
        assertEquals("short  but now long enough", reason)
    }

    @Test
    fun onlyAnOpenEmergencyOffersToReadTheSafetyPlan() {
        val alert = EmergencyAlert(id = "e1", ownerUid = "person", ownerName = "Person", mediaId = "", createdAt = 1_000L)
        var alerts by mutableStateOf(listOf(alert))
        var opened: EmergencyAlert? = null
        createUiTestSession(role = AccountRole.ADMIN).use { handle ->
            compose.setContent {
                OliveUiTestHost {
                    EmergencyResponseScreen(handle.session, alerts, null, onBack = {}, onTrack = {}, onOpenPlan = { opened = it })
                }
            }
            compose.onNodeWithTag("emergency_open_plan_e1").assertDoesNotExist()
            handle.session.safetyPlans.consultations = listOf(SafetyConsultation("person", "", assigned = true))
            compose.waitForIdle()
            compose.onNodeWithTag("emergency_open_plan_e1").performScrollTo().performClick()
            assertEquals("person", opened?.ownerUid)
            alerts = listOf(alert.copy(resolvedAt = 2_000L))
            compose.waitForIdle()
            compose.onNodeWithTag("emergency_open_plan_e1").assertDoesNotExist()
        }
    }

    @Test
    fun staffSeeOneSectionAndOpenTheNextFromTheServer() {
        fun section(key: String, step: String) = OpenedPlanSection(
            SafetyPlan("person", "Person", mapOf(key to SafetyField(writeSafetyChecklist(listOf(SafetyChecklistItem("a", step))), 1))),
        )
        mockConstruction(SafetyPlanRepository::class.java) { repository, _ ->
            runBlocking {
                `when`(repository.openSection("person", "primary_documents", null)).thenReturn(section("primary_documents", "Take the passport"))
                `when`(repository.openSection("person", "primary_travel", null)).thenReturn(section("primary_travel", "Take the bus"))
            }
        }.use {
            createUiTestSession(role = AccountRole.STAFF, localMode = false).use { handle ->
                compose.setContent { OliveUiTestHost { SafetyPlanScreen(handle.session, "person", "Person") } }
                compose.waitUntil(5_000) { handle.session.safetyPlans.uiState.value.organization.section == "primary_documents" }
                compose.onNodeWithTag("safety_plan_page").performScrollToNode(hasText("Take the passport", substring = true))
                compose.onNodeWithTag("plan_access_viewer_note").assertExists()
                compose.onNodeWithTag("safety_heading_primary_travel").assertDoesNotExist()
                compose.onNodeWithTag("safety_jump_travel").performClick()
                compose.waitUntil(5_000) { handle.session.safetyPlans.uiState.value.organization.section == "primary_travel" }
                compose.onNodeWithTag("safety_plan_page").performScrollToNode(hasText("Take the bus", substring = true))
                compose.onNodeWithText("Take the passport", substring = true).assertDoesNotExist()
            }
        }
    }
}
