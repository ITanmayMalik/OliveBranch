// Compose UI screen for the in app APK update installer activity.
package com.olive.app.data.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.olive.app.R

/**
 * Displays the update installer's current stage and corresponding actions.
 *
 * @param onPermission Called when the user taps the button to grant the install permission.
 * @param onRetry Called when the user taps retry after the install fails.
 * @param onCancel Called when the user cancels the action.
 * @param failure Text that says why the update stopped, or null for the general one.
 */
@Composable
internal fun AppUpdateInstallerContent(
    version: String,
    stage: AppUpdateStage,
    onPermission: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    progress: Float? = null,
    failure: String? = null,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.app_update_version, version), style = MaterialTheme.typography.headlineSmall)
            Text(
                failure.takeIf { stage == AppUpdateStage.Failed } ?: stringResource(
                    when (stage) {
                        AppUpdateStage.Preparing -> R.string.app_update_preparing
                        AppUpdateStage.Permission -> R.string.app_update_permission
                        AppUpdateStage.Installing -> R.string.app_update_installing
                        AppUpdateStage.Failed -> R.string.app_update_failed
                    },
                ),
            )
            when (stage) {
                // Determinate while bytes arrive; checking the file has no measurable length.
                AppUpdateStage.Preparing ->
                    if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                AppUpdateStage.Permission -> Button(onClick = onPermission) {
                    Text(stringResource(R.string.app_permissions_install))
                }
                AppUpdateStage.Failed -> Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                AppUpdateStage.Installing -> Unit
            }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
        }
    }
}
