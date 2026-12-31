package com.olive.app.data.safety

import com.olive.app.security.SafetyPlanSeal
import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    @Test fun opensTheFixtureSharedWithTheWeb() {
        assertEquals(fixture.getString("text"), SafetyPlanSeal.open(value, owner, section, keyset))
        assertNull(SafetyPlanSeal.open(value, "someone-else", section, keyset))
        assertNull(SafetyPlanSeal.open(value, owner, "backup_destination", keyset))
        assertNull(SafetyPlanSeal.open(value, owner, section, keyset.copy(accountId = "friend")))
        assertNull(SafetyPlanSeal.open("Readable text", owner, section, keyset))
    }

    @Test fun aReadablePlanNeverLooksForKeys() = runBlocking<Unit> {
        val plan = SafetyPlan(owner, fields = mapOf(section to SafetyField("Readable", 1)))
        assertSame(plan, openSafetyPlan(plan) { error("Keys must not be read") })
    }

    @Test fun marksOpenedAndLockedSections() = runBlocking<Unit> {
        val plan = SafetyPlan(owner, fields = mapOf(section to SafetyField(value, 2)))
        val opened = openSafetyPlan(plan) { keyset }.fields.getValue(section)
        assertEquals(SafetyField(fixture.getString("text"), 2, sealed = true), opened)
        val locked = openSafetyPlan(plan) { null }.fields.getValue(section)
        assertEquals(SafetyField("", 2, sealed = true, locked = true), locked)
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
