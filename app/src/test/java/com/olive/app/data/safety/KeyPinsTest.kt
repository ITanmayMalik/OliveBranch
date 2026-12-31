package com.olive.app.data.safety

import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyPairGenerator
import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Public key pinning (issue #32). Web KeyPins.test.ts checks the same rules. */
class KeyPinsTest {
    private val stored = mutableMapOf<String, String>()
    private val pins = KeyPins(stored::get) { viewer, value -> stored[viewer] = value }

    private fun reader(publicKey: String, uid: String = "friend", keyId: String = publicKey) =
        SealReader(uid, keyId, 1, publicKey)

    @Test
    fun remembersTheFirstKeyUntilANewOneIsAccepted() {
        assertEquals(listOf(reader("old")), pins.apply("me", listOf(reader("old"))).readers)

        val changed = pins.apply("me", listOf(reader("new")))
        assertEquals(listOf(reader("old")), changed.readers)
        assertEquals(mapOf("friend" to reader("new")), changed.changed)
        assertEquals(listOf(reader("new")), pins.pending("me"))

        pins.accept("me", reader("new"))
        assertTrue(pins.pending("me").isEmpty())
        assertEquals(listOf(reader("new")), pins.apply("me", listOf(reader("new"))).readers)
    }

    @Test
    fun noticesAnotherPublicKeyUnderTheSameIdAndOnlyAcceptsTheOneShown() {
        pins.apply("me", listOf(reader("old", keyId = "id")))
        assertTrue("friend" in pins.apply("me", listOf(reader("second", keyId = "id"))).changed)
        pins.apply("me", listOf(reader("third", keyId = "id")))

        pins.accept("me", reader("second", keyId = "id"))

        assertEquals(listOf(reader("third", keyId = "id")), pins.pending("me"))
        pins.apply("me", listOf(reader("old", keyId = "id")))
        assertTrue(pins.pending("me").isEmpty())
    }

    @Test
    fun doesNotAskAboutANewKeyOfOnesOwnThatIsUnlockedHere() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val own = UnlockedAccountKeyset("me", "new", 1, pair.public, pair.private)
        pins.apply("me", listOf(reader("old", "me")))

        val real = reader(Base64.getEncoder().encodeToString(pair.public.encoded), "me", "new")
        val fake = reader("substituted", "me", "new")
        val rejected = pins.apply("me", listOf(fake), own)
        assertEquals(listOf(reader("old", "me")), rejected.readers)
        assertEquals(mapOf("me" to fake), rejected.changed)
        assertTrue(pins.apply("me", listOf(real), own).changed.isEmpty())
        assertEquals(listOf(real), pins.apply("me", listOf(real)).readers)
        assertFalse(pins.apply("me", listOf(reader("other", "me")), own).changed.isEmpty())
    }

    @Test
    fun aWrapperAcceptedOnAnotherDeviceIsNotUndone() {
        pins.apply("me", listOf(reader("old")))
        val changed = pins.apply("me", listOf(reader("new")))

        assertTrue(changed.covers(listOf("friend:old:1")))
        assertTrue(changed.covers(listOf("friend:new:1")))
        assertFalse(changed.covers(listOf("friend:third:1")))
        assertFalse(changed.covers(emptyList()))
    }

    @Test
    fun metadataChangesRemainPendingAndCannotBeAcceptedFromAStaleWarning() {
        val original = reader("key")
        pins.apply("me", listOf(original))
        val renamed = original.copy(keyId = "another")
        assertEquals(listOf(original), pins.apply("me", listOf(renamed)).readers)
        val shown = pins.pending("me").single()
        val later = original.copy(epoch = 2)
        assertEquals(listOf(original), pins.apply("me", listOf(later)).readers)
        assertFalse(pins.accept("me", shown))
        assertEquals(listOf(later), pins.pending("me"))
    }

    @Test
    fun onlyAnOwnChangeRequiresFetchingKeys() = runBlocking<Unit> {
        var calls = 0
        val fetch: suspend () -> UnlockedAccountKeyset? = { calls++; null }
        val own = reader("mine", "me")
        pins.forPlan("me", listOf(own, reader("old")), null, fetch)
        val waiting = pins.forPlan("me", listOf(own, reader("new")), null, fetch)
        assertEquals(0, calls)
        assertTrue(waiting.canSealEdits(complete = true))
        assertTrue(runCatching { waiting.canSealEdits(complete = false) }.isFailure)
        assertEquals(listOf(own, reader("old")), waiting.readers)
        pins.forPlan("me", listOf(reader("reset", "me")), null, fetch)
        assertEquals(1, calls)
    }

    @Test
    fun brokenRecordsAndReadFailuresNeverRestoreFirstUseTrust() {
        for (raw in listOf("{", "[]", "null", "{} trailing", """{"friend":{}}""",
            """{"friend":{"keyId":"id","epoch":1,"publicKey":"a","pending":{}}}""")) {
            stored["me"] = raw
            assertTrue(runCatching { pins.apply("me", listOf(reader("new"))) }.isFailure)
            assertTrue(pins.pending("me").isEmpty())
            pins.note("me", listOf(reader("new")))
            assertEquals(raw, stored["me"])
        }
        stored.clear()
        pins.apply("me", listOf(reader("old")))
        val failing = KeyPins({ error("unavailable") }) { uid, value -> stored[uid] = value }
        assertTrue(runCatching { failing.apply("me", listOf(reader("new"))) }.isFailure)
        assertEquals(listOf(reader("old")), pins.apply("me", listOf(reader("new"))).readers)
    }

    @Test
    fun recordingSosRecipientsNeverThrows() {
        val broken = KeyPins({ error("no storage") }) { _, _ -> error("no storage") }

        broken.note("me", listOf(reader("old")))
    }
}
