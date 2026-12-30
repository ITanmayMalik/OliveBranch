// Plan owners see who opened the plan. Staff and administrators see what the owner can see about them.
package com.olive.app.ui.users.shared.safetyplan

import android.content.Context
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.core.content.edit
import com.olive.app.R
import com.olive.app.data.safety.PLAN_EMERGENCY_READ
import com.olive.app.data.safety.PlanAccessEntry
import com.olive.app.data.safety.groupPlanAccess
import com.olive.app.ui.session.OrganizationPlanView
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.LocalPrivateBottomClearance
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveBlock
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveCard
import com.olive.app.ui.shared.OliveLargeTitle
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.oliveTextFieldColors
import com.olive.app.ui.shared.rememberOliveBack
import com.olive.app.ui.shared.requestFocusSafely
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException

private const val PAGE = 100
private const val MIN_REASON = 10
private const val MAX_REASON = 300

/**
 * Lists each time staff or an administrator opened or changed the user's own plan.
 *
 * @param onBack Returns to the safety plan.
 */
@Composable
internal fun PlanAccessLogPage(session: SessionViewModel, onBack: () -> Unit) {
    var count by remember { mutableIntStateOf(PAGE) }
    var attempt by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<PlanAccessEntry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(count, attempt) {
        failed = false
        try {
            entries = session.safetyPlans.accessLog.load(count)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    rememberOliveBack(onBack = onBack)
    PlanAccessLogContent(entries, failed, count, onOlder = { count += PAGE }, onRetry = { attempt++ }, onBack = onBack)
}

@Composable
internal fun PlanAccessLogContent(
    entries: List<PlanAccessEntry>?,
    failed: Boolean,
    count: Int,
    onOlder: () -> Unit,
    onRetry: () -> Unit,
    onBack: () -> Unit,
) {
    val titleFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        titleFocus.requestFocusSafely()
    }
    val rows = remember(entries) { groupPlanAccess(entries.orEmpty()) }
    LazyColumn(
        Modifier.fillMaxSize().testTag("plan_access_log"),
        contentPadding = PaddingValues(
            start = OliveSpace.lg, end = OliveSpace.lg, bottom = LocalPrivateBottomClearance.current,
        ),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
    ) {
        item {
            SafetyBackButton(onClick = onBack, tag = "plan_access_back")
            OliveLargeTitle(
                stringResource(R.string.plan_access_title),
                modifier = Modifier.focusRequester(titleFocus).focusable(),
                subtitle = stringResource(R.string.plan_access_intro),
            )
            Text(stringResource(R.string.plan_access_who), style = MaterialTheme.typography.bodyMedium, color = Muted)
        }
        if (failed) item {
            OliveNotice(
                text = stringResource(R.string.plan_access_load_error),
                icon = Icons.Outlined.ErrorOutline,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                actions = { OliveButton(onClick = onRetry) { Text(stringResource(R.string.plan_access_retry)) } },
            )
        }
        if (entries == null && !failed) item { LoadingSkeleton(SkeletonLayout.SharedPlans) }
        if (entries?.isEmpty() == true && !failed) item {
            OliveNotice(stringResource(R.string.plan_access_empty), icon = Icons.Outlined.Visibility, tint = OliveTileColor.Sky)
        }
        items(rows, key = { it.id }) { entry ->
            OliveCard(modifier = Modifier.fillMaxWidth().testTag("plan_access_${entry.id}")) {
                Column(
                    Modifier.fillMaxWidth().padding(OliveSpace.lg).semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                ) {
                    val role = stringResource(if (entry.admin) R.string.plan_access_admin else R.string.plan_access_staff)
                    Text(entry.name.ifBlank { role }, style = MaterialTheme.typography.titleMedium)
                    if (entry.name.isNotBlank()) Text(role, style = MaterialTheme.typography.bodySmall, color = Muted)
                    Text(planAccessAction(entry), style = MaterialTheme.typography.bodyLarge)
                    if (entry.reason.isNotBlank()) {
                        Text(stringResource(R.string.plan_access_reason, entry.reason), style = MaterialTheme.typography.bodyMedium)
                    }
                    if (entry.at > 0L) Text(planAccessTime(entry.at), style = MaterialTheme.typography.bodySmall, color = Muted)
                }
            }
        }
        if (entries != null && entries.size >= count) item {
            OliveOutlinedButton(onClick = onOlder, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.plan_access_older))
            }
        }
    }
}

