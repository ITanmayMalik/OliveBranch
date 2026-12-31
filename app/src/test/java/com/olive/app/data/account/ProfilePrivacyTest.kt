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
    private val on = EncryptionSwitches(encryptProfiles = true, now = 1000)

    @Test
    fun readableFieldsGoOnlyAfterAVerifiedCopyHasWaitedAndCleanupIsOn() {
        val (first, mark) = prepareProfile(profile, null, null, uid, on, keyset)
        assertEquals(MARK_COPY, mark)
        assertEquals("Sam", first.abuserName)
        val verified = checkNotNull(verifiedCopy(first, profile, uid, keyset, 1000))
        val later = on.copy(now = 1000 + CLEANUP_WAIT_MS)
        assertFalse(needsUpkeep(verified, MARK_COPY, uid, later, keyset))
        val cleanup = later.copy(cleanupReadable = true, refuseReadable = true)
        val (cleaned, locked) = prepareProfile(profile, verified, MARK_COPY, uid, cleanup, keyset)
        assertEquals(MARK_LOCKED, locked)
        assertEquals("", cleaned.abuserName)
        assertEquals("", cleaned.address.line1)
        assertEquals("Ottawa", cleaned.address.city)
        assertEquals("Sam", openProfile(cleaned, uid, keyset).abuserName)
        assertTrue(openProfile(cleaned, uid, null).privateLocked)
        assertThrows(IllegalStateException::class.java) {
            prepareProfile(profile, cleaned, MARK_LOCKED, uid, cleanup, null)
        }
        // A form filled while locked does not erase what it could not show.
        val blind = UserProfile(username = "user_one", privateLocked = true)
        val (saved, _) = prepareProfile(blind, cleaned, MARK_LOCKED, uid, cleanup, keyset)
        assertEquals("Sam", openProfile(saved, uid, keyset).abuserName)
    }

    @Test
    fun aNewerCopyThatCannotBeOpenedKeepsWhatThePhoneAlreadyHad() {
        val kept = UserProfile(username = "user_one", privateLocked = true).keepingPrivate(profile)
        assertEquals("Sam", kept.abuserName)
        assertFalse(profile.toJson().has("privateLocked"))
    }
}
