package com.olive.app.data.safety

import com.olive.app.security.SealReader
import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyPairGenerator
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
        assertEquals(listOf(KeyChange("friend", "new")), pins.pending("me"))

        pins.accept("me", KeyChange("friend", "new"))
        assertTrue(pins.pending("me").isEmpty())
        assertEquals(listOf(reader("new")), pins.apply("me", listOf(reader("new"))).readers)
    }

    @Test
    fun noticesAnotherPublicKeyUnderTheSameIdAndOnlyAcceptsTheOneShown() {
        pins.apply("me", listOf(reader("old", keyId = "id")))
        assertTrue("friend" in pins.apply("me", listOf(reader("second", keyId = "id"))).changed)
        pins.apply("me", listOf(reader("third", keyId = "id")))

        pins.accept("me", KeyChange("friend", "second"))

        assertEquals(listOf(KeyChange("friend", "third")), pins.pending("me"))
        pins.apply("me", listOf(reader("old", keyId = "id")))
        assertTrue(pins.pending("me").isEmpty())
    }

    @Test
    fun doesNotAskAboutANewKeyOfOnesOwnThatIsUnlockedHere() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val own = UnlockedAccountKeyset("me", "new", 1, pair.public, pair.private)
        pins.apply("me", listOf(reader("old", "me")))

        assertTrue(pins.apply("me", listOf(reader("new", "me")), own).changed.isEmpty())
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
    fun recordingSosRecipientsNeverThrows() {
        val broken = KeyPins({ error("no storage") }) { _, _ -> error("no storage") }

        broken.note("me", listOf(reader("old")))
    }
}
