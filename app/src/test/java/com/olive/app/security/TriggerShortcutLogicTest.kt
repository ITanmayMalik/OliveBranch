// Checks when the quick trigger answer may be trusted. TriggerShortcutTest covers the real phone keystore.
package com.olive.app.security

import android.app.Application
import android.content.Context
import com.olive.app.support.TestAndroidKeyStore
import java.security.KeyStore
import java.security.SecureRandom
import java.security.Security
import java.security.spec.AlgorithmParameterSpec
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val STORE = "AndroidKeyStore"
private const val FILE = "olive_cover_search"

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class TriggerShortcutLogicTest {
    /** The shared test keystore only makes AES keys, so this adds the signing key the shortcut asks for. */
    class SigningKeyGenerator : KeyGeneratorSpi() {
        override fun engineInit(random: SecureRandom?) = Unit
        override fun engineInit(keysize: Int, random: SecureRandom?) = Unit
        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) = Unit
        override fun engineGenerateKey(): SecretKey {
            val key = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "HmacSHA256")
            KeyStore.getInstance(STORE).apply { load(null) }.setKeyEntry(FILE, key, null, null)
            return key
        }
    }

    private val app: Application = RuntimeEnvironment.getApplication()
    private val saved get() = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private var keys: AutoCloseable? = null

    @Before
    fun installKeys() {
        Security.removeProvider(STORE)
        keys = TestAndroidKeyStore.install()
        Security.getProvider(STORE).put("KeyGenerator.HmacSHA256", SigningKeyGenerator::class.java.name)
        TriggerShortcut.attach(app)
    }

    @After
    fun removeKeys() {
        keys?.close()
    }

    @Test
    fun onlyTheRememberedWordWithItsOwnVerifierMatches() {
        assertFalse(TriggerShortcut.matches("moongarden", "verifier"))
        TriggerShortcut.remember("moongarden", "verifier")
        assertTrue(TriggerShortcut.matches("moongarden", "verifier"))
        assertFalse(TriggerShortcut.matches("moongardens", "verifier"))
        assertFalse(TriggerShortcut.matches("", "verifier"))
        // Another enrollment stores another verifier, so the old answer must not carry over.
        assertFalse(TriggerShortcut.matches("moongarden", "other verifier"))
    }

    @Test
    fun aNewTriggerReplacesTheEarlierOne() {
        TriggerShortcut.remember("moongarden", "first")
        TriggerShortcut.remember("rainyday", "second")
        assertTrue(TriggerShortcut.matches("rainyday", "second"))
        assertFalse(TriggerShortcut.matches("moongarden", "first"))
    }

    @Test
    fun theSavedTagNeverHoldsTheWordItself() {
        TriggerShortcut.remember("moongarden", "verifier")
        assertTrue(saved.all.isNotEmpty())
        assertFalse(saved.all.toString().contains("moongarden"))
    }

    @Test
    fun aDamagedTagOrALostKeyFallsBackToTheSlowCheck() {
        TriggerShortcut.remember("moongarden", "verifier")
        val tag = checkNotNull(saved.getString("tag", null))
        saved.edit().putString("tag", "not base64 %%").commit()
        assertFalse(TriggerShortcut.matches("moongarden", "verifier"))
        saved.edit().putString("tag", tag).commit()
        assertTrue(TriggerShortcut.matches("moongarden", "verifier"))
        KeyStore.getInstance(STORE).apply { load(null) }.deleteEntry(FILE)
        assertFalse(TriggerShortcut.matches("moongarden", "verifier"))
    }

    @Test
    fun aPhoneWithoutAKeystoreStaysSlowButStillKnowsTheTrigger() {
        Security.removeProvider(STORE)
        val verifier = InputPolicy.triggerHash("Moon Garden")
        assertNull(saved.getString("tag", null))
        assertFalse(InputPolicy.recognisesTrigger("moon garden", verifier))
        assertTrue(InputPolicy.matchesTrigger("moon garden", verifier))
    }

    @Test
    fun capitalsAndSpacesDoNotMatterButTooShortOrBlankInputIsRefused() {
        val verifier = InputPolicy.triggerHash("Moon Garden")
        assertTrue(InputPolicy.recognisesTrigger("  MOON garden ", verifier))
        assertFalse(InputPolicy.recognisesTrigger("mo", verifier))
        assertFalse(InputPolicy.recognisesTrigger("moon garden", ""))
    }
}
