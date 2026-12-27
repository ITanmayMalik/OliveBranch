package com.olive.app.ui.users.user.documents

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import com.olive.app.R
import com.olive.app.data.media.OfflineMediaAvailability
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.OliveTheme
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EmergencyReportDocumentCardTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun isEmergencyReportMatchesExpectedPdfNamesAndRejectsOtherFiles() {
        assertTrue(doc("emergency-report-123e4567-e89b-12d3-a456-426614174000.pdf", "application/pdf").isEmergencyReport)
        assertTrue(doc("EMERGENCY-REPORT-ABC.PDF", "APPLICATION/PDF").isEmergencyReport)
        assertTrue(doc("Emergency-Report-42.Pdf", "application/pdf; charset=utf-8").isEmergencyReport)
        assertTrue(doc("emergency-report-fallback.pdf", "").isEmergencyReport)

        assertFalse(doc("safety-plan.pdf", "application/pdf").isEmergencyReport)
        assertFalse(doc("copy-emergency-report-1.pdf", "application/pdf").isEmergencyReport)
        assertFalse(doc("emergency-report-1.jpg", "image/jpeg").isEmergencyReport)
        assertFalse(doc("emergency-report-1.png", "image/png").isEmergencyReport)
        assertFalse(doc("emergency-report-1.pdf", "image/jpeg").isEmergencyReport)
        assertFalse(doc("photo.png", "image/png").isEmergencyReport)

        assertEquals(
            R.string.docs_emergency_pdf,
            previewBadgeLabel("application/pdf", "emergency-report-123.pdf"),
        )
        assertEquals(
            R.string.files_upload_badge_pdf,
            previewBadgeLabel("application/pdf", "notes.pdf"),
        )
    }

    @Test
    fun emergencyPdfCardShowsLabelAndDateWithoutEvidenceCheckbox() {
        val context = RuntimeEnvironment.getApplication()
        val emergencyLabel = context.getString(R.string.docs_emergency_pdf)
        val evidenceLabel = context.getString(R.string.evidence)
        val createdAt = 1_760_000_000_000L
        val configuration = context.resources.configuration
        val locale = if (configuration.locales.isEmpty) Locale.getDefault() else configuration.locales[0]
        val expectedDateTime = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .format(Date(createdAt))
        val file = doc(
            name = "emergency-report-111.pdf",
            mimeType = "application/pdf",
            id = "emerg-1",
            createdAt = createdAt,
            evidence = true,
        )

        composeRule.setContent {
            OliveTheme {
                SafetyDocumentCard(
                    file = file,
                    currentUid = "owner",
                    friends = emptyList(),
                    onOpen = {},
                    offline = OfflineMediaAvailability.NOT_CACHED,
                    onShare = {},
                    onDelete = {},
                    onMakeOffline = {},
                    onRemoveOffline = {},
                    opening = false,
                    evidenceUpdating = false,
                    onEvidenceChange = {},
                )
            }
        }

        composeRule.onNodeWithTag("document_emergency_emerg-1")
            .assertIsDisplayed()
            .assertHasNoClickAction()
            .assertTextContains(emergencyLabel, substring = true)
            .assertTextContains(expectedDateTime, substring = true)
        composeRule.onNodeWithTag("document_evidence_emerg-1").assertDoesNotExist()
        composeRule.onAllNodesWithText(evidenceLabel).assertCountEquals(0)
        // Both the preview badge and the card label show "Emergency PDF".
        composeRule.onAllNodesWithText(emergencyLabel).assertCountEquals(2)
    }

    @Test
    fun sharedEmergencyPdfCardShowsLabelAndOmitsDateWhenTimestampIsZero() {
        val context = RuntimeEnvironment.getApplication()
        val emergencyLabel = context.getString(R.string.docs_emergency_pdf)
        val sharedFile = doc(
            name = "EMERGENCY-REPORT-SHARED.PDF",
            mimeType = "application/pdf",
            id = "emerg-shared",
            ownerUid = "owner",
            createdAt = 0L,
        )

        composeRule.setContent {
            OliveTheme {
                SafetyDocumentCard(
                    file = sharedFile,
                    currentUid = "recipient",
                    friends = emptyList(),
                    onOpen = {},
                    offline = OfflineMediaAvailability.NOT_CACHED,
                    onShare = {},
                    onDelete = {},
                    onMakeOffline = {},
                    onRemoveOffline = {},
                    opening = false,
                    evidenceUpdating = false,
                    onEvidenceChange = {},
                )
            }
        }

        composeRule.onNodeWithTag("document_emergency_emerg-shared")
            .assertIsDisplayed()
            .assertHasNoClickAction()
            .assertTextEquals(emergencyLabel)
        composeRule.onNodeWithTag("document_evidence_emerg-shared").assertDoesNotExist()
    }

    @Test
    fun normalPdfCardShowsEvidenceCheckboxAndNoEmergencyLabel() {
        val context = RuntimeEnvironment.getApplication()
        val emergencyLabel = context.getString(R.string.docs_emergency_pdf)
        val file = doc(
            name = "regular-document.pdf",
            mimeType = "application/pdf",
            id = "normal-1",
            createdAt = 1_760_000_000_000L,
        )

        composeRule.setContent {
            OliveTheme {
                SafetyDocumentCard(
                    file = file,
                    currentUid = "owner",
                    friends = emptyList(),
                    onOpen = {},
                    offline = OfflineMediaAvailability.NOT_CACHED,
                    onShare = {},
                    onDelete = {},
                    onMakeOffline = {},
                    onRemoveOffline = {},
                    opening = false,
                    evidenceUpdating = false,
                    onEvidenceChange = {},
                )
            }
        }

        composeRule.onNodeWithTag("document_evidence_normal-1").assertIsDisplayed()
        composeRule.onNodeWithTag("document_emergency_normal-1").assertDoesNotExist()
        composeRule.onAllNodesWithText(emergencyLabel).assertCountEquals(0)
    }

    private fun doc(
        name: String,
        mimeType: String,
        id: String = "doc-1",
        ownerUid: String = "owner",
        createdAt: Long = 0L,
        evidence: Boolean = false,
    ) = SafetyDocument(
        id = id,
        ownerUid = ownerUid,
        storagePath = "",
        name = name,
        mimeType = mimeType,
        allowedUsers = listOf(ownerUid, "recipient"),
        createdAt = createdAt,
        evidence = evidence,
    )
}
