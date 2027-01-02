// Displays active and resolved emergency alerts, alert popup previews, and report tracking actions.
package com.olive.app.ui.users.admin

import com.olive.app.data.errors.errorWithReason
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveFilledTonalButton as FilledTonalButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.LocalizedIcon as Icon
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalContext

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.session.EmergencyAlert
import com.olive.app.ui.shared.*
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.documents.SafetyDocumentViewer
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

/**
 * Keeps the displayed emergency alerts scoped to the current session.
 *
 * @param session Shared session view model owning application state and actions.
 * @return The loaded alerts and any error message. The alerts are null until the first server answer.
 * An error beside loaded alerts means they could not be refreshed and may be out of date.
 */
@Composable
internal fun observeEmergencyAlerts(session: SessionViewModel): Pair<List<EmergencyAlert>?, String?> {
    var alerts by remember(session.coverAccountId, session.localMode) {
        mutableStateOf<List<EmergencyAlert>?>(if (session.localMode) emptyList() else null)
    }
    var error by remember(session.coverAccountId) { mutableStateOf<String?>(null) }
    val unavailable = stringResource(R.string.emergency_alerts_load_failed)
    val context = LocalContext.current
    DisposableEffect(session.coverAccountId, session.localMode) {
        val listener = if (session.localMode) null else session.emergencyResponses.observeAlerts(
            onUpdate = { alerts = it; error = null },
            onError = { error = context.errorWithReason(R.string.err_alerts_refresh, it) },
            // Before the first server answer a cached snapshot is normal, so keep showing the checking state.
            onStale = { if (alerts != null && error == null) error = unavailable },
        )
        onDispose { listener?.close() }
    }
    LaunchedEffect(session.coverAccountId, alerts) {
        if (alerts == null) {
            kotlinx.coroutines.delay(12_000.milliseconds)
            if (error == null) error = unavailable
        }
    }
    return alerts to error
}

/**
 * Renders the emergency response screen UI.
 *
 * @param session Shared session view model owning application state and actions.
 * @param error Throwable or error message describing a failure, or null when not provided.
 * @param onBack Callback invoked when the user navigates back.
 * @param onTrack Called when track is triggered.
 * @param assignments Who is working on each open request.
 * @param onOpenPlan Opens the safety plan of the person who sent the request.
 */
