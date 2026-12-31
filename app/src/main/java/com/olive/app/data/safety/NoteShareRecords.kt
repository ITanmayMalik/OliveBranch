// Safe app users, records which chat message gave each person a shared note, so unsending takes back only that.
package com.olive.app.data.safety

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import kotlinx.coroutines.tasks.await

internal fun noteLedger(firestore: FirebaseFirestore, uid: String, id: String) =
    firestore.collection("noteShareOwners").document(uid).collection("entries").document(id)

internal suspend fun isTrackedNote(firestore: FirebaseFirestore, ownerUid: String, key: String): Boolean =
    firestore.collection("noteShareOwners").document(ownerUid).collection("messages")
        .document(key).get(Source.SERVER).await().exists()

/**
 * Commits the encrypted note, recipient snapshot and message together. A competing share or revocation must not
 * be overwritten with the old set of envelopes.
 */
internal fun noteShareWrite(
    firestore: FirebaseFirestore,
    ownerUid: String,
    entryId: String,
    existing: DocumentSnapshot?,
    secureEntry: Map<String, Any>,
    recipients: Set<String>,
    alreadyReading: Set<String>,
): (Transaction, String) -> Unit = { tx, key ->
    val documentRef = firestore.collection("privateEntries").document(entryId)
    val ledger = noteLedger(firestore, ownerUid, entryId)
    val readers = recipients - ownerUid
    val chat = tx.get(firestore.collection("conversations").document(key.substringBefore('~')))
    check((chat.get("participantIds") as? List<*>)?.toSet() == recipients) { "Conversation membership changed" }
    val saved = tx.get(ledger)
    if (existing?.exists() == true) {
        check(tx.get(documentRef).data == existing.data) { "The shared entry changed" }
    } else check(!saved.exists()) { "The shared entry changed" }
    val tracked = (saved.get("chatReaders") as? List<*>).orEmpty().filterIsInstance<String>()
    val messages = (saved.get("messages") as? Map<*, *>).orEmpty()
        .entries.associate { it.key.toString() to it.value }
    tx.set(ledger, mapOf(
        "chatReaders" to (tracked + (readers - alreadyReading)).distinct(),
        "messages" to (messages + (key to readers.toList())),
    ))
    tx.set(firestore.collection("noteShareOwners").document(ownerUid).collection("messages").document(key),
        mapOf("entryId" to entryId))
    tx.set(documentRef, secureEntry)
}

/** Fills in missing copies for members of a chat whose message still shares the note. */
internal suspend fun addTrackedNoteReaders(
    firestore: FirebaseFirestore,
    ownerUid: String,
    conversationId: String,
    seen: DocumentSnapshot,
    updates: Map<String, Any>,
    recipients: Set<String>,
    added: Set<String>,
) {
    val documentRef = seen.reference
    firestore.runTransaction { tx ->
        val ledger = noteLedger(firestore, ownerUid, documentRef.id)
        val saved = tx.get(ledger)
        val messages = (saved.get("messages") as? Map<*, *>).orEmpty()
        val prefix = conversationId + "~"
        // A delayed sync after unsend must not re-grant access from stale local history. A note with no
        // record, such as one the owner has since shared directly, still fills in missing copies.
        if (saved.exists() && messages.keys.none { it.toString().startsWith(prefix) }) return@runTransaction
        if (tx.get(documentRef).data != seen.data) return@runTransaction
        if (saved.exists()) {
            val readers = (saved.get("chatReaders") as? List<*>).orEmpty().filterIsInstance<String>()
            val updated = messages.entries.associate { (id, value) ->
                val people = (value as? List<*>).orEmpty().filterIsInstance<String>()
                id.toString() to if (id.toString().startsWith(prefix)) (people + recipients).distinct() else people
            }
            tx.update(ledger, mapOf("chatReaders" to (readers + added).distinct(), "messages" to updated))
        }
        tx.update(documentRef, updates)
        Unit
    }.await()
}
