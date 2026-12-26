// Shows the urgent emergency alert popup and its live location preview.
package com.olive.app.ui.users.admin

import androidx.compose.ui.platform.LocalContext
import com.olive.app.data.errors.errorWithReason
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.olive.app.R
import com.olive.app.data.location.MapLocationPoint
import com.olive.app.ui.session.EmergencyAlert
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.location.InteractiveLocationMap
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Renders the urgent emergency alert popup with a live location preview, quick actions, and a close button.
 *
 * @param session Shared session view model owning application state and actions.
 * @param alert Active unacknowledged emergency alert to display.
 * @param onDismiss Dismisses and acknowledges the alert.
 * @param onTrack Opens the live map focused on the requester.
 * @param onOpenResponse Opens the Emergency response workspace.
 */
@Composable
internal fun EmergencyAlertDialog(
    session: SessionViewModel,
    alert: EmergencyAlert,
    onDismiss: () -> Unit,
    onTrack: () -> Unit,
    onOpenResponse: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .testTag("emergency_alert_dialog"),
            shape = MaterialTheme.shapes.large,
            color = ElevatedPaper,
            contentColor = colors.onSurface,
            shadowElevation = 12.dp,
            border = null,
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = OliveSpace.xl, end = OliveSpace.sm, top = OliveSpace.lg),
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                    ) {
                        OliveChip(
                            stringResource(R.string.support_emergency),
                            icon = Icons.Outlined.WarningAmber,
                            tint = colors.error,
                        )
                        Text(
                            stringResource(R.string.emergency_response_alert),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("emergency_alert_close"),
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth().padding(OliveSpace.xl),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
                    ) {
                        OliveAvatar(alert.ownerName)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                            Text(alert.ownerName, style = MaterialTheme.typography.titleMedium)
                            if (alert.createdAt > 0) {
                                Text(
                                    DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm")
                                        .withZone(ZoneId.systemDefault())
                                        .format(Instant.ofEpochMilli(alert.createdAt)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    EmergencyLocationPreview(session, alert.ownerUid)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onTrack,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.MyLocation, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(OliveSpace.sm))
                            Text(stringResource(R.string.emergency_response_track))
                        }
                        OutlinedButton(
                            onClick = onOpenResponse,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Outlined.Description, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(OliveSpace.sm))
                            Text(stringResource(R.string.emergency_response_title))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Displays the current map positions available for the emergency alert's owner.
 *
 * @param session Shared session view model owning application state and actions.
 * @param ownerUid Firebase UID of the resource owner.
 */
@Composable
internal fun EmergencyLocationPreview(session: SessionViewModel, ownerUid: String) {
    var points by remember(session.coverAccountId, ownerUid) { mutableStateOf(emptyList<MapLocationPoint>()) }
    var error by remember(session.coverAccountId, ownerUid) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var loading by remember(session.coverAccountId, ownerUid) { mutableStateOf(!session.localMode) }
    DisposableEffect(session.coverAccountId, ownerUid) {
        val subscription = if (session.localMode) null else session.emergencyResponses.observeLocations(
            onUpdate = { values ->
                points = values.filter { it.uid == ownerUid }
                error = null
                loading = false
            },
            onError = { error = context.errorWithReason(R.string.err_location_load, it); loading = false },
        )
        onDispose { subscription?.close() }
    }
    val shape = MaterialTheme.shapes.large
    if (!loading && points.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = ElevatedPaper,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    Icons.Outlined.LocationSearching,
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = Muted,
                )
                Text(
                    error ?: stringResource(R.string.emergency_response_no_location),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
            }
        }
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
        ) {
            InteractiveLocationMap(
                points = points,
                ownPointUid = null,
                initialFollowUid = ownerUid,
                compassEnabled = false,
                showControls = false,
                modifier = Modifier.fillMaxSize(),
            )
            points.firstOrNull()?.let { point ->
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
                    shape = RoundedCornerShape(50),
                    color = RaisedPaper.copy(alpha = 0.94f),
                    shadowElevation = 2.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    // The label beside the dot says which it is; the colour only reinforces it.
                                    if (point.live && !point.lastKnown) MaterialTheme.colorScheme.error
                                    else Muted,
                                ),
                        )
                        Text(
                            stringResource(if (point.live && !point.lastKnown) R.string.organization_map_live else R.string.location_last_known),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = Ink,
                        )
                    }
                }
            }
        }
    }
}
