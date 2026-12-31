package com.olive.app.ui.session

import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.functions.FirebaseFunctionsException
import com.olive.app.R
import com.olive.app.data.account.*
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SessionAccountDevicesTest {
    private val here = AccountDevice("here", "Pixel 9", "APP", thisDevice = true)
    private val new = AccountDevice("new", "Chrome on Windows", "WEB", warn = true)

    private fun ended() = mock(FirebaseFunctionsException::class.java).also {
        `when`(it.code).thenReturn(FirebaseFunctionsException.Code.UNAUTHENTICATED)
    }

    private fun test(role: AccountRole = AccountRole.USER, body: suspend SessionRuntimeFixture.(SessionAccountDevices, String) -> Unit) =
        SessionRuntimeFixture(role).use { f ->
            ThisDevice.setReconnectNeeded(f.application, null)
            runBlocking {
                val id = ThisDevice.signInId(f.application)
                `when`(f.accounts.accountDevices(id)).thenReturn(listOf(here, new))
                f.body(f.runtime.accountDevices, id)
            }
        }

    @Test
    fun everyRoleIsAskedAboutANewDeviceUntilItAnswers() {
        for (role in AccountRole.entries) test(role) { devices, id ->
            devices.opened()
            assertEquals(new, devices.question)
            devices.askLater(new)
            assertNull(devices.question)
            // "Later" ends when the private area opens again.
            devices.opened()
            assertEquals(new, devices.question)
            `when`(accounts.accountDevices(id)).thenReturn(listOf(here, new.copy(warn = false)))
            devices.confirm(new)
            await { !devices.working }
            verify(accounts).confirmDevice(id, "new")
            assertNull(devices.question)
        }
    }

    @Test
    fun nothingMayOpenOverACoverALockedScreenOrARecording() = test { devices, _ ->
        assertTrue(devices.open)
        for (screen in listOf(SessionScreen.Cover, SessionScreen.Pin, SessionScreen.Loading)) {
            runtime.state.screen = screen
            assertFalse(devices.open)
        }
        runtime.state.screen = SessionScreen.Safe
        runtime.state.privacyBlackout = true
        assertFalse(devices.open)
    }

    @Test
    fun aPhoneTheServerDoesNotKnowRegistersItselfFirst() = test { devices, id ->
        `when`(accounts.accountDevices(id)).thenReturn(emptyList(), listOf(here))
        devices.refresh()
        verify(accounts).recordDeviceSignIn(id, true, ThisDevice.details(application))
        assertEquals(listOf(here), devices.devices)
    }

    @Test
    fun removalSignsThisPhoneInAgainAndClearsTheReminder() = test { devices, id ->
        devices.refresh()
        devices.removing = new
        `when`(accounts.accountDevices(id)).thenReturn(listOf(here))
        devices.remove(new, "Pass123!")
        await { !devices.working && devices.devices?.size == 1 }
        verify(accounts).removeDevice(id, "new", "Pass123!")
        assertTrue(devices.removed)
        assertNull(devices.removing)
        assertFalse(ThisDevice.reconnectNeeded(application, "owner"))
    }

    @Test
    fun aWrongPasswordChangesNothing() = test { devices, id ->
        doAnswer { throw mock(FirebaseAuthInvalidCredentialsException::class.java) }
            .`when`(accounts).removeDevice(id, "new", "wrong")
        devices.removing = new
        devices.remove(new, "wrong")
        await { !devices.working }
        assertEquals(R.string.devices_wrong_password, devices.error)
        assertEquals(new, devices.removing)
        assertFalse(devices.needsSignIn)
        assertFalse(ThisDevice.reconnectNeeded(application, "owner"))
    }

    @Test
    fun aLostSignInIsSaidAndRememberedUntilThePasswordWorks() = test { devices, id ->
        doAnswer { throw DeviceSignedOutException(true, Exception("offline")) }
            .`when`(accounts).removeDevice(id, "new", "Pass123!")
        devices.remove(new, "Pass123!")
        await { !devices.working }
        assertTrue(devices.needsSignIn)
        assertEquals(true, devices.lostWhileRemoving)
        // Another start of the app still asks, without needing the server.
        assertTrue(ThisDevice.reconnectNeeded(application, "owner"))
        devices.clear()
        devices.opened()
        assertTrue(devices.needsSignIn)
        devices.signInAgain("Pass123!")
        await { !devices.working }
        verify(accounts).reconnect(id, AccountIdentity("owner", "fixture_owner"), "Pass123!", AccountRole.USER)
        assertFalse(devices.needsSignIn)
        assertTrue(devices.signedBackIn)
        assertFalse(ThisDevice.reconnectNeeded(application, "owner"))
    }

    @Test
    fun anUnfinishedRemovalIsNotReportedAsDone() = test { devices, id ->
        doAnswer { throw DeviceRemovalUnfinishedException(Exception("lost answer")) }
            .`when`(accounts).removeDevice(id, "new", "Pass123!")
        devices.remove(new, "Pass123!")
        await { !devices.working }
        assertEquals(R.string.devices_unfinished, devices.error)
        assertFalse(devices.removed)
        assertFalse(devices.needsSignIn)
    }

    @Test
    fun aSessionEndedElsewhereAsksForThePasswordButAnOfflinePhoneDoesNot() = test { devices, id ->
        doAnswer { throw Exception("offline") }.`when`(accounts).accountDevices(id)
        devices.refresh()
        assertTrue(devices.loadFailed)
        assertFalse(devices.needsSignIn)
        val refused = ended()
        doAnswer { throw refused }.`when`(accounts).accountDevices(id)
        devices.refresh()
        assertTrue(devices.needsSignIn)
    }

    @Test
    fun theDeviceNameIsTheModelAndTheServerAnswerIsReadSafely() {
        assertEquals("Google Pixel 9", ThisDevice.name("google", "Pixel 9"))
        assertEquals("Samsung S24", ThisDevice.name("samsung", "Samsung S24"))
        assertEquals(40, ThisDevice.name("maker", "x".repeat(90)).length)
        assertEquals(emptyList<AccountDevice>(), parseAccountDevices(null))
        assertEquals(
            listOf(AccountDevice("a", platform = "WEB", keyOnly = true, firstSeenAt = 5, warn = true)),
            parseAccountDevices(mapOf("devices" to listOf(
                mapOf("id" to "a", "kind" to "key", "platform" to "WEB", "firstSeenAt" to 5, "lastSeenAt" to null, "warn" to true),
                mapOf("name" to "no id"), "junk",
            ))),
        )
    }
}
