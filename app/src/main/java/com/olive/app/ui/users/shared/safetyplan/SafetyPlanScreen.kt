// All safe app roles, shows safety plan content to permitted roles.
package com.olive.app.ui.users.shared.safetyplan

import com.olive.app.ui.users.staff.safetyErrorText
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import com.olive.app.R
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.SafetyPlanIntake
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.data.safety.readSafetyChecklist
import com.olive.app.data.safety.safetyChecklistAttachmentTag
import com.olive.app.data.safety.safetyPlanSectionPrompts
import com.olive.app.data.safety.writeSafetyChecklist
import com.olive.app.ui.shared.*
import com.olive.app.ui.shared.AccessibleMessage
import com.olive.app.ui.shared.LoadingSkeleton
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.SkeletonLayout
import com.olive.app.ui.shared.walkthroughTarget
import androidx.compose.ui.unit.dp
import com.olive.app.ui.users.shared.navigation.*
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
    // Prompts the plan already uses, offered again as one-tap answers.
    val suggestionsBySection = remember(context, hasAffectedPeople, intake) {
        SAFETY_CHECKLIST_SECTIONS.associateWith { section ->
            (safetyPlanSectionPrompts(context, section, intake, hasAffectedPeople) +
                safetyPlanSectionPrompts(context, section)).distinct()
        }
    }
    var questionnaireOpen by rememberSaveable(ownerUid) { mutableStateOf(false) }
    var accessLogOpen by rememberSaveable(ownerUid) { mutableStateOf(false) }
    // Stop this screen's plan listener when it leaves composition.
    DisposableEffect(lease) { onDispose { controller.close(lease) } }
    // Open once. Its Firestore listener and durable reconciliation worker deliver later changes.
    val organizationEditor = session.accountRole in setOf(AccountRole.STAFF, AccountRole.ADMIN)
    // Staff and administrators open one section at a time, so the owner's list names what was opened.
    val oneSection = organizationEditor && !session.localMode
    var openKey by rememberSaveable(ownerUid) { mutableStateOf("primary_" + SAFETY_CHECKLIST_SECTIONS.first()) }
    val organization = controller.uiState.collectAsState().value.organization
    LaunchedEffect(lease, if (oneSection) openKey else "") {
        if (oneSection) controller.showSection(ownerUid, openKey, lease)
        else controller.open(ownerUid, ownerName, defaults, lease)
    }
    val viewerUid = session.coverAccountId.orEmpty()
    LaunchedEffect(ownerUid, viewerUid, session.coverUsername, session.localMode, organizationEditor) {
        if (viewerUid.isNotBlank()) {
            documentController.load(viewerUid, session.coverUsername, session.localMode)
        }
    }
    var backup by rememberSaveable(ownerUid) { mutableStateOf(false) }
    val plan = controller.plan?.takeIf {
        !controller.loadingPlan && it.ownerUid == ownerUid && (!oneSection || organization.section == openKey)
    }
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
    val selectedCompletion = if (oneSection) sectionsByPlan.getValue(prefix)[openKey.substringAfter('_')] ?: ChecklistCompletion(0, 0)
        else completionByPlan.getValue(prefix)
    val completeLabel = stringResource(R.string.safety_conflict_complete)
    if (session.accountRole == AccountRole.USER && plan != null) {
        val conflict = plan.fields.entries.firstOrNull {
            !it.value.locked && (it.value.conflictRevision != null || plan.pendingConflicts[it.key]?.locked == false)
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
        !oneSection && key.startsWith("${prefix}_") && key.substringAfter('_') !in SAFETY_CHECKLIST_SECTIONS &&
                (field.locked || readSafetyChecklist(field.value).isNotEmpty() || field.conflictRevision != null)
    }
    // Return to the top when switching between primary and backup plans.
    LaunchedEffect(backup) { state.scrollToItem(0) }
    // The last sections cannot reach the top of the list, so a tapped tab stays selected until the user scrolls.
    var tappedSection by remember(backup) { mutableStateOf<Int?>(null) }
    LaunchedEffect(state, backup) {
        state.interactionSource.interactions.collect { if (it is DragInteraction.Start) tappedSection = null }
    }
    val visibleSection by remember {
        derivedStateOf { (state.firstVisibleItemIndex - 1).coerceIn(SAFETY_CHECKLIST_SECTIONS.indices) }
    }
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
    if (accessLogOpen) {
        PlanAccessLogPage(session) { accessLogOpen = false }
        return
    }
    // The questionnaire is a page of its own in this window, so the standard Quick Exit stays on it.
    if (questionnaireOpen) {
        val touring = wtPopup || wt != null
        SafetyPlanQuestionnaireDialog(
            initialIntake = if (touring) SafetyPlanIntake() else intake,
            enabled = !session.busy && controller.saving == 0,
            inWindow = touring,
            onDismiss = { questionnaireOpen = false; wtPopup = false },
            onSave = { updated ->
                session.saveSafetyIntake(updated)
                applySafetyIntakeToPlan(context, controller, updated, hasAffectedPeople, documentController.state.files)
                questionnaireOpen = false; wtPopup = false
            },
        )
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val headerMaxHeight = maxHeight * .42f
        Column(Modifier.fillMaxSize()) {
            OliveTopBar(
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            stringResource(R.string.support_safety_plan),
                            style = MaterialTheme.typography.headlineLarge,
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
                // The header keeps the page colour while the list scrolls.
                scrolled = false,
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
            Column(Modifier.weight(1f).fillMaxWidth()) {
                // Allow the controls to scroll vertically in compact windows while the list remains dominant.
                Column(
                    Modifier.fillMaxWidth().heightIn(max = headerMaxHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = OliveSpace.lg),
                ) {
                    plan?.let { KeyChangeWarning(it, viewerUid) }
                    SafetyPlanSegmentedTabs(
                        backup = backup,
                        primaryComplete = !oneSection && completionByPlan.getValue("primary").complete,
                        backupComplete = !oneSection && completionByPlan.getValue("backup").complete,
                        onSelect = { next ->
                            leaveEditor()
                            backup = next
                            val section = openKey.substringAfter('_').takeIf { it in SAFETY_CHECKLIST_SECTIONS }
                            openKey = (if (next) "backup_" else "primary_") + (section ?: SAFETY_CHECKLIST_SECTIONS.first())
                        },
                        modifier = Modifier.walkthroughTarget("safety_plan_tabs").testTag("safety_plan_tabs"),
                    )
                    SafetySectionTabs(
                        selected = if (oneSection) SAFETY_CHECKLIST_SECTIONS.indexOf(openKey.substringAfter('_'))
                            else tappedSection ?: visibleSection,
                        enabled = plan != null || (oneSection && !organization.reasonNeeded),
                        complete = { sectionsByPlan.getValue(prefix)[it]?.complete == true },
                        onSelect = { index ->
                            leaveEditor()
                            tappedSection = index
                            openKey = "${prefix}_${SAFETY_CHECKLIST_SECTIONS[index]}"
                            scope.launch { state.scrollToItem(if (oneSection) 0 else index + 1) }
                        },
                        modifier = Modifier.walkthroughTarget("safety_section_jumps"),
                    )
                }
                val opening = oneSection && plan == null && controller.error == null && !organization.reasonNeeded
                if (controller.loadingPlan || opening) Box(Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.sm)) {
                    LoadingSkeleton(SkeletonLayout.Checklist)
                }
                // At large text the card scrolls with the list so the checklist keeps enough height.
                val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
                val progressCard: @Composable () -> Unit = {
                    if (plan != null && (!oneSection || selectedCompletion.total > 0)) {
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
                            // A short strip, so the checklist keeps the screen.
                            OliveCard(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.large,
                            ) {
                                Column(
                                    Modifier.padding(horizontal = OliveSpace.lg, vertical = OliveSpace.md),
                                    verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                                    ) {
                                        SafetyProgressBadge(selectedCompletion.complete)
                                        FlowRow(
                                            Modifier.weight(1f),
                                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                                            itemVerticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                stringResource(R.string.safety_checklist_progress),
                                                style = MaterialTheme.typography.titleSmall,
                                                modifier = Modifier.semantics { heading() },
                                            )
                                            Text(
                                                stringResource(R.string.safety_prepared_count, selectedCompletion.prepared, selectedCompletion.total),
                                                style = MaterialTheme.typography.titleSmall,
                                                color = if (selectedCompletion.complete) OliveTint.Gold.solid else MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.oliveFreshen(selectedCompletion.prepared),
                                            )
                                            // A storage failure replaces the status with an error and a retry below.
                                            if (controller.error != R.string.safety_storage_error) SafetySyncStatus(
                                                saving = controller.saving > 0,
                                                syncing = controller.syncing,
                                                waiting = plan.pending,
                                                hasConflicts = plan.hasConflicts,
                                            )
                                        }
                                    }
                                    SafetyProgressBar(
                                        ratio,
                                        10.dp,
                                        if (selectedCompletion.complete) OliveTint.Gold else OliveTint.Olive,
                                    )
                                }
                            }
                        }
                    }
                }
                if (plan != null && !largeText) {
                    Box(Modifier.padding(horizontal = OliveSpace.lg)) { progressCard() }
                    Spacer(Modifier.height(OliveSpace.sm))
                }
                Box(Modifier.weight(1f).fillMaxWidth().testTag("safety_checklist_note")) {
                LazyColumn(
                    Modifier.fillMaxSize().oliveScrollbar(state).testTag("safety_plan_page"),
                    state = state,
                    contentPadding = PaddingValues(
                        start = OliveSpace.lg,
                        end = OliveSpace.lg,
                        bottom = LocalPrivateBottomClearance.current,
                    ),
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.md)
                ) {
                    // Always present so walkthrough and section jump indices stay stable.
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                            if (largeText) progressCard()
                            if (oneSection) OrganizationPlanNotice(organization, plan != null) { reason ->
                                scope.launch { controller.showSection(ownerUid, openKey, lease, reason) }
                            }
                            controller.error?.let { error ->
                                OliveNotice(
                                    text = safetyErrorText(error, controller.errorReason),
                                    icon = Icons.Outlined.ErrorOutline,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier
                                        .oliveEaseIn()
                                        .testTag("safety_error")
                                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                                    actions = if (error == R.string.safety_storage_error ||
                                        (oneSection && error == R.string.safety_sync_error)) {
                                        {
                                            Button(onClick = controller::retrySave) {
                                                Text(stringResource(if (oneSection) R.string.plan_access_retry else R.string.safety_retry_save))
                                            }
                                        }
                                    } else null,
                                )
                            }
                        }
                    }
                    if (plan != null) {
                        val shownSections = if (oneSection) listOf(openKey.substringAfter('_')) else SAFETY_CHECKLIST_SECTIONS
                        shownSections.forEach { section ->
                            item(key = "${prefix}_$section") {
                                SafetyChecklistSection(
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
                                    editable = !safeContact && organization.emergencyUntil == 0L,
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
                                    suggestions = suggestionsBySection[section].orEmpty(),
                                )
                            }
                        }
                        // Older notes are sections of their own, so they are opened one at a time too.
                        organization.olderSections.filter { oneSection && it.startsWith("${prefix}_") && it != openKey }.forEach { key ->
                            item(key = "older_$key") {
                                TextButton(
                                    onClick = { leaveEditor(); openKey = key },
                                    modifier = Modifier.testTag("safety_older_$key"),
                                ) {
                                    Text(stringResource(R.string.safety_previous_notes) + ": " +
                                        stringResource(safetySectionLabel(key.substringAfter('_'))))
                                }
                            }
                        }
                        if (older.isNotEmpty()) item {
                            val motion = rememberOliveMotion()
                            val turn by animateFloatAsState(
                                if (olderOpen) 180f else 0f,
                                if (motion) tween(240, easing = OliveArrive) else snap(),
                                label = "Previous notes chevron",
                            )
                            TextButton(
                                onClick = { olderOpen = !olderOpen },
                                modifier = Modifier.testTag("safety_previous_notes")
                                    .semantics {
                                        stateDescription =
                                            if (olderOpen) expandedDescription else collapsedDescription
                                    }) {
                                Text(stringResource(R.string.safety_previous_notes))
                                Spacer(Modifier.width(OliveSpace.xs))
                                Icon(
                                    Icons.Outlined.ExpandMore,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = turn },
                                )
                            }
                        }
                        if (olderOpen) older.keys.forEach { key ->
                            item(key = key) {
                                SafetyChecklistSection(
                                    plan, key,
                                    onEdit = { key, value ->
                                        if (controller.plan?.ownerUid == ownerUid) controller.edit(
                                            key,
                                            value
                                        )
                                    },
                                    onSyncNow = controller::flushEdits,
                                    editable = !safeContact
                                )
                            }
                        }
                        // Personal users can edit consultation and sharing. Safe contacts only read.
                        if (!organizationEditor && !safeContact) {
                            item {
                                OliveSection(Modifier.walkthroughTarget("safety_consultation_section")) {
                                    Box(Modifier.padding(OliveSpace.lg)) { SafetyConsultationControls(session, plan) }
                                }
                            }
                            item {
                                OliveSection(Modifier.walkthroughTarget("safety_share_section")) {
                                    Box(Modifier.padding(OliveSpace.lg)) { SafetyContactSharingControls(session, plan) }
                                }
                            }
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(OliveSpace.md)) {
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
                                    title = stringResource(R.string.plan_access_open),
                                    icon = Icons.Outlined.Visibility,
                                    iconTint = OliveTileColor.Sky,
                                    enabled = !session.localMode,
                                    modifier = Modifier.testTag("safety_access_log"),
                                    onClick = { leaveEditor(); accessLogOpen = true },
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
                                session.staffSupport.error?.let { AccessibleMessage(stringResource(it)) }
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
                                modifier = Modifier.padding(horizontal = OliveSpace.lg),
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
}
