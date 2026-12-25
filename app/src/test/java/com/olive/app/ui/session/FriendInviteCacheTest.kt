package com.olive.app.ui.session

import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.FriendInvite
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriendInviteCacheTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val first = FriendInvite("11112222", "link-1", 1_000L)
    private val second = FriendInvite("33334444", "link-2", 2_000L)
    private val creates = mutableListOf<Pair<String, Boolean>>()
    private val watched = mutableMapOf<String, () -> Unit>()
    private val stopped = mutableListOf<String>()
    private var existing: suspend () -> FriendInvite? = { null }
    private var created: suspend () -> FriendInvite = { first }
    private var time = 0L
    private val cache = FriendInviteCache(
        scope = { scope },
        find = { existing() },
        create = { uid, refresh -> creates += uid to refresh; created() },
        watch = { _, code, gone -> watched[code] = gone; ChatSubscription { stopped += code } },
        now = { time },
    )

    @After
    fun stop() {
        scope.cancel()
    }

    @Test
    fun openingMessagesReusesAnExistingInviteWithoutCreatingOne() = runBlocking<Unit> {
        cache.lookUp("owner")
        assertNull(cache.cached("owner"))
        existing = { second }
        cache.lookUp("owner")
        assertEquals(second, cache.cached("owner"))
        assertEquals(second, cache.get("owner"))
        assertTrue(creates.isEmpty())
    }

    @Test
    fun preparingAndOpeningShareOneRequest() = runBlocking<Unit> {
        val answer = CompletableDeferred<FriendInvite>()
        created = { answer.await() }
        cache.prepare("owner")
        val opened = scope.async { cache.get("owner") }
        assertNull(cache.cached("owner"))
        answer.complete(first)
        assertEquals(first, opened.await())
        assertEquals(first, cache.get("owner"))
        assertEquals(listOf("owner" to false), creates)
    }

    @Test
    fun aFailedRefreshLeavesNoCodeAndCanBeRetried() = runBlocking<Unit> {
        cache.get("owner")
        created = { error("offline") }
        assertEquals("offline", runCatching { cache.get("owner", refresh = true) }.exceptionOrNull()?.message)
        assertNull(cache.cached("owner"))
        assertEquals(listOf(first.code), stopped)
        created = { second }
        assertEquals(second, cache.get("owner", refresh = true))
        assertEquals(second, cache.cached("owner"))
    }

    @Test
    fun claimedExpiredAndOtherAccountsCodesAreNeverReused() = runBlocking<Unit> {
        cache.get("owner")
        assertNull(cache.cached("someone-else"))
        watched.getValue(first.code)()
        assertNull(cache.cached("owner"))
        cache.get("owner")
        time = first.expiresAt
        assertNull(cache.cached("owner"))
        created = { second }
        assertEquals(second, cache.get("someone-else"))
        assertNull(cache.cached("owner"))
    }

    @Test
    fun quickExitDropsTheCodeAndIgnoresALateAnswer() = runBlocking<Unit> {
        val answer = CompletableDeferred<FriendInvite>()
        created = { answer.await() }
        cache.prepare("owner")
        cache.clear()
        answer.complete(first)
        assertNull(cache.cached("owner"))
        assertTrue(watched.isEmpty())
        created = { second }
        cache.get("owner")
        cache.clear()
        assertNull(cache.cached("owner"))
        assertEquals(listOf(second.code), stopped)
    }
}
