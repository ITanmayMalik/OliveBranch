// Saves a readable copy of a private document outside Olive, only where the user chooses.
package com.olive.app.ui.users.user.documents

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.olive.app.R
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.ui.shared.OliveButton
import com.olive.app.ui.shared.OliveNotice
import com.olive.app.ui.shared.OliveTextButton
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.File

/** Writes a readable copy to the place picked by the user, and cleans up after a failure. */
internal interface DocumentCopyTarget {
    /**
     * Copies [source] to [destination]. A half-written copy is removed before the error is thrown.
     *
     * @param source Opened document inside the private cache.
     * @param destination Place returned by Android's file picker.
     */
    fun write(source: File, destination: Uri)

    /**
     * Removes the empty file the picker created when nothing was written to it.
     *
     * @param destination Place returned by Android's file picker.
     */
    fun discardEmpty(destination: Uri)
}

/** Copies through Android's document provider, so Olive needs no storage permission. */
internal class PhoneDocumentCopyTarget(private val context: Context) : DocumentCopyTarget {
    override fun write(source: File, destination: Uri) {
        val output = checkNotNull(context.contentResolver.openOutputStream(destination, "wt")) {
            "The chosen place cannot be written to"
        }
        try {
            output.use { target -> source.inputStream().use { it.copyTo(target) } }
        } catch (failure: Exception) {
            delete(destination)
            throw failure
        }
    }

    override fun discardEmpty(destination: Uri) {
        // The user may have picked an existing file. It must survive when nothing was written.
        val empty = runCatching {
            context.contentResolver.openFileDescriptor(destination, "r")?.use { it.statSize == 0L }
        }.getOrNull() == true
        if (empty) delete(destination)
    }

    private fun delete(destination: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, destination) }
    }
}

/**
 * Result of a share or save shown at the top of the Documents page.
 *
 * @property failed Whether the action did not work.
 * @property busy Whether the action is still running.
 */
internal data class DocumentMessage(val text: String, val failed: Boolean = false, val busy: Boolean = false)

/** Stays above the list, so the result is visible however far the list is scrolled. */
@Composable
internal fun DocumentMessageNotice(message: DocumentMessage, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    OliveNotice(
        text = message.text,
        modifier = modifier.testTag("documents_message").semantics { liveRegion = LiveRegionMode.Polite },
        icon = when {
            message.failed -> Icons.Outlined.ErrorOutline
            message.busy -> Icons.Outlined.HourglassEmpty
            else -> Icons.Outlined.CheckCircle
        },
        tint = if (message.failed) MaterialTheme.colorScheme.error else OliveTileColor.Leaf,
        actions = if (message.busy) null else {
            { OliveTextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } }
        },
    )
}

/**
 * Builds the request for Android's own "save as" screen.
 *
 * @param document Document whose name and type are suggested.
 */
internal fun saveDocumentIntent(document: SafetyDocument): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT)
    .addCategory(Intent.CATEGORY_OPENABLE)
    .setType(document.mimeType.substringBefore(';').trim().ifBlank { "application/octet-stream" })
    .putExtra(Intent.EXTRA_TITLE, document.name)

/**
 * Warns first, then lets the user pick a place through Android's file picker and saves a copy there.
 * Call this from a part of the screen that stays composed, because the picked place is delivered back to it.
 *
 * @param session Shared session that keeps the private area open while the picker is in front.
 * @param onMessage Receives progress and the result. Nothing is reported when the picker is cancelled.
 * @return Starts saving the given document.
 */
@Composable
internal fun rememberDocumentSaver(
    session: SessionViewModel,
    onMessage: (DocumentMessage) -> Unit,
): (SafetyDocument) -> Unit {
    val view = LocalView.current
    val saving = stringResource(R.string.docs_v4_saving)
    val saved = stringResource(R.string.docs_v4_saved)
    val failed = stringResource(R.string.docs_v4_save_failed)
    val noPicker = stringResource(R.string.ft_picker_failed)
    var confirming by remember { mutableStateOf<SafetyDocument?>(null) }
    var pickingId by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        session.safeSystemActivityResult(view)
        val documentId = pickingId
        pickingId = null
        val destination = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }
        if (destination != null) {
            onMessage(DocumentMessage(saving, busy = true))
            session.documents.saveCopy(documentId.orEmpty(), destination) { success, reason ->
                onMessage(if (success) DocumentMessage(saved) else DocumentMessage(reason ?: failed, failed = true))
            }
        }
    }

    fun pickPlace(document: SafetyDocument) {
        val marker = session.beginSafeSystemActivity()
        if (marker == null) {
            onMessage(DocumentMessage(failed, failed = true))
            return
        }
        pickingId = document.id
        runCatching { picker.launch(saveDocumentIntent(document)) }.onFailure {
            pickingId = null
            session.finishSafeSystemActivity(marker)
            onMessage(DocumentMessage(noPicker, failed = true))
        }
    }
    confirming?.let { document ->
        AlertDialog(
            onDismissRequest = { confirming = null },
            icon = { Icon(Icons.Outlined.SaveAlt, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(stringResource(R.string.docs_v4_save_title)) },
            text = { Text(stringResource(R.string.docs_v4_save_warning)) },
            confirmButton = {
                OliveButton(
                    onClick = {
                        confirming = null
                        pickPlace(document)
                    },
                    modifier = Modifier.testTag("document_save_confirm"),
                ) { Text(stringResource(R.string.docs_v4_save_confirm)) }
            },
            dismissButton = {
                OliveTextButton(onClick = { confirming = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
    return { document -> confirming = document }
}
