// Encrypted safety plan writers (issue #32), run against a small stand-in for the server's save rules.
package com.olive.app.data.safety

import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.HttpsCallableReference
import com.google.firebase.functions.HttpsCallableResult
import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val KEY = "primary_documents"
private const val OTHER = "primary_travel"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SafetyPlanSealingTest {
    private val keysets = listOf("owner", "friend", "staff").associateWith { uid ->
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        UnlockedAccountKeyset(uid, UUID.randomUUID().toString(), 1, pair.public, pair.private)
    }
    private var viewer = "owner"
    private var unlocked = true
    private var encryptPlans = true
    private val withoutDirectory = mutableSetOf<String>()
    private val stored = linkedMapOf<String, Map<String, Any>>()
    private val proposals = linkedMapOf<String, Map<String, Any>>()
    private val readable = linkedMapOf<String, Map<String, Any>>()
    private val sent = mutableListOf<Map<*, *>>()
    private var directoryReads = 0
    private var keyReads = 0
    private var failVerified = false
    private var contacts = listOf("friend")
    private var assigned = ""

    private val functions = mock(FirebaseFunctions::class.java).also { functions ->
        listOf("safetyPlanSync", "encryptionSwitches").forEach { name ->
            val callable = mock(HttpsCallableReference::class.java)
            `when`(functions.getHttpsCallable(name)).thenReturn(callable)
            `when`(callable.call(org.mockito.ArgumentMatchers.any())).thenAnswer { call ->
                val data = if (name == "encryptionSwitches") mapOf("encryptPlans" to encryptPlans)
                else save(call.getArgument<Any>(0) as Map<*, *>)
                // The SDK exposes the payload as a JVM field and keeps this constructor internal to Kotlin.
                Tasks.forResult(HttpsCallableResult::class.java.getConstructor(Any::class.java).newInstance(data))
            }
        }
    }
    private val firestore = mock(FirebaseFirestore::class.java).also { firestore ->
        val collection = mock(CollectionReference::class.java)
        `when`(firestore.collection("accountKeyDirectories")).thenReturn(collection)
        keysets.forEach { (uid, keyset) ->
            val document = mock(DocumentReference::class.java)
            `when`(collection.document(uid)).thenReturn(document)
            `when`(document.get(Source.SERVER)).thenAnswer {
                directoryReads++
                val row = mock(DocumentSnapshot::class.java)
                `when`(row.exists()).thenReturn(uid !in withoutDirectory)
                `when`(row.getString("keyId")).thenReturn(keyset.keyId)
                `when`(row.getLong("epoch")).thenReturn(keyset.epoch)
                `when`(row.getString("publicKey"))
                    .thenReturn(Base64.getEncoder().encodeToString(keyset.publicKey.encoded))
                Tasks.forResult(row)
            }
        }
    }

    private fun newPins() = mutableMapOf<String, String>().let { KeyPins(it::get) { uid, raw -> it[uid] = raw } }

    // Each instance is another device: it keeps its own switch answer and upkeep memory.
    private fun device(
        pins: KeyPins = newPins(),
    ) = SafetyPlanSealing(
        functions, firestore, signedIn = { viewer }, pins = { pins },
        keys = { keyReads++; keysets[viewer].takeIf { unlocked } },
        state = SafetyPlanSealingState(), clock = { 0L },
    )

    /** Saves changes the way the server does for text it cannot read. */
    private fun save(request: Map<*, *>): Map<String, Any> {
        sent += request
        check(!failVerified || "verified" !in request) { "offline" }
        val conflicts = mutableListOf<String>()
        (request["changes"] as List<*>).map { it as Map<*, *> }.forEach { change ->
            val key = change["key"] as String
            val value = change["value"] as String
            val old = stored[key]
            val refused = !SafetyPlanSeal.isSealed(value) && SafetyPlanSeal.isSealed(old?.get("value") as? String ?: "")
            if (!refused && old?.get("mutationId") == change["mutationId"]) return@forEach
            val revision = (old?.get("revision") as? Long) ?: 0L
            if (refused || revision != (change["revision"] as Number).toLong()) {
                conflicts += key
                if (viewer != "owner" && change["deviceMerges"] != true) {
                    proposals[key] = mapOf("value" to value, "mutationId" to (change["mutationId"] as String))
                }
                return@forEach
            }
            if (old != null && SafetyPlanSeal.isSealed(value) &&
                !SafetyPlanSeal.isSealed(old["value"] as String)
            ) readable[key] = mapOf("value" to old.getValue("value"), "revision" to revision + 1)
            stored[key] = buildMap {
                put("value", value)
                put("revision", revision + 1)
                put("mutationId", change["mutationId"] as String)
                change["attachmentIds"]?.let { put("attachmentIds", it) }
                change["empty"]?.let { put("empty", it) }
            }
        }
        return buildMap {
            put("plan", planRow())
            put("conflicts", conflicts)
            if (request["readableCopies"] == true) put("readableCopies", readable.toMap())
        }
    }

    private fun planRow(): Map<String, Any> = mapOf(
        "ownerUid" to "owner", "fields" to stored.toMap(), "safeContactUids" to contacts,
        "staffUid" to assigned, "consultationRequested" to assigned.isNotEmpty(), "pendingConflicts" to proposals.toMap(),
    )

    private suspend fun view(): SafetyPlan =
        openSafetyPlan(SafetyPlan.fromJson(JSONObject(planRow()))) { keysets[viewer].takeIf { unlocked } }
            // As the phone keeps it: nothing the server holds is an unsent edit.
            .let { plan -> plan.copy(fields = plan.fields.mapValues { it.value.copy(mutationId = null) }) }

    private fun open(uid: String, value: String = storedValue(), key: String = KEY) =
        SafetyPlanSeal.open(value, "owner", key, keysets.getValue(uid))

    private fun storedValue(key: String = KEY) = stored.getValue(key)["value"] as String

    private fun list(vararg rows: Pair<String, String>) =
        writeSafetyChecklist(rows.map { SafetyChecklistItem(it.first, it.second) })

    private fun texts(value: String?) = readSafetyChecklist(value.orEmpty()).map { it.text }.toSet()

    private fun start() {
        stored[KEY] = mapOf(
            "value" to writeSafetyChecklist(
                listOf(SafetyChecklistItem("a", "Passport", attachmentIds = listOf("file", "gone"),
                    excludedAttachmentIds = listOf("gone"))),
            ),
            "revision" to 1L,
        )
    }

    private fun SafetyPlan.draft(value: String, key: String = KEY) =
        copy(fields = fields + (key to fields.getValue(key).edit(value, "writer", viewer)))

    private fun changes() = sent.flatMap { it["changes"] as? List<*> ?: emptyList<Any>() }.map { it as Map<*, *> }

    @Test fun switchOffSendsTheSameRequestAsBefore() = runBlocking<Unit> {
        encryptPlans = false
        start()
        val draft = view().draft(list("a" to "Edited"))
        val remote = device().send(draft, mapOf("defaults" to mapOf(KEY to "starter")))
        device().keepSealed(remote, emptySet())

        assertEquals(1, sent.size)
        assertEquals(setOf("ownerUid", "changes", "defaults"), sent.single().keys)
        assertEquals(mapOf(KEY to "starter"), sent.single()["defaults"])
        assertEquals(
            setOf("key", "value", "revision", "mutationId", "baseValue", "writerId", "clientSequence"),
            changes().single().keys,
        )
        assertEquals(list("a" to "Edited"), storedValue())
        assertEquals(0, directoryReads)
        assertEquals(0, keyReads)
    }

    @Test fun encryptsForTheReadersPublishesFileIdsAndConfirmsTheCopy() = runBlocking<Unit> {
        start()
        stored[OTHER] = mapOf("value" to writeSafetyChecklist(emptyList()), "revision" to 1L)
        val result = device().keepSealed(view(), emptySet())

        assertTrue(SafetyPlanSeal.isSealed(storedValue()))
        assertEquals(setOf("Passport"), texts(open("friend")))
        assertEquals(setOf("Passport"), texts(open("owner")))
        assertNull(open("staff"))
        assertEquals(listOf("file"), stored.getValue(KEY)["attachmentIds"])
        assertEquals(false, stored.getValue(KEY)["empty"])
        assertEquals(true, stored.getValue(OTHER)["empty"])
        assertTrue(result.fields.getValue(KEY).sealed)
        assertEquals(
            listOf(mapOf("key" to KEY, "revision" to 2L), mapOf("key" to OTHER, "revision" to 2L)),
            sent.last()["verified"],
        )
        // Uploaded first, then downloaded by a request of its own.
        assertEquals(3, sent.size)
        assertFalse("readableCopies" in sent[0])
        assertEquals(emptyList<Any>(), sent[1]["changes"])
        assertEquals(true, sent[1]["readableCopies"])
    }

    @Test fun nothingCountsAsCheckedUntilTheServerHasRecordedIt() = runBlocking<Unit> {
        start()
        val phone = device()
        failVerified = true
        phone.keepSealed(view(), emptySet())
        failVerified = false
        sent.clear()

        phone.keepSealed(view(), emptySet())

        assertEquals(listOf(mapOf("key" to KEY, "revision" to 2L)), sent.last()["verified"])
    }

    @Test fun nothingIsUploadedThatDoesNotOpenAgain() = runBlocking<Unit> {
        start()
        // The directory names a public key that does not belong to the key this phone holds.
        val held = keysets.getValue("owner")
        val wrong = UnlockedAccountKeyset("owner", held.keyId, 1, held.publicKey, keysets.getValue("friend").privateKey)
        val phone = SafetyPlanSealing(
            functions, firestore, signedIn = { viewer }, keys = { wrong }, pins = { newPins() },
            state = SafetyPlanSealingState(), clock = { 0L },
        )
        val plan = view()

        phone.keepSealed(plan, emptySet())
        val result = runCatching { phone.send(plan.draft(list("a" to "Edited")), emptyMap()) }

        assertTrue(result.isFailure)
        assertTrue(sent.isEmpty())
    }

    @Test fun anEncryptedPlanSendsNoDefaults() = runBlocking<Unit> {
        start()
        device().send(view().draft(list("a" to "Edited")), mapOf("defaults" to mapOf(OTHER to "My sister's house")))
        device().send(view().draft(list("a" to "Again")), mapOf("defaults" to mapOf(OTHER to "My sister's house")))

        assertEquals(listOf(emptyMap<String, String>(), emptyMap()), sent.map { it["defaults"] })
        assertFalse(stored.containsKey(OTHER))
    }

    @Test fun anEditSurvivesEncryptionThatOnlyChangedTheRevision() = runBlocking<Unit> {
        stored[KEY] = mapOf("value" to "Free text", "revision" to 1L)
        val stale = view()
        device().keepSealed(view(), emptySet())
        val draft = stale.draft("Newer free text").let { plan ->
            plan.copy(fields = plan.fields.mapValues { it.value.copy(sealed = true) })
        }

        device().send(draft, emptyMap())

        assertEquals("Newer free text", open("owner"))
    }

    @Test fun emptyTextOpensAgain() {
        val keyset = keysets.getValue("owner")
        val reader = SealReader(
            "owner", keyset.keyId, 1, Base64.getEncoder().encodeToString(keyset.publicKey.encoded),
        )
        assertEquals("", open("owner", SafetyPlanSeal.seal("", "owner", KEY, listOf(reader))))
    }

    @Test fun aDraftOverTextThisPhoneCannotOpenIsKeptButNeitherSentNorCopiedAsCurrent() {
        val draft = SafetyField("My edit", 2, mutationId = "m", sealed = true)
        val local = SafetyPlan("owner", fields = mapOf(KEY to draft))
        val remote = SafetyPlan(
            "owner", fields = mapOf(KEY to SafetyField("", 3, mutationId = "other", sealed = true, locked = true)),
        )

        val merged = mergeSafetyPlan(local, local, remote).fields.getValue(KEY)

        assertEquals("My edit", merged.value)
        assertTrue(merged.locked)
        val copy = emergencyPlanCopy(remote, local)
        assertFalse(copy.complete)
        assertEquals(KEY, JSONObject(copy.json).getJSONArray("locked").getString(0))
    }

    @Test fun wrapsANewKeyWhenAReaderIsAssignedOrRemoved() = runBlocking<Unit> {
        start()
        val phone = device()
        phone.keepSealed(view(), emptySet())
        val first = storedValue()
        assertFalse(view().hasNewReaders())

        assigned = "staff"
        contacts = emptyList()
        assertTrue(view().hasNewReaders())
        phone.keepSealed(view(), emptySet())

        assertNotEquals(first, storedValue())
        assertEquals(setOf("Passport"), texts(open("staff")))
        assertNull(open("friend"))
    }

    @Test fun nothingIsEncryptedWhileAReaderOrTheOwnerHasNoKey() = runBlocking<Unit> {
        start()
        for (missing in listOf("friend", "owner")) {
            withoutDirectory.clear()
            withoutDirectory += missing
            device().keepSealed(view(), emptySet())
            device().send(view().draft(list("a" to "Kept for $missing")), emptyMap())
            assertEquals(list("a" to "Kept for $missing"), storedValue())
        }
    }

    @Test fun aSaveIsNotSentReadableWhileAChangeWaitsAndAReaderHasNoKey() = runBlocking<Unit> {
        start()
        val pins = newPins()
        val friend = keysets.getValue("friend")
        pins.apply("owner", listOf(SealReader(
            "friend", "earlier", 1, Base64.getEncoder().encodeToString(friend.publicKey.encoded),
        )))
        assigned = "staff"
        withoutDirectory += "staff"

        val result = runCatching { device(pins).send(view().draft(list("a" to "Secret")), emptyMap()) }

        assertTrue(result.isFailure)
        assertTrue(sent.isEmpty())
    }

    @Test fun aLockedPhoneLooksForTheKeysOnceForOneSave() = runBlocking<Unit> {
        start()
        device().keepSealed(view(), emptySet())
        val draft = view().draft(list("a" to "Edited"))
        unlocked = false
        keyReads = 0

        assertTrue(runCatching { device().send(draft, emptyMap()) }.isFailure)
        assertEquals(1, keyReads)
    }

    @Test fun mergesIndependentEditsOnThisDeviceWithoutSendingReadableText() = runBlocking<Unit> {
        start()
        device().keepSealed(view(), emptySet())
        val stale = view()
        device().send(view().draft(list("a" to "Passport", "b" to "Theirs")), emptyMap())
        sent.clear()
        // An encrypted section stays encrypted when the switch is turned off again.
        encryptPlans = false
        val result = device().send(stale.draft(list("a" to "Mine secret")), mapOf("defaults" to emptyMap<String, String>()))

        assertEquals(setOf("Mine secret", "Theirs"), texts(open("owner")))
        assertEquals(setOf("Mine secret", "Theirs"), texts(result.fields.getValue(KEY).value))
        assertFalse(sent.toString().contains("Mine secret"))
        assertTrue(changes().all { SafetyPlanSeal.isSealed(it["value"] as String) && "baseValue" !in it })
    }

    @Test fun theOwnerChoosesBetweenTwoVersionsAndStaffLeaveAProposal() = runBlocking<Unit> {
        start()
        assigned = "staff"
        device().keepSealed(view(), emptySet())
        val stale = view()
        device().send(view().draft(list("a" to "Theirs")), emptyMap())
        val current = storedValue()

        val mine = stale.draft(list("a" to "Mine"))
        val remote = device().send(mine, emptyMap())
        assertEquals(current, storedValue())
        val merged = mergeSafetyPlan(mine, mine, remote).fields.getValue(KEY)
        assertEquals(setOf("Mine"), texts(merged.value))
        assertEquals(setOf("Theirs"), texts(merged.conflictValue))

        viewer = "staff"
        sent.clear()
        val staff = stale.copy(readerUids = listOf("owner", "friend", "staff")).draft(list("a" to "Staff"))
        device().send(staff, mapOf("changedOnly" to true), changedOnly = true)
        assertEquals(current, storedValue())
        val proposal = changes().last()
        assertFalse("deviceMerges" in proposal)
        assertEquals(setOf("Staff"), texts(open("owner", proposal["value"] as String)))
        assertTrue(proposals.containsKey(KEY))
    }

    @Test fun staffDoNotSaveWithoutTheListOfReaders() = runBlocking<Unit> {
        start()
        assigned = "staff"
        device().keepSealed(view(), emptySet())
        viewer = "staff"
        sent.clear()

        val result = runCatching { device().send(view().draft(list("a" to "Staff")), emptyMap()) }

        assertTrue(result.isFailure)
        assertTrue(sent.isEmpty())
    }

    @Test fun aSectionThisPhoneCannotOpenIsNeverWritten() = runBlocking<Unit> {
        start()
        device().keepSealed(view(), emptySet())
        val sealed = storedValue()
        unlocked = false
        sent.clear()
        assigned = "staff"
        val locked = view()
        assertTrue(locked.fields.getValue(KEY).locked)

        device().keepSealed(locked, emptySet())
        // Not even an edit left over from before the section was locked.
        val draft = locked.fields.getValue(KEY).copy(mutationId = "left-over")
        device().send(locked.copy(fields = locked.fields + (KEY to draft)), emptyMap())

        assertTrue(changes().isEmpty())
        assertEquals(sealed, storedValue())
    }

    @Test fun aLockedSectionIsNotTakenForAnUnsentEdit() {
        val local = SafetyPlan("owner", fields = mapOf(KEY to SafetyField("Seen before", 2, sealed = true)))
        val cloud = SafetyField("", 3, mutationId = "server", sealed = true, locked = true)
        val merged = mergeSafetyPlan(local, local, SafetyPlan("owner", fields = mapOf(KEY to cloud)))

        assertFalse(merged.pending)
        assertTrue(merged.fields.getValue(KEY).locked)
        assertEquals("Seen before", merged.fields.getValue(KEY).value)
    }

    @Test fun aDraftIsNeverTurnedBackIntoReadableTextByAnOlderSnapshot() {
        val field = SafetyField("Mine", 3, mutationId = "m", baseValue = "Base", sealed = true)
        val local = SafetyPlan("owner", fields = mapOf(KEY to field))
        val older = SafetyPlan("owner", fields = mapOf(KEY to SafetyField("Old", 2)))
        assertTrue(mergeSafetyPlan(local, local, older).fields.getValue(KEY).sealed)

        // The server has this edit, although the answer cannot be opened here.
        val answer = SafetyPlan(
            "owner", fields = mapOf(KEY to SafetyField("", 4, mutationId = "m", sealed = true, locked = true)),
        )
        val merged = mergeSafetyPlan(local, local, answer)
        assertFalse(merged.pending)
        assertEquals("Mine", merged.fields.getValue(KEY).value)
        assertTrue(merged.fields.getValue(KEY).locked)
    }
}
