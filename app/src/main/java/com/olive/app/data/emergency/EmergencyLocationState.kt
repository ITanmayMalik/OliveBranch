// Says whether this phone can really share its position after an emergency alert.
package com.olive.app.data.emergency

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.olive.app.R
import com.olive.app.location.AdminLocationService
import com.olive.app.location.StaffLocationFeed

/** The alert, its report and the position are separate, so a sent alert never implies a shared position. */
internal enum class EmergencyLocationState(@StringRes val text: Int) {
    ON(R.string.emergency_status_location_on),
    TRYING(R.string.staff_location_status_trying),
    NOT_RUNNING(R.string.emergency_status_location_not_running),
    PHONE_OFF(R.string.emergency_status_location_phone_off),
    ONLY_IN_USE(R.string.emergency_status_location_only_in_use),
    NOT_ALLOWED(R.string.emergency_status_location_not_allowed);

    companion object {
        fun of(context: Context): EmergencyLocationState {
            val allowed = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
            val manager = context.getSystemService(LocationManager::class.java)
            return when {
                !allowed -> NOT_ALLOWED
                !AdminLocationService.canStart(context) && !AdminLocationService.active(context) -> ONLY_IN_USE
                manager == null || !LocationManagerCompat.isLocationEnabled(manager) -> PHONE_OFF
                // A running service is not enough: the server accepts a position only once the alert is saved.
                AdminLocationService.active(context) -> if (StaffLocationFeed.accepted.value) ON else TRYING
                else -> NOT_RUNNING
            }
        }
    }
}
