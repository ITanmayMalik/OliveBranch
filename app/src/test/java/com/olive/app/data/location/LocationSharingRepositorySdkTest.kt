package com.olive.app.data.location

import com.google.firebase.Timestamp
import com.google.firebase.database.*
import com.olive.app.data.account.*
import com.olive.app.data.messaging.Friend
import com.olive.app.security.*
import com.olive.app.support.*
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.Date

@RunWith(RobolectricTestRunner::class)
class LocationSharingRepositorySdkTest {
    private val transport = FirestoreTestDriver()
    private val repository = LocationSharingRepository(RuntimeEnvironment.getApplication(), transport.db)
    private val friend = Friend("accepted", "friend", "friend_fixture")
    private fun register() { transport.records["messageDirectory/friend_fixture"] = mapOf("uid" to "friend", "publicKey" to java.util.Base64.getEncoder().encodeToString(KeyManager.getOrCreatePublicKey().encoded)) }

    @Test
    fun adminFeedSortsValidUserLocationsAndUnsubscribes() {
        val database = mock(FirebaseDatabase::class.java)
        val root = mock(DatabaseReference::class.java)
        val feed = mock(DatabaseReference::class.java)
        val listener = org.mockito.ArgumentCaptor.forClass(ValueEventListener::class.java)
        `when`(database.reference).thenReturn(root)
        `when`(root.child("adminLiveLocations")).thenReturn(feed)
        fun row(
            uid: String?, name: String = "", latitude: Double? = 53.5,
            longitude: Double? = -113.5, timestamp: Long? = 100L, active: Boolean = false,
        ): DataSnapshot {
            val row = mock(DataSnapshot::class.java)
            `when`(row.key).thenReturn(uid)
            fun <T> child(key: String, type: Class<T>, value: T?) {
                val node = mock(DataSnapshot::class.java)
                `when`(row.child(key)).thenReturn(node)
                `when`(node.getValue(type)).thenReturn(value)
            }
            child("name", String::class.java, name)
            child("latitude", Double::class.java, latitude)
            child("longitude", Double::class.java, longitude)
            child("updatedAt", Long::class.java, timestamp)
            child("active", Boolean::class.java, active)
            child("accuracy", Double::class.java, 4.5)
            return row
        }
        val snapshot = mock(DataSnapshot::class.java)
        val rows = listOf(
            row("z", latitude = 53.6), row("b", "A location", active = true), row(null),
            row("missing-latitude", latitude = null), row("missing-longitude", longitude = null),
            row("invalid", longitude = -181.0), row("missing-time", timestamp = null),
        )
        `when`(snapshot.children).thenReturn(rows)
        val updates = mutableListOf<List<MapLocationPoint>>()
        val errors = mutableListOf<Throwable>()
        var now = 100L
        val subscription = AdminLocationRepository({ database }, { now }).observe({ updates += it }, { errors += it })
        val ignored = mock(ValueEventListener::class.java)
        verify(feed).addValueEventListener(listener.capture() ?: ignored)
        listener.value.onDataChange(snapshot)
        assertEquals(listOf("b", "z"), updates.single().map { it.uid })
        assertEquals("z", updates.single().last().name)
        assertTrue(updates.single().first().live)
        assertTrue(updates.single().last().lastKnown)
        assertEquals(4.5f, updates.single().first().accuracy)
        // The phone still says it is sharing, but its position is too old to be called live.
        now += LIVE_POSITION_MILLIS + 1
        listener.value.onDataChange(snapshot)
        assertTrue(updates.last().first().lastKnown)
        assertFalse(updates.last().first().live)
        val cancelled = DatabaseError.fromCode(DatabaseError.PERMISSION_DENIED)
        listener.value.onCancelled(cancelled)
        assertEquals(listOf(cancelled.message), errors.map { it.message })
        assertEquals(
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED,
            (errors.single() as com.google.firebase.firestore.FirebaseFirestoreException).code,
        )
        subscription.close()
        verify(feed).removeEventListener(listener.value)
    }

