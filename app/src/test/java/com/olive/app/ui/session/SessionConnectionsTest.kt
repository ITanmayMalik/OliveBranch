package com.olive.app.ui.session

import com.olive.app.data.messaging.*
import com.olive.app.location.AlwaysLocationSharing
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionConnectionsTest {
    private val bob = ConnectionPerson("bob", "bob_b")

    private class Server : ConnectionGateway {
        val calls = mutableListOf<String>()
        var answer: suspend () -> ConnectionEnd = { ConnectionEnd(emptyList(), CheckInAfterRemoval.UNCHANGED) }
        var people = listOf<ConnectionPerson>()
        var offline = false
        override suspend fun end(uid: String, block: Boolean) = answer().also { calls += "end $uid $block" }
        override suspend fun unblock(uid: String) {
            if (offline) error("offline")
            calls += "unblock $uid"
        }
        override suspend fun blocked() = if (offline) error("offline") else people
    }

    private fun test(body: suspend SessionRuntimeFixture.(SessionConnections, Server) -> Unit) = SessionRuntimeFixture().use { f ->
        val server = Server()
        f.runtime.connections.gateway = server
        runBlocking { f.body(f.runtime.connections, server) }
    }

    private fun share(f: SessionRuntimeFixture, vararg contacts: String) =
        f.application.getSharedPreferences("olive_location_sharing", 0).edit()
            .putStringSet("always_on_owner", contacts.mapTo(mutableSetOf()) { "$it/share-$it" }).commit()

    @Test
    fun aFailureIsNeverShownAsDoneAndCanBeRepeated() = test { connections, server ->
        server.answer = { error("offline") }
        connections.ask(bob, block = true)
        var ended = 0
        connections.confirm { ended++ }
        await { !connections.working }
        assertTrue(connections.unfinished)
        assertNull(connections.result)
        assertNotNull(connections.asking)
        assertEquals(0, ended)
        server.answer = { ConnectionEnd(listOf(listOf("bob_b", "cy")), CheckInAfterRemoval.NOBODY_LEFT) }
        server.people = listOf(bob)
        connections.confirm { ended++ }
        await { !connections.working && connections.blocked != null }
        assertEquals(listOf("end bob true"), server.calls)
        assertNull(connections.asking)
        assertEquals(CheckInAfterRemoval.NOBODY_LEFT, connections.result?.end?.checkIn)
        assertEquals(1, ended)
        assertEquals(listOf(bob), connections.blocked)
    }

    @Test
    fun aRunningRemovalCannotBeStartedTwiceOrDismissed() = test { connections, server ->
        val answer = CompletableDeferred<ConnectionEnd>()
        server.answer = { answer.await() }
        connections.ask(bob, block = false)
        connections.confirm()
        connections.confirm()
        connections.dismiss()
        assertNotNull(connections.asking)
        answer.complete(ConnectionEnd(emptyList(), CheckInAfterRemoval.UNCHANGED))
        await { !connections.working }
        assertEquals(listOf("end bob false"), server.calls)
    }

    @Test
    fun nothingOpensOverACoverAndAnotherAccountSeesNothing() = test { connections, _ ->
        connections.ask(bob, block = false)
        assertTrue(connections.open)
        for (screen in listOf(SessionScreen.Cover, SessionScreen.Pin, SessionScreen.Loading)) {
            runtime.state.screen = screen
            assertFalse(connections.open)
        }
        runtime.state.screen = SessionScreen.Safe
        runtime.enrollment = null
        assertFalse(connections.open)
        assertNull(connections.asking)
    }

    @Test
    fun aFailedUnblockKeepsThePersonInTheList() = test { connections, server ->
        server.people = listOf(bob)
        connections.refreshBlocked()
        connections.unblocking = bob
        server.offline = true
        connections.unblock(bob)
        await { !connections.working }
        assertTrue(connections.unblockFailed)
        assertEquals(listOf(bob), connections.blocked)
        server.offline = false
        connections.unblock(bob)
        await { !connections.working }
        assertEquals(emptyList<ConnectionPerson>(), connections.blocked)
        assertNull(connections.unblocking)
    }

    @Test
    fun thisPhoneStopsSharingOnlyWithPeopleWhoAreGone() = test { connections, _ ->
        share(this, "bob", "cy")
        assertEquals(setOf("bob", "cy"), AlwaysLocationSharing.on(application, "owner").keys)
        connections.friendsChanged("owner", listOf(Friend("cy--owner", "cy", "cy_c")))
        assertEquals(setOf("cy"), AlwaysLocationSharing.on(application, "owner").keys)
    }

    @Test
    fun removingStopsThisPhoneEvenWithoutTheServer() = test { connections, server ->
        share(this, "bob", "cy")
        server.answer = { error("offline") }
        connections.ask(bob, block = false)
        connections.confirm()
        await { !connections.working }
        assertEquals(setOf("cy"), AlwaysLocationSharing.on(application, "owner").keys)
    }

    @Test
    fun onlyAClearDoneIsRead() {
        assertThrows(IllegalStateException::class.java) { connectionEnd(JSONObject("{}")) }
        assertEquals(
            ConnectionEnd(listOf(listOf("bob_b", "cy")), CheckInAfterRemoval.FEWER_PEOPLE),
            connectionEnd(JSONObject("""{"done":true,"groups":[{"conversationId":"g","names":["bob_b","cy"]}],"checkIn":"fewer"}""")),
        )
        assertEquals(listOf(bob), blockedPeople(JSONObject("""{"people":[{"uid":"bob","username":"bob_b","blockedAt":1}]}""")))
    }
}
