// Checks what the check-in page claims after each answer, above all when the server's answer is missing.
package com.olive.app.ui.users.user.checkin

import android.app.Application
import android.net.ConnectivityManager
import androidx.work.OneTimeWorkRequest
import androidx.work.impl.WorkManagerImpl
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.checkin.CheckIn
import com.olive.app.data.checkin.CheckInGateway
import com.olive.app.data.checkin.CheckInRecipient
import com.olive.app.data.checkin.CheckInResult
import com.olive.app.data.checkin.CheckInState
import com.olive.app.data.checkin.CheckInStore
import com.olive.app.data.checkin.SavedCheckIn
import com.olive.app.data.errors.withReason
import com.olive.app.data.messaging.ChatConversation
import com.olive.app.data.messaging.Friend
import com.olive.app.security.EncryptionUtils
import com.olive.app.support.UiSessionHandle
import com.olive.app.support.createUiTestSession
import java.io.IOException
import java.security.Security
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CheckInControllerTest {
    private class Gateway : CheckInGateway {
        val calls = mutableListOf<String>()
        var people = emptyList<CheckInRecipient>()
        var answer: suspend (id: String) -> CheckIn = { error("No answer was set") }
        lateinit var onChange: (CheckIn?, Boolean) -> Unit
        lateinit var onError: (Exception) -> Unit
        var closed = 0

        override suspend fun start(id: String, minutes: Int, people: List<CheckInRecipient>): CheckIn {
            calls += "start $minutes"
            this.people = people
            return answer(id)
        }
        override suspend fun end(id: String, outcome: CheckInState): CheckIn {
            calls += "end $id $outcome"
            return answer(id)
        }
        override suspend fun extend(id: String, minutes: Int, dueAt: Long): CheckIn {
            calls += "extend $id $minutes $dueAt"
            return answer(id)
        }
        override suspend fun updatePlaces(id: String, places: Map<String, String>): CheckIn = answer(id)
        var reach: suspend (List<String>) -> Map<String, Boolean> = { error("No answer was set") }
        override suspend fun canReach(people: List<String>) = reach(people)
        override fun observe(uid: String, onChange: (CheckIn?, Boolean) -> Unit, onError: (Exception) -> Unit): AutoCloseable {
            calls += "observe $uid"
            this.onChange = onChange
            this.onError = onError
            return AutoCloseable { closed++ }
        }
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val work = mock(WorkManagerImpl::class.java)
    private val gateway = Gateway()
    private val key by lazy { EncryptionUtils.generateSymmetricKey() }
    private val ana = Friend("ana--owner", "ana", "ana_name")
    private val chat = ChatConversation(
        "chat-a", "ana--owner", listOf("ana", "owner"), mapOf("ana" to "ana_name", "owner" to "test_user"), lastMessageId = "m1",
    )
    private val due = System.currentTimeMillis() + 60 * 60_000L
    private val timer = CheckIn("timer", CheckInState.ACTIVE, due, listOf("ana"))
    private lateinit var handle: UiSessionHandle
    private lateinit var controller: CheckInController

    @Before
    fun open() {
        Security.removeProvider("AndroidKeyStore")
        WorkManagerImpl.setDelegate(work)
        handle = createUiTestSession()
        handle.session.runtime.state.friends = listOf(ana)
        handle.session.runtime.state.conversations = listOf(chat)
        runBlocking {
            `when`(handle.messaging.searchUsers("ana_name", "owner")).thenReturn(emptyList())
            `when`(handle.secureChat.existingRoomKey("chat-a", "owner")).thenReturn(key)
        }
        controller = CheckInController(handle.session, app, gateway)
    }

    @After
    fun close() {
        handle.close()
        WorkManagerImpl.setDelegate(null)
    }

    private fun idleUntil(done: () -> Boolean) {
        val deadline = System.nanoTime() + 15_000_000_000L
        while (!done()) {
            check(System.nanoTime() < deadline) { "The request did not finish" }
            ShadowLooper.idleMainLooper()
            Thread.sleep(5)
        }
    }

    private fun finish() = idleUntil { !controller.busy }
    private fun text(id: Int) = app.getString(id)
    private fun request(note: String = "", place: Boolean = false) = CheckInRequest(60, listOf(ana), note, place, liveMap = false)

    /** The background request that keeps trying until the server has answered, or null when there is none. */
    private fun retry(name: String): OneTimeWorkRequest? = mockingDetails(work).invocations
        .firstOrNull { it.method.name == "enqueueUniqueWork" && it.arguments[0].toString().startsWith("routine:$name") }
        ?.let { call -> call.arguments.filterIsInstance<OneTimeWorkRequest>().single() }

    private fun refusal(code: FirebaseFunctionsException.Code, reason: String): FirebaseFunctionsException =
        mock(FirebaseFunctionsException::class.java).also {
            `when`(it.code).thenReturn(code)
            `when`(it.details).thenReturn(mapOf("reason" to reason))
        }

    @Test
    fun startLocksTheMessageForEachPersonAndRemembersTheTimer() {
        gateway.answer = { CheckIn(it, CheckInState.ACTIVE, due, listOf("ana")) }
        controller.start(request("  Walking home ")) { error("Location was not asked for") }
        finish()
        assertEquals(listOf("start 60"), gateway.calls)
        val sent = gateway.people.single()
        assertEquals("ana" to "chat-a", sent.uid to sent.conversationId)
        assertNull(sent.place)
        assertFalse(sent.alert.contains("Walking"))
        assertEquals(text(R.string.fb_checkin_message_alert) + "\n\nWalking home", EncryptionUtils.decryptText(sent.alert, key))
        assertEquals(CheckInState.ACTIVE, controller.current?.state)
        assertNull(controller.problem)
        assertEquals(SavedCheckIn(checkNotNull(controller.current).id, "owner", due), CheckInStore.saved(app))
    }

    @Test
    fun aSecondTapWhileStartingDoesNotStartTwoTimers() {
        val server = CompletableDeferred<Unit>()
        gateway.answer = { server.await(); CheckIn(it, CheckInState.ACTIVE, due) }
        controller.start(request()) { false }
        controller.start(request()) { false }
        idleUntil { gateway.calls.isNotEmpty() }
        controller.start(request()) { false }
        server.complete(Unit)
        finish()
        assertEquals(1, gateway.calls.size)
    }

    @Test
    fun startingOfflineSaysSoAndNeverAsksTheServer() {
        shadowOf(app.getSystemService(ConnectivityManager::class.java)).setDefaultNetworkActive(false)
        controller.start(request()) { true }
        finish()
        assertEquals(app.withReason(R.string.fb_checkin_error_start, R.string.error_reason_offline), controller.problem)
        assertTrue(gateway.calls.isEmpty())
        assertNull(controller.current)
        assertNull(retry("end:"))
    }

    @Test
    fun aRefusedLocationStopsTheStartInsteadOfLeavingThePlaceOut() {
        controller.start(request(place = true)) { false }
        finish()
        assertEquals(text(R.string.fb_checkin_error_place_permission), controller.problem)
        assertTrue(gateway.calls.isEmpty())
    }

    @Test
    fun aPersonWithoutAChatStopsTheStartBeforeAnythingIsSent() {
        handle.session.runtime.state.conversations = emptyList()
        controller.start(request()) { true }
        finish()
        assertTrue(controller.problem.orEmpty().startsWith(text(R.string.fb_checkin_error_prepare)))
        assertTrue(gateway.calls.isEmpty())
    }

    @Test
    fun aStartWithoutAnAnswerIsNotShownAsRunningAndIsCancelledQuietly() {
        gateway.answer = { throw IOException("Synthetic lost answer") }
        controller.start(request()) { true }
        finish()
        assertNull(controller.current)
        assertNull(CheckInStore.saved(app))
        assertTrue(controller.problem.orEmpty().startsWith(beforeTime(R.string.fb_checkin_error_unconfirmed)))
        val input = checkNotNull(retry("end:")).workSpec.input
        assertEquals("CANCELLED", input.getString("outcome"))
        assertEquals("owner", input.getString("uid"))
        assertTrue(input.getBoolean("silent", false))
    }

    @Test
    fun aClearRefusalToStartGivesTheReasonAndLeavesNothingToCancel() {
        val refused = refusal(FirebaseFunctionsException.Code.FAILED_PRECONDITION, "running")
        gateway.answer = { throw refused }
        controller.start(request()) { true }
        finish()
        assertEquals(app.withReason(R.string.fb_checkin_error_start, R.string.fb_checkin_reason_running), controller.problem)
        assertNull(controller.current)
        assertNull(retry("end:"))
    }

    @Test
    fun sayingOkEndsTheTimerAndForgetsItOnThisPhone() {
        CheckInStore.save(app, SavedCheckIn("timer", "owner", due))
        gateway.answer = { timer.copy(state = CheckInState.OK) }
        controller.end(timer, CheckInState.OK)
        finish()
        assertEquals(listOf("end timer OK"), gateway.calls)
        assertEquals(text(R.string.fb_checkin_done_ok), controller.message)
        assertNull(CheckInStore.saved(app))
    }

    @Test
    fun okThatComesTooLateNeverClaimsSuccess() {
        gateway.answer = { timer.copy(state = CheckInState.SENT, sentTo = listOf("ana")) }
        controller.end(timer, CheckInState.OK)
        finish()
        assertEquals(CheckInState.SENT, controller.current?.state)
        assertNull(controller.message)
    }

    @Test
    fun okWithoutAnAnswerKeepsTryingAndWarnsThatPeopleMayBeAlerted() {
        CheckInStore.save(app, SavedCheckIn("timer", "owner", due))
        gateway.answer = { throw IOException("Synthetic lost answer") }
        controller.end(timer, CheckInState.OK)
        finish()
        assertNull(controller.message)
        assertTrue(controller.problem.orEmpty().startsWith(beforeTime(R.string.fb_checkin_error_end_offline)))
        assertEquals(true, CheckInStore.saved(app)?.ending)
        val input = checkNotNull(retry("end:timer")).workSpec.input
        assertEquals("OK", input.getString("outcome"))
        assertFalse(input.getBoolean("silent", false))
    }

    @Test
    fun moreTimeMovesTheEndAndARefusalKeepsTheOldEnd() {
        val later = due + 15 * 60_000L
        CheckInStore.save(app, SavedCheckIn("timer", "owner", due))
        gateway.answer = { timer.copy(dueAt = later) }
        controller.extend(timer)
        finish()
        assertEquals(listOf("extend timer 15 $due"), gateway.calls)
        assertEquals(later, controller.current?.dueAt)
        assertEquals(later, CheckInStore.saved(app)?.dueAt)

        val refused = refusal(FirebaseFunctionsException.Code.FAILED_PRECONDITION, "too_long")
        gateway.answer = { throw refused }
        controller.extend(timer.copy(dueAt = later))
        finish()
        assertEquals(app.withReason(R.string.fb_checkin_error_extend, R.string.fb_checkin_reason_too_long), controller.problem)
        assertEquals(later, controller.current?.dueAt)
    }

    @Test
    fun anEmptyOfflineCopyMeansUnknownWhileTheServerCanSayThereIsNoTimer() {
        controller.observe()
        gateway.onChange(null, true)
        assertFalse(controller.loaded)
        gateway.onChange(timer, true)
        assertTrue(controller.loaded)
        assertEquals(timer, controller.current)
        gateway.onChange(null, true)
        assertEquals(timer, controller.current)
        gateway.onChange(null, false)
        assertNull(controller.current)
        gateway.onError(IOException("Synthetic"))
        assertEquals(app.withReason(R.string.fb_checkin_error_load, R.string.error_reason_unknown), controller.problem)
    }

    @Test
    fun observingAgainOrLeavingClosesTheEarlierListener() {
        controller.observe()
        controller.observe()
        assertEquals(1, gateway.closed)
        controller.stopObserving()
        controller.stopObserving()
        assertEquals(2, gateway.closed)
    }

    @Test
    fun choosingSomeoneAsksAgainEachTimeAndAFailedCheckIsNotAnAnswer() {
        gateway.reach = { mapOf("ana" to false) }
        controller.checkReach("ana")
        idleUntil { "ana" in controller.reach }
        assertEquals(false, controller.reach["ana"])

        gateway.reach = { throw IOException("Synthetic") }
        controller.checkReach("ana")
        idleUntil { "ana" in controller.reach }
        assertNull(controller.reach["ana"])
        assertNull(controller.problem)
        assertFalse(controller.busy)
    }

    @Test
    fun peopleWhoWereNotNotifiedAreAlsoToldThroughTheirChat() {
        val sent = timer.copy(state = CheckInState.SENT, missed = listOf("ana"), results = mapOf("ana" to CheckInResult.NONE))
        assertEquals(mapOf(CheckInResult.NONE to "ana_name"), controller.outcomes(sent))
        controller.tellEveryoneOk(sent)
        finish()
        assertNull(controller.problem)
        runBlocking {
            verify(handle.secureChat).send("chat-a", AccountIdentity("owner", "test_user"), text(R.string.fb_checkin_message_ok), key)
        }
    }

    @Test
    fun tellingEveryoneNamesWhoWasNotReachedAndIsOnlyDoneOnceAllWereTold() {
        controller.tellEveryoneOk(timer.copy(state = CheckInState.SENT, sentTo = listOf("ana", "gone")))
        finish()
        assertEquals(
            app.getString(R.string.fb_checkin_error_ok_message, text(R.string.fb_checkin_removed_person)), controller.problem,
        )
        assertFalse(CheckInStore.hasSeen(app, "timer"))

        controller.tellEveryoneOk(timer.copy(state = CheckInState.SENT, sentTo = listOf("ana")))
        finish()
        assertNull(controller.problem)
        assertEquals(text(R.string.fb_checkin_ok_sent), controller.message)
        assertTrue(CheckInStore.hasSeen(app, "timer"))
        runBlocking {
            verify(handle.secureChat, org.mockito.Mockito.times(2))
                .send("chat-a", AccountIdentity("owner", "test_user"), text(R.string.fb_checkin_message_ok), key)
        }
    }

    /** The sentence up to its clock time, which could change while the test runs. */
    private fun beforeTime(id: Int) = app.getString(id, "#").substringBefore('#')
}
