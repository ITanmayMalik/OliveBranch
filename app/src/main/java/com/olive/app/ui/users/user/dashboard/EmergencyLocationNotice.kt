// Explains, inside the private area only, when Android limits the live position after an emergency alert.
package com.olive.app.ui.users.user.dashboard

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import com.olive.app.R
import com.olive.app.data.emergency.EmergencyLocationLimit
import com.olive.app.ui.shared.OliveFilledTonalButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.rememberFreshnessClock
import com.olive.app.ui.users.shared.navigation.LocalSafeSystemLauncher
import kotlinx.coroutines.launch

@StringRes
private fun EmergencyLocationLimit.action(): Int = when (this) {
    EmergencyLocationLimit.NOT_ALLOWED -> R.string.emergency_readiness_allow_location
    EmergencyLocationLimit.PHONE_OFF -> R.string.emergency_readiness_enable_location
    EmergencyLocationLimit.APPROXIMATE -> R.string.app_permissions_open_android
    EmergencyLocationLimit.ONLY_IN_USE -> R.string.emergency_readiness_allow_background
}

/** Android's own page for this app, where a precise location can be allowed. */
internal fun appInfoIntent(context: Context) =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

/**
 * Says what is limited, what still works and where to change it. Shows nothing when Android allows everything.
 * It only informs: sending an alert never waits for it.
 */
@Composable
internal fun EmergencyLocationNotice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val requestLocation = LocalLocationPermissionRequest.current
    val requestBackground = LocalBackgroundLocationPermissionRequest.current
    val openSystem = LocalSafeSystemLauncher.current
    var asked by remember { mutableIntStateOf(0) }
    var opening by remember { mutableStateOf(false) }
    var settingsFailed by remember { mutableStateOf(false) }
    // Read again every few seconds, because location can be changed from outside the app at any time.
    val now = rememberFreshnessClock(asked)
    val limit = remember(now, asked, requestBackground) { EmergencyLocationLimit.of(context) } ?: return

    fun request(ask: suspend () -> Boolean) {
        opening = true
        scope.launch {
            try {
                ask()
            } finally {
                opening = false
                asked++
            }
        }
    }
    var text = stringResource(limit.text)
    if (limit == EmergencyLocationLimit.ONLY_IN_USE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        text += "\n\n" + stringResource(
            R.string.emergency_readiness_location_settings_path,
            context.packageManager.backgroundPermissionOptionLabel.toString(),
        )
    }
    if (settingsFailed) text += "\n\n" + stringResource(R.string.app_permissions_settings_unavailable)
    OliveNotice(
        text,
        modifier.testTag("emergency_location_limit"),
        icon = Icons.Outlined.LocationOn,
        tint = OliveTileColor.Honey,
        title = stringResource(R.string.sos_location_title),
        actions = {
            OliveFilledTonalButton(
                enabled = !opening,
                onClick = {
                    settingsFailed = false
                    when (limit) {
                        EmergencyLocationLimit.NOT_ALLOWED -> request(requestLocation)
                        EmergencyLocationLimit.PHONE_OFF ->
                            settingsFailed = !openSystem(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                        EmergencyLocationLimit.APPROXIMATE -> settingsFailed = !openSystem(appInfoIntent(context))
                        EmergencyLocationLimit.ONLY_IN_USE ->
                            requestBackground?.let(::request) ?: run { settingsFailed = !openSystem(appInfoIntent(context)) }
                    }
                },
                modifier = Modifier.fillMaxWidth().testTag("emergency_location_fix"),
            ) { Text(stringResource(limit.action())) }
        },
    )
}
