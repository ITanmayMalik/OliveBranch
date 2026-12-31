// Checks that the secret word stays on the phone where it was chosen and that early check values are replaced.
package com.olive.app.ui.session

import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.DeliveryAddress
import com.olive.app.data.account.UserProfile
import com.olive.app.security.InputPolicy
import com.olive.app.security.PinResult
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SessionScreen
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SecretWordOnPhoneTest {
    private val identity = AccountIdentity("owner", "fixture_owner")
    private val profile = UserProfile("fixture_owner", "Synthetic owner", "", "", "2000-01-01", "English", "", "Edmonton",
        "", address = DeliveryAddress(city = "Edmonton"))

    private fun unsalted(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .joinToString("") { "%02x".format(it) }

    @Test
    fun anEarlyCheckValueIsReplacedOnTheNextMatchAndNothingElseChanges() = runBlocking<Unit> {
        // The first form kept spaces. The second one removed them.
        SessionRuntimeFixture().use { fixture ->
            val runtime = fixture.runtime
            for (old in listOf(InputPolicy.legacyTriggerHash("moon garden"), unsalted("moongarden"))) {
                runtime.enrollment = runtime.store.enroll(identity, profile.copy(triggerHash = old), "123456")
                runtime.state.screen = SessionScreen.Cover

                assertFalse(runtime.access.interceptSearchAsync("other words"))
                assertEquals(old, runtime.store.savedTrigger("owner"))
                assertTrue(runtime.access.interceptSearchAsync("Moon Garden"))

                assertEquals(SessionScreen.Pin, runtime.state.screen)
                val fresh = runtime.store.savedTrigger("owner")
                assertTrue(fresh.startsWith("600000:"))
                assertEquals(fresh, runtime.enrollment?.triggerHash)
                assertEquals(fresh, runtime.store.profile("owner").triggerHash)
                assertEquals(runtime.enrollment, runtime.store.current())
                assertTrue(InputPolicy.matchesTrigger("moon garden", fresh))
                assertEquals(PinResult.Accepted, runtime.store.verify("owner", "123456"))

                runtime.state.screen = SessionScreen.Cover
                assertTrue(runtime.access.interceptSearchAsync("moon garden"))
                assertEquals(fresh, runtime.store.savedTrigger("owner"))
            }
        }
    }

    @Test
    fun aWordChangedInTheMeantimeIsNeverOverwritten() {
        SessionRuntimeFixture().use { fixture ->
            val store = fixture.runtime.store
            store.enroll(identity, profile.copy(triggerHash = "newer"), "123456")
            assertFalse(store.replaceTrigger("owner", "older", "fresh"))
            assertFalse(store.replaceTrigger("someone-else", "older", "fresh"))
            assertEquals("newer", store.savedTrigger("owner"))
            assertEquals("newer", store.profile("owner").triggerHash)
        }
    }

    @Test
    fun aNewPhoneAsksForTheWordAgainAndTheSamePhoneKeepsIt() = runBlocking<Unit> {
        for (samePhone in listOf(false, true)) {
            SessionRuntimeFixture(dispatcher = Dispatchers.Default).use { fixture ->
                val runtime = fixture.runtime
                val word = InputPolicy.triggerHash("moon garden")
                if (samePhone) {
                    runtime.store.enroll(identity, profile.copy(triggerHash = word), "123456")
                    runtime.store.forgetDevice()
                }
                runtime.enrollment = null
                runtime.state.screen = SessionScreen.ReturningCredentials
                `when`(fixture.accounts.authenticate("fixture_owner", "Secret!1234", AccountRole.USER)).thenReturn(identity)
                `when`(fixture.accounts.profile(identity)).thenReturn(profile)
                runtime.accountSignIn.authenticate("fixture_owner", "Secret!1234", false)
                fixture.await { !runtime.state.busy && runtime.state.screen != SessionScreen.ReturningCredentials }
                assertEquals(if (samePhone) SessionScreen.DevicePin else SessionScreen.TriggerSetup, runtime.state.screen)
                assertEquals(if (samePhone) word else "", runtime.pendingProfile?.triggerHash)
            }
        }
    }
}
