// Quick starting point for the incident map while a fresh location fix is still on its way.
package com.olive.app.ui.users.user.notes

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.olive.app.data.location.MapLocationPoint

/** Returns the newest position the phone already holds, or null without permission. It never starts the GPS. */
@SuppressLint("MissingPermission") // Checked on the first lines.
internal fun recentMapPoint(context: Context, uid: String, name: String): MapLocationPoint? {
    val allowed = listOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        .any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
    if (!allowed) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val recent = manager.getProviders(true)
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull { it.time } ?: return null
    return MapLocationPoint(
        uid, name, recent.latitude, recent.longitude, recent.time, live = false,
        accuracy = recent.accuracy.takeIf { recent.hasAccuracy() }, lastKnown = true,
    )
}
