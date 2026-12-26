// Read only, full screen view of one entry a connected person shared with this Safe Contact.
package com.olive.app.ui.users.safecontact

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.olive.app.R
import com.olive.app.data.account.PrivateEntryKind
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.FloatingQuickExit
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OlivePrivateLayout
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTopBar
import com.olive.app.ui.shared.oliveAppear
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import com.olive.app.ui.users.user.documents.SafetyDocumentViewer
import com.olive.app.ui.users.user.documents.SharedEntryAttachmentsSection
import java.io.File

/**
 * Shows the decrypted shared entry. Opened attachments are temporary files and are deleted on close.
 *
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun SharedEntryViewer(session: SessionViewModel) {
    val entry = session.viewedSharedEntry ?: return
    val quickExit = LocalQuickExit.current
    val uid = session.coverAccountId
    var openedAttachment by remember(entry.id) { mutableStateOf<Pair<SafetyDocument, File>?>(null) }

    LaunchedEffect(uid, entry.id) {
        if (uid != null && !session.localMode && entry.attachmentIds.isNotEmpty()) {
            session.documents.load(uid, session.coverUsername, false)
        }
    }

    // Removing access closes this viewer from outside, so the decrypted copy is deleted here as well.
    DisposableEffect(entry.id) {
        onDispose { openedAttachment?.second?.delete() }
    }

    // Immediately clear the opened viewer or entry state when using system back
    BackHandler {
        val current = openedAttachment
        if (current != null) {
            current.second.delete()
            openedAttachment = null
        } else {
            session.messages.closeSharedPrivateEntry()
        }
    }

    Dialog(
        onDismissRequest = {
            openedAttachment?.second?.delete()
            openedAttachment = null
            session.messages.closeSharedPrivateEntry()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false) // Allows full screen
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            // Quick Exit sits at the bottom end, so the scrolling content keeps clear room above it.
            Box(Modifier.fillMaxSize()) {
                val activeAttachment = openedAttachment
                if (activeAttachment != null) {
                    SafetyDocumentViewer(activeAttachment.first, activeAttachment.second) {
                        activeAttachment.second.delete()
                        openedAttachment = null
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        OliveTopBar(
                            title = {
                                Text(
                                    text = stringResource(R.string.secure_shared_entry),
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.semantics { heading() },
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                            scrolled = true,
                            actions = {
                                IconButton(onClick = { session.messages.closeSharedPrivateEntry() }) {
                                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.close_shared_entry))
                                }
                            },
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(
                                    start = OliveSpace.xl, top = OliveSpace.sm, end = OliveSpace.xl,
                                    bottom = if (quickExit != null) OlivePrivateLayout.FloatingActionClearance + OliveSpace.md else OliveSpace.xxl,
                                )
                                .oliveAppear(0),
                            verticalArrangement = Arrangement.spacedBy(OliveSpace.xl),
                        ) {
                            if (entry.kind == PrivateEntryKind.Incident) {
                                OliveSection {
                                    SharedIncidentField(stringResource(R.string.title), entry.title)
                                    SharedIncidentField(stringResource(R.string.incident_date), entry.incidentDate)
                                    SharedIncidentField(stringResource(R.string.incident_time), entry.incidentTime)
                                    SharedIncidentField(stringResource(R.string.incident_location), entry.incidentLocation)
                                    SharedIncidentField(stringResource(R.string.incident_body), entry.body, divider = false)
                                }
                            } else {
                                // Large, airy text so a shared note is easy to read in one pass.
                                if (entry.title.isNotBlank()) Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.semantics { heading() },
                                )
                                OliveSection {
                                    Text(
                                        text = entry.body.ifBlank { stringResource(R.string.not_provided) },
                                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
                                        color = if (entry.body.isBlank()) Muted else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.fillMaxWidth().padding(OliveSpace.lg),
                                    )
                                }
                            }
                            if (entry.attachmentIds.isNotEmpty()) {
                                SharedEntryAttachmentsSection(
                                    attachmentIds = entry.attachmentIds,
                                    viewerUid = uid,
                                    controller = session.documents,
                                    onOpenMedia = { document, file -> openedAttachment = document to file },
                                )
                            }
                        }
                    }
                }
                if (quickExit != null) FloatingQuickExit(quickExit, Modifier.align(Alignment.BottomEnd).padding(OliveSpace.md))
            }
        }
    }
}

/**
 * Shows one decrypted incident value under its label.
 *
 * @param label Accessible label or display caption.
 * @param value Stored text, replaced with a placeholder when blank.
 * @param divider Whether to draw the separator below this field.
 */
@Composable
private fun SharedIncidentField(label: String, value: String, divider: Boolean = true) {
    Column(
        Modifier.fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .padding(start = OliveSpace.lg, top = OliveSpace.md),
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = Muted)
        Text(
            value.ifBlank { stringResource(R.string.not_provided) },
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp),
            color = if (value.isBlank()) Muted else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(end = OliveSpace.lg, top = OliveSpace.xs, bottom = OliveSpace.md),
        )
        if (divider) HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
    }
}
