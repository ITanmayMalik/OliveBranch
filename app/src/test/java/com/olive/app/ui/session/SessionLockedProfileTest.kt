package com.olive.app.ui.session

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestore
import com.olive.app.data.account.*
import com.olive.app.security.AccountKeysetEnvelope
import com.olive.app.security.AccountRecoveryKey
import com.olive.app.security.OpaquePasswordRecoveryEnvelope
import com.olive.app.support.FirestoreTestDriver
import com.olive.app.support.SessionRuntimeFixture
import com.olive.app.ui.users.shared.navigation.SessionScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

/** An SOS report is made from the profile saved on the phone, so its private details must be there (issue #70). */
@RunWith(RobolectricTestRunner::class)
class SessionLockedProfileTest {
    private val uid = "owner"
    private val password = "Secret!1234"
    private val identity = AccountIdentity(uid, "fixture_owner")
    private val opened = UserProfile(
        "fixture_owner", "Synthetic owner", "", "Sam", "2000-01-01", "English", "", "Edmonton", "",
        contacts = listOf(SafeContact(name = "Ana", details = "555 0100")),
        address = DeliveryAddress(line1 = "1 Elm", city = "Edmonton"),
    )
    private val locked = opened.copy(
        abuserName = "", contacts = emptyList(), address = DeliveryAddress(city = "Edmonton"), privateLocked = true,
    )
    private val key = AccountRecoveryKey.generate()
    private val keyset = AccountKeysetEnvelope.create(uid, key)

    private fun recovery(works: Boolean): OpaqueRecoveryRepository {
        val export = ByteArray(32) { 5 }
        val envelope = OpaquePasswordRecoveryEnvelope.create(
            accountId = uid, opaqueRecordId = "rec_1234567890abcdef", exportKey = export.copyOf(), recoveryKey = key,
        )
        return OpaqueRecoveryRepository(
            callable = AccountRecoveryCallable { name, _ ->
                if (!works) error("Synthetic recovery failure")
                if (name == "opaqueRecoveryBeginUnlock") mapOf("sessionId" to "sess_1", "loginResponse" to "login")
                else mapOf("envelope" to envelope.toMap())
            },
            authenticator = AccountRecoveryAuthenticator { _, _ -> },
            opaqueClient = object : OpaqueClientProtocol {
                override suspend fun startRegistration(password: String) = error("Unused")
                override suspend fun finishRegistration(state: String, response: String, password: String) =
                    error("Unused")
                override suspend fun startLogin(password: String) = OpaqueClientProtocol.LoginStart("state", "req")
                override suspend fun finishLogin(state: String, response: String, password: String) =
                    OpaqueClientProtocol.LoginFinish("finish", export.copyOf())
            },
        )
    }

    private suspend fun fixture(keyWorks: Boolean = true): SessionRuntimeFixture {
        val keysets = mock(AccountKeysetRepository::class.java)
        `when`(keysets.isPasswordRecoveryEnrolled(uid)).thenReturn(true)
        `when`(keysets.fetch(uid)).thenReturn(keyset)
        return SessionRuntimeFixture(
            accountKeysetsOverride = keysets, opaqueRecoveryOverride = recovery(keyWorks),
        ).also { f ->
            `when`(f.accounts.authenticate(identity.username, password, AccountRole.USER)).thenReturn(identity)
            // As in the real repository, the details open only once this phone has the account key.
            `when`(f.accounts.profile(identity)).thenAnswer {
                if (f.runtime.accountKeysets.read(uid) != null) opened else locked
            }
        }
    }

    private suspend fun signIn(f: SessionRuntimeFixture) {
        f.runtime.enrollment = null
        f.runtime.state.screen = SessionScreen.ReturningCredentials
        f.runtime.accountSignIn.authenticate(identity.username, password, create = false)
        f.await { !f.runtime.state.busy }
        assertEquals(SessionScreen.TriggerSetup, f.runtime.state.screen)
    }

    private fun enroll(f: SessionRuntimeFixture, profile: UserProfile) {
        f.runtime.enrollment = f.runtime.store.enroll(identity, profile, "123456")
    }

