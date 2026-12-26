// Provides the device heading and the background location prompt for the map.
package com.olive.app.ui.users.user.location

import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import android.view.Surface as AndroidSurface
import android.view.WindowManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.data.location.applyMagneticDeclination
import com.olive.app.data.location.computeTiltInvariantAzimuthDegrees
import com.olive.app.data.location.selectPreferredHeading
import com.olive.app.data.location.shortestAngleDelta
import com.olive.app.data.location.smoothHeading
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.RaisedPaper
import com.olive.app.ui.shared.oliveBlockShape
import com.olive.app.ui.shared.requestFocusSafely
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Observes tilt invariant true north compass orientation and GPS movement bearing while [enabled] is true,
 * returning a [State] holding a circularly smoothed heading in `[0f, 360f)` without forcing caller recomposition.
 *
 * @param enabled Whether to subscribe to heading updates.
 * @param latitude The latitude in decimal degrees.
 * @param longitude The longitude in decimal degrees.
 * @param gpsBearing The GPS movement bearing in degrees, if a recent fix provides it.
 * @param gpsSpeedMetersPerSecond The latest GPS speed in meters per second, if available.
 * @return Observable heading in degrees clockwise from true north, or null before a reading is available.
 */
@Composable
internal fun rememberDeviceHeadingState(
    enabled: Boolean,
    latitude: Double? = null,
    longitude: Double? = null,
    gpsBearing: Float? = null,
    gpsSpeedMetersPerSecond: Float? = null,
): State<Float?> {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) {
        mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> resumed = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val sensorActive = enabled && resumed
    val headingState = remember { mutableStateOf<Float?>(null) }
    val compassAzimuth = remember { arrayOfNulls<Float>(1) }
    val latestGpsBearing by rememberUpdatedState(gpsBearing)
    val latestGpsSpeed by rememberUpdatedState(gpsSpeedMetersPerSecond)

    // Cache display rotation per configuration change so sensor events do not query system display services at 20 Hz.
    val cachedDisplayRotation = remember(context, configuration) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) {
                context.display.rotation
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(WindowManager::class.java)?.defaultDisplay?.rotation
            }
        }.getOrNull() ?: AndroidSurface.ROTATION_0
    }
    val latestDisplayRotation by rememberUpdatedState(cachedDisplayRotation)

    // Cache magnetic declination per ~55 km grid cell so GeomagneticField runs only when location shifts significantly.
    val declinationDegrees = remember(
        latitude?.let { (it * 2.0).roundToInt() },
        longitude?.let { (it * 2.0).roundToInt() },
    ) {
        if (latitude != null && longitude != null &&
            latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
        ) {
            runCatching {
                GeomagneticField(latitude.toFloat(), longitude.toFloat(), 0f, System.currentTimeMillis()).declination
            }.getOrDefault(0f)
        } else 0f
    }
    val latestDeclination by rememberUpdatedState(declinationDegrees)

    /**
     * Smooths incoming GPS or compass azimuth readings and updates heading state above 0.8 degrees.
     *
     * @param rawCompass The latest compass heading before smoothing or fallback.
     */
    fun publishIfChanged(rawCompass: Float?) {
        val candidate = selectPreferredHeading(latestGpsBearing, latestGpsSpeed, rawCompass) ?: return
        val current = headingState.value
        val next = smoothHeading(current, candidate, alpha = 0.24f)
        if (current == null || abs(shortestAngleDelta(current, next)) >= 0.8f) {
            headingState.value = next
        }
    }

    LaunchedEffect(enabled, gpsBearing, gpsSpeedMetersPerSecond, declinationDegrees) {
        if (!enabled) {
            headingState.value = null
            compassAzimuth[0] = null
        } else {
            publishIfChanged(compassAzimuth[0])
        }
    }

    DisposableEffect(context, sensorActive) {
        if (!sensorActive) {
            onDispose {}
        } else {
            val sensorManager = context.getSystemService(SensorManager::class.java)
            if (sensorManager == null) {
                onDispose {}
            } else {
                val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                    ?: sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
                val accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                val magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
                val gravity = FloatArray(3)
                val geomagnetic = FloatArray(3)
                var hasGravity = false
                var hasMagnetic = false
                val rawRotationMatrix = FloatArray(9)
                val remappedMatrix = FloatArray(9)
                var lastEmitElapsedMs = 0L

                /**
                 * Remaps sensor rotation matrices to match the current screen orientation.
                 *
                 * @param input The raw input to parse or validate.
                 * @return A rotation matrix aligned to the current display orientation.
                 */
                fun remapForDisplay(input: FloatArray): FloatArray = when (latestDisplayRotation) {
                    AndroidSurface.ROTATION_90 -> {
                        SensorManager.remapCoordinateSystem(input, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, remappedMatrix)
                        remappedMatrix
                    }
                    AndroidSurface.ROTATION_180 -> {
                        SensorManager.remapCoordinateSystem(input, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, remappedMatrix)
                        remappedMatrix
                    }
                    AndroidSurface.ROTATION_270 -> {
                        SensorManager.remapCoordinateSystem(input, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, remappedMatrix)
                        remappedMatrix
                    }
                    else -> input
                }

                val listener = object : SensorEventListener {
                    /**
                     * Throttles orientation sensor updates and computes tilt invariant true north heading.
                     *
                     * @param event The latest sensor sample reported by Android.
                     */
                    override fun onSensorChanged(event: SensorEvent) {
                        val now = SystemClock.elapsedRealtime()
                        when (event.sensor.type) {
                            Sensor.TYPE_ROTATION_VECTOR,
                            Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                                SensorManager.getRotationMatrixFromVector(rawRotationMatrix, event.values)
                            }
                            Sensor.TYPE_ACCELEROMETER -> {
                                System.arraycopy(event.values, 0, gravity, 0, minOf(event.values.size, 3))
                                hasGravity = true
                                if (!hasMagnetic || !SensorManager.getRotationMatrix(rawRotationMatrix, null, gravity, geomagnetic)) {
                                    return
                                }
                            }
                            Sensor.TYPE_MAGNETIC_FIELD -> {
                                System.arraycopy(event.values, 0, geomagnetic, 0, minOf(event.values.size, 3))
                                hasMagnetic = true
                                if (!hasGravity || !SensorManager.getRotationMatrix(rawRotationMatrix, null, gravity, geomagnetic)) {
                                    return
                                }
                            }
                            else -> return
                        }
                        if (now - lastEmitElapsedMs < 40L) return
                        lastEmitElapsedMs = now
                        val matrix = remapForDisplay(rawRotationMatrix)
                        val magneticAzimuth = computeTiltInvariantAzimuthDegrees(matrix) ?: return
                        val trueAzimuth = applyMagneticDeclination(magneticAzimuth, latestDeclination)
                        compassAzimuth[0] = trueAzimuth
                        publishIfChanged(trueAzimuth)
                    }

                    /**
                     * Ignores sensor accuracy changes for the compass azimuth listener.
                     *
                     * @param sensor The source sensor supplied by Android.
                     * @param accuracy The sensor accuracy level reported by Android.
                     */
                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
                }

                if (rotationSensor != null) {
                    sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
                } else {
                    accelerometer?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
                    magnetometer?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
                }

                onDispose {
                    sensorManager.unregisterListener(listener)
                }
            }
        }
    }

    return remember(enabled, headingState) {
        androidx.compose.runtime.derivedStateOf { if (enabled) headingState.value else null }
    }
}

