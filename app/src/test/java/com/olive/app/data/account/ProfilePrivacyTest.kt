package com.olive.app.data.account

import com.olive.app.security.UnlockedAccountKeyset
import java.security.KeyPairGenerator
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProfilePrivacyTest {
    private val uid = "owner"
    private val keyset = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair().let {
        UnlockedAccountKeyset(uid, UUID.randomUUID().toString(), 1, it.public, it.private)
    }
    private val profile = UserProfile(
        username = "user_one", abuserName = "Sam", address = DeliveryAddress(line1 = "1 Elm", city = "Ottawa"),
    )

    @Test
    fun privateFieldsAreOnlyEverStoredEncrypted() {
        val (stored, mark) = prepareProfile(profile, null, uid, keyset)
        assertEquals(MARK_LOCKED, mark)
        assertEquals("", stored.abuserName)
        assertEquals("", stored.address.line1)
        assertEquals("Ottawa", stored.address.city)
        assertFalse(stored.toJson().toString().contains("Sam"))
        assertEquals("Sam", openProfile(stored, uid, keyset).abuserName)
        assertTrue(openProfile(stored, uid, null).privateLocked)
        // A form filled while locked does not erase what it could not show.
        val blind = UserProfile(username = "user_one", privateLocked = true)
        val (saved, _) = prepareProfile(blind, stored, uid, keyset)
        assertEquals("Sam", openProfile(saved, uid, keyset).abuserName)
    }

    @Test
    fun withoutTheKeyPrivateDetailsWaitAndTheRestIsStillSaved() {
        assertThrows(IllegalStateException::class.java) { prepareProfile(profile, null, uid, null) }
        val public = UserProfile(username = "user_one", language = "French")
        assertEquals(MARK_CLEAN, prepareProfile(public, null, uid, null).second)
        val (stored, _) = prepareProfile(profile, null, uid, keyset)
        val (kept, mark) = prepareProfile(public, stored, uid, null)
        assertEquals(MARK_LOCKED, mark)
        assertEquals(stored.encryptedPrivate, kept.encryptedPrivate)
    }

    @Test
    fun aNewerCopyThatCannotBeOpenedKeepsWhatThePhoneAlreadyHad() {
        val kept = UserProfile(username = "user_one", privateLocked = true).keepingPrivate(profile)
        assertEquals("Sam", kept.abuserName)
        assertFalse(profile.toJson().has("privateLocked"))
    }
}
