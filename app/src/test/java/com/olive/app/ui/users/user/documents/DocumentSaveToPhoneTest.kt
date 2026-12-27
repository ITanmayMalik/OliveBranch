// Saving a readable copy: the phone file is written or cleaned up, and every picker outcome is reported.
package com.olive.app.ui.users.user.documents

import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import com.olive.app.R
import com.olive.app.data.safety.SafetyDocument
import com.olive.app.support.OliveUiTestHost
import com.olive.app.support.UiSessionHandle
import com.olive.app.support.createUiTestSession
import java.io.File
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "w412dp-h915dp")
class DocumentSaveToPhoneTest {
    @get:Rule val compose = createComposeRule()

    private val context get() = RuntimeEnvironment.getApplication()
    private val document = SafetyDocument("doc", "owner", "path", "lease.pdf", "application/pdf", listOf("owner"))
    private val place = Uri.parse("content://olive.test.documents/saved")

    /** Stands in for the phone's document provider, backed by one real file. */
    class FakeDocuments : ContentProvider() {
        lateinit var file: File
        val deleted = mutableListOf<Uri>()
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            if (method == "android:deleteDocument") deleted += extras!!.getParcelable("uri", Uri::class.java)!!
            return Bundle()
        }
        override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private fun provider(contents: String): FakeDocuments {
        val provider = Robolectric.buildContentProvider(FakeDocuments::class.java).create("olive.test.documents").get()
        provider.file = File.createTempFile("synthetic-place-", ".pdf", context.cacheDir).apply { writeText(contents) }
        return provider
    }

    private fun source(contents: String) =
        File.createTempFile("synthetic-source-", ".pdf", context.cacheDir).apply { writeText(contents) }

    @Test
    fun theCopyReplacesTheOldContentsOfTheChosenFile() {
        val provider = provider("a much longer earlier file")
        PhoneDocumentCopyTarget(context).write(source("readable"), place)
        assertEquals("readable", provider.file.readText())
        assertTrue(provider.deleted.isEmpty())
    }

    @Test
    fun aFailedCopyRemovesTheHalfWrittenFile() {
        val provider = provider("")
        val missing = File(context.cacheDir, "synthetic-missing.pdf")
        assertThrows(FileNotFoundException::class.java) { PhoneDocumentCopyTarget(context).write(missing, place) }
        assertEquals(listOf(place), provider.deleted)
    }

    @Test
    fun onlyAnEmptyPickedFileIsDiscarded() {
        val provider = provider("the user's own file")
        val target = PhoneDocumentCopyTarget(context)
        target.discardEmpty(place)
        assertTrue(provider.deleted.isEmpty())
        provider.file.writeText("")
        target.discardEmpty(place)
        assertEquals(listOf(place), provider.deleted)
    }

    @Test
    fun suggestedTypeDropsParametersAndFallsBackWhenBlank() {
        val typed = saveDocumentIntent(document.copy(mimeType = "text/plain; charset=utf-8"))
        assertEquals("text/plain", typed.type)
        assertEquals("application/octet-stream", saveDocumentIntent(document.copy(mimeType = " ")).type)
    }

    @Test
    fun theResultCanOnlyBeDismissedOnceTheWorkHasFinished() {
        var message by mutableStateOf(DocumentMessage("Working", busy = true))
        var dismissed = 0
        compose.setContent { OliveUiTestHost { DocumentMessageNotice(message, { dismissed++ }) } }
        compose.onNodeWithText(context.getString(R.string.ok)).assertDoesNotExist()
        compose.runOnIdle { message = DocumentMessage("Done") }
        compose.onNodeWithText("Done").assertExists()
        compose.onNodeWithText(context.getString(R.string.ok)).performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    /** Runs the saver with a picker that answers through [answer] and confirms the warning. */
    private fun pick(
        answer: ActivityResultRegistry.(Int, Intent) -> Unit,
        before: (UiSessionHandle) -> Unit = {},
        check: (UiSessionHandle, List<DocumentMessage>) -> Unit,
    ) {
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) = answer(requestCode, input as Intent)
            }
        }
        createUiTestSession(localMode = true).use { handle ->
            val messages = mutableListOf<DocumentMessage>()
            var save: (SafetyDocument) -> Unit = {}
            compose.setContent {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                    OliveUiTestHost { save = rememberDocumentSaver(handle.session) { messages += it } }
                }
            }
            before(handle)
            compose.runOnIdle { save(document) }
            compose.onNodeWithTag("document_save_confirm").performClick()
            compose.waitForIdle()
            check(handle, messages)
        }
    }

    @Test
    fun cancellingThePickerReportsNothing() = pick(
        answer = { code, _ -> dispatchResult(code, Activity.RESULT_CANCELED, null) },
    ) { _, messages -> assertTrue(messages.isEmpty()) }

    @Test
    fun aPhoneWithoutAPickerSaysSoAndReleasesTheExemption() = pick(
        answer = { _, _ -> throw ActivityNotFoundException("synthetic") },
    ) { handle, messages ->
        assertEquals(listOf(DocumentMessage(context.getString(R.string.ft_picker_failed), failed = true)), messages)
        assertFalse(handle.session.safeSystemActivityOpen)
    }

    @Test
    fun nothingOpensWhileAnotherSystemScreenIsAlreadyOpen() {
        var launches = 0
        pick(
            answer = { _, _ -> launches++ },
            before = { it.session.beginSafeSystemActivity() },
        ) { _, messages ->
            assertEquals(0, launches)
            assertEquals(listOf(DocumentMessage(context.getString(R.string.docs_v4_save_failed), failed = true)), messages)
        }
    }

    @Test
    fun aPickedPlaceShowsProgressThenTheFailureForAnUnavailableDocument() {
        var title: String? = null
        pick(
            answer = { code, input ->
                title = input.getStringExtra(Intent.EXTRA_TITLE)
                dispatchResult(code, Activity.RESULT_OK, Intent().setData(Uri.parse("content://fixture/saved")))
            },
        ) { _, messages ->
            compose.waitUntil(5_000) { messages.size == 2 }
            assertEquals("lease.pdf", title)
            assertEquals(DocumentMessage(context.getString(R.string.docs_v4_saving), busy = true), messages[0])
            assertTrue(messages[1].failed)
            assertFalse(messages[1].busy)
            assertTrue(messages[1].text.startsWith(context.getString(R.string.docs_v4_save_failed)))
        }
    }
}
