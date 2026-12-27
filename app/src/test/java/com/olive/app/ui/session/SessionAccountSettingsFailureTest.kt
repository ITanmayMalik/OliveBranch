// Checks settings changes that go wrong: lost answers, locked PINs and account keys that another phone already made.
package com.olive.app.ui.session

import com.olive.app.R
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountKeysetRepository
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.SafeContact
import com.olive.app.data.account.UserProfile
import com.olive.app.security.AccountKeysetEnvelope
import com.olive.app.security.AccountRecoveryKey
import com.olive.app.security.InputPolicy
import com.olive.app.security.PinResult
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionScreen
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionAccountSettingsFailureTest {
    private val identity = AccountIdentity("owner", "fixture_owner")
    private val profile = UserProfile("fixture_owner", "Synthetic owner", "", "", "2000-01-01", "English", "", "Edmonton",
        InputPolicy.triggerHash("moon garden"), address = DeliveryAddress(city = "Edmonton"))
    private val keysets = mock(AccountKeysetRepository::class.java)

    private fun fixture(dispatcher: CoroutineDispatcher = Dispatchers.Unconfined) =
        SessionRuntimeFixture(dispatcher = dispatcher, accountKeysetsOverride = keysets).also { fixture ->
            fixture.runtime.enrollment = fixture.runtime.store.enroll(identity, profile, "123456")
            fixture.runtime.state.profile = profile
            fixture.runtime.state.page = SafePage.Settings
        }

    @Test
    fun aPasswordChangeWithoutAnAnswerIsCalledUncertainAndNotRecordedAsDone() = runBlocking<Unit> {
        fixture().use { fixture ->
            `when`(keysets.isPasswordRecoveryEnrolled("owner")).thenReturn(false)
            doAnswer { throw IOException("Synthetic lost answer") }.`when`(fixture.accounts)
                .changePassword(identity, "old", "NewSecret!123")
            fixture.runtime.settings.changePassword("old", "NewSecret!123", "NewSecret!123")
            fixture.await { !fixture.runtime.state.busy }
            assertEquals("password_update_uncertain", fixture.runtime.state.message)
            assertFalse(fixture.runtime.store.settingsHistory("owner").any { it.action == "Changed account password" })
        }
    }

    @Test
    fun contactsSavedOfflineStayOnThePhoneAndWaitForTheCloud() = runBlocking<Unit> {
        fixture().use { fixture ->
            val contact = SafeContact("trusted", "Synthetic friend", "555-0100", true, "friend")
            doAnswer { throw UnknownHostException("Synthetic") }.`when`(fixture.accounts)
                .saveProfile(identity, profile.copy(contacts = listOf(contact)))
            fixture.runtime.settings.saveContacts(listOf(contact))
            fixture.await { !fixture.runtime.state.busy }
            assertEquals(listOf(contact), fixture.runtime.store.profile("owner").contacts)
            assertEquals(listOf(contact), fixture.runtime.state.profile?.contacts)
            assertTrue(fixture.runtime.store.pendingSync("owner"))
            assertEquals("err_sync error_reason_offline", fixture.runtime.state.message)
        }
    }

    @Test
    fun emailCannotBeSwitchedOnWithoutAnAddress() = runBlocking<Unit> {
        fixture().use { fixture ->
            fixture.runtime.settings.setEmailNotifications(true)
            fixture.runtime.settings.setEmailNotifications(false)
            assertFalse(fixture.runtime.state.busy)
            assertEquals(profile, fixture.runtime.state.profile)
            assertFalse(mockingDetails(fixture.accounts).invocations.any { it.method.name == "saveProfile" })
        }
    }

    @Test
    fun fiveWrongPinsWhileChangingTheTriggerLeaveThePrivatePartAndKeepTheOldTrigger() = runBlocking<Unit> {
        // Quick Exit cancels the running check, so this needs the app's single UI thread.
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            withContext(dispatcher) {
                fixture(dispatcher).use { fixture ->
                    val runtime = fixture.runtime
                    // This fixture has no Firebase runtime, so quick exit must not start notifications.
                    `when`(fixture.accounts.authenticatedUid()).thenReturn(null)
                    val resources = fixture.application.resources
                    for (left in 1..4) {
                        `when`(resources.getQuantityString(R.plurals.ui_incorrect_pin_value_attempts_remaining, left, left))
                            .thenReturn("$left left")
                    }
                    for (left in 4 downTo 1) {
                        runtime.settings.changeTrigger("rainy day", "999999")
                        fixture.await { !runtime.state.busy }
                        assertEquals("$left left", runtime.state.message)
                        assertEquals(SessionScreen.Safe, runtime.state.screen)
                    }
                    runtime.settings.changeTrigger("rainy day", "999999")
                    fixture.await { runtime.state.screen == SessionScreen.Cover }
                    assertNull(runtime.state.profile)
                    assertTrue(InputPolicy.matchesTrigger("moon garden", runtime.store.profile("owner").triggerHash))
                    assertTrue(runtime.store.verify("owner", "123456") is PinResult.Rejected)
                }
            }
        }
    }

    @Test
    fun aNewAccountKeyIsDroppedWhenAnotherPhoneAlreadyPublishedOne() = runBlocking<Unit> {
        fixture().use { fixture ->
            val other = AccountKeysetEnvelope.create("owner", AccountRecoveryKey.generate())
            doAnswer { throw IOException("Synthetic conflict") }.`when`(keysets).publish(any<AccountKeysetEnvelope>() ?: other)
            `when`(keysets.fetch("owner")).thenReturn(other)
            val result = runCatching { fixture.runtime.settings.createAccountRecoveryKey("owner", fixture.runtime.epoch) }
            assertTrue(result.exceptionOrNull() is IOException)
            assertNull(fixture.runtime.accountKeysets.read("owner"))
        }
    }

    @Test
    fun aNewAccountKeyStaysOnThePhoneWhenOnlyTheUploadFailed() = runBlocking<Unit> {
        fixture().use { fixture ->
            val other = AccountKeysetEnvelope.create("owner", AccountRecoveryKey.generate())
            doAnswer { throw IOException("Synthetic outage") }.`when`(keysets).publish(any<AccountKeysetEnvelope>() ?: other)
            `when`(keysets.fetch("owner")).thenReturn(null)
            val result = runCatching { fixture.runtime.settings.createAccountRecoveryKey("owner", fixture.runtime.epoch) }
            assertTrue(result.exceptionOrNull() is IOException)
            assertNotNull(fixture.runtime.accountKeysets.read("owner"))
        }
    }
}
