// Watch permissions decide which sensors are used; the repository starts and stops cleanly; tiles read the store.
package com.olive.app.wear

import android.Manifest
import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Looper
import androidx.health.services.client.HealthServices
import androidx.health.services.client.HealthServicesClient
import androidx.health.services.client.MeasureClient
import androidx.health.services.client.PassiveMonitoringClient
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.PassiveListenerConfig
import androidx.health.services.client.data.PassiveMonitoringCapabilities
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.testing.TestWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataItemBuffer
import com.google.android.gms.wearable.DataMap
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.google.common.util.concurrent.ListenableFuture
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSensor

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class WatchPermissionsAndRepositoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val app get() = RuntimeEnvironment.getApplication()

    private fun <T> anyArg(fallback: T): T {
        Mockito.any<T>()
        return fallback
    }

    @Before
    fun prepare() {
        WatchFitnessData.prefs(context).edit().clear().commit()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().setExecutor { /* Workers are only queued. */ }.build(),
        )
    }

    private fun session(at: Long) = DataMap().apply {
        putBoolean("signedIn", true); putString("accountId", "watch-user"); putString("sessionId", "s1")
        putLong("updatedAt", at); putLong("sessionStartedAt", at)
    }

    private fun daily(at: Long) = DataMap().apply {
        putString("accountId", "watch-user"); putString("sessionId", "s1"); putString("date", LocalDate.now().toString())
        putLong("updatedAt", at); putInt("phoneSteps", 5000); putInt("stepGoal", 6000)
    }

    @Test
    fun healthPermissionNamesFollowTheOldSensorModelBeforeAndroid16() {
        assertEquals(Manifest.permission.BODY_SENSORS, watchHeartRatePermission())
        assertEquals("android.permission.BODY_SENSORS_BACKGROUND", watchBackgroundHealthPermission())
    }

    @Test
    @Config(sdk = [37])
    fun healthPermissionNamesUseHealthPermissionsFromAndroid16() {
        assertEquals("android.permission.health.READ_HEART_RATE", watchHeartRatePermission())
        assertEquals("android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND", watchBackgroundHealthPermission())
    }

    @Test
    fun tilesShowTheLargerStepCountWithItsCaloriesAndNoInventedHeartRange() {
        val empty = WatchTileData.read(context)
        assertEquals(0, empty.steps)
        assertEquals(8000, empty.stepGoal)
        assertNull(empty.peakHeartRate)
        assertNull(empty.lowestHeartRate)

        val now = System.currentTimeMillis() - 10_000L
        WatchFitnessData.session(context, session(now))
        WatchFitnessData.daily(context, daily(now + 1))
        val tile = WatchTileData.read(context)
        assertEquals(5000, tile.steps)
        assertEquals(6000, tile.stepGoal)
        assertEquals(200, tile.caloriesBurned)
        assertNull(tile.currentHeartRate)
        assertNull(tile.peakHeartRate)
        assertNull(tile.lowestHeartRate)
        assertNull(tile.averageHeartRate)
    }

    @Test
    fun passiveRegistrationAsksOnlyForWhatThePermissionsAllow() {
        val healthClient = mock(HealthServicesClient::class.java)
        val passive = mock(PassiveMonitoringClient::class.java)
        `when`(healthClient.passiveMonitoringClient).thenReturn(passive)
        @Suppress("UNCHECKED_CAST")
        val capabilities = mock(ListenableFuture::class.java) as ListenableFuture<PassiveMonitoringCapabilities>
        @Suppress("UNCHECKED_CAST")
        val registration = mock(ListenableFuture::class.java) as ListenableFuture<Void>
        `when`(capabilities.get()).thenReturn(
            PassiveMonitoringCapabilities(
                supportedDataTypesPassiveMonitoring = setOf(DataType.STEPS_DAILY, DataType.HEART_RATE_BPM),
                supportedDataTypesPassiveGoals = emptySet(),
                supportedHealthEventTypes = emptySet(),
                supportedUserActivityStates = emptySet(),
            ),
        )
        `when`(passive.getCapabilitiesAsync()).thenReturn(capabilities)
        val fallback = PassiveListenerConfig.builder().setDataTypes(setOf(DataType.STEPS_DAILY)).build()
        `when`(passive.setPassiveListenerServiceAsync(anyArg(WatchPassiveFitnessService::class.java), anyArg(fallback)))
            .thenReturn(registration)

        fun registered() = Mockito.mockingDetails(passive).invocations
            .filter { it.method.name == "setPassiveListenerServiceAsync" }
            .map { (it.arguments[1] as PassiveListenerConfig).dataTypes }

        Mockito.mockStatic(HealthServices::class.java).use { health ->
            health.`when`<HealthServicesClient> { HealthServices.getClient(anyArg(context)) }.thenReturn(healthClient)
            val worker = TestWorkerBuilder<WatchPassiveRegistrationWorker>(context, { it.run() }).build()
            fun run() = assertEquals(ListenableWorker.Result.success(), worker.doWork())

            run()
            assertTrue(registered().isEmpty())

            shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION)
            run()
            assertEquals(setOf(DataType.STEPS_DAILY), registered().last())

            // Heart rate also needs the background permission before it may be read passively.
            shadowOf(app).grantPermissions(Manifest.permission.BODY_SENSORS)
            run()
            assertEquals(setOf(DataType.STEPS_DAILY), registered().last())

            shadowOf(app).grantPermissions("android.permission.BODY_SENSORS_BACKGROUND")
            run()
            assertEquals(setOf(DataType.STEPS_DAILY, DataType.HEART_RATE_BPM), registered().last())
        }
    }

    /** Runs [block] with the phone link and health services replaced by mocks. */
    private fun withServices(items: List<DataItem>, block: (DataClient, MeasureClient, DataItemBuffer) -> Unit) {
        val data = mock(DataClient::class.java)
        val buffer = mock(DataItemBuffer::class.java)
        `when`(buffer.iterator()).thenAnswer { items.iterator() }
        `when`(data.dataItems).thenReturn(Tasks.forResult(buffer))
        `when`(data.putDataItem(Mockito.any())).thenReturn(Tasks.forResult(mock(DataItem::class.java)))
        val health = mock(HealthServicesClient::class.java)
        val measure = mock(MeasureClient::class.java)
        `when`(health.measureClient).thenReturn(measure)
        Mockito.mockStatic(Wearable::class.java).use { wearable ->
            wearable.`when`<DataClient> { Wearable.getDataClient(anyArg(context)) }.thenReturn(data)
            Mockito.mockStatic(HealthServices::class.java).use { services ->
                services.`when`<HealthServicesClient> { HealthServices.getClient(anyArg(context)) }.thenReturn(health)
                block(data, measure, buffer)
            }
        }
    }

    private fun calls(mocked: Any, name: String) =
        Mockito.mockingDetails(mocked).invocations.count { it.method.name == name }

    private fun stepSensor(): SensorManager {
        val manager = context.getSystemService(SensorManager::class.java)
        shadowOf(manager).addSensor(ShadowSensor.newInstance(Sensor.TYPE_STEP_COUNTER))
        return manager
    }

    @Test
    fun withoutPermissionNoSensorIsReadButTheStateStillArrives() {
        shadowOf(app).denyPermissions(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.BODY_SENSORS)
        val sensors = stepSensor()
        withServices(emptyList()) { _, measure, _ ->
            var states = 0
            val repository = WatchFitnessRepository(context) { states++ }
            repository.start()
            shadowOf(Looper.getMainLooper()).idle()

            assertFalse(shadowOf(sensors).hasListener(repository))
            assertEquals(0, calls(measure, "registerMeasureCallback"))
            assertTrue(states > 0)
            assertTrue(
                WorkManager.getInstance(context).getWorkInfosForUniqueWork("watch-passive-registration").get().isNotEmpty(),
            )
            repository.stop()
        }
    }

    @Test
    fun startAndStopRegisterOnceAndCanBeRepeated() {
        shadowOf(app).grantPermissions(Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.BODY_SENSORS)
        val sensors = stepSensor()
        withServices(emptyList()) { data, measure, _ ->
            var states = 0
            val repository = WatchFitnessRepository(context) { states++ }
            repository.stop()
            assertEquals(0, calls(data, "removeListener"))
            assertEquals(0, calls(measure, "unregisterMeasureCallbackAsync"))

            repository.start()
            repository.start()
            assertTrue(shadowOf(sensors).hasListener(repository))
            assertEquals(1, calls(data, "addListener"))
            assertEquals(1, calls(measure, "registerMeasureCallback"))

            repository.stop()
            repository.stop()
            assertFalse(shadowOf(sensors).hasListener(repository))
            assertEquals(1, calls(data, "removeListener"))
            assertEquals(1, calls(measure, "unregisterMeasureCallbackAsync"))

            // A stopped screen is not told about later changes.
            shadowOf(Looper.getMainLooper()).idle()
            val before = states
            WatchFitnessData.prefs(context).edit().putInt("step_goal", 9000).commit()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(before, states)

            repository.start()
            assertEquals(2, calls(measure, "registerMeasureCallback"))
            repository.stop()
        }
    }

    @Test
    fun startingReadsTheSessionAndTotalsAlreadySentByThePhone() {
        val now = System.currentTimeMillis() - 10_000L
        fun item(path: String) = mock(DataItem::class.java).apply {
            `when`(uri).thenReturn(Uri.parse("wear://phone$path"))
        }
        val sessionItem = item(WatchFitnessData.SESSION)
        val dailyItem = item(WatchFitnessData.DAILY)
        fun mapped(map: DataMap) = mock(DataMapItem::class.java).apply { `when`(dataMap).thenReturn(map) }
        val sessionMap = mapped(session(now))
        val dailyMap = mapped(daily(now + 1))
        Mockito.mockStatic(DataMapItem::class.java).use { maps ->
            maps.`when`<DataMapItem> { DataMapItem.fromDataItem(sessionItem) }.thenReturn(sessionMap)
            maps.`when`<DataMapItem> { DataMapItem.fromDataItem(dailyItem) }.thenReturn(dailyMap)
            // The totals come first in the buffer but only count once the session is known.
            withServices(listOf(dailyItem, sessionItem)) { _, _, buffer ->
                var latest: WatchFitnessState? = null
                val repository = WatchFitnessRepository(context) { latest = it }
                repository.start()
                shadowOf(Looper.getMainLooper()).idle()

                assertEquals(5000, latest?.phoneSteps)
                assertTrue(latest?.phoneConnected == true)
                verify(buffer).release()
                repository.stop()
            }
        }
    }
}
