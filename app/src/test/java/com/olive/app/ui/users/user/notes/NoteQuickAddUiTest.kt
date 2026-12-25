// Checks that the quick note bar holds only text and Save, and that the board still opens both full editors.
package com.olive.app.ui.users.user.notes

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.olive.app.data.account.AccountRole
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class NoteQuickAddUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun quickNoteSavesOnlyOnceThereIsText() {
        var text by mutableStateOf("")
        var saves = 0
        compose.setContent {
            OliveUiTestHost {
                QuickNoteBar(text = text, enabled = true, lifted = false, onTextChange = { text = it }, onSave = { saves++ })
            }
        }
        compose.onNodeWithTag("quick_note_save").assertIsNotEnabled()
        compose.onNodeWithTag("quick_note_text").performTextInput("Call the clinic")
        compose.onNodeWithTag("quick_note_save").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals("Call the clinic", text)
            assertEquals(1, saves)
        }
    }

    @Test
    fun incidentButtonOpensTheIncidentEditorWithItsFixedTools() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Notes, localMode = true).use { handle ->
            compose.setContent {
                OliveUiTestHost { PrivateNotes(handle.session) }
            }
            compose.waitForIdle()
            compose.onNodeWithTag("new_private_checklist").assertDoesNotExist()
            compose.onNodeWithTag("new_private_attachment").assertDoesNotExist()
            compose.onNodeWithTag("new_private_incident").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("incident_date").assertExists()
            compose.onNodeWithTag("private_editor_photos").assertExists()
            compose.onNodeWithTag("private_checklist_toggle").assertExists()
            compose.onNodeWithTag("private_add_attachment").assertExists()
            compose.onNodeWithTag("private_kind_note").performClick()
            compose.waitForIdle()
            compose.onNodeWithTag("incident_date").assertDoesNotExist()
        }
    }
}
