// Safe app users and support staff, defines safety plan fields and merges conflicting edits.
package com.olive.app.data.safety

import org.json.JSONObject
import java.util.UUID
import com.olive.app.data.network.decodeJsonObject
import com.olive.app.data.network.encodeToJsonObject
import kotlinx.serialization.Serializable

internal val SAFETY_SECTIONS = listOf(
    "destination",
    "travel",
    "contacts",
    "essentials",
    "dependants",
    "aftercare",
    "documents",
    "grab",
    "finances",
)
internal val SAFETY_CHECKLIST_SECTIONS =
    listOf("documents", "grab", "destination", "travel", "contacts", "finances", "aftercare")
internal val SAFETY_FIELD_KEYS =
    listOf("primary", "backup").flatMap { plan -> SAFETY_SECTIONS.map { "${plan}_$it" } }

@Serializable
internal data class SafetyField(
    val value: String, val revision: Long = 0, val mutationId: String? = null,
    val conflictValue: String? = null, val conflictRevision: Long? = null,
    val writerId: String? = null, val writerUid: String? = null,
    val clientSequence: Long = 0,
    val baseValue: String? = null,
    // Stored encrypted. Locked: not readable here, so never edited, and the value is not the current text.
    val sealed: Boolean = false, val locked: Boolean = false,
    // The accounts and keys the stored text was wrapped for.
    val sealedFor: List<String> = emptyList(),
) {
    /**
     * Safety. Converts this record into JSON.
     *
     * @return JSON object holding this field's value and metadata.
     */
    fun toJson(): JSONObject = encodeToJsonObject()

    companion object {
        /**
         * Rebuilds this safety plan record from protected JSON data.
         *
         * @param json Stored JSON object with the field value and metadata.
         * @return Field rebuilt from the JSON object.
         */
        fun fromJson(json: JSONObject): SafetyField = json.decodeJsonObject<SafetyField>().let {
            it.copy(
                mutationId = it.mutationId?.takeIf(String::isNotEmpty),
                writerId = it.writerId?.takeIf(String::isNotEmpty),
                writerUid = it.writerUid?.takeIf(String::isNotEmpty),
            )
        }
    }
}

@Serializable
internal data class SafetyConflict(val value: String, val mutationId: String, val locked: Boolean = false)

@Serializable
internal data class SafetyPlan(
    val ownerUid: String,
    val ownerName: String = "",
    val fields: Map<String, SafetyField>,
    val staffUid: String = "",
    val staffName: String = "",
    val adminUid: String = "",
    val adminName: String = "",
    // Staff and administrators: the accounts an encrypted section must be wrapped for.
    val readerUids: List<String> = emptyList(),
    val consultationRequested: Boolean = false,
    val shareAction: String = "",
    val safeContactUids: List<String> = emptyList(),
    val safeContactNames: Map<String, String> = emptyMap(),
    val supportSafeContactUid: String = "",
    val consultationConversationId: String = "",
    val pendingConflicts: Map<String, SafetyConflict> = emptyMap(),
    val plansCompletedAt: Long = 0L,
    val resolvedConflicts: Map<String, List<String>> = emptyMap(),
) {
    val hasEdits get() = fields.values.any { it.mutationId != null }
    val hasConflicts get() = pendingConflicts.isNotEmpty() || fields.values.any { it.conflictRevision != null }
    val pending get() = fields.values.any { it.mutationId != null && it.conflictRevision == null } ||
        (shareAction.isNotEmpty() && (shareAction == "stop" || !hasEdits))
    /**
     * Safety. Converts this record into JSON.
     *
     * @return JSON object holding this plan's fields.
     */
    fun toJson(): JSONObject = encodeToJsonObject()

    companion object {
        /**
         * Rebuilds a safety plan from its encrypted JSON fields.
         *
         * @param json Stored JSON object with the plan fields.
         * @return Plan rebuilt from the stored JSON object.
         */
        fun fromJson(json: JSONObject): SafetyPlan {
            val decoded = json.decodeJsonObject<SafetyPlan>()
            return decoded.copy(
                fields = decoded.fields.filterKeys { it in SAFETY_FIELD_KEYS },
                pendingConflicts = decoded.pendingConflicts.filterKeys { it in SAFETY_FIELD_KEYS },
                resolvedConflicts = decoded.resolvedConflicts.filterKeys { it in SAFETY_FIELD_KEYS },
            )
        }
    }
}

/**
 * Never discard a draft because another device or staff member changed the same section.
 */
