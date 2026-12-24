// All safe app roles, shows safety plan content to permitted roles.
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.SafetyPlanIntake
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.SharedSafetyPlan
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.safetyChecklistAttachmentTag
import com.olive.app.data.safety.writeSafetyChecklist
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LightSage
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveOutlinedButton as OutlinedButton
import com.olive.app.ui.shared.OliveOutlinedCard as OutlinedCard
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.walkthroughTarget
import com.olive.app.ui.users.shared.navigation.*
import com.olive.app.ui.users.shared.navigation.FormColumn
import com.olive.app.ui.users.shared.navigation.Heading
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.shared.onboarding.SafetyPlanQuestionnaireDialog
import com.olive.app.ui.users.user.documents.SafetyDocumentUploadFlow
import com.olive.app.ui.users.user.documents.SafetyDocumentViewer
import java.io.File
import kotlinx.coroutines.launch

private data class SafetyAttachmentTarget(
    val fieldKey: String,
    val itemId: String,
    val uploadTag: String,
)

private data class ChecklistCompletion(val prepared: Int, val total: Int) {
    val complete get() = total > 0 && prepared == total
}

/** Segmented Primary / Backup plan switcher matching Olive Design Kit rhythm. */
@Composable
private fun SafetyPlanSegmentedTabs(
    backup: Boolean,
    primaryComplete: Boolean,
    backupComplete: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val dark = LocalOliveDark.current
    val trackColor = if (dark) OliveDepth.segmentTrackDark else OliveDepth.segmentTrackLight
    val thumbColor = if (dark) OliveDepth.segmentActiveDark else OliveLight.Paper
    val borderColor = if (dark) OliveDepth.mint else OliveDepth.petrol.copy(alpha = .24f)
    val thumbShape = OlivePill
    val position by animateFloatAsState(
        targetValue = if (backup) 1f else 0f,
        animationSpec = if (motion) spring(dampingRatio = .82f, stiffness = Spring.StiffnessMediumLow) else snap(),
        label = "Safety plan segment",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(OlivePill)
            .then(if (dark) Modifier.border(1.dp, OliveHairline, OlivePill) else Modifier)
            .background(trackColor)
            .padding(4.dp)
            .selectableGroup()
            .height(IntrinsicSize.Min)
            .drawBehind {
                val width = size.width / 2f
                val x = if (layoutDirection == LayoutDirection.Ltr) position * width else size.width - (position + 1f) * width
                val outline = thumbShape.createOutline(Size(width, size.height), layoutDirection, this)
                translate(left = x) {
                    drawOutline(outline, thumbColor)
                    drawOutline(
                        outline,
                        borderColor,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = (if (dark) 1.5f else 1f).dp.toPx()),
                    )
                }
            },
    ) {
        listOf(
            Triple(false, R.string.safety_primary, primaryComplete to "safety_primary"),
            Triple(true, R.string.safety_backup, backupComplete to "safety_backup"),
        ).forEach { (isBackup, labelRes, meta) ->
            val (complete, tag) = meta
            val selected = backup == isBackup
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(thumbShape)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(isBackup) })
                    .heightIn(min = 48.dp)
                    .padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs)
                    .walkthroughTarget(tag)
                    .testTag(tag),
                contentAlignment = Alignment.Center,
            ) {
                SafetyPlanTabLabel(
                    label = stringResource(labelRes),
                    complete = complete,
                    selected = selected,
                )
            }
        }
    }
}

/**
 * Composes the safety plan tab label UI element.
 *
 * @param label Accessible label or display caption.
 * @param complete Whether the plan checklist is fully complete.
 * @param selected Whether this segment is currently active.
 */
@Composable
private fun SafetyPlanTabLabel(label: String, complete: Boolean, selected: Boolean) {
    val completeLabel = stringResource(R.string.safety_conflict_complete)
    val scheme = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = if (complete) Modifier.semantics { stateDescription = completeLabel } else Modifier,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (complete) {
            Icon(
                Icons.Outlined.Check,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = scheme.primary,
            )
        }
    }
}

