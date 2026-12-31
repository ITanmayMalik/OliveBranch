// All safe app roles, asks before plan text is encrypted for a key that changed (issue #32).
package com.olive.app.ui.users.shared.safetyplan

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.olive.app.R
import com.olive.app.data.safety.KeyPins
import com.olive.app.data.safety.SafetyPlan
import com.olive.app.data.safety.SafetyPlanSyncWorker
import com.olive.app.data.safety.appKeyPins
import com.olive.app.data.safety.planReaderUids
import com.olive.app.ui.shared.OliveButton as Button
import com.olive.app.ui.shared.OliveCard
import com.olive.app.ui.shared.OliveSpace

/** Shown only inside the plan screen, never on a cover screen or in a notification. */
@Composable
internal fun KeyChangeWarning(plan: SafetyPlan, viewerUid: String) {
    val context = LocalContext.current
    val pins = remember(context) { appKeyPins(context) }
    val revision by KeyPins.revision.collectAsState()
    val owner = viewerUid == plan.ownerUid
    // The owner also hears about an administrator whose key changed when an SOS copy was sent.
    val changes = remember(revision, viewerUid, plan.ownerUid, plan.readerUids, plan.safeContactUids) {
        val readers = planReaderUids(plan)
        pins.pending(viewerUid).filter { owner || it.uid in readers }
    }
    changes.forEach { change ->
        val name = when (change.uid) {
            viewerUid -> stringResource(R.string.safety_key_own_account)
            plan.ownerUid -> plan.ownerName
            plan.staffUid -> plan.staffName
            else -> plan.safeContactNames[change.uid].orEmpty()
        }.ifBlank { stringResource(R.string.safety_key_someone) }
        OliveCard(Modifier.fillMaxWidth().testTag("safety_key_change")) {
            Column(Modifier.padding(OliveSpace.lg), verticalArrangement = Arrangement.spacedBy(OliveSpace.sm)) {
                Text(
                    stringResource(R.string.safety_key_changed_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(stringResource(R.string.safety_key_changed, name), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = {
                    val accepted = pins.accept(viewerUid, change)
                    // Encrypts for the accepted key now instead of waiting for the next edit.
                    if (accepted && owner) SafetyPlanSyncWorker.enqueue(context.applicationContext, viewerUid, plan.ownerUid)
                }) { Text(stringResource(R.string.safety_key_accept)) }
            }
        }
    }
}
