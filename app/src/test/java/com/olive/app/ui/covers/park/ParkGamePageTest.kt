// Plays small boards the way a person does: sliding cars, undo, restart, hints, winning and the next level.
package com.olive.app.ui.covers.park

import android.app.Application
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.olive.app.R
import com.olive.app.support.OliveUiTestHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ParkGamePageTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application = RuntimeEnvironment.getApplication()
    // One car stands in the red car's way. Two cells down, or one up, clears it.
    private val first = ParkLevel("test-1", 2, null, 2, "......" + "....B." + "AA..B." + "......".repeat(3))
    private val second = ParkLevel("test-2", 3, null, 2, "......" + "...B.." + "AA.B.." + "......".repeat(3))
    private val solved = mutableListOf<ParkResult>()
    private var level by mutableStateOf(first)
    private var enabled by mutableStateOf(true)

    @Before
    fun withoutMotion() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    private fun show(best: ParkResult? = null, packDone: String? = null, hasNext: Boolean = true) = compose.setContent {
        OliveUiTestHost(privateDesign = false) {
            ParkGamePage(level, best, enabled, packDone, { solved += it }, if (hasNext) ({ level = second }) else null)
        }
    }

    private fun text(id: Int, vararg values: Any) = app.getString(id, *values)
    private fun actions(piece: Int) = compose.onNodeWithTag("park_piece_$piece").fetchSemanticsNode()
        .config.getOrNull(SemanticsActions.CustomActions).orEmpty()
    private fun canMove(piece: Int, way: Int) = actions(piece).any { it.label == text(way) }
    private fun move(piece: Int, way: Int) {
        val action = actions(piece).single { it.label == text(way) }
        compose.runOnUiThread { action.action() }
        compose.waitForIdle()
    }
    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.waitForIdle()
    }
    private fun moves(count: Int) =
        compose.onNodeWithContentDescription("${text(R.string.park_moves)}: $count").assertExists()
    private fun shown(value: String) =
        compose.onAllNodesWithText(value, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun clearingTheWayLetsTheRedCarOutAndSavesTheResultOnce() {
        show()
        move(1, R.string.park_move_down)
        assertTrue(solved.isEmpty())
        moves(1)
        move(1, R.string.park_move_down)
        compose.onNodeWithTag("park_solved").assertExists()
        assertEquals(listOf(ParkResult(3, 2)), solved)
        assertTrue(shown(text(R.string.park_win_perfect)))
    }

    @Test
    fun draggingACarFarEnoughWinsToo() {
        show()
        compose.onNodeWithTag("park_piece_1").performTouchInput {
            swipe(center, center + Offset(0f, height.toFloat()), 300)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("park_solved").assertExists()
        assertEquals(listOf(ParkResult(3, 2)), solved)
    }

    @Test
    fun aBlockedCarOffersNoWayThroughAnother() {
        show()
        assertFalse(canMove(0, R.string.park_move_left))
        move(0, R.string.park_move_right)
        move(0, R.string.park_move_right)
        assertFalse(canMove(0, R.string.park_move_right))
        assertTrue(solved.isEmpty())
        moves(1)
    }

    @Test
    fun undoAndRestartGoBackAndAreOffWhenThereIsNothingToUndo() {
        show()
        compose.onNodeWithTag("park_undo").assertIsNotEnabled()
        compose.onNodeWithTag("park_restart").assertIsNotEnabled()
        move(1, R.string.park_move_down)
        move(0, R.string.park_move_right)
        moves(2)
        tap("park_undo")
        moves(1)
        assertFalse(canMove(0, R.string.park_move_left))
        compose.onNodeWithTag("park_undo").assertIsEnabled()
        move(0, R.string.park_move_right)
        tap("park_restart")
        moves(0)
        assertFalse(canMove(0, R.string.park_move_left))
        compose.onNodeWithTag("park_undo").assertIsNotEnabled()
    }

    @Test
    fun aHintIsReadOutAndCostsTheThirdStar() {
        show()
        tap("park_hint")
        val spoken = "${text(R.string.park_hint)}: "
        fun hints() = compose.onAllNodesWithContentDescription(spoken, substring = true).fetchSemanticsNodes().size
        compose.waitUntil(10_000) { hints() == 1 }
        move(1, R.string.park_move_up)
        assertEquals(0, hints())
        assertEquals(listOf(ParkResult(2, 2)), solved)
        assertTrue(shown(text(R.string.park_win_good)))
    }

    @Test
    fun nextOpensTheFollowingLevelFromItsStart() {
        show()
        move(1, R.string.park_move_up)
        tap("park_next")
        compose.onNodeWithTag("park_solved").assertDoesNotExist()
        moves(0)
        move(1, R.string.park_move_up)
        compose.onNodeWithTag("park_solved").assertExists()
        assertEquals(2, solved.size)
    }

    @Test
    fun theLastLevelHasNoNextAndPlayAgainStartsOver() {
        show(hasNext = false, packDone = "Easy")
        move(1, R.string.park_move_up)
        compose.onNodeWithTag("park_next").assertDoesNotExist()
        assertTrue(shown(text(R.string.park_pack_done, "Easy")))
        tap("park_again")
        compose.onNodeWithTag("park_solved").assertDoesNotExist()
        moves(0)
        compose.onNodeWithTag("park_undo").assertIsNotEnabled()
        assertEquals(1, solved.size)
    }

    @Test
    fun onlyFewerMovesThanBeforeCountAsANewBest() {
        show(best = ParkResult(2, 5))
        move(1, R.string.park_move_up)
        assertTrue(shown(text(R.string.park_new_best)))
    }

    @Test
    fun theSameNumberOfMovesIsNotANewBest() {
        show(best = ParkResult(3, 2))
        move(1, R.string.park_move_up)
        compose.onNodeWithTag("park_solved").assertExists()
        assertFalse(shown(text(R.string.park_new_best)))
    }

    @Test
    fun nothingMovesWhileTheCoverIsNotInUse() {
        enabled = false
        show()
        assertTrue(actions(0).isEmpty())
        assertTrue(actions(1).isEmpty())
        compose.onNodeWithTag("park_hint").assertIsNotEnabled()
    }
}