@Composable
internal fun EmergencyResponseScreen(
    session: SessionViewModel,
    alerts: List<EmergencyAlert>?,
    error: String?,
    onBack: () -> Unit,
    onTrack: (String) -> Unit,
    assignments: EmergencyAssignments = EmergencyAssignments(),
    onOpenPlan: (EmergencyAlert) -> Unit = {},
) {
    var opened by remember { mutableStateOf<Pair<SafetyDocument, File>?>(null) }
    var showResolved by remember { mutableStateOf(false) }
    var resolving by remember { mutableStateOf(emptySet<String>()) }
    var pendingResolutions by remember { mutableStateOf(emptyMap<String, Boolean>()) }
    var resolveErrors by remember { mutableStateOf(emptyMap<String, String>()) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var lastShowResolved by remember { mutableStateOf(showResolved) }
    LaunchedEffect(showResolved) {
        if (showResolved != lastShowResolved) {
            lastShowResolved = showResolved
            listState.scrollToItem(0)
        }
    }
    val visibleAlerts = alerts.orEmpty().filter {
        (pendingResolutions[it.id] ?: (it.resolvedAt > 0L)) == showResolved
    }
    val activeCount = alerts.orEmpty().count { !(pendingResolutions[it.id] ?: (it.resolvedAt > 0L)) }
    val resolvedCount = alerts.orEmpty().count { pendingResolutions[it.id] ?: (it.resolvedAt > 0L) }
    val context = LocalContext.current
    val verificationFailed = stringResource(R.string.emergency_report_device_verification_failed)
    // The server opens a plan only for the assigned administrator. The alert never waits for this answer.
    LaunchedEffect(alerts?.map { it.ownerUid }) { session.safetyPlans.refreshConsultations() }
    // pendingResolutions holds only server-confirmed changes that the alert listener has not delivered yet.
    LaunchedEffect(alerts, resolving, error) {
        val syncing = pendingResolutions.filter { (id, resolved) ->
            id !in resolving && alerts?.any { it.id == id && (it.resolvedAt > 0L) != resolved } == true
        }
        pendingResolutions = pendingResolutions.filterKeys { it in resolving || it in syncing }
        // While the list cannot be refreshed, the confirmed result is newer than what is loaded.
        if (syncing.isNotEmpty() && error == null) {
            kotlinx.coroutines.delay(10_000.milliseconds)
            pendingResolutions = pendingResolutions - syncing.keys
        }
    }
    opened?.let { (document, file) ->
        SafetyDocumentViewer(document, file) { opened = null }
        return
    }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        AdminTopBar(
            backDescription = stringResource(R.string.back),
            onBack = onBack,
            scrolled = listState.canScrollBackward,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(start = OliveSpace.lg, end = OliveSpace.lg, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
        ) {
            item {
                OliveLargeTitle(
                    title = stringResource(R.string.emergency_response_title),
                )
            }
            error?.let { item { AccessibleMessage(it, color = colors.error) } }
            item {
                EmergencyFilterTabs(
                    // A zero from data that could not be refreshed is unknown, not "nothing open".
                    activeCount = alerts?.let { activeCount }?.takeIf { error == null || it > 0 },
                    resolvedCount = alerts?.let { resolvedCount }?.takeIf { error == null || it > 0 },
                    showResolved = showResolved,
                    onSelect = { showResolved = it },
                )
            }
            if (alerts == null && error == null) item { LoadingSkeleton(SkeletonLayout.EmergencyAlerts) }
            if (alerts != null && visibleAlerts.isEmpty() && error == null) item {
                OliveEmptyState(
                    icon = Icons.Outlined.CheckCircle,
                    title = stringResource(R.string.emergency_response_empty),
                    // Only the loaded data may say nothing is open.
                    message = if (!showResolved && alerts.none { it.resolvedAt == 0L }) {
                        stringResource(R.string.admin_no_open_emergencies)
                    } else "",
                )
            }
            items(visibleAlerts, key = { it.id }) { alert ->
                val completed = pendingResolutions[alert.id] ?: (alert.resolvedAt > 0L)
                EmergencyAlertCard(
                    modifier = Modifier.animateItem(),
                    alert = alert,
                    completed = completed,
                    openingPdf = alert.mediaId in session.documents.state.openingDocumentIds,
                    attachmentError = session.documents.state.attachmentErrors[alert.mediaId],
                    resolveEnabled = alert.id !in pendingResolutions && alert.id !in resolving,
                    resolveInProgress = alert.id in resolving,
                    resolveError = resolveErrors[alert.id],
                    assignment = { EmergencyAssignmentPanel(session, alert.id, assignments) },
                    planCopy = { AdminPlanCopyButton(session, alert.id) },
                    onTrack = { onTrack(alert.ownerUid) },
                    onOpenPlan = { onOpenPlan(alert) }.takeIf {
                        session.safetyPlans.consultations.any { it.assigned && it.ownerUid == alert.ownerUid }
                    },
                    onOpenPdf = {
                        session.coverAccountId?.let { uid ->
                            session.documents.openShared(uid, alert.mediaId) { document, file ->
                                opened = document to file
                            }
                        }
                    },
                    onToggleResolved = {
                        resolving = resolving + alert.id
                        resolveErrors = resolveErrors - alert.id
                        scope.launch {
                            try {
                                session.emergencyResponses.setResolved(
                                    session.coverAccountId, alert.id, !completed,
                                )
                                pendingResolutions = pendingResolutions + (alert.id to !completed)
                            } catch (failure: Exception) {
                                if (failure is kotlinx.coroutines.CancellationException) throw failure
                                val reason = if (failure.message == verificationFailed) verificationFailed
                                else context.errorWithReason(R.string.err_alert_update, failure)
                                resolveErrors = resolveErrors + (alert.id to reason)
                            } finally {
                                resolving = resolving - alert.id
                            }
                        }
                    },
                )
            }
        }
    }
}

/**
 * Active and Resolved as segmented tabs with their counts. Stacks when text is enlarged.
 *
 * @param activeCount Open requests, or null while loading.
 * @param resolvedCount Finished requests, or null while loading.
 * @param showResolved Whether the Resolved tab is selected.
 * @param onSelect Called with true for Resolved and false for Active.
 */
@Composable
private fun EmergencyFilterTabs(
    activeCount: Int?,
    resolvedCount: Int?,
    showResolved: Boolean,
    onSelect: (Boolean) -> Unit,
) {
    val dark = LocalOliveDark.current
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    val track = if (dark) OliveDepth.segmentTrackDark else OliveDepth.segmentTrackLight
    val trackShape = if (largeText) MaterialTheme.shapes.large else OlivePill
    val trackBorder = if (dark) Modifier.border(1.dp, OliveHairline, trackShape) else Modifier
    val group = Modifier.fillMaxWidth().clip(trackShape).then(trackBorder).background(track)
        .padding(OliveSpace.xs).selectableGroup()
    val tabs: @Composable (Modifier) -> Unit = { modifier ->
        EmergencyFilterTab(
            label = stringResource(R.string.emergency_response_active),
            count = activeCount,
            selected = !showResolved,
            urgentCount = true,
            onClick = { onSelect(false) },
            modifier = modifier,
        )
        EmergencyFilterTab(
            label = stringResource(R.string.emergency_response_resolved),
            count = resolvedCount,
            selected = showResolved,
            urgentCount = false,
            onClick = { onSelect(true) },
            modifier = modifier,
        )
    }
    if (largeText) {
        Column(group, verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) { tabs(Modifier.fillMaxWidth()) }
    } else {
        Row(group.height(IntrinsicSize.Min)) { tabs(Modifier.weight(1f).fillMaxHeight()) }
    }
}

/**
 * One segmented filter tab with a count badge.
 *
 * @param label The label displayed for the control.
 * @param count The number of items represented by the badge.
 * @param selected Whether this item is currently selected.
 * @param urgentCount Whether a count above zero is shown in the error colour.
 * @param onClick Runs when the user activates the control.
 */
@Composable
private fun EmergencyFilterTab(
    label: String,
    count: Int?,
    selected: Boolean,
    urgentCount: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val urgent = urgentCount && count != null && count > 0
    // Same solid green selection as the shared segmented control, so the label stays readable.
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val fill by animateColorAsState(
        if (selected) colors.primary else Color.Transparent,
        if (motion) tween(180) else snap(),
        label = "emergency tab fill",
    )
    val labelColor = if (selected) colors.onPrimary else colors.onSurfaceVariant
    Row(
        modifier.clip(OlivePill)
            .background(fill)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (urgentCount) Icons.Outlined.WarningAmber else Icons.Outlined.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(24.dp),
            tint = labelColor,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
        )
        if (count != null) {
            Surface(
                modifier = Modifier.oliveBump(count),
                shape = OlivePill,
                color = if (urgent) colors.error else colors.surfaceContainerHigh,
            ) {
                Text(
                    "$count",
                    modifier = Modifier.padding(horizontal = OliveSpace.sm, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (urgent) colors.onError else colors.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Displays one emergency alert card: who and when, the next step, live tracking, then report and resolution controls.
 *
 * @param alert The emergency alert displayed by the card.
 * @param completed Whether the emergency request has been resolved.
 * @param openingPdf Whether the report PDF is currently opening.
 * @param attachmentError The error message shown when the report attachment cannot be opened.
 * @param resolveEnabled Whether the status action can currently be used.
 * @param resolveInProgress Whether the server has not yet answered a status change.
 * @param resolveError The error message shown when the status change failed.
 * @param assignment Who is working on an open request, with the actions for it.
 * @param onTrack Runs when the admin opens live tracking for the alert.
 * @param onOpenPlan Runs when the assigned admin opens the safety plan. Null hides it; also hidden once resolved.
 * @param onOpenPdf Runs when the admin opens the emergency report PDF.
 * @param onToggleResolved Runs when the admin resolves or reopens the request.
 */
@Composable
private fun EmergencyAlertCard(
    modifier: Modifier,
    alert: EmergencyAlert,
    completed: Boolean,
    openingPdf: Boolean,
    attachmentError: String?,
    resolveEnabled: Boolean,
    resolveInProgress: Boolean,
    resolveError: String?,
    assignment: @Composable () -> Unit,
    planCopy: @Composable () -> Unit,
    onTrack: () -> Unit,
    onOpenPlan: (() -> Unit)?,
    onOpenPdf: () -> Unit,
    onToggleResolved: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val cardShape = oliveBlockShape()
    val time = if (alert.createdAt > 0) {
        DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm:ss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(alert.createdAt))
    } else null
    Surface(
        modifier = modifier.fillMaxWidth().oliveLayer(OliveLevel.Card, cardShape),
        shape = cardShape,
        // Only open requests are red. Finished requests are plain cards.
        color = if (!completed) oliveTintWash(colors.error, ElevatedPaper, if (LocalOliveDark.current) .14f else .05f) else ElevatedPaper,
        contentColor = colors.onSurface,
    ) {
        Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .then(if (!completed) Modifier.background(AdminEmergencyBrush) else Modifier)
                .padding(OliveSpace.lg),
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            OliveAvatar(alert.ownerName)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(OliveSpace.xs)) {
                Text(
                    alert.ownerName,
                    style = MaterialTheme.typography.titleLarge,
                    color = if (!completed) Color.White else colors.onSurface,
                )
                time?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (!completed) Color.White else colors.onSurfaceVariant,
                    )
                }
                if (!completed) AdminAlertPill(stringResource(R.string.emergency_response_active), Icons.Outlined.WarningAmber)
                else OliveChip(
                    stringResource(R.string.emergency_response_resolved),
                    icon = Icons.Outlined.CheckCircle,
                    tint = OliveTileColor.Leaf,
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(OliveSpace.lg),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (!completed) {
                assignment()
                Text(
                    stringResource(
                        if (alert.mediaId.isBlank()) R.string.admin_next_step_location
                        else R.string.admin_next_step,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Button(onClick = onTrack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.MyLocation, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.emergency_response_track))
                }
                if (onOpenPlan != null) OutlinedButton(
                    onClick = onOpenPlan,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("emergency_open_plan_${alert.id}"),
                ) {
                    Icon(Icons.Outlined.HealthAndSafety, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.plan_access_read_plan))
                }
                planCopy()
            } else {
                OutlinedButton(onClick = onTrack, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.MyLocation, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.emergency_response_track))
                }
            }
            if (alert.mediaId.isBlank()) {
                OliveNotice(
                    stringResource(R.string.emergency_response_waiting_pdf),
                    icon = Icons.Outlined.Description,
                    tint = OliveTileColor.Honey,
                )
            } else {
                OutlinedButton(
                    enabled = !openingPdf,
                    onClick = onOpenPdf,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    if (openingPdf) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp,
                            color = colors.primary,
                        )
                    } else {
                        Icon(Icons.Outlined.Description, null, Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(OliveSpace.sm))
                    Text(stringResource(R.string.emergency_response_pdf))
                }
            }
            attachmentError?.let { AccessibleMessage(it, color = colors.error) }
            FilledTonalButton(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = resolveEnabled,
                onClick = onToggleResolved,
            ) {
                if (resolveInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary,
                    )
                } else {
                    Icon(
                        if (!completed) Icons.Outlined.CheckCircle else Icons.Outlined.Replay,
                        null,
                        Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.width(OliveSpace.sm))
                Text(
                    stringResource(
                        when {
                            resolveInProgress -> R.string.handover_saving
                            !completed -> R.string.emergency_response_resolve
                            else -> R.string.emergency_response_reopen
                        },
                    ),
                )
            }
            resolveError?.let { AccessibleMessage(it, color = colors.error) }
        }
        }
    }
}