@Composable
private fun planAccessAction(entry: PlanAccessEntry): String {
    val sections = entry.sections.map { key ->
        if (key == "all") stringResource(R.string.plan_access_whole)
        else stringResource(
            R.string.plan_access_section,
            stringResource(safetySectionLabel(key.substringAfter('_'))),
            stringResource(if (key.startsWith("backup_")) R.string.safety_backup else R.string.safety_primary),
        )
    }.joinToString()
    return when {
        entry.action == "EDIT" && entry.count > 1 -> stringResource(R.string.plan_access_edit_times, sections, entry.count)
        entry.action == "EDIT" -> stringResource(R.string.plan_access_edit, sections)
        entry.action == PLAN_EMERGENCY_READ -> stringResource(R.string.plan_access_emergency, sections)
        entry.action == "DOCUMENT" -> stringResource(R.string.plan_access_document, sections)
        else -> stringResource(R.string.plan_access_read, sections)
    }
}

private fun planAccessTime(at: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at))

/** Tells the owner, inside the private area only, that an administrator read the plan during an emergency. */
@Composable
internal fun EmergencyReadNotice(session: SessionViewModel) {
    val uid = session.coverAccountId ?: return
    val seen = LocalContext.current.getSharedPreferences("olive_plan_access", Context.MODE_PRIVATE)
    var latest by remember(uid) { mutableStateOf<PlanAccessEntry?>(null) }
    var dismissedAt by remember(uid) { mutableStateOf(seen.getLong(uid, 0L)) }
    DisposableEffect(uid) {
        val stop = session.safetyPlans.accessLog.observeEmergencyRead { latest = it }
        onDispose { stop?.invoke() }
    }
    val entry = latest?.takeIf { it.at > dismissedAt } ?: return
    EmergencyReadNoticeContent(entry) {
        seen.edit { putLong(uid, entry.at) }
        dismissedAt = entry.at
    }
}

@Composable
internal fun EmergencyReadNoticeContent(entry: PlanAccessEntry, onDismiss: () -> Unit) {
    OliveNotice(
        text = stringResource(
            R.string.plan_access_notice,
            entry.name.ifBlank { stringResource(R.string.plan_access_admin) }, planAccessTime(entry.at), entry.reason,
        ),
        icon = Icons.Outlined.Visibility,
        tint = OliveTileColor.Sky,
        modifier = Modifier.testTag("plan_emergency_read_notice").semantics { liveRegion = LiveRegionMode.Polite },
        actions = { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.plan_access_dismiss)) } },
    )
}

/**
 * Tells staff and administrators that the owner can see each opening, and asks for a reason when it is needed.
 *
 * @param planShown Whether a section is on screen.
 * @param onReason Opens the plan with the typed reason.
 */
@Composable
internal fun OrganizationPlanNotice(view: OrganizationPlanView, planShown: Boolean, onReason: (String) -> Unit) {
    if (view.reasonNeeded) {
        var reason by remember { mutableStateOf("") }
        OliveBlock(OliveTint.Sky, title = stringResource(R.string.plan_access_reason_title)) {
            Text(stringResource(R.string.plan_access_reason_text), style = MaterialTheme.typography.bodyLarge)
            OutlinedTextField(
                value = reason,
                onValueChange = { reason = it.take(MAX_REASON) },
                modifier = Modifier.fillMaxWidth().testTag("plan_access_reason"),
                label = { Text(stringResource(R.string.plan_access_reason_label)) },
                minLines = 3,
                shape = MaterialTheme.shapes.large,
                colors = oliveTextFieldColors(),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
            )
            OliveButton(
                onClick = { onReason(reason.trim()) },
                enabled = reason.trim().length >= MIN_REASON,
                modifier = Modifier.fillMaxWidth().testTag("plan_access_reason_submit"),
            ) { Text(stringResource(R.string.plan_access_reason_submit)) }
        }
    } else if (planShown) Text(
        if (view.emergencyUntil > 0L) stringResource(
            R.string.plan_access_viewer_emergency,
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(view.emergencyUntil)),
        ) else stringResource(R.string.plan_access_viewer),
        style = MaterialTheme.typography.bodySmall,
        color = Muted,
        modifier = Modifier.testTag("plan_access_viewer_note"),
    )
}
