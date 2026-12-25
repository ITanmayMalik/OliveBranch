package com.olive.app.ui.users.user.documents

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.messaging.Friend
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import java.io.File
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
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class DocumentShareAndSaveUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private val document = SafetyDocument("doc", "owner", "path", "lease.pdf", "application/pdf", listOf("owner"))

    @Test
    fun sharingWithoutContactsExplainsWhyAndOffersToAddOne() {
        var added = 0
        compose.setContent {
            OliveUiTestHost {
                DocumentSharingDialog(
                    file = document, currentUid = "owner", friends = emptyList(), contacts = emptyList(),
                    onDismiss = {}, onAddContact = { added++ }, onSave = { error("Nobody was chosen") },
                )
            }
        }
        compose.onNodeWithTag("document_share_no_contacts")
            .assertTextEquals(context.getString(R.string.docs_v4_share_need_contact))
        compose.onNodeWithText(context.getString(R.string.location_no_friends)).assertDoesNotExist()
        compose.onNodeWithTag("document_share_save").assertDoesNotExist()
        compose.onNodeWithTag("document_share_add_contact").performClick()
        compose.runOnIdle { assertEquals(1, added) }
    }

    @Test
    fun sharingSendsTheChosenContactAndShowsAFailureInsideTheDialog() {
        var recipients: Map<String, String>? = null
        var failure by mutableStateOf<String?>(null)
        compose.setContent {
            OliveUiTestHost {
                DocumentSharingDialog(
                    file = document, currentUid = "owner", friends = listOf(Friend("f", "friend", "sam")),
                    contacts = emptyList(), onDismiss = {}, error = failure, onSave = { recipients = it },
                )
            }
        }
        compose.onNodeWithTag("document_share_save").assertIsNotEnabled()
        compose.onNodeWithText("sam").performClick()
        compose.onNodeWithTag("document_share_save").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(mapOf("friend" to "sam"), recipients)
            failure = "Synthetic failure"
        }
        compose.onNodeWithText("Synthetic failure").assertExists()
    }

    @Test
    fun savingWarnsFirstAndOnlyThenLeavesForTheSystemPicker() {
        createUiTestSession(localMode = true).use { handle ->
            var save: (SafetyDocument) -> Unit = {}
            compose.setContent {
                OliveUiTestHost { save = rememberDocumentSaver(handle.session) {} }
            }
            compose.runOnIdle { save(document) }
            compose.onNodeWithText(context.getString(R.string.docs_v4_save_warning)).assertExists()
            assertFalse(handle.session.safeSystemActivityOpen)
            compose.onNodeWithTag("document_save_confirm").performClick()
            compose.onNodeWithText(context.getString(R.string.docs_v4_save_warning)).assertDoesNotExist()
            assertTrue(handle.session.safeSystemActivityOpen)
        }
        val intent = saveDocumentIntent(document)
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
        assertEquals("application/pdf", intent.type)
        assertEquals("lease.pdf", intent.getStringExtra(Intent.EXTRA_TITLE))
        assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE))
    }

    @Test
    fun imageViewerFillsTheWindowEvenInsideAPaddedPage() {
        val image = File.createTempFile("synthetic-image-", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        compose.setContent {
            OliveUiTestHost {
                Box(Modifier.fillMaxSize().testTag("page")) {
                    Box(Modifier.fillMaxSize().padding(24.dp)) {
                        SafetyDocumentViewer(document.copy(name = "photo.png", mimeType = "image/png"), image) {}
                    }
                }
            }
        }
        val page = compose.onNodeWithTag("page").fetchSemanticsNode()
        val viewer = compose.onNodeWithTag("image_viewer_full_screen").fetchSemanticsNode()
        // The page's own 24dp padding must not shrink the image.
        assertEquals(page.size.width, viewer.size.width)
        assertTrue(viewer.size.height >= page.size.height)
        assertEquals(Offset.Zero, viewer.positionInWindow)
        compose.onNodeWithTag("media_zoom_in").assertExists()
    }
}
