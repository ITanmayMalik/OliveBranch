// Says whether this phone can really share its position after an emergency alert.
package com.olive.app.data.emergency

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.olive.app.R
import com.olive.app.location.AdminLocationService
import com.olive.app.location.StaffLocationFeed

/** What Android does not allow for the live position after an emergency alert. The alert itself never depends on it. */
internal enum class EmergencyLocationLimit(@StringRes val text: Int) {
    NOT_ALLOWED(R.string.sos_location_not_allowed),
    PHONE_OFF(R.string.sos_location_phone_off),
    /** The live feed asks for precise positions. Android gives it none while only an approximate location is allowed. */
    APPROXIMATE(R.string.sos_location_approximate),
    /** Starting from the open app or a cover works, but Android refuses a restart while the app is not on screen. */
    ONLY_IN_USE(R.string.sos_location_in_use);

    companion object {
        /** The limit to solve first, or null when Android allows everything. */
        fun of(context: Context): EmergencyLocationLimit? {
            fun granted(permission: String) =
                ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
            val precise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
            val manager = context.getSystemService(LocationManager::class.java)
            return when {
                !precise && !granted(Manifest.permission.ACCESS_COARSE_LOCATION) -> NOT_ALLOWED
                manager == null || !LocationManagerCompat.isLocationEnabled(manager) -> PHONE_OFF
                !precise -> APPROXIMATE
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    !granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION) -> ONLY_IN_USE
                else -> null
            }
        }
    }
}

/** The alert, its report and the position are separate, so a sent alert never implies a shared position. */
internal enum class EmergencyLocationState(@StringRes val text: Int) {
    ON(R.string.emergency_status_location_on),
    ON_LIMITED(R.string.sos_location_status_limited),
    TRYING(R.string.staff_location_status_trying),
    NOT_RUNNING(R.string.emergency_status_location_not_running),
    PHONE_OFF(R.string.emergency_status_location_phone_off),
    APPROXIMATE(R.string.sos_location_status_approximate),
    ONLY_IN_USE(R.string.emergency_status_location_only_in_use),
    NOT_ALLOWED(R.string.emergency_status_location_not_allowed);

    companion object {
        /** @param accepted Whether the server has accepted a position of the feed that runs now. */
        fun of(context: Context, accepted: Boolean = StaffLocationFeed.accepted.value): EmergencyLocationState {
            val limit = EmergencyLocationLimit.of(context)
            return when {
                limit == EmergencyLocationLimit.NOT_ALLOWED -> NOT_ALLOWED
                limit == EmergencyLocationLimit.PHONE_OFF -> PHONE_OFF
                limit == EmergencyLocationLimit.APPROXIMATE -> APPROXIMATE
                // A running service is not enough: the server accepts a position only once the alert is saved.
                AdminLocationService.active(context) -> when {
                    !accepted -> TRYING
                    limit == null -> ON
                    else -> ON_LIMITED
                }
                limit == EmergencyLocationLimit.ONLY_IN_USE -> ONLY_IN_USE
                else -> NOT_RUNNING
            }
        }
    }
}
