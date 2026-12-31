package com.olive.app.data.safety

import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPlanOpeningTest {
    private val fixture = JSONObject(
        checkNotNull(javaClass.classLoader?.getResourceAsStream("safety-plan-seal-v1.json")).bufferedReader()
            .use { it.readText() },
    )
    private val owner = fixture.getString("ownerUid")
    private val section = fixture.getString("section")
    private val value = fixture.getString("value")
    private val keyset = KeyFactory.getInstance("RSA").let { factory ->
        fun bytes(name: String) = Base64.getDecoder().decode(fixture.getString(name))
        UnlockedAccountKeyset(
            owner, fixture.getString("keyId"), fixture.getLong("epoch"),
            factory.generatePublic(X509EncodedKeySpec(bytes("publicKey"))),
            factory.generatePrivate(PKCS8EncodedKeySpec(bytes("privateKey"))),
        )
    }

    @Test fun sealedEditsAreRemovedFromReadableDefaultsOnly() {
        val defaults = mapOf(section to "Sensitive edit", "backup_documents" to "Another default")
        val request = mapOf("defaults" to defaults, "changes" to listOf(mapOf("key" to section, "value" to value)))
        val safe = withoutSealedDefaults(request)
        assertEquals(defaults - section, safe["defaults"])
        assertEquals(request["changes"], safe["changes"])
        assertFalse(safe.toString().contains("Sensitive edit"))
        val readable = request + ("changes" to listOf(mapOf("key" to section, "value" to "Readable")))
        assertSame(readable, withoutSealedDefaults(readable))
    }

    @Test fun opensTheFixtureSharedWithTheWeb() {
        assertEquals(fixture.getString("text"), SafetyPlanSeal.open(value, owner, section, keyset))
        assertNull(SafetyPlanSeal.open(value, "someone-else", section, keyset))
        assertNull(SafetyPlanSeal.open(value, owner, "backup_destination", keyset))
        assertNull(SafetyPlanSeal.open(value, owner, section, keyset.copy(accountId = "friend")))
        assertNull(SafetyPlanSeal.open("Readable text", owner, section, keyset))
    }

    @Test fun sealsTextThatItsReaderCanOpen() {
        val reader = SealReader(owner, keyset.keyId, keyset.epoch, fixture.getString("publicKey"))
        val sealed = SafetyPlanSeal.seal("Copy", owner, "emergency_1", listOf(reader))
        assertTrue(SafetyPlanSeal.isSealed(sealed))
        assertEquals("Copy", SafetyPlanSeal.open(sealed, owner, "emergency_1", keyset))
        assertNull(SafetyPlanSeal.open(sealed, owner, "emergency_2", keyset))
    }

    @Test fun aPlanCopyNamesLockedSectionsAndKeepsUnsentEdits() {
        val remote = SafetyPlan(
            owner,
            fields = mapOf(section to SafetyField("", 1, sealed = true, locked = true), "primary_travel" to SafetyField("Bus", 1)),
        )
        val local = SafetyPlan(owner, fields = mapOf("primary_travel" to SafetyField("Train", 1, mutationId = "m")))
        val content = emergencyPlanCopy(remote, local)
        val json = JSONObject(content.json)
        assertFalse(content.complete)
        assertEquals("Train", json.getJSONObject("fields").getString("primary_travel"))
        assertEquals(section, json.getJSONArray("locked").getString(0))
    }

    @Test fun aReadablePlanNeverLooksForKeys() = runBlocking<Unit> {
        val plan = SafetyPlan(owner, fields = mapOf(section to SafetyField("Readable", 1)))
        assertSame(plan, openSafetyPlan(plan) { error("Keys must not be read") })
    }

    @Test fun marksOpenedAndLockedSections() = runBlocking<Unit> {
        val plan = SafetyPlan(owner, fields = mapOf(section to SafetyField(value, 2)))
        val opened = openSafetyPlan(plan) { keyset }.fields.getValue(section)
        assertEquals(
            SafetyField(fixture.getString("text"), 2, sealed = true, sealedFor = sealedForNames(value)),
            opened,
        )
        val locked = openSafetyPlan(plan) { null }.fields.getValue(section)
        assertEquals(
            SafetyField("", 2, sealed = true, locked = true, sealedFor = sealedForNames(value)),
            locked,
        )
    }

    @Test fun aLockedCopyNeverErasesTextOpenedEarlier() {
        val kept = SafetyPlan(owner, fields = mapOf(section to SafetyField("Opened earlier", 2, sealed = true)))
        val locked = SafetyPlan(owner, fields = mapOf(section to SafetyField("", 3, sealed = true, locked = true)))
        assertEquals(
            SafetyField("Opened earlier", 3, sealed = true, locked = true),
            mergeSafetyPlan(kept, kept, locked).fields.getValue(section),
        )
    }
}
