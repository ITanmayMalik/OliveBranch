// Settings for the optional downloaded model: what it adds, its size, progress and removal.
package com.olive.app.ui.users.user.helper

import androidx.annotation.StringRes
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.helper.HELPER_MODEL_BYTES_LABEL_MB
import com.olive.app.data.helper.HelperModelState
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.OliveIconBadge
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveTextButton as TextButton

private enum class HelperConfirm { MOBILE_DATA, DELETE, DELETE_PARTIAL }

/** Download, cancel or delete the model. Mobile data and deletion each need their own confirmation. */
@Composable
internal fun HelperModelSheet(
    state: HelperModelState,
    onDownload: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var confirm by remember { mutableStateOf<HelperConfirm?>(null) }
    val size = HELPER_MODEL_BYTES_LABEL_MB.toString()
    OliveSheet(onDismiss = onDismiss, title = stringResource(R.string.helper_settings_title), quickExit = LocalQuickExit.current) {
        Column(
            // The sheet does not scroll by itself, and large font sizes need it to.
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .testTag("helper_model_sheet"),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveSection(title = stringResource(R.string.helperui_group_ai)) {
                Row(
                    Modifier.fillMaxWidth().padding(OliveSpace.lg),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    OliveIconBadge(Icons.Outlined.Memory, OliveTileColor.Plum, 36.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                        Text(stringResource(R.string.helper_v4_about), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            stringResource(R.string.helper_v4_size, size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val wide = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            when (state) {
                HelperModelState.Unsupported -> OliveNotice(
                    stringResource(R.string.helper_model_unsupported),
                    icon = Icons.Outlined.Memory,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is HelperModelState.Downloading -> {
                    val percent = (state.fraction.coerceIn(0f, 1f) * 100).toInt()
                    OliveSection {
                        Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                            Text(
                                stringResource(R.string.helper_model_downloading, percent),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            LinearProgressIndicator(progress = { state.fraction.coerceIn(0f, 1f) }, Modifier.fillMaxWidth())
                            Text(
                                stringResource(R.string.helper_model_keep_open),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    OutlinedButton(onClick = onCancel, modifier = wide.testTag("helper_model_cancel")) {
                        Text(stringResource(R.string.helper_cancel_download))
                    }
                }
                HelperModelState.Verifying -> {
                    OliveSection {
                        Column(Modifier.fillMaxWidth().padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                            AccessibleMessage(stringResource(R.string.helper_model_verifying))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                }
                HelperModelState.Ready -> {
                    OliveNotice(
                        stringResource(R.string.helper_model_ready, size),
                        icon = Icons.Outlined.CheckCircle,
                        tint = OliveTileColor.Leaf,
                    )
                    HelperGroup(R.string.helperui_group_storage) {
                        HelperOption(stringResource(R.string.helper_v4_delete_line, size)) {
                            OutlinedButton(
                                onClick = { confirm = HelperConfirm.DELETE },
                                modifier = wide.testTag("helper_model_delete"),
                            ) {
                                Text(stringResource(R.string.helper_delete_model), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                HelperModelState.NotInstalled, is HelperModelState.Failed -> {
                    if (state is HelperModelState.Failed) {
                        OliveNotice(
                            stringResource(
                                when (state.reason) {
                                    HelperModelState.Reason.NETWORK -> R.string.helper_failed_network
                                    HelperModelState.Reason.STORAGE -> R.string.helper_failed_storage
                                    HelperModelState.Reason.CHECKSUM -> R.string.helper_failed_checksum
                                    HelperModelState.Reason.LOAD -> R.string.helper_failed_load
                                },
                            ),
                            icon = Icons.Outlined.WarningAmber,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                    val loadFailed = state is HelperModelState.Failed && state.reason == HelperModelState.Reason.LOAD
                    // Where the file comes from is said before any download, so the person can decide who may see it.
                    HelperGroup(R.string.helperui_group_download) {
                        HelperOption(stringResource(R.string.helper_v4_wifi_line)) {
                            Button(onClick = { onDownload(false) }, modifier = wide.testTag("helper_model_download")) {
                                Text(stringResource(if (loadFailed) R.string.helper_try_again else R.string.helper_download_wifi))
                            }
                        }
                        HelperOption(stringResource(R.string.helper_v4_mobile_line)) {
                            OutlinedButton(
                                onClick = { confirm = HelperConfirm.MOBILE_DATA },
                                modifier = wide.testTag("helper_model_download_mobile"),
                            ) { Text(stringResource(R.string.helper_download_mobile)) }
                        }
                    }
                    // A cancelled or unloadable download still takes space, and the state does not say so.
                    HelperGroup(R.string.helperui_group_storage) {
                        HelperOption(stringResource(R.string.helper_v4_partial_line)) {
                            OutlinedButton(
                                onClick = { confirm = if (loadFailed) HelperConfirm.DELETE else HelperConfirm.DELETE_PARTIAL },
                                modifier = wide.testTag("helper_model_remove_files"),
                            ) {
                                Text(
                                    stringResource(if (loadFailed) R.string.helper_delete_model else R.string.helper_delete_partial),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    confirm?.let { asked ->
        val delete = asked != HelperConfirm.MOBILE_DATA
        val title = when (asked) {
            HelperConfirm.MOBILE_DATA -> R.string.helper_mobile_title
            HelperConfirm.DELETE -> R.string.helper_delete_title
            HelperConfirm.DELETE_PARTIAL -> R.string.helper_delete_partial_title
        }
        val message = when (asked) {
            HelperConfirm.MOBILE_DATA -> R.string.helper_mobile_message
            HelperConfirm.DELETE -> R.string.helper_delete_message
            HelperConfirm.DELETE_PARTIAL -> R.string.helper_delete_partial_message
        }
        val action = when (asked) {
            HelperConfirm.MOBILE_DATA -> R.string.helper_mobile_confirm
            HelperConfirm.DELETE -> R.string.helper_delete_model
            HelperConfirm.DELETE_PARTIAL -> R.string.helper_delete_partial
        }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(message, size)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = null
                        if (delete) onDelete() else onDownload(true)
                    },
                    modifier = Modifier.testTag("helper_confirm"),
                ) {
                    Text(
                        stringResource(action),
                        color = if (delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** Related choices under one short label. */
@Composable
private fun HelperGroup(@StringRes title: Int, content: @Composable ColumnScope.() -> Unit) {
    OliveSection(title = stringResource(title)) {
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.md),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
            content = content,
        )
    }
}

/** One choice and the single line that says what it does. */
@Composable
private fun HelperOption(line: String, button: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
        button()
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
