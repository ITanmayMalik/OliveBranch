// A share that ended is removed from the server even after a stop without internet, and a newer share never is.
package com.olive.app.location

import com.google.android.gms.tasks.Tasks
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.OnDisconnect
import com.google.firebase.firestore.FirebaseFirestore
import com.olive.app.support.FirestoreTestDriver
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LiveLocationCleanupTest {
    private val context = RuntimeEnvironment.getApplication()
    private val transport = FirestoreTestDriver()
    private val session = "liveLocationSessions/owner"
    private val share = "liveLocationShares/owner/recipients/friend"
    private val removals = mutableListOf<Map<String, Any?>>()
    private var offline = false
    private var node: Map<String, Any>? = null

    private fun snapshot(value: Any?): DataSnapshot = mock(DataSnapshot::class.java).also {
        `when`(it.exists()).thenReturn(value != null)
        `when`(it.value).thenReturn(value)
        if (value is Map<*, *>) for (name in listOf("expiresAt", "active", "updatedAt", "ciphertext")) {
            val child = mock(DataSnapshot::class.java)
            `when`(child.value).thenReturn(value[name])
            `when`(it.child(name)).thenReturn(child)
        }
    }

    private val reference: DatabaseReference = mock(DatabaseReference::class.java, Answer { call ->
        when (call.method.name) {
            "child" -> call.mock
            "onDisconnect" -> mock(OnDisconnect::class.java)
            "get" -> if (offline) Tasks.forException<DataSnapshot>(IOException("offline")) else Tasks.forResult(snapshot(node))
            "updateChildren" -> if (offline) Tasks.forException<Void>(IOException("offline")) else {
                removals += call.getArgument<Map<String, Any?>>(0)
                node = null
                Tasks.forResult<Void>(null)
            }
            else -> RETURNS_DEFAULTS.answer(call)
        }
    })

    /** Runs the clean-up as the signed-in owner. Static stand-ins only work on this thread, so background tries fail. */
    private fun clean(): Boolean = asOwner { LiveLocationCleanup.run(context, "owner") }

    private fun <T> asOwner(action: suspend () -> T): T {
        val database = mock(FirebaseDatabase::class.java)
        `when`(database.reference).thenReturn(reference)
        return mockStatic(FirebaseDatabase::class.java).use { databases ->
            databases.`when`<FirebaseDatabase> { FirebaseDatabase.getInstance(anyString()) }.thenReturn(database)
            mockStatic(FirebaseFirestore::class.java).use { stores ->
                stores.`when`<FirebaseFirestore> { FirebaseFirestore.getInstance() }.thenReturn(transport.db)
                LiveLocationCleanup.signedInUid = { "owner" }
                try {
                    runBlocking { action() }
                } finally {
                    LiveLocationCleanup.signedInUid = { null }
                }
            }
        }
    }

    @Before
    fun setUp() {
        LiveLocationCleanup.signedInUid = { null }
        transport.records[session] = mapOf("ownerUid" to "owner")
        transport.records[share] = mapOf("ownerUid" to "owner")
    }

    @After
    fun tearDown() {
        LiveLocationCleanup.started("owner")
        context.getSharedPreferences("olive_location_sharing", 0).edit().clear().commit()
    }

    private fun save(end: Long) {
        context.getSharedPreferences("olive_location_sharing", 0).edit().putBoolean("live_active", true)
            .putString("live_owner_uid", "owner").putStringSet("live_contacts", setOf("friend"))
            .putLong("live_expires_at", end).putLong("live_server_expires_at", end).commit()
    }

    @Test
    fun aStopWithoutInternetIsFinishedLater() {
        val end = System.currentTimeMillis() + 60_000
        save(end)
        node = mapOf("expiresAt" to end, "active" to true)
        offline = true
        LiveLocationController.stop(context)
        assertFalse(LiveLocationController.active(context))
        assertFalse(clean())
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
        offline = false
        assertTrue(clean())
        assertEquals(listOf(mapOf("liveLocations/owner" to null, "liveLocationTrails/owner" to null)), removals)
        assertFalse(transport.records.containsKey(session))
        assertFalse(transport.records.containsKey(share))
        assertFalse(LiveLocationCleanup.needed(context, "owner"))
    }

    @Test
    fun aRetryNeverRemovesANewerShare() {
        save(System.currentTimeMillis() + 60_000)
        LiveLocationController.stop(context)
        // Started on another phone.
        node = mapOf("expiresAt" to System.currentTimeMillis() + 900_000, "active" to true)
        assertTrue(clean())
        assertTrue(removals.isEmpty())
        assertTrue(transport.records.containsKey(session))
        assertTrue(transport.records.containsKey(share))
    }

    @Test
    fun startingAgainOnThisPhoneReplacesAnOpenRemoval() = runBlocking {
        save(System.currentTimeMillis() + 60_000)
        LiveLocationController.stop(context)
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
        val end = LiveLocationCleanup.open(context, "owner", 120_000) { node = mapOf("expiresAt" to it, "active" to true) }
        assertTrue(clean())
        assertTrue(removals.isEmpty())
        // If the app closes before the share is saved, the empty share is removed as well.
        LiveLocationCleanup.started("owner")
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
        save(end)
        assertFalse(LiveLocationCleanup.needed(context, "owner"))
    }

    private fun lastKnown() = LiveLocationCleanup.lastKnown(context, "owner")

    private fun expired(): Long {
        val end = System.currentTimeMillis() - 1
        save(end)
        node = mapOf("expiresAt" to end, "active" to false, "ciphertext" to "locked")
        LiveLocationCleanup.reconcile(context, "owner")
        return end
    }

    @Test
    fun aShareWhoseTimeIsOverKeepsItsLastPlaceAndIsNeverQueuedForRemoval() {
        expired()
        assertEquals(null, LiveLocationController.saved(context))
        assertEquals(LastKnownPlace.VISIBLE, lastKnown())
        assertFalse(LiveLocationCleanup.needed(context, "owner"))
        assertTrue(clean())
        assertTrue(removals.isEmpty())
        // The contacts still need their key to read the last place.
        assertTrue(transport.records.containsKey(share))
    }

    @Test
    fun stopAfterTheEndRemovesTheLastPlaceAlsoWhenItStartsOffline() {
        expired()
        offline = true
        LiveLocationController.stop(context, "owner")
        assertEquals(LastKnownPlace.REMOVING, lastKnown())
        assertFalse(clean())
        assertEquals(LastKnownPlace.REMOVING, lastKnown())
        offline = false
        assertTrue(clean())
        assertEquals(1, removals.size)
        assertFalse(transport.records.containsKey(share))
        assertEquals(LastKnownPlace.NONE, lastKnown())
    }

    @Test
    fun anOfflineStopIsStillAStopWhenTheTimeRunsOutBeforeTheRetry() {
        val end = System.currentTimeMillis() + 200
        save(end)
        node = mapOf("expiresAt" to end, "active" to true, "ciphertext" to "locked")
        LiveLocationController.stop(context)
        Thread.sleep(250)
        LiveLocationCleanup.reconcile(context, "owner")
        assertEquals(LastKnownPlace.REMOVING, lastKnown())
        assertTrue(clean())
        assertEquals(1, removals.size)
    }

    @Test
    fun theServerTellsANewPhoneThatALastPlaceIsStillVisible() {
        node = mapOf("expiresAt" to 5_000L, "active" to false, "ciphertext" to "locked")
        asOwner { LiveLocationCleanup.refresh(context, "owner") }
        assertEquals(LastKnownPlace.VISIBLE, lastKnown())
        LiveLocationController.stop(context, "owner")
        assertTrue(clean())
        assertEquals(1, removals.size)
        // A share that never got a first place shows nothing to anyone.
        node = mapOf("expiresAt" to 5_000L, "active" to false, "ciphertext" to "pending")
        asOwner { LiveLocationCleanup.refresh(context, "owner") }
        assertEquals(LastKnownPlace.NONE, lastKnown())
    }

    @Test
    fun theNextShareReplacesAKeptLastPlace() = runBlocking {
        expired()
        LiveLocationCleanup.open(context, "owner", 60_000) {}
        LiveLocationCleanup.started("owner")
        assertEquals(LastKnownPlace.REMOVING, lastKnown())
        LiveLocationCleanup.revoke(context, "owner")
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
    }

    @Test
    fun aFailedOpeningIsReportedAndStaysNoted() {
        assertThrows(IOException::class.java) {
            runBlocking { LiveLocationCleanup.open(context, "owner", 60_000) { throw IOException("offline") } }
        }
        LiveLocationCleanup.revoke(context, "owner")
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
    }
}
