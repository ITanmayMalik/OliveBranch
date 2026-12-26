package com.olive.app.data.fakecall

import android.app.AlarmManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.telecom.TelecomManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class FakeCallSchedulerTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val telecom get() = shadowOf(context.getSystemService(TelecomManager::class.java))
    private val call get() = FakeCall("7805550123", "Mom", System.currentTimeMillis() + 300_000)

    @Before
    fun phoneWithCalling() {
        shadowOf(context.packageManager).setSystemFeature("android.software.telecom", true)
        telecom.setDefaultDialerPackage("com.android.dialer")
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
    }

    @After
    fun clear() {
        FakeCallScheduler.cancel(context)
        FakeCallStore.saveFailure(context, null)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
    }

    private fun receive(action: String) =
        FakeCallAlarmReceiver().onReceive(context, Intent(context, FakeCallAlarmReceiver::class.java).setAction(action))

    @Test
    fun schedulingSavesTheCallAndReplacesTheEarlierAlarm() {
        val first = call
        val second = first.copy(number = "7805550199", ringAt = first.ringAt + 60_000)
        assertTrue(FakeCallScheduler.schedule(context, first))
        assertTrue(FakeCallScheduler.schedule(context, second))
        assertEquals(second, FakeCallStore.pending(context))
        assertEquals(second.ringAt, alarms.scheduledAlarms.single().triggerAtMs)
    }

    @Test
    fun theCallIsStillSetWithoutTheExactAlarmPermission() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertFalse(FakeCallScheduler.canBeExact(context))
        assertTrue(FakeCallScheduler.schedule(context, call))
        assertEquals(1, alarms.scheduledAlarms.size)
    }

    @Test
    fun cancellingRemovesTheCallAndTheAlarm() {
        FakeCallScheduler.schedule(context, call)
        FakeCallScheduler.cancel(context)
        assertNull(FakeCallStore.pending(context))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        receive(FakeCallScheduler.ACTION_RING)
        assertTrue(telecom.allIncomingCalls.isEmpty())
    }

    @Test
    fun theAlarmRingsOnceWithTheChosenNumberAndName() {
        FakeCallScheduler.schedule(context, call)
        receive(FakeCallScheduler.ACTION_RING)
        receive(FakeCallScheduler.ACTION_RING)
        val extras = telecom.allIncomingCalls.single().extras
        @Suppress("DEPRECATION")
        val address = extras.getParcelable<Uri>(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS)
        assertEquals("tel:7805550123", address.toString())
        assertEquals("Mom", extras.getString(FakeCallTelecom.EXTRA_NAME))
        assertNull(FakeCallStore.pending(context))
        assertNull(FakeCallStore.failure(context))
    }

    @Test
    fun aRestartSetsAFutureCallAgainAndDropsAPastOne() {
        val future = call
        FakeCallStore.savePending(context, future)
        receive(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(future.ringAt, alarms.scheduledAlarms.single().triggerAtMs)
        FakeCallScheduler.cancel(context)

        FakeCallStore.savePending(context, future.copy(ringAt = System.currentTimeMillis() - 1_000))
        receive(Intent.ACTION_BOOT_COMPLETED)
        assertNull(FakeCallStore.pending(context))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(telecom.allIncomingCalls.isEmpty())
        assertEquals(FakeCallFailure.PhoneWasOff, FakeCallStore.failure(context))
    }

    @Test
    fun aRealCallIsNeverDisturbed() {
        context.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_CALL
        try {
            FakeCallScheduler.schedule(context, call)
            receive(FakeCallScheduler.ACTION_RING)
        } finally {
            context.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_NORMAL
        }
        assertTrue(telecom.allIncomingCalls.isEmpty())
        assertEquals(FakeCallFailure.OnAnotherCall, FakeCallStore.failure(context))
    }

    @Test
    fun aPhoneWithoutCallingSaysWhichPartIsMissing() {
        telecom.setDefaultDialerPackage(null)
        assertEquals(FakeCallSetup.NoPhoneApp, FakeCallTelecom.setup(context))
        assertEquals(FakeCallFailure.NoPhoneApp, FakeCallTelecom.ring(context, "7805550123", ""))
        for (feature in listOf(
            "android.software.telecom", "android.software.connectionservice", "android.hardware.telephony",
        )) shadowOf(context.packageManager).setSystemFeature(feature, false)
        assertEquals(FakeCallSetup.NoTelecom, FakeCallTelecom.setup(context))
        assertEquals(FakeCallFailure.NoTelecom, FakeCallTelecom.ring(context, "7805550123", ""))
    }

    @Test
    fun theCallingAccountNeverNamesTheAppAndCannotPlaceCalls() {
        assertTrue(FakeCallTelecom.register(context))
        val account = context.getSystemService(TelecomManager::class.java)
            .getPhoneAccount(FakeCallTelecom.handle(context))
        for (text in listOf(account.label, account.shortDescription)) {
            assertFalse(text.toString().contains("olive", ignoreCase = true))
            assertFalse(text.toString().contains("fake", ignoreCase = true))
            assertFalse(text.toString().contains("safe", ignoreCase = true))
        }
        // Without "tel" Android never offers this account for a real call.
        assertEquals(listOf(FakeCallTelecom.UNUSED_SCHEME), account.supportedUriSchemes)
    }
}
