// Checks that the board has no quick entry box, shows its hint only while blank, lists pinned notes first
// and still opens both full editors.
package com.olive.app.ui.users.user.notes

import android.app.Application
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.Assert.assertTrue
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
    fun hintShowsOnlyUntilTheFirstNote() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Notes, localMode = true).use { handle ->
            val hint = ApplicationProvider.getApplicationContext<Application>().getString(R.string.notes_expressive_heading)
            compose.setContent {
                OliveUiTestHost { PrivateNotes(handle.session) }
            }
            compose.waitForIdle()
            compose.onNodeWithTag("quick_note_text").assertDoesNotExist()
            compose.onNodeWithTag("quick_note_save").assertDoesNotExist()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(hint))
            compose.onNodeWithText(hint).assertExists()
            compose.runOnIdle {
                handle.session.runtime.state.privateEntries = listOf(PrivateEntry(id = "one", body = "First"))
            }
            compose.waitForIdle()
            compose.onNodeWithText(hint).assertDoesNotExist()
        }
    }

    @Test
    fun pinnedNoteIsListedAboveNewerNotes() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Notes, localMode = true).use { handle ->
            handle.session.runtime.state.privateEntries = listOf(
                PrivateEntry(id = "new", title = "Newer", body = "b", updatedAt = 2_000L),
                PrivateEntry(id = "old", title = "Kept on top", body = "a", updatedAt = 1_000L, pinned = true),
            )
            compose.setContent {
                OliveUiTestHost { PrivateNotes(handle.session) }
            }
            compose.waitForIdle()
            val pinned = compose.onNodeWithText("Kept on top").fetchSemanticsNode().positionInRoot
            val newer = compose.onNodeWithText("Newer").fetchSemanticsNode().positionInRoot
            assertTrue(pinned.y < newer.y || (pinned.y == newer.y && pinned.x < newer.x))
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
