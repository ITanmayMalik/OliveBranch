// Consent counts only once the server has it, turning off works at once, and an old answer never comes back.
package com.olive.app.location

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.database.DatabaseReference
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.mock
import org.mockito.stubbing.Answer
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class StaffLocationSharingTest {
    private val context = RuntimeEnvironment.getApplication()
    private val updates = java.util.concurrent.CopyOnWriteArrayList<Map<String, Any?>>()
    @Volatile
    private var answer: () -> Task<Void> = { Tasks.forResult(null) }
    private val both = mapOf("staffLocationConsent/owner" to null, "adminLiveLocations/owner" to null)
    private val state get() = StaffLocationSharing.state(context, "owner")

    private val reference: DatabaseReference = mock(DatabaseReference::class.java, Answer { call ->
        when (call.method.name) {
            "child" -> call.mock
            "setValue" -> answer()
            "updateChildren" -> {
                updates += call.getArgument<Map<String, Any?>>(0)
                answer()
            }
            else -> RETURNS_DEFAULTS.answer(call)
        }
    })

    private fun <T> asOwner(action: suspend () -> T): T {
        LiveLocationCleanup.signedInUid = { "owner" }
        return runBlocking { action() }
    }

    @Before
    fun connect() {
        LiveLocationCleanup.signedInUid = { null }
        StaffLocationSharing.root = { reference }
    }

    @After
    fun forget() {
        LiveLocationCleanup.signedInUid = { null }
        StaffLocationSharing.root = { com.olive.app.data.location.LocationDatabase.instance().reference }
        context.getSharedPreferences("olive_staff_location", 0).edit().clear().commit()
    }

    @Test
    fun nothingIsSharedOrAskedBeforeTheServerAnswered() {
        assertEquals(StaffLocationState(), state)
        assertFalse(state.mayTrack)
        assertFalse(state.shouldAsk)
        StaffLocationSharing.consentSeen(context, "owner", agreed = false)
        assertTrue(state.shouldAsk)
        assertFalse(state.mayTrack)
        // Another account on this phone has its own answer.
        assertEquals(StaffLocationState(), StaffLocationSharing.state(context, "other"))
    }

    @Test
    fun notNowEndsTheQuestionAndSharesNothing() {
        StaffLocationSharing.consentSeen(context, "owner", agreed = false)
        StaffLocationSharing.notNow(context, "owner")
        StaffLocationSharing.consentSeen(context, "owner", agreed = false)
        assertFalse(state.shouldAsk)
        assertFalse(state.mayTrack)
    }

    @Test
    fun turningOffStopsAtOnceAndIsRepeatedUntilTheServerConfirmsBothRemovals() {
        StaffLocationSharing.consentSeen(context, "owner", agreed = true)
        assertTrue(state.mayTrack)
        answer = { Tasks.forException(java.io.IOException("offline")) }
        asOwner { StaffLocationSharing.turnOff(context, "owner") }
        assertEquals(StaffLocationChoice.REMOVING, state.choice)
        assertFalse(state.mayTrack)
        // The old answer is still on the server, but it never counts again.
        StaffLocationSharing.consentSeen(context, "owner", agreed = true)
        assertFalse(state.mayTrack)
        assertFalse(asOwner { StaffLocationSharing.run(context, "owner") })
        assertEquals(StaffLocationChoice.REMOVING, state.choice)
        answer = { Tasks.forResult(null) }
        assertTrue(asOwner { StaffLocationSharing.run(context, "owner") })
        assertEquals(StaffLocationChoice.OFF, state.choice)
        assertFalse(state.shouldAsk)
        assertTrue(updates.all { it == both })
        val done = updates.size
        assertTrue(asOwner { StaffLocationSharing.run(context, "owner") })
        assertEquals("a confirmed removal is not repeated", done, updates.size)
    }

    @Test
    fun aRemovalWaitsForItsOwnAccount() {
        StaffLocationSharing.consentSeen(context, "owner", agreed = true)
        StaffLocationSharing.turnOff(context, "owner")
        assertFalse(runBlocking { StaffLocationSharing.run(context, "owner") })
        assertTrue(updates.isEmpty())
        assertEquals(StaffLocationChoice.REMOVING, state.choice)
    }

    @Test
    fun turningOffDuringAnSosLeavesThePointOfTheSos() {
        StaffLocationSharing.consentSeen(context, "owner", agreed = true)
        StaffLocationSharing.emergencySeen(context, "owner", open = true)
        asOwner {
            StaffLocationSharing.turnOff(context, "owner")
            StaffLocationSharing.run(context, "owner")
        }
        assertTrue(updates.isNotEmpty() && updates.all { it == mapOf("staffLocationConsent/owner" to null) })
        assertTrue(state.mayTrack)
        StaffLocationSharing.emergencySeen(context, "owner", open = false)
        assertFalse(state.mayTrack)
    }

    @Test
    fun aPressEndsWhenItIsDiscardedTooOldOrTakenOverByTheServer() {
        StaffLocationSharing.emergencyPressed(context, "owner")
        // The server does not know the alert yet.
        StaffLocationSharing.emergencySeen(context, "owner", open = false)
        assertTrue(state.mayTrack)
        StaffLocationSharing.emergencyDiscarded(context, "owner")
        assertFalse(state.mayTrack)
        StaffLocationSharing.emergencyPressed(context, "owner")
        StaffLocationSharing.emergencySeen(context, "owner", open = true)
        StaffLocationSharing.emergencySeen(context, "owner", open = false)
        assertFalse(state.mayTrack)
        val old = System.currentTimeMillis() - StaffLocationSharing.PRESS_LIMIT_MILLIS
        context.getSharedPreferences("olive_staff_location", 0).edit().putLong("pressed_owner", old).commit()
        assertFalse(state.mayTrack)
    }

    @Test
    fun agreeingCountsOnlyOnceTheServerHasIt() {
        StaffLocationSharing.consentSeen(context, "owner", agreed = false)
        answer = {
            // The database reports a local write before the server has accepted it.
            StaffLocationSharing.consentSeen(context, "owner", agreed = true)
            assertFalse(state.mayTrack)
            Tasks.forException(java.io.IOException("Firebase Database error: Permission denied"))
        }
        assertFalse(asOwner { StaffLocationSharing.agree(context, "owner") })
        assertEquals(StaffLocationChoice.OFF, state.choice)
        assertTrue("the question stays, because it was not answered", state.shouldAsk)
        answer = { Tasks.forResult(null) }
        assertTrue(asOwner { StaffLocationSharing.agree(context, "owner") })
        assertEquals(StaffLocationChoice.ON, state.choice)
        assertTrue(updates.isEmpty())
    }

    @Test
    fun anAnswerWithoutConfirmationIsTakenBack() {
        StaffLocationSharing.consentSeen(context, "owner", agreed = false)
        answer = { Tasks.forException(java.io.IOException("connection lost")) }
        assertFalse(asOwner { StaffLocationSharing.agree(context, "owner") })
        // The late answer arrives after all.
        StaffLocationSharing.consentSeen(context, "owner", agreed = true)
        assertFalse(state.mayTrack)
        answer = { Tasks.forResult(null) }
        assertTrue(asOwner { StaffLocationSharing.run(context, "owner") })
        assertEquals(both, updates.last())
        assertFalse(state.mayTrack)
    }

    @Test
    fun turningOffWhileTheAnswerIsBeingSavedWins() {
        answer = {
            answer = { Tasks.forResult(null) }
            StaffLocationSharing.turnOff(context, "owner")
            Tasks.forResult(null)
        }
        assertFalse(asOwner { StaffLocationSharing.agree(context, "owner") })
        assertFalse(state.mayTrack)
        assertTrue(asOwner { StaffLocationSharing.run(context, "owner") })
        assertEquals(StaffLocationChoice.OFF, state.choice)
    }

    @Test
    fun agreeingOnAnAccountThatIsNotSignedInSavesNothing() {
        assertFalse(runBlocking { StaffLocationSharing.agree(context, "owner") })
        assertFalse(state.mayTrack)
    }
}