internal fun mergeSafetyPlan(
    current: SafetyPlan,
    sent: SafetyPlan,
    remote: SafetyPlan,
    ownerEditing: Boolean = true,
): SafetyPlan {
    val fields = remote.fields.mapValues { (_, field) -> field.copy(mutationId = null) } + current.fields.mapValues { (key, local) ->
        val cloud = remote.fields[key] ?: return@mapValues local
        val checklistMerge = if (local.mutationId != null && local.revision < cloud.revision)
            mergeSafetyChecklist(local.baseValue, local.value, cloud.value) else null
        // Chooses the newer safety plan value when phone and cloud edits differ.
        when {
            cloud.revision < local.revision -> local
            // The server has this very edit, even if this phone cannot open the answer.
            cloud.locked && local.mutationId != null && local.mutationId == cloud.mutationId ->
                cloud.copy(value = local.value, mutationId = null)
            // Keeps text opened earlier when this phone cannot open the newer encrypted copy, and any unsent draft.
            cloud.locked -> if (local.mutationId == null) cloud.copy(value = local.value, mutationId = null) else local
            local.mutationId == null -> cloud.copy(mutationId = null)
            local.mutationId == cloud.mutationId -> cloud.copy(mutationId = null)
            local.mutationId == remote.pendingConflicts[key]?.mutationId -> cloud.copy(mutationId = null)
            local.mutationId in remote.resolvedConflicts[key].orEmpty() -> cloud.copy(mutationId = null)
            local.value == cloud.value && local.revision < cloud.revision -> cloud.copy(mutationId = null)
            sent.fields[key]?.mutationId != null && sent.fields[key]?.mutationId == cloud.mutationId ->
                local.copy(revision = cloud.revision, conflictValue = null, conflictRevision = null,
                    baseValue = cloud.value)

            checklistMerge != null -> {
                if (checklistMerge.localValue == cloud.value && !checklistMerge.conflicted) cloud.copy(mutationId = null)
                else local.copy(
                    value = checklistMerge.localValue,
                    revision = if (checklistMerge.conflicted) local.revision else cloud.revision,
                    baseValue = if (checklistMerge.conflicted) local.baseValue else cloud.value,
                    conflictValue = checklistMerge.remoteValue.takeIf { checklistMerge.conflicted && ownerEditing },
                    conflictRevision = cloud.revision.takeIf { checklistMerge.conflicted && ownerEditing },
                )
            }

            local.writerUid != null && local.writerUid == cloud.writerUid &&
                    local.writerId != null && local.writerId == cloud.writerId &&
                    local.clientSequence > cloud.clientSequence -> local.copy(
                revision = maxOf(local.revision, cloud.revision),
                conflictValue = null,
                conflictRevision = null,
            )

            ownerEditing && local.revision != cloud.revision -> local.copy(
                conflictValue = cloud.value,
                conflictRevision = cloud.revision
            )

            !ownerEditing -> local.copy(conflictValue = null, conflictRevision = null)
            else -> local
        }
    }.mapValues { (key, field) ->
        // A draft takes over how the server stores the section, so it is never sent back readable. An encrypted
        // section stays encrypted, so an older snapshot cannot turn that off. While the server's text cannot be opened
        // the draft is kept but locked, so it is neither edited over that text nor sent.
        val cloud = remote.fields[key]
        if (cloud == null || field.mutationId == null) field
        else field.copy(
            sealed = field.sealed || cloud.sealed,
            sealedFor = if (cloud.sealed) cloud.sealedFor else field.sealedFor,
            locked = if (cloud.revision >= field.revision) cloud.locked else field.locked,
        )
    }
    return current.copy(
        fields = fields,
        staffUid = remote.staffUid,
        staffName = remote.staffName,
        adminUid = remote.adminUid,
        adminName = remote.adminName,
        readerUids = remote.readerUids,
        consultationRequested = remote.consultationRequested,
        consultationConversationId = remote.consultationConversationId,
        safeContactUids = remote.safeContactUids,
        safeContactNames = remote.safeContactNames,
        supportSafeContactUid = remote.supportSafeContactUid,
        pendingConflicts = remote.pendingConflicts,
        plansCompletedAt = remote.plansCompletedAt,
        resolvedConflicts = remote.resolvedConflicts,
    )
}

/**
 * Keeps an optimistic on-screen draft above intermediate listener echoes until its latest mutation is acknowledged.
 *
 * @param visible Whether the UI component should be visible, or null when not provided.
 * @param actorUid Account that requested the merge. The merge does not use it.
 */
internal fun mergeVisibleSafetyPlan(
    visible: SafetyPlan?,
    stored: SafetyPlan,
    @Suppress("UNUSED_PARAMETER") actorUid: String,
): SafetyPlan = visible?.let {
    mergeSafetyPlan(it, it, stored)
} ?: stored

/**
 * Gives the safety plan the safety fields with defaults it needs.
 *
 * @receiver The safety plan field to update.
 */
internal fun SafetyField.edit(
    value: String,
    activeWriterId: String = UUID.randomUUID().toString(),
    activeWriterUid: String = "",
): SafetyField {
    val activeUid = activeWriterUid.takeIf(String::isNotBlank)
    val nextWriterId = if (mutationId != null) writerId ?: activeWriterId else activeWriterId
    val nextWriterUid = if (mutationId != null) writerUid ?: activeUid else activeUid
    val nextSequence = if (writerId == nextWriterId && writerUid == nextWriterUid) clientSequence + 1 else 1
    return copy(
        value = value,
        mutationId = UUID.randomUUID().toString(),
        writerId = nextWriterId,
        writerUid = nextWriterUid,
        clientSequence = nextSequence,
        baseValue = if (mutationId == null) this.value else baseValue,
    )
}

/**
 * Upgrade only untouched local placeholders. User-cleared checklists, drafts and remote revisions remain intact.
 *
 * @param existing Key value mapping of existing entries.
 * @param defaults Default values for fields missing from the existing set.
 * @return Field map with missing defaults filled in.
 */
internal fun safetyFieldsWithDefaults(
    existing: Map<String, SafetyField>,
    defaults: Map<String, String>
): Map<String, SafetyField> {
    val fields = defaults.mapValues { SafetyField(it.value) } + existing
    return fields.mapValues { (key, field) ->
        val suggested = defaults[key]
        if (key in existing && key.substringAfter('_') in listOf(
                "destination",
                "travel",
                "contacts",
                "aftercare"
            ) &&
            field.revision == 0L && field.mutationId == null && field.conflictRevision == null &&
            field.value == writeSafetyChecklist(emptyList()) && suggested != null && readSafetyChecklist(
                suggested
            ).isNotEmpty()
        )
            field.edit(suggested) else field
    }
}
