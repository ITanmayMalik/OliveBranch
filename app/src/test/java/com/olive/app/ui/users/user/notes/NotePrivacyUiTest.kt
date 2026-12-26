// Checks that note bodies show on every notes surface, with no show or hide control.
package com.olive.app.ui.users.user.notes

import android.app.Application
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.PrivateEntry
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.safety.SharedPrivateEntry
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class NotePrivacyUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val formatter = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()).withZone(ZoneId.systemDefault())

    private fun entry(id: String, body: String, deletedAt: Long? = null) = PrivateEntry(
        id = id,
        kind = PrivateEntryKind.Note,
        title = "Title $id",
        body = body,
        timestamp = System.currentTimeMillis(),
        deletedAt = deletedAt,
    )

    // The body is there at once and no toggle exists to hide it.
    private fun assertAlwaysShown(body: String, toggleTag: String) {
        compose.onNodeWithText(body).assertExists()
        compose.onNodeWithTag(toggleTag).assertDoesNotExist()
    }

    private fun assertBoardShowsBody(grid: Boolean) {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Notes, localMode = true).use { handle ->
            handle.session.runtime.state.privateEntries = listOf(entry("own", "Own secret body"))
            compose.setContent {
                OliveUiTestHost { PrivateNotes(handle.session) }
            }
            compose.waitForIdle()
            if (grid) {
                compose.onNodeWithTag("private_view_toggle").performScrollTo().performClick()
                compose.waitForIdle()
            }
            assertAlwaysShown("Own secret body", "private_preview_toggle")
        }
    }

    @Test
    fun draftKeptForTheCameraReopensTheEditorOnce() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Notes, localMode = true).use { handle ->
            handle.session.runtime.state.noteDraft = PrivateNoteDraft(
                ownerUid = handle.session.coverAccountId, editingId = "gone", newEntryId = "new",
                kind = PrivateEntryKind.Note, title = "Unsaved title", body = "Unsaved body",
                incidentDate = "", incidentTime = "", incidentLocation = "",
                incidentLatitude = null, incidentLongitude = null,
                selectedAttachments = emptySet(),
            )
            compose.setContent {
                OliveUiTestHost { PrivateNotes(handle.session) }
            }
            compose.waitForIdle()
            compose.onNodeWithText("Unsaved title").assertExists()
            compose.runOnIdle { assertNull(handle.session.runtime.state.noteDraft) }
        }
    }

    @Test
    fun listCardAlwaysShowsTheBody() = assertBoardShowsBody(grid = false)

    @Test
    fun gridCardAlwaysShowsTheBody() = assertBoardShowsBody(grid = true)

    @Test
    fun sharedCardAlwaysShowsTheBody() {
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.Safe, page = SafePage.Notes, localMode = true).use { handle ->
            handle.session.runtime.state.sharedPrivateEntries = listOf(
                SharedPrivateEntry(entry = entry("shared", "Shared secret body"), ownerUid = "friend-1"),
            )
            compose.setContent {
                OliveUiTestHost { PrivateNotes(handle.session) }
            }
            compose.waitForIdle()
            assertAlwaysShown("Shared secret body", "shared_private_preview_toggle")
        }
    }

    @Test
    fun trashRowAlwaysShowsTheBody() {
        // Trash counts down on a repeating delay, so the clock is advanced by hand.
        compose.mainClock.autoAdvance = false
        val trashed = entry("trashed", "Trashed secret body", deletedAt = System.currentTimeMillis())
        val settle = {
            compose.mainClock.advanceTimeBy(300)
            compose.waitForIdle()
        }
        compose.setContent {
            OliveUiTestHost {
                Trash(entries = listOf(trashed), formatter = formatter, restore = {}, close = {})
            }
        }
        settle()
        assertAlwaysShown("Trashed secret body", "trash_preview_toggle")
    }
}
