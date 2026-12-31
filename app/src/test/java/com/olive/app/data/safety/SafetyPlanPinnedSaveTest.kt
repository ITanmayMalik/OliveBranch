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
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.*
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SafetyPlanPinnedSaveTest {
    @Test
    fun mixedSaveUsesOneLookupAndNeverSendsReadableDraftsInDefaults() = runBlocking<Unit> {
        val functions = mock(FirebaseFunctions::class.java)
        val firestore = mock(FirebaseFirestore::class.java)
        val directory = mock(CollectionReference::class.java)
        `when`(firestore.collection("accountKeyDirectories")).thenReturn(directory)
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val id = UUID.randomUUID().toString()
        val own = UnlockedAccountKeyset("owner", id, 1, pair.public, pair.private)
        val owner = SealReader("owner", id, 1, Base64.getEncoder().encodeToString(pair.public.encoded))
        val friend = owner.copy(uid = "friend")
        val storage = mutableMapOf<String, String>()
        val pins = KeyPins(storage::get) { uid, raw -> storage[uid] = raw }
        pins.apply("owner", listOf(owner, friend))
        val docs = listOf(owner, friend.copy(epoch = 2)).map { reader ->
            val doc = mock(DocumentReference::class.java)
            val row = mock(DocumentSnapshot::class.java)
            `when`(directory.document(reader.uid)).thenReturn(doc)
            `when`(doc.get(Source.SERVER)).thenReturn(Tasks.forResult(row))
            `when`(row.exists()).thenReturn(true)
            `when`(row.getString("keyId")).thenReturn(reader.keyId)
            `when`(row.getLong("epoch")).thenReturn(reader.epoch)
            `when`(row.getString("publicKey")).thenReturn(reader.publicKey)
            doc
        }
        var lookups = 0
        val sealing = SafetyPlanSealing(functions, firestore, { "owner" }, { lookups++; own }, { pins })
        val fields = mapOf(
            "primary_documents" to SafetyField("Secret edit", 1, mutationId = "a", sealed = true),
            "primary_travel" to SafetyField("Secret route", 0, mutationId = "b", baseValue = "Secret base"),
        )
        val plan = SafetyPlan("owner", fields = fields, safeContactUids = listOf("friend"))
        fun result(data: Any) = Tasks.forResult(HttpsCallableResult::class.java.getConstructor(Any::class.java).newInstance(data))
        val switches = mock(HttpsCallableReference::class.java)
        `when`(functions.getHttpsCallable("encryptionSwitches")).thenReturn(switches)
        `when`(switches.call(emptyMap<String, Any>())).thenReturn(result(mapOf("encryptPlans" to true)))
        val sync = mock(HttpsCallableReference::class.java)
        `when`(functions.getHttpsCallable("safetyPlanSync")).thenReturn(sync)
        `when`(sync.call(any())).thenAnswer { invocation ->
            assertEquals(1, lookups)
            val request = invocation.getArgument<Map<String, Any>>(0)
            assertFalse(request.toString().contains("Secret"))
            val changes = request.getValue("changes") as List<*>
            assertEquals(2, changes.size)
            for (entry in changes) {
                val change = entry as Map<*, *>
                val section = change["key"] as String
                val value = change["value"] as String
                assertEquals(fields.getValue(section).value, SafetyPlanSeal.open(value, "owner", section, own))
                assertTrue("friend:$id:1" in sealedForNames(value))
            }
            result(mapOf("plan" to mapOf("ownerUid" to "owner", "fields" to emptyMap<String, Any>())))
        }
        sealing.send(plan, mapOf("defaults" to mapOf("primary_travel" to "Secret route")))
        verify(sync).call(any())
        docs.forEach { verify(it).get(Source.SERVER) }
        assertEquals(listOf(friend.copy(epoch = 2)), pins.pending("owner"))
    }
}
