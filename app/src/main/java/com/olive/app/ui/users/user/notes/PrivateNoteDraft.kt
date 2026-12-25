// Unsaved note editor contents, held only in memory while the user is away taking a photo.
package com.olive.app.ui.users.user.notes

import com.olive.app.data.account.PrivateEntryKind

/** Unsaved quick note text. Never write this to saved state, disk or logs. */
internal data class QuickNoteDraft(val ownerUid: String?, val entryId: String, val text: String)

/** Never write this to saved state, disk or logs. */
internal data class PrivateNoteDraft(
    val ownerUid: String?,
    val editingId: String?,
    val newEntryId: String,
    val kind: PrivateEntryKind,
    val title: String,
    val body: String,
    val incidentDate: String,
    val incidentTime: String,
    val incidentLocation: String,
    val incidentLatitude: Double?,
    val incidentLongitude: Double?,
    val selectedAttachments: Set<String>,
    /** Upload job of the photo or video taken for this note, if one was kept. */
    val cameraUpload: String? = null,
)
