// Tests that three quick taps from a cover send at once and that repeating them raises nothing extra.
package com.olive.app.ui.covers

import android.app.Application
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.impl.WorkManagerImpl
import com.olive.app.data.emergency.EmergencyAlertFixture
import com.olive.app.data.emergency.EmergencyAlertWorker
import com.olive.app.support.TestAndroidKeyStore
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.mockito.Mockito.`when`
import kotlinx.coroutines.yield
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineStart
import com.google.firebase.functions.FirebaseFunctionsException
import androidx.work.WorkerParameters
import androidx.work.Data
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class CoverSosTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private lateinit var keys: AutoCloseable
    private lateinit var fixture: EmergencyAlertFixture
    private val work = mock(WorkManagerImpl::class.java)

    @Before
    fun setUp() {
        keys = TestAndroidKeyStore.install()
        WorkManagerImpl.setDelegate(work)
        fixture = EmergencyAlertFixture(app)
    }

    @After
    fun tearDown() {
        WorkManagerImpl.setDelegate(null)
        keys.close()
    }

    private fun raise() = runBlocking { CoverSos.raise(app, "owner", "Name", fromWidget = false, fixture.sender) }

    /** Policy and delay of every send that was queued. */
    private fun queued() = mockingDetails(work).invocations.filter { it.method.name == "enqueueUniqueWork" }.map {
        val request = it.arguments[2] as? OneTimeWorkRequest ?: (it.arguments[2] as List<*>).single() as OneTimeWorkRequest
        it.arguments[1] as ExistingWorkPolicy to request.workSpec.initialDelay
    }

    @Test
    fun theAlertIsSavedAndQueuedWithNoDelay() {
        raise()

        assertEquals(1, fixture.store.all("owner").size)
        assertEquals(listOf(ExistingWorkPolicy.REPLACE to 0L), queued())
    }

    @Test
    fun repeatingTheTapsKeepsOneAlertAndItsSend() {
        raise()
        raise()

        assertEquals(1, fixture.store.all("owner").size)
        assertEquals(listOf(ExistingWorkPolicy.REPLACE, ExistingWorkPolicy.KEEP), queued().map { it.first })
    }

    @Test
    fun aSentAlertIsNotRepeatedRightAway() {
        raise()
        val alert = fixture.store.all("owner").single()
        fixture.store.update(alert.id) { it.copy(confirmed = true) }
        raise()
        assertEquals(listOf(alert.id), fixture.store.all("owner").map { it.id })

        ShadowSystemClock.advanceBy(Duration.ofSeconds(11))
        raise()
        assertNotEquals(alert.id, fixture.store.all("owner").first { !it.confirmed }.id)
    }

    /** Runs the background send and counts how often the cover is told to shake. */
    private fun shakesAfterSending(): Int = runBlocking {
        val alert = fixture.sender.begin("owner")
        var shakes = 0
        val listening = launch(start = CoroutineStart.UNDISPATCHED) { CoverSosSignal.accepted.collect { shakes++ } }
        send(alert.id)
        yield()
        listening.cancel()
        shakes
    }

    @Test
    fun theSentSignalFollowsTheServersAnswer() {
        assertEquals(1, shakesAfterSending())
    }

    @Test
    fun noSentSignalWhileTheAlertIsStillWaiting() {
        fixture.answer = { EmergencyAlertFixture.failure(FirebaseFunctionsException.Code.UNAVAILABLE) }

        assertEquals(0, shakesAfterSending())
    }

    /** The background send of an alert raised from a cover. */
    private suspend fun send(id: String) {
        val parameters = mock(WorkerParameters::class.java)
        `when`(parameters.inputData).thenReturn(
            Data.Builder().putString(EmergencyAlertWorker.KEY_ID, id)
                .putBoolean(EmergencyAlertWorker.KEY_FROM_WIDGET, false).build(),
        )
        EmergencyAlertWorker(app, parameters, fixture.sender).doWork()
    }

    @Test
    fun tapsThatJoinAResolvedAlertSendANewOneAtOnce() = runBlocking {
        raise()
        val old = fixture.store.all("owner").single().id
        fixture.clock += 60_000
        ShadowSystemClock.advanceBy(Duration.ofSeconds(60))
        raise()
        fixture.answer = { EmergencyAlertFixture.success(mapOf("closed" to true)) }
        val before = queued().size

        send(old)

        val next = fixture.store.all("owner").single()
        assertNotEquals(old, next.id)
        assertEquals(listOf(ExistingWorkPolicy.REPLACE to 0L), queued().drop(before))
        fixture.answer = { EmergencyAlertFixture.success(mapOf("adminCount" to 2)) }
        send(next.id)
        assertEquals(listOf(old, next.id), fixture.sentIds)
    }

    @Test
    fun aResolvedAlertNobodyPressedAgainIsNotRepeated() = runBlocking {
        raise()
        fixture.answer = { EmergencyAlertFixture.success(mapOf("closed" to true)) }

        send(fixture.store.all("owner").single().id)

        assertEquals(emptyList<Any>(), fixture.store.all("owner"))
        assertEquals(1, queued().size)
    }
}
