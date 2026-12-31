package com.olive.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PrivateLeftoversTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun startupDeletesLeftoverCapturesDocumentsAndReportsOnly() {
        val folders = listOf("captured-media", "profile-photo-capture", "opened-documents", "emergency-reports")
        val private = folders.map {
            File(folder.newFolder(it), "left.bin").apply { writeText("private") }
        }
        val other = File(folder.newFolder("other"), "keep.bin").apply { writeText("keep") }

        deletePrivateLeftovers(folder.root)

        private.forEach { assertFalse(it.path, it.exists()) }
        assertTrue(other.exists())
    }
}
