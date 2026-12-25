// Tests photo and video capture in the shared safe-app camera.
package com.olive.app

import android.Manifest
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.DpRect
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.olive.app.ui.users.shared.navigation.SafePage
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraUiTest : OliveUiTestBase() {
    // Checks the embedded camera captures photos and videos for private review step with the test's sample data.
    @Test
    fun embeddedCameraCapturesPhotosAndVideosForPrivateReview() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName,
            Manifest.permission.CAMERA
        )
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName,
            Manifest.permission.RECORD_AUDIO
        )
        register()
        unlock()
        compose.runOnIdle {
            ViewModelProvider(compose.activity)[SessionViewModel::class.java].navigation.openSafePage(
                SafePage.Camera
            )
        }
        waitFor("camera_screen")
        val camera = compose.onNodeWithTag("camera_screen").getUnclippedBoundsInRoot()
        val exit = compose.onNodeWithTag("quick_exit").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(exit.bottom <= camera.bottom && exit.right - exit.left < camera.right - camera.left)
        // Every capture control ends above the bottom-end Quick Exit, so nothing sits under it.
        listOf("camera_mode_photo", "camera_mode_video", "camera_mode_document", "camera_shutter", "camera_flip")
            .forEach { assertAboveQuickExit(it, exit) }
        waitFor("camera_ready")
        compose.onNodeWithTag("camera_flip").assertIsDisplayed().performClick()
        waitFor("camera_ready")
        compose.onNodeWithTag("camera_shutter").assertIsDisplayed().performClick()
        waitFor("camera_save")
        compose.onNodeWithTag("camera_save").assertIsDisplayed()
        assertAboveQuickExit("camera_save", exit)
        assertAboveQuickExit("camera_retake", exit)
        compose.onNodeWithTag("camera_retake").performClick()
        waitFor("camera_ready")
        compose.onNodeWithTag("camera_mode_video").performClick()
        compose.onNodeWithTag("camera_shutter").performClick()
        waitFor("camera_recording_active")
        assertAboveQuickExit("camera_shutter", exit)
        Thread.sleep(3_000)
        compose.onNodeWithTag("camera_shutter").performClick()
        waitFor("camera_save")
        compose.onNodeWithTag("camera_save").assertIsDisplayed()
        assertAboveQuickExit("camera_save", exit)
        compose.onNodeWithTag("camera_retake").performClick()
        waitFor("camera_ready")

        compose.onNodeWithTag("camera_mode_document").performClick()
        compose.onNodeWithTag("camera_shutter").performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("camera_save").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("camera_save").performClick()
        waitFor("camera_upload_error")
        assertAboveQuickExit("camera_upload_error", exit)
        assertAboveQuickExit("camera_retake", exit)
        compose.onNodeWithTag("camera_retake").performClick()
        compose.onNodeWithTag("camera_upload_error").assertDoesNotExist()
    }

    /**
     * Fails when the control is not fully displayed or when any part of it sits at or below the top of Quick Exit.
     *
     * @param tag Test tag of the control.
     * @param exit Bounds of Quick Exit in the window.
     */
    private fun assertAboveQuickExit(tag: String, exit: DpRect) {
        val control = compose.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("$tag sits under Quick Exit", control.bottom <= exit.top)
    }
}
