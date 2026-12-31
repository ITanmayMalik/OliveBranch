// Checks that the wait after too many wrong PINs cannot be skipped with the phone's date, a restart or odd saved values.
package com.olive.app.security

import android.app.Application
import com.olive.app.data.account.AccountIdentity
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.UserProfile
import com.olive.app.support.TestAndroidKeyStore
import java.security.Security
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class PinLockoutTest {
    private class FakeClock(var sinceStart: Long = 500_000L, var starts: Int = 7) : PinClock {
        override fun sinceStart() = sinceStart
        override fun startCount() = starts
        fun restart(sinceStart: Long) {
            this.sinceStart = sinceStart
            starts++
        }
    }

    private val clock = FakeClock()
    private var keys: AutoCloseable? = null
    private val vault by lazy { EncryptedVault(RuntimeEnvironment.getApplication(), "pin-lockout") }
    private val activity by lazy { EncryptedVault(RuntimeEnvironment.getApplication(), "pin-lockout-activity") }
    private lateinit var store: DeviceStore
    private var date = 1_800_000_000_000L

    @Before
    fun setUp() {
        Security.removeProvider("AndroidKeyStore")
        keys = TestAndroidKeyStore.install()
        store = DeviceStore(vault, activity, clock)
        store.enroll(AccountIdentity("u1", "jordan_test"), UserProfile(username = "jordan_test", triggerHash = "x"), "1357")
    }

    @After
    fun tearDown() {
        keys?.close()
        Security.removeProvider("AndroidKeyStore")
    }

    private fun verify(pin: String) = store.verify("u1", pin, date)
    private fun wait() = store.pinWait("u1", date)
    private fun lockOut() {
        for (failures in 1..5) assertEquals(PinResult.Rejected(failures), verify("9999"))
    }
    private fun entry(change: JSONObject.() -> Unit) =
        vault.update { it.getJSONObject("enrollments").getJSONObject("u1").change() }

    @Test
    fun theWaitsAreThirtySecondsDoublingToFifteenMinutes() {
        for (seconds in listOf(30, 60, 120, 240, 480, 900, 900)) {
            lockOut()
            assertEquals(seconds * 1_000L, wait())
            clock.sinceStart += seconds * 1_000L - 1
            assertEquals(PinResult.Rejected(5), verify("1357"))
            clock.sinceStart += 1
            assertEquals(0L, wait())
        }
        assertEquals(PinResult.Accepted, verify("1357"))
        lockOut()
        assertEquals(30_000L, wait())
    }

    @Test
    fun changingTheDateNeitherEndsNorExtendsTheWait() {
        lockOut()
        val start = date
        for (moved in listOf(86_400_000_000L, -86_400_000_000L)) {
            date = start + moved
            assertEquals(30_000L, wait())
            assertEquals(PinResult.Rejected(5), verify("1357"))
        }
        clock.sinceStart += 30_000L
        assertEquals(PinResult.Accepted, verify("1357"))
    }

    @Test
    fun aRestartNeverSkipsTheWaitAndAddsAtMostThePartAlreadyWaited() {
        lockOut()
        clock.sinceStart += 20_000L
        assertEquals(10_000L, wait())
        // The time spent switched off cannot be measured, so the whole saved wait minus the time since the start is left.
        clock.restart(12_000L)
        assertEquals(18_000L, wait())
        assertEquals(PinResult.Rejected(5), verify("1357"))
        clock.sinceStart += 17_999L
        assertEquals(PinResult.Rejected(5), verify("1357"))
        clock.sinceStart += 1L
        assertEquals(PinResult.Accepted, verify("1357"))
    }

    @Test
    fun aRestartIsNoticedWithoutAStartCount() {
        clock.starts = -1
        lockOut()
        clock.sinceStart = 10_000L
        assertEquals(20_000L, wait())
        clock.sinceStart = 30_000L
        assertEquals(PinResult.Accepted, verify("1357"))
    }

    @Test
    fun theWaitIsKeptWhenTheAppIsClosed() {
        lockOut()
        clock.sinceStart += 5_000L
        store = DeviceStore(EncryptedVault(RuntimeEnvironment.getApplication(), "pin-lockout"), activity, clock)
        assertEquals(25_000L, wait())
        assertEquals(PinResult.Rejected(5), verify("1357"))
    }

    @Test
    fun aWaitFromAnOlderVersionIsKeptOnceAndIsNeverLongerThanItWas() {
        entry { put("lockedUntil", date + 50_000L).put("pinLockouts", 2) }
        assertEquals(50_000L, wait())
        assertEquals(PinResult.Rejected(5), verify("1357"))
        // From here the date no longer matters.
        date += 86_400_000L
        assertEquals(50_000L, wait())
        clock.sinceStart += 50_000L
        assertEquals(PinResult.Accepted, verify("1357"))

        entry { put("lockedUntil", date + 86_400_000L).put("pinLockouts", 2) }
        assertEquals(60_000L, wait())
        entry { put("lockedUntil", date - 1L) }
        assertEquals(PinResult.Accepted, verify("1357"))
        val saved = vault.read().getJSONObject("enrollments").getJSONObject("u1")
        listOf("lockedUntil", "lockLeft", "lockAt", "lockStart", "pinLockouts").forEach { assertFalse(it, saved.has(it)) }
    }

    @Test
    fun oddSavedValuesMeanAFullWaitThatStillEnds() {
        for (odd in listOf<JSONObject.() -> Unit>(
            { put("lockLeft", -5L) }, { put("lockLeft", Long.MAX_VALUE) }, { put("lockLeft", "none") },
            { put("lockAt", Long.MIN_VALUE) }, { remove("lockAt") },
        )) {
            lockOut()
            entry(odd)
            assertEquals(30_000L, wait())
            assertEquals(PinResult.Rejected(5), verify("1357"))
            clock.sinceStart += 30_000L
            assertEquals(PinResult.Accepted, verify("1357"))
        }
    }

    @Test
    fun theAppLockOfOtherRolesWaitsTheSameWay() {
        store.enrollWithoutPin(AccountIdentity("s1", "staff_test"), UserProfile(username = "staff_test", role = AccountRole.STAFF))
        store.saveAppLock("s1", "2468", null)
        repeat(5) { store.verify("s1", "9999", date) }
        assertEquals(PinResult.Rejected(5), store.verify("s1", "2468", date + 86_400_000L))
        assertEquals(30_000L, store.pinWait("s1", date + 86_400_000L))
        clock.sinceStart += 30_000L
        assertTrue(store.verify("s1", "2468", date) is PinResult.Accepted)
    }
}