/**
 * Renders the background location button composable.
 *
 * @param requestPermission Launches the background location permission request.
 * @param onExplained Called after the user has read the background location explanation.
 */
@Composable
internal fun BackgroundLocationButton(
    requestPermission: suspend () -> Boolean,
    autoExplain: Boolean = false,
    onExplained: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var explain by remember { mutableStateOf(false) }
    var requesting by remember { mutableStateOf(false) }
    LaunchedEffect(autoExplain) {
        if (autoExplain) { explain = true; onExplained() }
    }
    val title = stringResource(R.string.location_background_access)
    OliveFilledTonalButton(
        onClick = { explain = true },
        enabled = !requesting,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = null,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("background_location"),
    ) { Text(title) }
    if (explain) BackgroundLocationPermissionDialog(
        onDismiss = { explain = false },
        onContinue = {
            explain = false
            requesting = true
            scope.launch { try { requestPermission() } finally { requesting = false } }
        },
    )
}

/**
 * Displays the background location permission dialog overlay.
 *
 * @param onDismiss Callback invoked when the dialog or sheet is dismissed.
 * @param onContinue Called to advance to the next step.
 */
@Composable
internal fun BackgroundLocationPermissionDialog(onDismiss: () -> Unit, onContinue: () -> Unit) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; focus.requestFocusSafely() }
    val help = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        stringResource(R.string.location_background_settings, context.packageManager.backgroundPermissionOptionLabel)
    } else stringResource(R.string.location_background_dialog)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = oliveBlockShape(),
        containerColor = RaisedPaper,
        title = { Text(stringResource(R.string.location_background_access)) },
        text = { Text(help) },
        confirmButton = {
            Button(onClick = onContinue,
                modifier = Modifier.focusRequester(focus).testTag("background_location_continue")) {
                Text(stringResource(R.string.next))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
