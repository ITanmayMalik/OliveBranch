// Live sharing shows as on while it starts, and Stop during the start is final.
package com.olive.app.ui.users.user.location

import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.UserProfile
import com.olive.app.data.location.LocationSharingDataSource
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.data.messaging.ChatSubscription
import com.olive.app.data.messaging.Friend
import com.olive.app.location.LiveLocationCleanup
import com.olive.app.location.LiveLocationController
import com.olive.app.location.LiveLocationState
import com.olive.app.security.EncryptionUtils
import com.olive.app.support.TestAndroidKeyStore
import javax.crypto.SecretKey
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LocationSharingStartStopTest {
    private val context = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val source = SlowSharing()
    private val controller = LocationMapController(context, scope, source)
    private val friend = Friend("pair", "trusted", "Trusted")
    private val configuration = LocationMapConfiguration(
        AccountIdentity("owner", "fixture_owner"),
        UserProfile("fixture_owner", "Fixture owner", "", "", "1991-01-02", "English", "", "", ""),
        listOf(friend), false, "You", "Saved address",
    )
    private var started = false

    private fun start() = controller.startSharingWith(
        configuration, listOf(friend), 60_000, { true }, "permission", "error", onStarted = { started = true },
    )

    @After
    fun tearDown() {
        controller.clear()
        context.getSharedPreferences("olive_location_sharing", 0).edit().clear().commit()
        LiveLocationState.update(null)
        scope.cancel()
    }

    @Test
    fun stopBeforeTheKeyArrivesKeepsSharingOff() {
        start()
        assertTrue(controller.state.liveActive)
        assertTrue(controller.state.working)

        controller.stopSharing()
        source.key.complete(null)

        assertFalse(controller.state.liveActive)
        assertFalse(controller.state.working)
        assertFalse(LiveLocationController.active(context))
        assertEquals(emptyList<Friend>(), source.recipientUpdates.last())
        assertFalse(started)
    }

    @Test
    fun theEmptyShareIsOnTheServerBeforeAnyContactIsTold() {
        start()
        assertEquals(listOf("open:trusted", "recipients:1"), source.calls)
        assertTrue(source.openedUntil > System.currentTimeMillis())
        controller.stopSharing()
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
    }

    @Test
    fun aShareThatCannotBeOpenedTellsNobodyAndIsCleanedUp() {
        source.openFailure = java.io.IOException("offline")
        start()
        assertFalse(controller.state.liveActive)
        assertFalse(controller.state.working)
        assertTrue(source.recipientUpdates.all { it.isEmpty() })
        assertTrue(LiveLocationCleanup.needed(context, "owner"))
    }

    @Test
    fun stopWhileWaitingForTheFirstUploadIgnoresTheLateUpload() {
        TestAndroidKeyStore.install().use {
            source.key.complete(EncryptionUtils.generateSymmetricKey())
            start()
            assertTrue(controller.state.liveActive)
            assertTrue(LiveLocationController.active(context))

            controller.stopSharing()
            LiveLocationState.update(
                MapLocationPoint("owner", "owner", 53.5, -113.5, System.currentTimeMillis(), true),
            )

            assertFalse(controller.state.liveActive)
            assertFalse(LiveLocationController.active(context))
            assertEquals(emptyList<Friend>(), source.recipientUpdates.last())
            assertFalse(started)
        }
    }

    private class SlowSharing : LocationSharingDataSource {
        val key = CompletableDeferred<SecretKey?>()
        val recipientUpdates = mutableListOf<List<Friend>>()

        override fun staticSharingEnabled(uid: String) = false
        override suspend fun setStaticSharing(
            identity: AccountIdentity, profile: UserProfile, friends: List<Friend>, enabled: Boolean,
        ) = Unit

        val calls = mutableListOf<String>()
        var openedUntil = 0L
        var openFailure: Exception? = null

        override suspend fun openLiveShare(ownerUid: String, recipientUids: Set<String>, expiresAt: Long) {
            calls += "open:${recipientUids.joinToString()}"
            openedUntil = expiresAt
            openFailure?.let { throw it }
        }

        override suspend fun setLiveRecipients(ownerUid: String, friends: List<Friend>): SecretKey? {
            calls += "recipients:${friends.size}"
            recipientUpdates.add(friends.toList())
            return if (friends.isEmpty()) null else key.await()
        }

        override fun observeStaticContacts(
            currentUid: String, friends: List<Friend>, onUpdate: (List<MapLocationPoint>) -> Unit,
        ) = ChatSubscription {}

        override fun observeLiveFriends(
            currentUid: String, friends: List<Friend>, onUpdate: (List<MapLocationPoint>) -> Unit,
        ) = ChatSubscription {}
    }
}
