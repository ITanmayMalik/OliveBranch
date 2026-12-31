// Sharing without an end: each contact is separate, off means gone, and nothing is shown as on when it is not.
package com.olive.app.location

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.tasks.Tasks
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.OnDisconnect
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.olive.app.security.EncryptionUtils
import com.olive.app.support.FirestoreTestDriver
import com.olive.app.support.TestAndroidKeyStore
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.mockito.stubbing.Answer
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AlwaysLocationSharingTest {
    private val context = RuntimeEnvironment.getApplication()
    private val transport = FirestoreTestDriver()
    private val keyStore = TestAndroidKeyStore.install()

    /** The server's data by full path of each share. */
    private val nodes = mutableMapOf<String, Map<String, Any?>>()
    private val updates = mutableListOf<Pair<String, Map<String, Any?>>>()
    private val references = mutableMapOf<String, DatabaseReference>()
    private var connection: ValueEventListener? = null
    private var offline = false

    private fun snapshot(value: Any?): DataSnapshot = mock(DataSnapshot::class.java, Answer { call ->
        when (call.method.name) {
            "exists" -> value != null
            "getValue" -> value
            "child" -> snapshot((value as? Map<*, *>)?.get(call.getArgument<String>(0)))
            else -> RETURNS_DEFAULTS.answer(call)
        }
    })

    private fun <T> answer(value: () -> T) =
        if (offline) Tasks.forException(IOException("offline")) else Tasks.forResult(value())

    private fun reference(path: String): DatabaseReference = references.getOrPut(path) {
        mock(DatabaseReference::class.java, Answer { call ->
            when (call.method.name) {
                "child" -> reference("$path/${call.getArgument<String>(0)}".trimStart('/'))
                "onDisconnect" -> mock(OnDisconnect::class.java)
                "get" -> answer { snapshot(nodes[path]) }
                "removeValue" -> answer { nodes.remove(path); null }
                "addValueEventListener" -> call.getArgument<ValueEventListener>(0).also { if (path == ".info/connected") connection = it }
                "updateChildren" -> answer { updates += path to call.getArgument(0); null }
                "orderByKey", "endAt" -> references[path]
                else -> RETURNS_DEFAULTS.answer(call)
            }
        })
    }

    private fun <T> asOwner(action: () -> T): T {
        val database = mock(FirebaseDatabase::class.java)
        `when`(database.reference).thenAnswer { reference("") }
        return mockStatic(FirebaseDatabase::class.java).use { databases ->
            databases.`when`<FirebaseDatabase> { FirebaseDatabase.getInstance(anyString()) }.thenReturn(database)
            mockStatic(FirebaseFirestore::class.java).use { stores ->
                stores.`when`<FirebaseFirestore> { FirebaseFirestore.getInstance() }.thenReturn(transport.db)
                action()
            }
        }
    }

    private fun clean() = asOwner { runBlocking { LiveLocationCleanup.run(context, "owner") } }

    private fun turnOn(contact: String, end: Long = 0L, replace: Boolean = true) = runBlocking {
        val key = EncryptionUtils.generateSymmetricKey()
        AlwaysLocationSharing.start(context, "owner", "Synthetic user", contact, replace) { id ->
            nodes["liveLocationAlways/owner/$contact"] = mapOf("shareId" to id)
            OpenedShare(key, end)
        }
        key
    }

    private fun turnOff(contact: String) =
        AlwaysLocationSharing.stop(context, "owner", contact, AlwaysLocationSharing.on(context, "owner")[contact].orEmpty())

    @Before
    fun setUp() {
        // Background tries stay signed out, because the stand-in for the server exists only on this thread.
        val testThread = Thread.currentThread()
        LiveLocationCleanup.signedInUid = { "owner".takeIf { Thread.currentThread() === testThread } }
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    @After
    fun tearDown() {
        LiveLocationCleanup.signedInUid = { null }
        context.getSharedPreferences("olive_location_sharing", 0).edit().clear().commit()
        keyStore.close()
    }

    @Test
    fun turningOffOneContactOfflineIsFinishedLaterAndLeavesTheOtherOn() {
        turnOn("a")
        turnOn("b")
        offline = true
        turnOff("a")
        assertEquals(setOf("b"), AlwaysLocationSharing.on(context, "owner").keys)
        assertEquals(setOf("a"), AlwaysLocationSharing.removing(context, "owner"))
        assertFalse(clean())
        assertTrue("liveLocationAlways/owner/a" in nodes)
        offline = false
        assertTrue(clean())
        assertEquals(setOf("liveLocationAlways/owner/b"), nodes.keys)
        assertTrue(AlwaysLocationSharing.removing(context, "owner").isEmpty())
    }

    @Test
    fun anOldRemovalNeverEndsAShareTurnedOnAgainOnAnotherPhone() {
        turnOn("a")
        turnOff("a")
        nodes["liveLocationAlways/owner/a"] = mapOf("shareId" to "from-another-phone")
        assertTrue(clean())
        assertTrue("liveLocationAlways/owner/a" in nodes)
    }

    @Test
    fun aStartThatFailsOrIsOvertakenBySigningOutIsRemovedAndNeverLeftOn() {
        assertThrows(IOException::class.java) {
            runBlocking { AlwaysLocationSharing.start(context, "owner", "", "a") { id ->
                nodes["liveLocationAlways/owner/a"] = mapOf("shareId" to id)
                throw IOException("no answer")
            } }
        }
        assertThrows(IOException::class.java) {
            runBlocking { AlwaysLocationSharing.start(context, "owner", "", "b") { id ->
                nodes["liveLocationAlways/owner/b"] = mapOf("shareId" to id)
                AlwaysLocationSharing.stopAll(context, "owner")
                OpenedShare(EncryptionUtils.generateSymmetricKey())
            } }
        }
        assertTrue(AlwaysLocationSharing.on(context, "owner").isEmpty())
        assertTrue(LiveLocationCleanup.anythingShared(context, "owner"))
        assertTrue(clean())
        assertTrue(nodes.isEmpty())
        assertFalse(LiveLocationCleanup.anythingShared(context, "owner"))
    }

    @Test
    fun turningOffAlsoTakesTheContactOutOfATimedShareAndOfAKeptLastPlace() {
        saveTimed(setOf("a", "b"), System.currentTimeMillis() + 60_000)
        turnOn("a")
        turnOff("a")
        assertEquals(setOf("b"), LiveLocationController.selected(context))
        transport.records["liveLocationShares/owner/recipients/a"] = mapOf("ownerUid" to "owner")
        nodes["liveLocations/owner"] = mapOf("expiresAt" to 5L, "authorized" to mapOf("a" to true, "b" to true))
        assertTrue(clean())
        assertEquals(
            listOf("" to mapOf("liveLocations/owner/authorized/a" to null, "liveLocations/owner/active" to false)), updates,
        )
        assertFalse("liveLocationShares/owner/recipients/a" in transport.records)
    }

    @Test
    fun signingOutIsConfirmedOnlyWhenTheServerAnswered() {
        turnOn("a")
        offline = true
        assertFalse(asOwner { runBlocking { LiveLocationCleanup.removeEverything(context, "owner") } })
        assertTrue(LiveLocationCleanup.anythingShared(context, "owner"))
        offline = false
        assertTrue(asOwner { runBlocking { LiveLocationCleanup.removeEverything(context, "owner") } })
        assertTrue(nodes.isEmpty())
    }

    @Test
    fun theStateIsOnOnlyWhileTheServerHasARecentPlace() {
        val now = 100 * 60_000L
        fun status(on: Map<String, String>, row: AlwaysShareRow?, following: Boolean = true, off: Set<String> = emptySet()) =
            AlwaysLocationSharing.describe(on, off, listOfNotNull(row), following, now).singleOrNull()?.status
        val on = mapOf("a" to "one")
        assertEquals(AlwaysStatus.ON, status(on, AlwaysShareRow("a", "one", now - 60_000)))
        assertEquals(AlwaysStatus.SILENT, status(on, AlwaysShareRow("a", "one", now - 6 * 60_000)))
        assertEquals(AlwaysStatus.SILENT, status(on, AlwaysShareRow("a", "one", 0L)))
        assertEquals(AlwaysStatus.SILENT, status(on, AlwaysShareRow("a", "other", now)))
        assertEquals(AlwaysStatus.PAUSED, status(on, AlwaysShareRow("a", "one", now), following = false))
        assertEquals(AlwaysStatus.ELSEWHERE, status(emptyMap(), AlwaysShareRow("a", "one", now)))
        assertEquals(AlwaysStatus.REMOVING, status(emptyMap(), AlwaysShareRow("a", "one", now), off = setOf("a")))
        assertNull(status(emptyMap(), null))
    }

    @Test
    fun aTimeForOneContactEndsAloneAndStaysVisibleUntilItIsRemoved() {
        val now = System.currentTimeMillis()
        turnOn("a", now + 400)
        turnOn("b")
        val a = AlwaysLocationSharing.on(context, "owner").getValue("a")
        assertEquals(setOf("a", "b"), AlwaysLocationSharing.grants(context).keys)
        assertEquals(now + 400, AlwaysLocationSharing.nextEnd(context, "owner"))
        Thread.sleep(500)
        assertEquals(setOf("b"), AlwaysLocationSharing.grants(context).keys)
        assertFalse(AlwaysLocationSharing.maySend(context, "owner", "a", a))
        assertEquals(0L, AlwaysLocationSharing.nextEnd(context, "owner"))
        // The last place is still on the server, so signing out still has to warn and remove it.
        assertTrue(LiveLocationCleanup.anythingShared(context, "owner"))
        val shares = AlwaysLocationSharing.describe(
            AlwaysLocationSharing.on(context, "owner"), emptySet(), listOf(AlwaysShareRow("a", a, now, now + 400)),
            true, now + 500, AlwaysLocationSharing.ends(context, "owner"),
        ).associateBy { it.contactUid }
        assertEquals(AlwaysStatus.ENDED, shares.getValue("a").status)
        assertEquals(AlwaysStatus.SILENT, shares.getValue("b").status)
        turnOff("a")
        assertTrue(clean())
        assertEquals(setOf("liveLocationAlways/owner/b"), nodes.keys)
        assertTrue(AlwaysLocationSharing.ends(context, "owner").isEmpty())
    }

    @Test
    fun aTimeNeverShortensAShareThatIsAlreadyRunning() {
        turnOn("a")
        val always = AlwaysLocationSharing.on(context, "owner")
        turnOn("a", System.currentTimeMillis() + 60_000, replace = false)
        assertEquals(always, AlwaysLocationSharing.on(context, "owner"))
        assertTrue(AlwaysLocationSharing.ends(context, "owner").isEmpty())
        // Always may follow a time, and then there is no end any more.
        turnOn("b", System.currentTimeMillis() + 60_000)
        turnOn("b")
        assertEquals(0L, AlwaysLocationSharing.nextEnd(context, "owner"))
        assertTrue(AlwaysLocationSharing.ends(context, "owner").isEmpty())
    }

    @Test
    fun aRestartNeedsTheBackgroundLocationPermission() {
        turnOn("a")
        while (shadowOf(context).nextStartedService != null) Unit
        LiveLocationRestartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(shadowOf(context).nextStartedService)
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        LiveLocationRestartReceiver().onReceive(context, Intent(Intent.ACTION_MY_PACKAGE_REPLACED))
        assertEquals(LiveLocationService::class.java.name, shadowOf(context).nextStartedService?.component?.className)
        // Nobody else's sharing starts when another account is signed in.
        LiveLocationCleanup.signedInUid = { "someone-else" }
        LiveLocationRestartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(shadowOf(context).nextStartedService)
    }

    @Test
    fun aRestartContinuesATimedShareUntilItIsStopped() {
        shadowOf(context).grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        saveTimed(setOf("a"), System.currentTimeMillis() + 60_000)
        LiveLocationRestartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(LiveLocationService::class.java.name, shadowOf(context).nextStartedService?.component?.className)
        context.getSharedPreferences("olive_location_sharing", 0).edit().putBoolean("live_active", false).commit()
        LiveLocationRestartReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertNull(shadowOf(context).nextStartedService)
    }

    private fun saveTimed(contacts: Set<String>, end: Long) {
        LiveLocationKeyStore(context).save("owner", EncryptionUtils.generateSymmetricKey())
        context.getSharedPreferences("olive_location_sharing", 0).edit().putBoolean("live_active", true)
            .putString("live_owner_uid", "owner").putStringSet("live_contacts", contacts)
            .putLong("live_expires_at", end).putLong("live_server_expires_at", end).commit()
    }

    @Test
    fun whenATimedShareEndsOnlyTheContactWhoIsAlwaysOnGetsNewPlaces() {
        val key = turnOn("a")
        turnOn("c")
        // Asked for in a chat, so this contact has an own end.
        turnOn("d", System.currentTimeMillis() + 1_500)
        saveTimed(setOf("b"), System.currentTimeMillis() + 1_500)
        val fused = mock(FusedLocationProviderClient::class.java)
        var callback: LocationCallback? = null
        `when`(
            fused.requestLocationUpdates(
                any<LocationRequest>() ?: LocationRequest.Builder(1000).build(),
                any<LocationCallback>() ?: object : LocationCallback() {}, any<Looper>() ?: Looper.getMainLooper(),
            )
        ).thenAnswer { callback = it.getArgument(1); Tasks.forResult<Void>(null) }
        asOwner {
            mockStatic(LocationServices::class.java).use { services ->
                services.`when`<FusedLocationProviderClient> {
                    LocationServices.getFusedLocationProviderClient(any<Context>())
                }.thenReturn(fused)
                val service = Robolectric.buildService(LiveLocationService::class.java).create().get()
                assertEquals(Service.START_REDELIVER_INTENT, service.onStartCommand(Intent(), 0, 1))
                assertTrue(LiveLocationService.running.value)
                var latitude = 53.0
                var time = System.currentTimeMillis()
                fun move() {
                    updates.clear()
                    latitude += 0.001
                    time += 3_000
                    val place = Location("fixture").also {
                        it.latitude = latitude; it.longitude = -113.0; it.accuracy = 5f; it.speed = 1.5f; it.time = time
                    }
                    callback!!.onLocationResult(LocationResult.create(listOf(place)))
                    shadowOf(Looper.getMainLooper()).idle()
                }
                fun targets() = updates.flatMap { (path, change) -> if (path.isEmpty()) change.keys else setOf(path) }

                // Offline nothing is queued for contacts who are always on.
                move()
                assertTrue(targets().none { it.startsWith("liveLocationAlways") })
                updates.clear()
                connection!!.onDataChange(snapshot(true))
                assertEquals(listOf("a", "c", "d").map { "liveLocationAlways/owner/$it" }, targets().sorted())
                val sent = updates.first { it.first.endsWith("/a") }.second
                assertEquals(setOf("shareId", "ciphertext", "updatedAt", "active"), sent.keys)
                val place = JSONObject(EncryptionUtils.decryptText(sent["ciphertext"] as String, key))
                assertEquals("Synthetic user", place.getString("name"))
                // The other contact has another key, so one can never open the place of the other.
                val other = updates.first { it.first.endsWith("/c") }.second["ciphertext"] as String
                assertThrows(Exception::class.java) { EncryptionUtils.decryptText(other, key) }

                // The time of the timed share runs out.
                Thread.sleep(1_600)
                move()
                assertEquals(listOf("liveLocationAlways/owner/a", "liveLocationAlways/owner/c"), targets().sorted())
                assertEquals(LastKnownPlace.VISIBLE, LiveLocationCleanup.lastKnown(context, "owner"))
                assertFalse(shadowOf(service).isStoppedBySelf)

                // The last place of the contact with an end is still there.
                assertTrue("liveLocationAlways/owner/d" in nodes)
                turnOff("d")

                turnOff("a")
                move()
                assertEquals(listOf("liveLocationAlways/owner/c"), targets())

                // Without the permission it is paused, and contacts are told that the place is not live.
                shadowOf(context).denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
                updates.clear()
                assertEquals(Service.START_NOT_STICKY, service.onStartCommand(Intent(), 0, 2))
                assertEquals(listOf("liveLocationAlways/owner/c" to mapOf("active" to false)), updates)
                assertFalse(LiveLocationService.running.value)
                assertEquals(setOf("c"), AlwaysLocationSharing.on(context, "owner").keys)
                service.onDestroy()
            }
        }
    }

    @Test
    fun followingStopsWhenTheOnlyContactReachesTheEnd() {
        turnOn("a", System.currentTimeMillis() + 1_000)
        val fused = mock(FusedLocationProviderClient::class.java)
        `when`(
            fused.requestLocationUpdates(
                any<LocationRequest>() ?: LocationRequest.Builder(1000).build(),
                any<LocationCallback>() ?: object : LocationCallback() {}, any<Looper>() ?: Looper.getMainLooper(),
            )
        ).thenReturn(Tasks.forResult(null))
        asOwner {
            mockStatic(LocationServices::class.java).use { services ->
                services.`when`<FusedLocationProviderClient> {
                    LocationServices.getFusedLocationProviderClient(any<Context>())
                }.thenReturn(fused)
                val service = Robolectric.buildService(LiveLocationService::class.java).create().get()
                service.onStartCommand(Intent(), 0, 1)
                assertTrue(LiveLocationService.running.value)
                Thread.sleep(1_100)
                shadowOf(Looper.getMainLooper()).idleFor(3, java.util.concurrent.TimeUnit.SECONDS)
                assertFalse(LiveLocationService.running.value)
                assertTrue("liveLocationAlways/owner/a" in nodes)
                service.onDestroy()
            }
        }
    }
}