    @Test
    fun liveRecipientsRotateKeysRemoveOldGrantsAndRejectUnverifiedIdentities() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            register()
            val path = "liveLocationShares/owner/recipients/friend"
            transport.records["liveLocationShares/owner/recipients/old"] = mapOf("ownerUid" to "owner")
            val key = repository.setLiveRecipients("owner", listOf(friend, friend))!!
            assertFalse(transport.records.containsKey("liveLocationShares/owner/recipients/old"))
            val row = transport.records.getValue(path)
            assertArrayEquals(key.encoded, KeyManager.unwrapKey(row["wrappedKey"] as String).encoded)
            transport.records["messageDirectory/friend_fixture"] = mapOf("uid" to "impostor", "publicKey" to java.util.Base64.getEncoder().encodeToString(KeyManager.getOrCreatePublicKey().encoded))
            assertThrows(IllegalArgumentException::class.java) { runBlocking { repository.setLiveRecipients("owner", listOf(friend)) } }
            assertEquals(row, transport.records[path])
            assertNull(repository.setLiveRecipients("owner", emptyList()))
            assertFalse(transport.records.containsKey(path))
        }
    }

    @Test
    fun savedAddressSharesEncryptedCoordinatesAndDisablingDeletesRecipients() = runBlocking<Unit> {
        TestAndroidKeyStore.install().use {
            register()
            val profile = UserProfile("fixture_owner", "Synthetic Person", "", "", "2000-01-01", "English", "", "Alberta", "", address = DeliveryAddress(latitude = 53.5, longitude = -113.5))
            repository.setStaticSharing(AccountIdentity("owner", "fixture_owner"), profile, listOf(friend), true)
            assertTrue(repository.staticSharingEnabled("owner"))
            val row = transport.records.getValue("sharedLocations/owner/recipients/friend")
            val plain = JSONObject(EncryptionUtils.decryptText(row["ciphertext"] as String, KeyManager.unwrapKey(row["wrappedKey"] as String)))
            assertEquals(53.5, plain.getDouble("latitude"), 0.0)
            assertEquals("Synthetic Person", plain.getString("name"))
            repository.setStaticSharing(AccountIdentity("owner", "fixture_owner"), profile, listOf(friend), false)
            assertFalse(repository.staticSharingEnabled("owner"))
            assertFalse(transport.records.containsKey("sharedLocations/owner/recipients/friend"))
        }
    }

    @Test
    fun savedLocationListenersRemoveRevokedAndCorruptPointsAndStopOnClose() {
        TestAndroidKeyStore.install().use {
            val key = EncryptionUtils.generateSymmetricKey()
            val path = "sharedLocations/friend/recipients/owner"
            transport.records[path] = mapOf("wrappedKey" to KeyManager.wrapKey(key, KeyManager.getOrCreatePublicKey()), "ciphertext" to EncryptionUtils.encryptText("{\"name\":\"Synthetic friend\",\"latitude\":53,\"longitude\":-113}", key), "updatedAt" to Timestamp(Date(500)))
            var latest = emptyList<MapLocationPoint>()
            val subscription = repository.observeStaticContacts("owner", listOf(friend)) { latest = it }
            transport.emit(path)
            assertEquals("Synthetic friend", latest.single().name)
            assertFalse(latest.single().live)
            transport.records[path] = mapOf("wrappedKey" to "corrupt")
            transport.emit(path)
            assertTrue(latest.isEmpty())
            transport.records.remove(path)
            transport.emit(path)
            subscription.close()
            assertTrue(transport.listeners.all { it.closed })
        }
    }

    @Test
    fun liveMapRejectsUnauthorizedLocationsAndAcceptsOnlyFreshAuthenticatedTrailPoints() {
        TestAndroidKeyStore.install().use {
            val key = EncryptionUtils.generateSymmetricKey()
            val path = "liveLocationShares/friend/recipients/owner"
            transport.records[path] = mapOf("wrappedKey" to KeyManager.wrapKey(key, KeyManager.getOrCreatePublicKey()))
            val database = mock(FirebaseDatabase::class.java)
            val refs = mutableMapOf<String, DatabaseReference>()
            val values = mutableMapOf<String, ValueEventListener>()
            var children: ChildEventListener? = null
            fun ref(path: String): DatabaseReference = refs.getOrPut(path) {
                mock(DatabaseReference::class.java, Answer { call -> when(call.method.name) {
                    "child" -> ref(path + "/" + call.getArgument<String>(0))
                    "orderByChild", "startAt" -> refs[path]
                    "addValueEventListener" -> { values[path] = call.getArgument(0); call.arguments[0] }
                    "addChildEventListener" -> { children = call.getArgument(0); call.arguments[0] }
                    else -> RETURNS_DEFAULTS.answer(call)
                } })
            }
            `when`(database.reference).thenReturn(ref(""))
            mockStatic(FirebaseDatabase::class.java).use { static ->
                static.`when`<FirebaseDatabase> { FirebaseDatabase.getInstance(anyString()) }.thenReturn(database)
                var latest = emptyList<MapLocationPoint>()
                val subscription = repository.observeLiveFriends("owner", listOf(friend)) { latest = it }
                transport.emit(path)
                val listener = values.getValue("/liveLocations/friend")
                val now = System.currentTimeMillis()
                fun snapshot(data: Map<String, Any?>, key: String = "point"): DataSnapshot = mock(DataSnapshot::class.java, Answer { call -> when(call.method.name) {
                    "getKey" -> key
                    "child" -> {
                        val value = data[call.getArgument<String>(0)]
                        val childData = (value as? Map<*, *>)?.entries?.associate { (key, childValue) ->
                            check(key is String) { "Snapshot field names must be strings" }
                            key to childValue
                        } ?: mapOf("value" to value)
                        snapshot(childData)
                    }
                    "getValue" -> data["value"]
                    else -> RETURNS_DEFAULTS.answer(call)
                } })
                val payload = EncryptionUtils.encryptText("{\"name\":\"Live fixture\",\"latitude\":53,\"longitude\":-113,\"accuracy\":5}", key)
                val live = mapOf("updatedAt" to now, "active" to true, "ciphertext" to payload, "authorized" to mapOf("owner" to true))
                listener.onDataChange(snapshot(live))
                assertTrue(latest.single().live)
                assertEquals(5f, latest.single().accuracy)
                val point = snapshot(mapOf("updatedAt" to now, "ciphertext" to payload))
                children!!.onChildAdded(point, null)
                assertEquals(1, latest.single().trail.size)
                children!!.onChildChanged(point, null)
                children!!.onChildRemoved(point)
                assertTrue(latest.single().trail.isEmpty())
                children!!.onChildAdded(snapshot(mapOf("updatedAt" to 1L, "ciphertext" to payload)), null)
                assertTrue(latest.single().trail.isEmpty())
                // Without an end time (older versions), a stopped or silent share is hidden.
                listener.onDataChange(snapshot(live + ("active" to false)))
                assertTrue(latest.isEmpty())
                listener.onDataChange(snapshot(live + ("updatedAt" to now - 6 * 60_000L)))
                assertTrue(latest.isEmpty())
                // While a share with an end time runs, a quiet phone still shows its last known place.
                val timed = live + ("expiresAt" to System.currentTimeMillis() + 60_000L)
                listener.onDataChange(snapshot(timed + ("active" to false)))
                assertTrue(latest.single().lastKnown)
                listener.onDataChange(snapshot(timed + ("updatedAt" to now - 6 * 60_000L)))
                assertTrue(latest.single().lastKnown)
                assertFalse(latest.single().live)
                // At the end only the last place stays, never as live, with no new event.
                listener.onDataChange(snapshot(live + ("expiresAt" to System.currentTimeMillis() + 400L)))
                children!!.onChildAdded(point, null)
                assertTrue(latest.single().live)
                assertEquals(1, latest.single().trail.size)
                val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                Thread.sleep(500)
                looper.idleFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                assertTrue(latest.single().lastKnown)
                assertFalse(latest.single().live)
                assertTrue(latest.single().trail.isEmpty())
                // A map opened after the end is refused the trail but still shows the last place.
                children!!.onCancelled(DatabaseError.fromCode(DatabaseError.PERMISSION_DENIED))
                assertTrue(latest.single().lastKnown)
                looper.idleFor(1, java.util.concurrent.TimeUnit.MINUTES)
                assertSame(listener, values.getValue("/liveLocations/friend"))
                // A refused listener is replaced after a wait, so a share that starts later is still found.
                listener.onCancelled(DatabaseError.fromCode(DatabaseError.PERMISSION_DENIED))
                assertSame(listener, values.getValue("/liveLocations/friend"))
                looper.idleFor(1, java.util.concurrent.TimeUnit.SECONDS)
                val second = values.getValue("/liveLocations/friend")
                assertNotSame(listener, second)
                second.onDataChange(snapshot(live))
                assertTrue(latest.single().live)
                // Once the friend's share record is gone, nothing is tried again.
                second.onCancelled(DatabaseError.fromCode(DatabaseError.PERMISSION_DENIED))
                transport.records.remove(path)
                transport.emit(path)
                looper.idleFor(2, java.util.concurrent.TimeUnit.MINUTES)
                assertSame(second, values.getValue("/liveLocations/friend"))
                // A share without an end has its own place, and the trail is only what arrived while watching.
                val always = values.getValue("/liveLocationAlways/friend/owner")
                val forever = live - "authorized" + ("wrappedKey" to KeyManager.wrapKey(key, KeyManager.getOrCreatePublicKey()))
                always.onDataChange(snapshot(forever + ("updatedAt" to now - 1_000L)))
                always.onDataChange(snapshot(forever))
                assertTrue(latest.single().live)
                assertEquals(2, latest.single().trail.size)
                // A lost phone: the last place stays with its time, never as live and never with a trail.
                always.onDataChange(snapshot(forever + ("updatedAt" to now - 6 * 60_000L)))
                assertTrue(latest.single().lastKnown)
                assertFalse(latest.single().live)
                assertTrue(latest.single().trail.isEmpty())
                assertEquals(now - 6 * 60_000L, latest.single().updatedAt)
                // A share with this contact alone can also have an end. Its last place then stays, never as live.
                always.onDataChange(snapshot(forever + ("expiresAt" to System.currentTimeMillis() + 400L)))
                assertTrue(latest.single().live)
                Thread.sleep(500)
                looper.idleFor(500, java.util.concurrent.TimeUnit.MILLISECONDS)
                assertTrue(latest.single().lastKnown)
                assertFalse(latest.single().live)
                assertTrue(latest.single().trail.isEmpty())
                always.onDataChange(snapshot(emptyMap()))
                assertTrue(latest.isEmpty())
                subscription.close()
                assertTrue(transport.listeners.all { it.closed })
            }
        }
    }
}
