package com.olive.app.ui.users.shared.onboarding

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import com.olive.app.data.account.AccountRole
import com.olive.app.data.account.ProfilePhotoStore
import com.olive.app.security.JsonVault
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.createUiTestSession
import com.olive.app.ui.users.shared.navigation.SessionScreen
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.ByteArrayOutputStream
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class ProfilePhotoUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class MemoryVault : JsonVault {
        private var value = JSONObject()
        override fun read() = JSONObject(value.toString())
        override fun update(change: (JSONObject) -> Unit) { value = read().also(change) }
        override fun clear() { value = JSONObject() }
    }

    /** Answers the system photo picker straight away with one picture. */
    private val pickerOwner = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, Uri.parse("content://test/photo"))
            }
        }
    }

    private val store = ProfilePhotoStore(MemoryVault())

    private fun picture(): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 85, it)
    }.toByteArray()

    private fun show(session: SessionViewModel, prepare: (Uri) -> ByteArray) {
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides pickerOwner) {
                OliveUiTestHost { ProfilePhotoSection(session, "owner", "Alex Rivera", store, prepare) }
            }
        }
        compose.waitForIdle()
    }

    private fun withSession(block: (SessionViewModel) -> Unit) =
        createUiTestSession(role = AccountRole.USER, screen = SessionScreen.ProfileSetup).use { block(it.session) }

    @Test
    fun skippingKeepsTheLettersAndSavesNothing() = withSession { session ->
        show(session) { picture() }
        compose.onNodeWithTag("profile_photo_letters").assertExists()
        compose.onNodeWithTag("profile_photo_remove").assertDoesNotExist()
        assertNull(store.read("owner"))
    }

    @Test
    fun aPickedPictureIsSavedAndCanBeRemoved() = withSession { session ->
        show(session) { picture() }
        compose.onNodeWithTag("profile_photo_edit").performClick()
        compose.onNodeWithTag("profile_photo_choose").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("profile_photo_image"), 5_000)
        assertNotNull(store.read("owner"))
        assertFalse(session.externalFilePickerOpen)

        compose.onNodeWithTag("profile_photo_edit").performClick()
        compose.onNodeWithTag("profile_photo_remove").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("profile_photo_letters"), 5_000)
        assertNull(store.read("owner"))
    }

    @Test
    fun aPictureThatCannotBeProcessedKeepsTheLetters() = withSession { session ->
        show(session) { error("unreadable picture") }
        compose.onNodeWithTag("profile_photo_edit").performClick()
        compose.onNodeWithTag("profile_photo_choose").performClick()
        compose.waitUntilAtLeastOneExists(hasTestTag("profile_photo_failed"), 5_000)
        // The raw exception text is never shown.
        compose.onNodeWithText("unreadable picture", substring = true).assertDoesNotExist()
        compose.onNodeWithTag("profile_photo_letters").assertExists()
        assertNull(store.read("owner"))
        assertFalse(session.externalFilePickerOpen)
    }
}
