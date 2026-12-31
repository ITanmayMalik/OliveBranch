package com.olive.app.security

import android.app.Application
import com.olive.app.support.TestAndroidKeyStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EncryptedVaultSharedFileTest {
    @Test
    fun aWriteIsSeenByAnotherInstanceEvenWhenTheFileTimeDoesNotChange() = TestAndroidKeyStore.install().use {
        val app: Application = RuntimeEnvironment.getApplication()
        val writer = EncryptedVault(app, "shared-test")
        val reader = EncryptedVault(app, "shared-test")
        val file = File(app.noBackupFilesDir, "olive-shared-test.vault")
        writer.update { it.put("value", 1) }
        assertEquals(1, reader.read().getInt("value"))
        val written = file.lastModified()

        writer.update { it.put("value", 2) }
        file.setLastModified(written)

        assertEquals(2, reader.read().getInt("value"))
    }
}