    @Test
    fun signingInOnANewPhoneSavesThePrivateDetails() = runBlocking<Unit> {
        fixture().use { f ->
            signIn(f)
            enroll(f, checkNotNull(f.runtime.pendingProfile))
            val saved = f.runtime.store.profile(uid)
            assertEquals(opened.contacts, saved.contacts)
            assertEquals("Sam", saved.abuserName)
            assertEquals("1 Elm", saved.address.line1)
            assertFalse(saved.privateLocked)
        }
    }

    @Test
    fun signInGoesOnWithoutTheKeyAndTheDetailsStayMarkedLocked() = runBlocking<Unit> {
        fixture(keyWorks = false).use { f ->
            signIn(f)
            assertTrue(checkNotNull(f.runtime.pendingProfile).privateLocked)
        }
    }

    @Test
    fun signInGoesOnWhenTheSecondDownloadFails() = runBlocking<Unit> {
        fixture().use { f ->
            `when`(f.accounts.profile(identity)).thenReturn(locked)
                .thenAnswer { throw FirebaseNetworkException("offline") }
            signIn(f)
            assertTrue(checkNotNull(f.runtime.pendingProfile).privateLocked)
        }
    }

    @Test
    fun unlockingTheKeyLaterFillsInTheSavedAndOpenProfile() = runBlocking<Unit> {
        fixture().use { f ->
            enroll(f, locked)
            f.runtime.state.profile = locked
            f.runtime.settings.protectDeviceRecoveryKey(uid, key, keyset, f.runtime.epoch)
            f.await { f.runtime.state.profile?.privateLocked == false }
            assertEquals(opened.contacts, f.runtime.store.profile(uid).contacts)
            assertEquals(opened.contacts, f.runtime.state.profile?.contacts)
            assertEquals("1 Elm", f.runtime.state.deliveryAddress.line1)
        }
    }

    @Test
    fun anEditWaitingForUploadSurvivesTheUnlock() = runBlocking<Unit> {
        fixture().use { f ->
            enroll(f, locked)
            f.runtime.store.cacheProfile(uid, locked.copy(language = "French", abuserName = "Typed"), pending = true)
            f.runtime.settings.protectDeviceRecoveryKey(uid, key, keyset, f.runtime.epoch)
            f.await { !f.runtime.store.profile(uid).privateLocked }
            val saved = f.runtime.store.profile(uid)
            assertEquals("French", saved.language)
            assertEquals("Typed", saved.abuserName)
            assertEquals(opened.contacts, saved.contacts)
            assertTrue(f.runtime.store.pendingSync(uid))
        }
    }

    @Test
    fun anAccountRefreshSavesOpenedDetailsAndNeverReplacesThemWithBlanks() = runBlocking<Unit> {
        fixture().use { f ->
            enroll(f, opened.copy(abuserName = "Old"))
            val db = FirestoreTestDriver()
            `when`(f.accounts.historyRecords(identity)).thenReturn(emptyList())
            mockStatic(FirebaseFirestore::class.java).use { cloud ->
                cloud.`when`<FirebaseFirestore> { FirebaseFirestore.getInstance() }.thenReturn(db.db)
                f.runtime.accountSession.watchAccountChanges(identity)
                db.emit("accountSync/$uid")
                f.await { f.runtime.state.profile != null }
                // No key: the phone keeps what it had, and the mark stops an upload from erasing the account's copy.
                for (kept in listOf(f.runtime.store.profile(uid), checkNotNull(f.runtime.state.profile))) {
                    assertEquals("Old", kept.abuserName)
                    assertEquals(opened.contacts, kept.contacts)
                    assertTrue(kept.privateLocked)
                }
                f.runtime.settings.protectDeviceRecoveryKey(uid, key, keyset, f.runtime.epoch)
                f.await { f.runtime.state.profile?.abuserName == "Sam" }
                assertEquals("Sam", f.runtime.store.profile(uid).abuserName)
                f.runtime.accountSyncSubscription?.close()
            }
        }
    }
}
