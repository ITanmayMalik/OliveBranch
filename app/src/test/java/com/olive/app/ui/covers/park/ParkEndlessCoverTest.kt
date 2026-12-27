// Plays from the last level of the game into Unlimited, the way a person does.
package com.olive.app.ui.covers.park

import android.app.Application
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.olive.app.R
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.UiSessionHandle
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ParkEndlessCoverTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = RuntimeEnvironment.getApplication()
    private lateinit var handle: UiSessionHandle
    private lateinit var store: ParkStore

    @Before
    fun open() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        handle = createUiTestSession(screen = SessionScreen.Cover)
        store = ParkStore(app, handle.session.coverAccountId ?: "guest")
    }

    @After
    fun close() = handle.close()

    private fun text(id: Int, vararg values: Any) = app.getString(id, *values)
    private fun shown(value: String) = compose.onAllNodesWithText(value, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForText(value: String) = compose.waitUntil(20_000) { shown(value) }
    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }

    /** Slides cars cell by cell until the red one drives out by itself. */
    private fun play(level: ParkLevel) {
        val places = level.board.start.toMutableList()
        for (move in checkNotNull(level.board.solve(places))) {
            if (level.board.range(places, 0).last == PARK_EXIT) break
            val horizontal = level.board.pieces[move.piece].horizontal
            while (places[move.piece] != move.to) {
                val step = if (move.to > places[move.piece]) 1 else -1
                val way = when {
                    horizontal -> if (step > 0) R.string.park_move_right else R.string.park_move_left
                    else -> if (step > 0) R.string.park_move_down else R.string.park_move_up
                }
                val action = compose.onNodeWithTag("park_piece_${move.piece}").fetchSemanticsNode()
                    .config.getOrNull(SemanticsActions.CustomActions).orEmpty().single { it.label == text(way) }
                compose.runOnUiThread { action.action() }
                compose.waitForIdle()
                places[move.piece] += step
            }
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("park_solved").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theLastLevelLeadsIntoUnlimitedWhichGoesOn() {
        compose.setContent { OliveUiTestHost(privateDesign = false) { ParkCover(handle.session) } }
        val last = parkLevels.last()
        compose.onNodeWithTag("park_search").performTextReplacement("${last.number}")
        tap("park_result_${last.id}")
        play(last)
        tap("park_next")
        waitForText(text(R.string.park_endless_level, 1))
        play(parkEndless(1))
        assertNotNull(store.result(parkEndlessId(1)))
        tap("park_next")
        waitForText(text(R.string.park_endless_level, 2))
        assertEquals(1, store.endlessDone())
    }

    @Test
    fun theCardOpensTheFirstUnlimitedLevelThatIsNotSolved() {
        (1..3).forEach { store.save(parkEndlessId(it), ParkResult(2, 20)) }
        compose.setContent { OliveUiTestHost(privateDesign = false) { ParkCover(handle.session) } }
        waitForText("${text(R.string.park_hard)} · ${text(R.string.park_level, 4)}")
        tap("park_endless")
        waitForText(text(R.string.park_endless_level, 4))
        compose.onNodeWithTag("park_game").assertExists()
    }
}
