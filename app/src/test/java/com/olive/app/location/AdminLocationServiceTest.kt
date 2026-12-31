package com.olive.app.location

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.location.Location
import android.os.Looper
import com.google.android.gms.location.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.OnDisconnect
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AdminLocationServiceTest {
    private val app = RuntimeEnvironment.getApplication()
    private val owner = mock(DatabaseReference::class.java)
    private val disconnect = mock(OnDisconnect::class.java)
    private var callback: LocationCallback? = null
    private var refused = false

    private fun <T> written(method: String): List<T> = mockingDetails(owner).invocations.filter { it.method.name == method }
        .map { @Suppress("UNCHECKED_CAST") (it.arguments.firstOrNull() as T) }

    private fun moveTo(latitude: Double) {
        callback!!.onLocationResult(LocationResult.create(listOf(Location("fixture").apply {
            this.latitude = latitude
            longitude = -113.0
            accuracy = 5f
        })))
        idle()
    }

    private fun idle(millis: Long = 0) = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(millis))

    @After
    fun forget() {
        for (name in listOf("olive_staff_location", "olive_admin_location")) app.getSharedPreferences(name, 0).edit().clear().commit()
    }

    private fun withService(action: (AdminLocationService) -> Unit) {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        val fused = mock(FusedLocationProviderClient::class.java)
        val database = mock(FirebaseDatabase::class.java)
        val root = mock(DatabaseReference::class.java)
        val feed = mock(DatabaseReference::class.java)
        `when`(database.reference).thenReturn(root)
        `when`(root.child("adminLiveLocations")).thenReturn(feed)
        `when`(feed.child("owner")).thenReturn(owner)
        `when`(owner.onDisconnect()).thenReturn(disconnect)
        `when`(owner.setValue(any())).thenAnswer {
            if (refused) Tasks.forException<Void>(IllegalStateException("Permission denied")) else Tasks.forResult<Void>(null)
        }
        doAnswer { call ->
            callback = call.getArgument(1)
            null
        }.`when`(fused).requestLocationUpdates(
            any<LocationRequest>() ?: LocationRequest.Builder(1_000).build(),
            any<LocationCallback>() ?: object : LocationCallback() {},
            any<Looper>() ?: Looper.getMainLooper(),
        )
        mockStatic(LocationServices::class.java).use { locationServices ->
            locationServices.`when`<FusedLocationProviderClient> {
                LocationServices.getFusedLocationProviderClient(any<Context>())
            }.thenReturn(fused)
            mockStatic(FirebaseDatabase::class.java).use { firebase ->
                firebase.`when`<FirebaseDatabase> { FirebaseDatabase.getInstance(anyString()) }.thenReturn(database)
                val service = Robolectric.buildService(AdminLocationService::class.java).get()
                val resources = spy(service.resources)
                doReturn("Synthetic admin tracking").`when`(resources).getString(anyInt())
                val context = object : ContextWrapper(service.baseContext) {
                    override fun getResources() = resources
                }
                ReflectionHelpers.setField(service, "mBase", context)
                service.onCreate()
                try {
                    action(service)
                } finally {
                    service.onDestroy()
                }
            }
        }
    }

    @Test
    fun adminFeedRestoresTheActiveAccountThenMarksTheLocationOfflineWhenStopped() = withService { service ->
        StaffLocationSharing.consentSeen(app, "owner", agreed = true)
        AdminLocationService.start(app, "owner", "Synthetic user")
        assertFalse(AdminLocationService.active(app))
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 1))
        assertTrue(AdminLocationService.active(app))
        assertNull(service.onBind(null))
        verify(disconnect).updateChildren(mapOf("active" to false))
        moveTo(53.0)
        moveTo(53.0)
        moveTo(53.001)
        val published = written<Map<*, *>>("setValue")
        assertEquals(listOf(53.0, 53.001), published.map { it["latitude"] })
        assertTrue(published.all { it["name"] == "Synthetic user" && it["active"] == true })
        AdminLocationService.stop(app)
        val shadow = shadowOf(app)
        val first = shadow.nextStartedService
        val stop = if (first?.action.isNullOrBlank()) shadow.nextStartedService else first
        assertNotNull(stop)
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(stop, 0, 2))
        assertFalse(AdminLocationService.active(app))
        verify(disconnect).cancel()
        assertTrue(written<Map<*, *>>("updateChildren").any { it["active"] == false })
        assertTrue(written<Any>("removeValue").isEmpty())
    }

    @Test
    fun aRestartedServiceStopsByItselfWithoutConsentOrAnOpenEmergency() = withService { service ->
        // An earlier app version left the feed switched on.
        app.getSharedPreferences("olive_admin_location", 0).edit().putBoolean("active", true).putString("uid", "owner").commit()
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        assertFalse(AdminLocationService.active(app))
        assertNull(callback)
        assertTrue(written<Any>("setValue").isEmpty())
    }

    @Test
    fun anSosIsOnlyCalledSharedOnceAPositionWasAcceptedAndEndsWithTheEmergency() = withService { service ->
        StaffLocationSharing.consentSeen(app, "owner", agreed = false)
        AdminLocationService.start(app, "owner", "Synthetic user")
        assertNull(shadowOf(app).nextStartedService)
        AdminLocationService.start(app, "owner", "Synthetic user", emergency = true)
        refused = true
        assertEquals(Service.START_STICKY, service.onStartCommand(shadowOf(app).nextStartedService, 0, 1))
        idle()
        moveTo(53.0)
        assertFalse(StaffLocationFeed.accepted.value)
        idle(2_000)
        assertEquals("the refused position is tried again", 2, written<Any>("setValue").size)
        moveTo(53.001)
        assertEquals("only one position waits at a time", 2, written<Any>("setValue").size)
        // The alert is saved, so the server marks the emergency.
        refused = false
        StaffLocationSharing.emergencySeen(app, "owner", open = true)
        idle()
        assertTrue(StaffLocationFeed.accepted.value)
        assertEquals(53.001, written<Map<*, *>>("setValue").last()["latitude"])
        // It continues after the app was closed, and ends when the emergency is resolved.
        assertEquals(Service.START_STICKY, service.onStartCommand(null, 0, 2))
        idle()
        StaffLocationSharing.emergencySeen(app, "owner", open = false)
        idle()
        assertFalse(AdminLocationService.active(app))
        assertFalse(StaffLocationFeed.accepted.value)
        assertEquals(1, written<Any>("removeValue").size)
    }

    @Test
    fun turningOffElsewhereStopsThisPhoneButNotDuringAnSos() = withService { service ->
        StaffLocationSharing.consentSeen(app, "owner", agreed = true)
        StaffLocationSharing.emergencySeen(app, "owner", open = true)
        AdminLocationService.start(app, "owner", "Synthetic user")
        service.onStartCommand(null, 0, 1)
        idle()
        StaffLocationSharing.consentSeen(app, "owner", agreed = false)
        idle()
        assertTrue(AdminLocationService.active(app))
        StaffLocationSharing.consentSeen(app, "owner", agreed = true)
        StaffLocationSharing.emergencySeen(app, "owner", open = false)
        idle()
        assertTrue("with consent it carries on after the emergency", AdminLocationService.active(app))
        StaffLocationSharing.consentSeen(app, "owner", agreed = false)
        idle()
        assertFalse(AdminLocationService.active(app))
    }

    @Test
    fun aRestartContinuesOnlyAFeedThatWasRunningAndNeedsLocationAllTheTime() {
        val shadow = shadowOf(app)
        val signedInUid = LiveLocationCleanup.signedInUid
        LiveLocationCleanup.signedInUid = { "owner" }
        try {
            fun restart() = LiveLocationRestartReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
            val feed = app.getSharedPreferences("olive_admin_location", Context.MODE_PRIVATE)
            shadow.grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
            shadow.denyPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            StaffLocationSharing.emergencySeen(app, "owner", open = true)
            feed.edit().putBoolean("active", true).putString("uid", "owner").commit()
            // Android would refuse it, also during an SOS.
            restart()
            assertNull(shadow.nextStartedService)
            shadow.grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            restart()
            assertEquals(AdminLocationService::class.java.name, shadow.nextStartedService?.component?.className)
            feed.edit().putBoolean("active", false).commit()
            restart()
            assertNull(shadow.nextStartedService)
        } finally {
            LiveLocationCleanup.signedInUid = signedInUid
        }
    }

    @Test
    fun emergencyStartWithoutLocationAccessNeverRequestsAForegroundService() {
        val shadow = shadowOf(app)
        StaffLocationSharing.consentSeen(app, "synthetic-owner", agreed = true)
        app.getSharedPreferences("olive_admin_location", Context.MODE_PRIVATE).edit().clear().commit()
        shadow.denyPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        AdminLocationService.start(app, "synthetic-owner", "Synthetic user")
        assertFalse(AdminLocationService.active(app))
        assertNull(shadow.nextStartedService)
        shadow.grantPermissions(Manifest.permission.ACCESS_COARSE_LOCATION)
        AdminLocationService.start(app, "synthetic-owner", "Synthetic user")
        assertFalse(AdminLocationService.active(app))
        assertNull(shadow.nextStartedService)
        // During an SOS, location while the app is in use is enough.
        AdminLocationService.start(app, "synthetic-owner", "Synthetic user", emergency = true)
        assertNotNull(shadow.nextStartedService)
        StaffLocationSharing.emergencyDiscarded(app, "synthetic-owner")
        shadow.grantPermissions(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        AdminLocationService.start(app, "synthetic-owner", "Synthetic user")
        assertNotNull(shadow.nextStartedService)
        // The UI must not try to stop a service before its foreground notification exists.
        assertFalse(AdminLocationService.active(app))
    }
}
