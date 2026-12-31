package com.olive.app.data.emergency

import android.app.Application
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.google.firebase.functions.FirebaseFunctionsException.Code
import com.olive.app.support.TestAndroidKeyStore
import java.io.File
import java.net.UnknownHostException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EmergencyAlertSenderTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private lateinit var keys: AutoCloseable
    private lateinit var fixture: EmergencyAlertFixture

    @Before
    fun setUp() {
        keys = TestAndroidKeyStore.install()
        fixture = EmergencyAlertFixture(app)
    }

    @After
    fun tearDown() = keys.close()

    private fun worker(id: String): EmergencyAlertWorker {
        val parameters = mock(WorkerParameters::class.java)
        `when`(parameters.id).thenReturn(UUID.randomUUID())
        `when`(parameters.inputData).thenReturn(Data.Builder().putString(EmergencyAlertWorker.KEY_ID, id).build())
        `when`(parameters.backgroundExecutor).thenReturn(java.util.concurrent.Executor(Runnable::run))
        `when`(parameters.taskExecutor).thenReturn(mock(androidx.work.impl.utils.taskexecutor.TaskExecutor::class.java))
        return EmergencyAlertWorker(app, parameters, fixture.sender)
    }

    @Test
    fun theAlertIsSavedEncryptedBeforeTheServerIsAsked() = runBlocking {
        val alert = fixture.sender.begin("owner")
        assertTrue(fixture.sentIds.isEmpty())
        // A second instance reads from disk, as a new process would.
        assertEquals(alert, EmergencyAlertStore(app).get(alert.id))
        val file = File(app.noBackupFilesDir, "olive-outgoing.vault")
        assertTrue(file.isFile)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains(alert.id))
        var savedDuringCall = false
        fixture.duringCall = { savedDuringCall = EmergencyAlertStore(app).get(alert.id)?.maybeArrived == true }
        assertTrue(fixture.sender.send(alert) is EmergencySendResult.Confirmed)
        assertTrue(savedDuringCall)
        assertEquals(2, fixture.store.get(alert.id)?.adminCount)
    }

    @Test
    fun aRetryAndASecondHoldKeepTheIdButAConfirmedAlertDoesNot() = runBlocking {
        fixture.answer = { EmergencyAlertFixture.failure(Code.UNAVAILABLE) }
        val first = fixture.sender.begin("owner")
        assertTrue(fixture.sender.send(first) is EmergencySendResult.Waiting)
        val second = fixture.sender.begin("owner")
        assertEquals(first.id, second.id)
        fixture.answer = { EmergencyAlertFixture.success(emptyMap<String, Any>()) }
        val confirmed = fixture.sender.send(second) as EmergencySendResult.Confirmed
        assertNull(confirmed.alert.adminCount)
        assertEquals(listOf(first.id, first.id), fixture.sentIds)
        assertNotEquals(first.id, fixture.sender.begin("owner").id)
        // Its report is still owed, so the confirmed one is kept beside the new one.
        assertEquals(2, fixture.store.all("owner").size)
    }

    @Test
    fun aNewProcessResumesTheSameAlertInTheBackground() = runBlocking {
        fixture.answer = { EmergencyAlertFixture.failure(Code.DEADLINE_EXCEEDED) }
        val alert = fixture.sender.begin("owner")
        fixture.sender.send(alert)
        fixture = EmergencyAlertFixture(app)
        fixture.answer = { EmergencyAlertFixture.failure(Code.INTERNAL) }
        assertEquals(ListenableWorker.Result.retry(), worker(alert.id).doWork())
        fixture.answer = { EmergencyAlertFixture.success(mapOf("adminCount" to 1)) }
        assertEquals(ListenableWorker.Result.success(), worker(alert.id).doWork())
        assertEquals(listOf(alert.id, alert.id), fixture.sentIds)
        assertTrue(fixture.store.get(alert.id)!!.confirmed)
        // Already confirmed: the worker does not ask again.
        worker(alert.id).doWork()
        assertEquals(2, fixture.sentIds.size)
    }

    @Test
    fun anAutomaticRetryForgetsAResolvedAlertWithoutRaisingANewOne() = runBlocking {
        val alert = fixture.sender.begin("owner")
        fixture.answer = { EmergencyAlertFixture.success(mapOf("id" to alert.id, "recipients" to emptyList<Any>(), "closed" to true)) }
        assertEquals(ListenableWorker.Result.success(), worker(alert.id).doWork())
        assertTrue(fixture.store.all("owner").isEmpty())
        assertEquals(listOf(alert.id), fixture.sentIds)
        // A press that was waiting for that attempt learns the same, so it can start a new alert.
        assertEquals(EmergencySendResult.Closed, fixture.sender.send(alert))
        assertEquals(1, fixture.sentIds.size)
    }

    @Test
    fun anotherAccountNeverSendsIt() = runBlocking {
        val alert = fixture.sender.begin("owner")
        fixture.signedIn = "someone-else"
        assertEquals(ListenableWorker.Result.success(), worker(alert.id).doWork())
        assertTrue(fixture.sentIds.isEmpty())
        // It must not claim to keep trying either.
        assertFalse(fixture.store.get(alert.id)!!.isWaiting(fixture.clock))
        fixture.store.begin("someone-else", fixture.clock) { "new" }
        assertTrue(fixture.store.all("owner").isEmpty())
    }

    @Test
    fun onlyFinalAnswersStopTheRetries() = runBlocking {
        for (code in Code.entries.filter { it != Code.OK }) {
            fixture.store.keepOnly(null)
            fixture.answer = { EmergencyAlertFixture.failure(code) }
            val result = fixture.sender.send(fixture.sender.begin("owner"))
            if (code == Code.PERMISSION_DENIED || code == Code.INVALID_ARGUMENT) {
                assertTrue("$code", (result as EmergencySendResult.Stopped).alert!!.refused)
                assertFalse("$code", result.alert!!.maybeArrived)
            } else assertTrue("$code", result is EmergencySendResult.Waiting)
        }
        fixture.store.keepOnly(null)
        fixture.appCheckFailure = IllegalStateException("Synthetic attestation outage")
        val before = fixture.sentIds.size
        val waiting = fixture.sender.send(fixture.sender.begin("owner")) as EmergencySendResult.Waiting
        assertFalse(waiting.alert.maybeArrived)
        assertEquals(before, fixture.sentIds.size)
    }

    @Test
    fun aLostAnswerIsNotConfirmedWhileNoConnectionIsNotSent() = runBlocking {
        fixture.answer = { EmergencyAlertFixture.failure(Code.INTERNAL, UnknownHostException()) }
        val offline = fixture.sender.send(fixture.sender.begin("owner")) as EmergencySendResult.Waiting
        assertFalse(offline.alert.maybeArrived)
        fixture.answer = { EmergencyAlertFixture.failure(Code.DEADLINE_EXCEEDED) }
        val lost = fixture.sender.send(offline.alert) as EmergencySendResult.Waiting
        assertTrue(lost.alert.maybeArrived)
        // A later attempt without a connection does not make the earlier one certain.
        fixture.answer = { EmergencyAlertFixture.failure(Code.INTERNAL, UnknownHostException()) }
        assertTrue((fixture.sender.send(lost.alert) as EmergencySendResult.Waiting).alert.maybeArrived)
    }

    @Test
    fun afterThirtyMinutesNothingIsSentByItselfButANewPressIsANewAlert() = runBlocking {
        val alert = fixture.sender.begin("owner")
        fixture.clock += EMERGENCY_RETRY_LIMIT_MILLIS - 1
        assertTrue(alert.isWaiting(fixture.clock))
        fixture.clock += 1
        assertEquals(ListenableWorker.Result.success(), worker(alert.id).doWork())
        assertTrue(fixture.sender.send(alert) is EmergencySendResult.Stopped)
        assertTrue(fixture.sentIds.isEmpty())
        assertEquals(30 * 60_000L, EMERGENCY_RETRY_LIMIT_MILLIS)
        val again = fixture.sender.begin("owner")
        assertNotEquals(alert.id, again.id)
        assertTrue(fixture.sender.send(again) is EmergencySendResult.Confirmed)
        // A clock moved far back hides the real age, so it counts as too old.
        assertTrue(again.isExpired(again.requestedAt - 10 * 60_000L))
    }

    @Test
    fun pressingAgainRestartsTheLimitForTheSameAlert() {
        val alert = fixture.sender.begin("owner")
        fixture.clock += 29 * 60_000L
        val again = fixture.sender.begin("owner")
        assertEquals(alert.id, again.id)
        assertEquals(alert.firstAttemptAt, again.firstAttemptAt)
        assertTrue(again.isWaiting(fixture.clock + 29 * 60_000L))
    }

    @Test
    fun signingOutForgetsTheAlertEvenWhileItIsBeingSent() = runBlocking {
        val alert = fixture.sender.begin("owner")
        assertTrue(fixture.store.hasUnconfirmed())
        fixture.duringCall = { EmergencyAlertWorker.forget(app) }
        fixture.sender.send(alert)
        assertNull(fixture.store.get(alert.id))
        assertTrue(fixture.store.all("owner").isEmpty())
        assertFalse(fixture.store.hasUnconfirmed())
        assertEquals(ListenableWorker.Result.success(), worker(alert.id).doWork())
        assertEquals(1, fixture.sentIds.size)
    }

    @Test
    fun aDamagedFileDoesNotStopANewAlert() {
        fixture.sender.begin("owner")
        File(app.noBackupFilesDir, "olive-outgoing.vault").writeBytes(ByteArray(64) { 9 })
        val alert = EmergencyAlertStore(app).begin("owner", fixture.clock) { "fresh" }
        assertEquals("fresh", EmergencyAlertStore(app).get(alert.id)?.id)
    }

    @Test
    fun theServersCountIsReadOnlyWhenItIsThere() {
        assertEquals(0, emergencyAdminCount(mapOf("adminCount" to 0)))
        assertEquals(3, emergencyAdminCount(mapOf("adminCount" to 3L)))
        for (response in listOf(null, "text", emptyMap<String, Any>(), mapOf("adminCount" to "3"), mapOf("adminCount" to -1))) {
            assertNull(emergencyAdminCount(response))
        }
    }
}
