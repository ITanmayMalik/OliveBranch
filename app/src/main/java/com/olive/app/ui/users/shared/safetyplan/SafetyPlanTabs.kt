// Primary and backup plan switch, section tabs and the saved status of a safety plan.
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.safety.SAFETY_CHECKLIST_SECTIONS
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LocalOliveDark
import com.olive.app.ui.shared.OliveChip
import com.olive.app.ui.shared.OliveDepth
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.shared.isMotionEnabled
import com.olive.app.ui.shared.oliveReadableTint
import com.olive.app.ui.shared.oliveTintWash
import com.olive.app.ui.shared.walkthroughTarget

/**
 * Primary and backup plan switch. Matches OliveSegmented, which cannot carry the check mark, test tag
 * and walkthrough target each of these tabs needs.
 */
@Composable
internal fun SafetyPlanSegmentedTabs(
    backup: Boolean,
    primaryComplete: Boolean,
    backupComplete: Boolean,
    onSelect: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val dark = LocalOliveDark.current
    val scheme = MaterialTheme.colorScheme
    val thumbColor = scheme.primary
    val completeLabel = stringResource(R.string.safety_conflict_complete)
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
            .background(if (dark) OliveDepth.segmentTrackDark else OliveDepth.segmentTrackLight)
            .padding(4.dp)
            .selectableGroup()
            .height(IntrinsicSize.Min)
            .drawBehind {
                val width = size.width / 2f
                val x = if (layoutDirection == LayoutDirection.Ltr) position * width else size.width - (position + 1f) * width
                val outline = OlivePill.createOutline(Size(width, size.height), layoutDirection, this)
                translate(left = x) { drawOutline(outline, thumbColor) }
            },
    ) {
        listOf(
            Triple(false, R.string.safety_primary, primaryComplete to "safety_primary"),
            Triple(true, R.string.safety_backup, backupComplete to "safety_backup"),
        ).forEach { (isBackup, labelRes, meta) ->
            val (complete, tag) = meta
            val selected = backup == isBackup
            val content by animateColorAsState(
                if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                if (motion) tween(180) else snap(),
                label = "Safety plan segment label",
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(OlivePill)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(isBackup) })
                    .heightIn(min = 48.dp)
                    .padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs)
                    .walkthroughTarget(tag)
                    .testTag(tag)
                    .semantics { if (complete) stateDescription = completeLabel },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            ) {
                Text(
                    stringResource(labelRes),
                    modifier = Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = content,
                    textAlign = TextAlign.Center,
                )
                if (complete) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = content)
            }
        }
    }
}

/**
 * Scrollable section tabs. The solid green tab is the section on screen, and a check marks a finished one.
 *
 * @param selected Index of the section being shown.
 * @param complete Whether every item of a section is ticked.
 * @param onSelect Called with the index of the tapped section.
 */
@Composable
internal fun SafetySectionTabs(
    selected: Int,
    enabled: Boolean,
    complete: (String) -> Boolean,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val motion = remember(context) { isMotionEnabled(context) }
    val scheme = MaterialTheme.colorScheme
    val completeLabel = stringResource(R.string.safety_conflict_complete)
    Row(
        modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SAFETY_CHECKLIST_SECTIONS.forEachIndexed { index, section ->
            val active = index == selected
            val done = complete(section)
            val label = when (section) {
                "documents" -> R.string.safety_documents_jump
                "grab" -> R.string.safety_grab_jump
                else -> safetySectionLabel(section)
            }
            val fill by animateColorAsState(
                if (active) scheme.primary else ElevatedPaper,
                if (motion) tween(180) else snap(),
                label = "Safety section tab",
            )
            val content by animateColorAsState(
                if (active) scheme.onPrimary else scheme.onSurface,
                if (motion) tween(180) else snap(),
                label = "Safety section tab label",
            )
            val requester = remember { BringIntoViewRequester() }
            LaunchedEffect(active) { if (active) requester.bringIntoView() }
            Row(
                Modifier.bringIntoViewRequester(requester).clip(OlivePill).background(fill)
                    .border(1.dp, if (active) scheme.primary else scheme.outline, OlivePill)
                    .selectable(selected = active, enabled = enabled, role = Role.Tab, onClick = { onSelect(index) })
                    .testTag("safety_jump_$section")
                    .semantics { if (done) stateDescription = completeLabel }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(if (done) Icons.Outlined.Check else safetySectionIcon(section), null, Modifier.size(20.dp), tint = content)
                Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
            }
        }
    }
}

/** Shows where the latest edit is: being saved, syncing, waiting for a connection, or done. */
@Composable
internal fun SafetySyncStatus(saving: Boolean, syncing: Boolean, waiting: Boolean, hasConflicts: Boolean) {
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
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = content)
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
