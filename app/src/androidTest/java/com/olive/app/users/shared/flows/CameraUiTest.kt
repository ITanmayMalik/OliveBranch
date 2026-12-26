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
        // Quick Exit shares the shutter row, opposite the flip button, and covers no capture control.
        listOf("camera_mode_photo", "camera_mode_video", "camera_mode_document", "camera_shutter", "camera_flip")
            .forEach { assertClearOfQuickExit(it, exit) }
        val shutter = compose.onNodeWithTag("camera_shutter").getUnclippedBoundsInRoot()
        val flip = compose.onNodeWithTag("camera_flip").getUnclippedBoundsInRoot()
        assertTrue("Flip and Quick Exit sit on opposite sides of the shutter",
            (flip.right <= shutter.left && exit.left >= shutter.right) ||
                (flip.left >= shutter.right && exit.right <= shutter.left))
        assertTrue("Quick Exit is in the shutter row", exit.top < shutter.bottom && exit.bottom > shutter.top)
        waitFor("camera_ready")
        compose.onNodeWithTag("camera_flip").assertIsDisplayed().performClick()
        waitFor("camera_ready")
        compose.onNodeWithTag("camera_shutter").assertIsDisplayed().performClick()
        waitFor("camera_save")
        compose.onNodeWithTag("camera_save").assertIsDisplayed()
        assertClearOfQuickExit("camera_save", quickExitBounds())
        assertClearOfQuickExit("camera_retake", quickExitBounds())
        compose.onNodeWithTag("camera_retake").performClick()
        waitFor("camera_ready")
        compose.onNodeWithTag("camera_mode_video").performClick()
        compose.onNodeWithTag("camera_shutter").performClick()
        waitFor("camera_recording_active")
        assertClearOfQuickExit("camera_shutter", quickExitBounds())
        Thread.sleep(3_000)
        compose.onNodeWithTag("camera_shutter").performClick()
        waitFor("camera_save")
        compose.onNodeWithTag("camera_save").assertIsDisplayed()
        assertClearOfQuickExit("camera_save", quickExitBounds())
        compose.onNodeWithTag("camera_retake").performClick()
        waitFor("camera_ready")

        compose.onNodeWithTag("camera_mode_document").performClick()
        compose.onNodeWithTag("camera_shutter").performClick()
        compose.waitUntil(60_000) { compose.onAllNodesWithTag("camera_save").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("camera_save").performClick()
        waitFor("camera_upload_error")
        assertClearOfQuickExit("camera_upload_error", quickExitBounds())
        assertClearOfQuickExit("camera_retake", quickExitBounds())
        compose.onNodeWithTag("camera_retake").performClick()
        compose.onNodeWithTag("camera_upload_error").assertDoesNotExist()
    }

    /** Where Quick Exit is now. It moves between the capture row and the review buttons. */
    private fun quickExitBounds() = compose.onNodeWithTag("quick_exit").assertIsDisplayed().getUnclippedBoundsInRoot()

    /**
     * Fails when the control is not fully displayed or when any part of it sits under Quick Exit.
     *
     * @param tag Test tag of the control.
     * @param exit Bounds of Quick Exit in the window.
     */
    private fun assertClearOfQuickExit(tag: String, exit: DpRect) {
        val control = compose.onNodeWithTag(tag).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(
            "$tag sits under Quick Exit",
            control.bottom <= exit.top || control.top >= exit.bottom ||
                control.right <= exit.left || control.left >= exit.right,
        )
    }
}
