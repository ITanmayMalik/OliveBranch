package com.olive.app.data.fakecall

import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.DisconnectCause
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FakeCallConnectionServiceTest {
    private val app: Application = RuntimeEnvironment.getApplication()
    private val service by lazy { Robolectric.setupService(FakeCallConnectionService::class.java) }

    private fun request(address: String? = "tel:7805550123", name: String? = "Mom", check: Boolean = false) = ConnectionRequest(
        FakeCallTelecom.handle(app), address?.let(Uri::parse),
        Bundle().apply {
            putString(FakeCallTelecom.EXTRA_NAME, name)
            putBoolean(FakeCallTelecom.EXTRA_CHECK, check)
        },
    )

    private fun ringing() = service.onCreateIncomingConnection(null, request()) as FakeCallConnection
    private fun waitMillis(time: Long) = ShadowLooper.idleMainLooper(time, TimeUnit.MILLISECONDS)

    @Test
    fun theCallRingsWithTheChosenNumberAndName() {
        val call = ringing()
        assertEquals(Connection.STATE_RINGING, call.state)
        assertEquals("tel:7805550123", call.address.toString())
        assertEquals("Mom", call.callerDisplayName)
        assertNull(service.onCreateIncomingConnection(null, request(name = "  ")).callerDisplayName)
    }

    @Test
    fun theAccountCheckAndIncompleteRequestsNeverRing() {
        for (request in listOf(request(check = true), request(address = null), request(address = "sip:someone"), null)) {
            val call = service.onCreateIncomingConnection(null, request)
            assertEquals(Connection.STATE_DISCONNECTED, call.state)
            assertEquals(DisconnectCause.CANCELED, call.disconnectCause.code)
        }
    }

    @Test
    fun anUnansweredCallStopsAsMissedAfterFortySeconds() {
        val call = ringing()
        waitMillis(FakeCallConnection.RING_MILLIS - 1)
        assertEquals(Connection.STATE_RINGING, call.state)
        waitMillis(1)
        assertEquals(Connection.STATE_DISCONNECTED, call.state)
        assertEquals(DisconnectCause.MISSED, call.disconnectCause.code)
    }

    @Test
    fun anAnsweredCallStaysOpenUntilThePersonHangsUp() {
        val call = ringing()
        call.onAnswer()
        waitMillis(FakeCallConnection.RING_MILLIS * 2)
        assertEquals(Connection.STATE_ACTIVE, call.state)
        call.onHold()
        assertEquals(Connection.STATE_HOLDING, call.state)
        call.onUnhold()
        assertEquals(Connection.STATE_ACTIVE, call.state)
        call.onDisconnect()
        assertEquals(DisconnectCause.LOCAL, call.disconnectCause.code)
    }

    @Test
    fun aDeclinedCallEndsOnceAndCannotBeAnsweredAfterwards() {
        val declines = listOf<(FakeCallConnection) -> Unit>({ it.onReject() }, { it.onReject("I will call back") })
        for (decline in declines) {
            val call = ringing()
            decline(call)
            assertEquals(DisconnectCause.REJECTED, call.disconnectCause.code)
            call.onAnswer()
            call.onDisconnect()
            waitMillis(FakeCallConnection.RING_MILLIS)
            assertEquals(Connection.STATE_DISCONNECTED, call.state)
            assertEquals(DisconnectCause.REJECTED, call.disconnectCause.code)
        }
    }

    @Test
    fun aCallAndroidTurnedAwayIsReportedButAnAccountCheckIsNot() {
        FakeCallStore.saveFailure(app, null)
        service.onCreateIncomingConnectionFailed(null, request(check = true))
        assertNull(FakeCallStore.failure(app))
        service.onCreateIncomingConnectionFailed(null, request())
        assertEquals(FakeCallFailure.Refused, FakeCallStore.failure(app))
    }

    @Test
    fun outgoingCallsAlwaysFail() {
        val call = service.onCreateOutgoingConnection(null, request())
        assertEquals(Connection.STATE_DISCONNECTED, call.state)
        assertEquals(DisconnectCause.ERROR, call.disconnectCause.code)
    }
}