/** Shows where the latest edit is: being saved, syncing, waiting for a connection, or done. */
@Composable
private fun SafetySyncStatus(saving: Boolean, syncing: Boolean, waiting: Boolean, hasConflicts: Boolean) {
    val (label, icon, tint) = when {
        saving -> Triple(R.string.safety_saving, Icons.Outlined.Sync, OliveTileColor.Sky)
        syncing -> Triple(R.string.safety_syncing, Icons.Outlined.Sync, OliveTileColor.Sky)
        waiting -> Triple(R.string.safety_saved_waiting, Icons.Outlined.CloudQueue, OliveTileColor.Honey)
        else -> Triple(R.string.safety_saved, Icons.Outlined.CloudDone, OliveTileColor.Leaf)
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        val wash = oliveTintWash(tint, ElevatedPaper, .14f)
        val content = oliveReadableTint(tint, wash)
        Row(
            modifier = Modifier.clip(OlivePill).background(wash)
                .padding(horizontal = 10.dp, vertical = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = content)
            Text(
                stringResource(label),
                style = MaterialTheme.typography.labelMedium,
                color = content,
                modifier = Modifier.testTag("safety_save_status"),
            )
        }
        if (hasConflicts) {
            OliveChip(
                text = stringResource(R.string.safety_conflicts_title),
                icon = Icons.Outlined.WarningAmber,
                tint = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/**
 * Shared safe app safety plan screen shows this safety plan screen so the user can view its details and use its actions.
 *
 * @param session Shared session view model owning application state and actions.
 * @param ownerUid Firebase UID of the account whose safety plan is shown.
 * @param onCompleteConsultation Called when the user completes the plan consultation step.
 * @param onBack Callback invoked when the user navigates back.
 */
@Composable
internal fun SafetyPlanScreen(
    session: SessionViewModel, ownerUid: String = session.coverAccountId.orEmpty(),
    ownerName: String = session.coverUsername,
    displayOwnerName: String = ownerName,
    onCompleteConsultation: (() -> Unit)? = null,
    onBack: () -> Unit = session.navigation::back,
) {
    val controller = session.safetyPlans
    val documentController = session.documents
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var pendingDocumentAttachment by remember { mutableStateOf<SafetyAttachmentTarget?>(null) }
    var openedDocument by remember { mutableStateOf<Pair<SafetyDocument, File>?>(null) }
    /**
     * Hides the keyboard before leaving or switching safety plan sections.
     */
    fun leaveEditor() {
        focus.clearFocus(force = true)
        keyboard?.hide()
        controller.flushEdits()
    }

    val lease = remember(ownerUid) { Any() }
    val hasAffectedPeople = ownerUid == session.coverAccountId && !session.profile?.affectedNames.isNullOrBlank()
    val intake = if (ownerUid == session.coverAccountId) session.profile?.safetyIntake ?: SafetyPlanIntake() else SafetyPlanIntake()
    val defaults = remember(context, hasAffectedPeople, intake) { safetyDefaults(context, hasAffectedPeople, intake) }
    var questionnaireOpen by rememberSaveable(ownerUid) { mutableStateOf(false) }
    // Stop this screen's plan listener when it leaves composition.
    DisposableEffect(lease) { onDispose { controller.close(lease) } }
    // Open once. Its Firestore listener and durable reconciliation worker deliver later changes.
    LaunchedEffect(lease) {
        controller.open(ownerUid, ownerName, defaults, lease)
    }
    val organizationEditor = session.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN)
    val viewerUid = session.coverAccountId.orEmpty()
    LaunchedEffect(ownerUid, viewerUid, session.coverUsername, session.localMode, organizationEditor) {
        if (viewerUid.isNotBlank()) {
            documentController.load(viewerUid, session.coverUsername, session.localMode)
        }
    }
    var backup by rememberSaveable(ownerUid) { mutableStateOf(false) }
    val plan = controller.plan?.takeIf { !controller.loadingPlan && it.ownerUid == ownerUid }
    val safeContact = session.accountRole == AccountRole.SAFE_CONTACT
    val attachedDocumentIds = remember(plan?.fields) {
        plan?.fields.orEmpty().values.filter { it.mutationId == null }.flatMapTo(linkedSetOf()) { field ->
            readSafetyChecklist(field.value).flatMap { item -> item.attachmentIds - item.excludedAttachmentIds.toSet() }
        }
    }
    val attachmentAccessSnapshot = documentController.state.files.map { document ->
        document.id to document.allowedUsers.sorted()
    }
    var recipients by remember(ownerUid, viewerUid) { mutableStateOf(emptyMap<String, String>()) }
    var recipientDevicesVersion by remember(ownerUid, viewerUid) { mutableIntStateOf(0) }
    LaunchedEffect(ownerUid, viewerUid, plan?.staffUid, plan?.adminUid, plan?.safeContactUids) {
        recipients = runCatching { controller.mediaRecipients() }.getOrDefault(emptyMap())
    }
    DisposableEffect(recipients) {
        val listeners = if (recipients.isEmpty()) emptyList()
            else controller.observeRecipientDevices(recipients.values) { recipientDevicesVersion++ }
        onDispose { listeners.forEach { it.remove() } }
    }
    LaunchedEffect(ownerUid, viewerUid, plan?.fields, documentController.state.files) {
        if (session.accountRole == AccountRole.USER && ownerUid == viewerUid) {
            controller.attachPublishedDocuments(documentController.state.files.filter { it.ownerUid == ownerUid })
        }
    }
    // Wrap attached file keys for the current readers and any newly registered devices.
    LaunchedEffect(ownerUid, viewerUid, attachedDocumentIds, attachmentAccessSnapshot, recipients, recipientDevicesVersion) {
        if (session.accountRole == AccountRole.USER && ownerUid == viewerUid) {
            if (attachedDocumentIds.isEmpty()) return@LaunchedEffect
            val pending = documentController.state.files.filter { document ->
                document.id in attachedDocumentIds
            }
            if (pending.isNotEmpty() && recipients.isNotEmpty()) {
                documentController.grantPlanAccess(pending, ownerUid, recipients)
            }
        }
    }
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val wt = LocalWalkthroughDirective.current
    var wtPopup by remember { mutableStateOf(false) }
    LaunchedEffect(wt?.stepId, wt?.action) {
        when (wt?.action) {
            "plan_primary" -> backup = false
            "plan_backup" -> backup = true
            "plan_scroll_consult" -> try {
                state.animateScrollToItem(1 + SAFETY_CHECKLIST_SECTIONS.size)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Ignore scroll cancellation or layout changes during rapid walkthrough navigation.
            }
            "plan_scroll_share" -> try {
                state.animateScrollToItem(2 + SAFETY_CHECKLIST_SECTIONS.size)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                // Ignore scroll cancellation or layout changes during rapid walkthrough navigation.
            }
            "plan_open_questionnaire" -> { questionnaireOpen = true; wtPopup = true }
        }
        if (wt?.action != "plan_open_questionnaire" && wtPopup) { questionnaireOpen = false; wtPopup = false }
    }
    val expandedDescription = stringResource(R.string.support_expanded)
    val collapsedDescription = stringResource(R.string.support_collapsed)
    val prefix = if (backup) "backup" else "primary"
    val sectionsByPlan = remember(plan?.fields) {
        listOf("primary", "backup").associateWith { planPrefix ->
            SAFETY_CHECKLIST_SECTIONS.filterNot { it == "contacts" }.associateWith { section ->
                val items = plan?.fields?.get("${planPrefix}_$section")
                    ?.let { readSafetyChecklist(it.value) }.orEmpty()
                ChecklistCompletion(items.count { it.checked }, items.size)
            }
        }
    }
    val completionByPlan = sectionsByPlan.mapValues { (_, sections) ->
        ChecklistCompletion(sections.values.sumOf { it.prepared }, sections.values.sumOf { it.total })
    }
    val selectedCompletion = completionByPlan.getValue(prefix)
    val completeLabel = stringResource(R.string.safety_conflict_complete)
    if (session.accountRole == AccountRole.USER && plan != null) {
        val conflict = plan.fields.entries.firstOrNull {
            it.value.conflictRevision != null || it.key in plan.pendingConflicts
        }
        if (conflict != null) {
            val (key, field) = conflict
            val incoming = field.conflictValue ?: plan.pendingConflicts[key]?.value.orEmpty()
            SafetyConflictDialog(key, field.value, incoming, controller.saving == 0) { keepMine ->
                controller.resolve(key, keepMine)
            }
        }
    }
    var olderOpen by rememberSaveable(ownerUid, backup) { mutableStateOf(false) }
    val older = plan?.fields.orEmpty().filter { (key, field) ->
        key.startsWith("${prefix}_") && key.substringAfter('_') !in SAFETY_CHECKLIST_SECTIONS &&
                (readSafetyChecklist(field.value).isNotEmpty() || field.conflictRevision != null)
    }
    // Return to the top when switching between primary and backup plans.
    LaunchedEffect(backup) { state.scrollToItem(0) }
    openedDocument?.let { (document, file) ->
        LaunchedEffect(plan, documentController.state.files) {
            if (plan == null || documentController.state.files.none { it.id == document.id }) {
                file.delete()
                openedDocument = null
            }
        }
        DisposableEffect(file) { onDispose { file.delete() } }
        SafetyDocumentViewer(document, file) {
            file.delete()
            openedDocument = null
        }
        return
    }
    val headerScrolled by remember {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val headerMaxHeight = maxHeight * .42f
        Column(Modifier.fillMaxSize()) {
            OliveTopBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            stringResource(R.string.support_safety_plan),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                        )
                        if (organizationEditor || safeContact) {
                            Text(
                                displayOwnerName,
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                            )
                        }
                    }
                },
                scrolled = headerScrolled,
                leading = {
                    SafetyBackButton(onClick = { leaveEditor(); onBack() }, tag = "safety_back")
                },
                actions = if (!organizationEditor && !safeContact) {
                    {
                        IconButton(
                            onClick = {
                                leaveEditor()
                                scope.launch {
                                    val index = 1 + SAFETY_CHECKLIST_SECTIONS.size +
                                        (if (older.isNotEmpty()) 1 else 0) + (if (olderOpen) older.size else 0)
                                    state.animateScrollToItem(index)
                                }
                            },
                            enabled = plan != null,
                            modifier = Modifier.testTag("safety_jump_consultation"),
                        ) { Icon(Icons.Outlined.SupportAgent, stringResource(R.string.safety_consult)) }
                    }
                } else null,
            )
            Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = OliveSpace.lg)) {
                // Allow the controls to scroll vertically in compact windows while the list remains dominant.
                Column(
                    Modifier.fillMaxWidth().heightIn(max = headerMaxHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(top = OliveSpace.xs, bottom = OliveSpace.sm),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    SafetyPlanSegmentedTabs(
                        backup = backup,
                        primaryComplete = completionByPlan.getValue("primary").complete,
                        backupComplete = completionByPlan.getValue("backup").complete,
                        onSelect = { next ->
                            leaveEditor()
                            backup = next
                        },
                        modifier = Modifier.walkthroughTarget("safety_plan_tabs").testTag("safety_plan_tabs"),
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .walkthroughTarget("safety_section_jumps"),
                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SAFETY_CHECKLIST_SECTIONS.forEachIndexed { index, section ->
                            val complete = sectionsByPlan.getValue(prefix)[section]?.complete == true
                            val label = when (section) {
                                "documents" -> R.string.safety_documents_jump
                                "grab" -> R.string.safety_grab_jump
                                else -> safetySectionLabel(section)
                            }
                            val darkChip = LocalOliveDark.current
                            Surface(
                                onClick = { leaveEditor(); scope.launch { state.scrollToItem(index + 1) } },
                                enabled = plan != null,
                                shape = OlivePill,
                                color = when {
                                    complete && darkChip -> OliveDepth.segmentActiveDark
                                    complete -> SageGreen
                                    darkChip -> OliveDepth.slate
                                    else -> OliveDepth.pearl
                                },
                                contentColor = if (complete && darkChip) OliveDepth.mint else MaterialTheme.colorScheme.onSurface,
                                border = if (complete) BorderStroke(1.dp, if (darkChip) OliveDepth.mint else OliveDepth.petrol) else null,
                                modifier = Modifier.heightIn(min = 48.dp)
                                    .testTag("safety_jump_$section")
                                    .semantics { if (complete) stateDescription = completeLabel },
                            ) {
                                Row(
                                    Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (complete) {
                                        Icon(
                                            Icons.Outlined.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Text(
                                        stringResource(label),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                if (controller.loadingPlan) LoadingSkeleton(SkeletonLayout.Checklist)
                // At large text the card scrolls with the list so the checklist keeps enough height.
                val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
                val progressCard: @Composable () -> Unit = {
                    if (plan != null) {
                        val ratio = if (selectedCompletion.total > 0) {
                            selectedCompletion.prepared.toFloat() / selectedCompletion.total.toFloat()
                        } else 0f
                        val progressLabel = stringResource(
                            R.string.a11y_safety_progress,
                            selectedCompletion.prepared,
                            selectedCompletion.total,
                        )
                        Box(
                            Modifier.fillMaxWidth()
                                .testTag("safety_checklist_progress")
                                .semantics {
                                    contentDescription = progressLabel
                                    stateDescription = "${(ratio * 100).toInt()}%"
                                    progressBarRangeInfo = ProgressBarRangeInfo(ratio, 0f..1f)
                                },
                        ) {
                            OliveHero(accent = OliveTileColor.Leaf) {
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(R.string.safety_checklist_progress),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.semantics { heading() },
                                    )
                                    Text(
                                        stringResource(R.string.safety_prepared_count, selectedCompletion.prepared, selectedCompletion.total),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { ratio.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(OlivePill),
                                    color = androidx.compose.ui.graphics.Color.White,
                                    trackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = .24f), drawStopIndicator = {},
                                )
                                // A storage failure replaces the status with an error and a retry below.
                                if (controller.error != R.string.safety_storage_error) {
                                    val syncLabel = stringResource(
                                        when {
                                            controller.saving > 0 -> R.string.safety_saving
                                            controller.syncing -> R.string.safety_syncing
                                            plan.hasConflicts -> R.string.safety_conflicts_title
                                            plan.pending -> R.string.safety_saved_waiting
                                            else -> R.string.safety_saved
                                        },
                                    )
                                    Row(
                                        Modifier.clip(OlivePill)
                                            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = .16f))
                                            .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            when {
                                                plan.hasConflicts -> Icons.Outlined.WarningAmber
                                                plan.pending || controller.saving > 0 -> Icons.Outlined.CloudQueue
                                                else -> Icons.Outlined.CloudDone
                                            },
                                            null,
                                            Modifier.size(16.dp),
                                            tint = androidx.compose.ui.graphics.Color.White,
                                        )
                                        Text(
                                            syncLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = androidx.compose.ui.graphics.Color.White,
                                            modifier = Modifier.testTag("safety_save_status"),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (plan != null && !largeText) {
                    progressCard()
                    Spacer(Modifier.height(OliveSpace.md))
                }
                Box(Modifier.weight(1f).fillMaxWidth().testTag("safety_checklist_note")) {
                LazyColumn(
                    Modifier.fillMaxSize().oliveScrollbar(state).testTag("safety_plan_page"),
                    state = state,
                    // Extra bottom room keeps the last controls clear of Quick Exit.
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Always present so walkthrough and section jump indices stay stable.
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (largeText) progressCard()
                            controller.error?.let { error ->
                                AccessibleMessage(
                                    stringResource(error),
                                    modifier = Modifier.testTag("safety_error")
                                )
                                if (error == R.string.safety_storage_error) Button(onClick = controller::retrySave) {
                                    Text(
                                        stringResource(R.string.safety_retry_save)
                                    )
                                }
                            }
                        }
                    }
                    if (plan != null) {
                        SAFETY_CHECKLIST_SECTIONS.forEach { section ->
                            item(key = "${prefix}_$section") {
                                OliveSection { SafetyChecklistSection(
                                    plan, "${prefix}_$section",
                                    onEdit = { key, value ->
                                        if (!safeContact && controller.plan?.ownerUid == ownerUid) controller.edit(
                                            key,
                                            value
                                        )
                                    },
                                    onSyncNow = controller::flushEdits,
                                    contacts = if (!organizationEditor && !safeContact && section == "contacts") session.profile?.contacts.orEmpty() else emptyList(),
                                    contactsEditable = !organizationEditor && !safeContact && section == "contacts",
                                    onContactsChange = if (!organizationEditor && !safeContact && section == "contacts") session::saveContacts else null,
                                    editable = !safeContact,
                                    attachmentsEditable = !organizationEditor && !safeContact,
                                    documents = documentController.state.files.filter { it.ownerUid == ownerUid },
                                    onOpenDocument = { document ->
                                        documentController.download(document) { resolved, file ->
                                            openedDocument = resolved to file
                                        }
                                    },
                                    onUploadDocument = if (!organizationEditor && !safeContact && section == "documents") {
                                        { itemId ->
                                            val fieldKey = "${prefix}_documents"
                                            pendingDocumentAttachment = SafetyAttachmentTarget(
                                                fieldKey = fieldKey,
                                                itemId = itemId,
                                                uploadTag = safetyChecklistAttachmentTag(
                                                    fieldKey,
                                                    itemId
                                                ),
                                            )
                                        }
                                    } else null,
                                ) }
                            }
                        }
                        if (older.isNotEmpty()) item {
                            TextButton(
                                onClick = { olderOpen = !olderOpen },
                                modifier = Modifier.testTag("safety_previous_notes")
                                    .semantics {
                                        stateDescription =
                                            if (olderOpen) expandedDescription else collapsedDescription
                                    }) {
                                Text(stringResource(R.string.safety_previous_notes))
                            }
                        }
                        if (olderOpen) older.keys.forEach { key ->
                            item(key = key) {
                                OliveSection { SafetyChecklistSection(
                                    plan, key,
                                    onEdit = { key, value ->
                                        if (controller.plan?.ownerUid == ownerUid) controller.edit(
                                            key,
                                            value
                                        )
                                    },
                                    onSyncNow = controller::flushEdits,
                                    editable = !safeContact
                                ) }
                            }
                        }
                        // Personal users can edit consultation and sharing. Safe contacts only read.
                        if (!organizationEditor && !safeContact) {
                            item {
                                OliveSection(Modifier.walkthroughTarget("safety_consultation_section")) {
                                    Box(Modifier.padding(16.dp)) { SafetyConsultationControls(session, plan) }
                                }
                            }
                            item {
                                OliveSection(Modifier.walkthroughTarget("safety_share_section")) {
                                    Box(Modifier.padding(16.dp)) { SafetyContactSharingControls(session, plan) }
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val questionnaire = !organizationEditor && !safeContact && ownerUid == viewerUid
                            if (!organizationEditor) OliveSection {
                                OliveRow(
                                    title = stringResource(R.string.support_documents),
                                    icon = Icons.Outlined.Folder,
                                    iconTint = OliveTileColor.Honey,
                                    divider = questionnaire,
                                    modifier = Modifier.testTag("safety_documents"),
                                    onClick = { session.navigation.openSafePage(SafePage.Documents) },
                                )
                                if (questionnaire) OliveRow(
                                    title = stringResource(R.string.safety_intake_update_plan),
                                    icon = Icons.Outlined.Tune,
                                    iconTint = OliveTileColor.Plum,
                                    enabled = plan != null && !session.busy,
                                    divider = false,
                                    modifier = Modifier.testTag("safety_tailor_questionnaire"),
                                    onClick = { questionnaireOpen = true },
                                )
                            }
                            if (session.accountRole == AccountRole.STAFF && onCompleteConsultation != null) {
                                Button(
                                    onClick = onCompleteConsultation,
                                    enabled = controller.saving == 0 && session.staffSupport.saving == 0,
                                    modifier = Modifier.fillMaxWidth().testTag("complete_safety_consultation"),
                                ) { Text(stringResource(R.string.safety_mark_consultation_complete)) }
                            }
                            Text(
                                stringResource(R.string.safety_source),
                                style = MaterialTheme.typography.bodySmall,
                                color = Muted,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }
            }
        }
    }
    SafetyDocumentUploadFlow(
        session = session,
        visible = pendingDocumentAttachment != null,
        onDismiss = { pendingDocumentAttachment = null },
        tags = setOfNotNull("Safety Plan", pendingDocumentAttachment?.uploadTag),
        onSelectExisting = { document ->
            val target = pendingDocumentAttachment ?: return@SafetyDocumentUploadFlow
            val field = controller.plan?.fields?.get(target.fieldKey) ?: return@SafetyDocumentUploadFlow
            val changed = readSafetyChecklist(field.value).map { item ->
                if (item.id == target.itemId) item.copy(
                    attachmentIds = (item.attachmentIds + document.id).distinct().takeLast(80),
                    excludedAttachmentIds = item.excludedAttachmentIds - document.id,
                ) else item
            }
            controller.edit(target.fieldKey, writeSafetyChecklist(changed))
        },
    )
    if (questionnaireOpen) {
        SafetyPlanQuestionnaireDialog(
            initialIntake = intake,
            enabled = !session.busy && controller.saving == 0,
            inWindow = wtPopup,
            onDismiss = { questionnaireOpen = false; wtPopup = false },
            onSave = { updated ->
                session.saveSafetyIntake(updated)
                applySafetyIntakeToPlan(context, controller, updated, hasAffectedPeople, documentController.state.files)
                questionnaireOpen = false; wtPopup = false
            },
        )
    }
}
/**
 * Composes the safety conflict property label UI element.
 *
 * @return The localized label for the conflicting safety plan property.
 */
