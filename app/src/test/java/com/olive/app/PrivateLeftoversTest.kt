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
        val folders = listOf("captured-media", "profile-photo-capture", "opened-documents", "emergency-reports",
            "fitness-scans", "encrypted-media")
        val private = folders.map {
            File(folder.newFolder(it), "left.bin").apply { writeText("private") }
        }
        val other = File(folder.newFolder("other"), "keep.bin").apply { writeText("keep") }

        deletePrivateLeftovers(folder.root)

        private.forEach { assertFalse(it.path, it.exists()) }
        assertTrue(other.exists())
    }

    @Test
    fun startupDeletesUnfinishedCompressionButNeverTheUploadQueue() {
        val noBackup = folder.newFolder("no-backup")
        val unfinished = File(noBackup, "media-preprocess/source.jpg").apply { parentFile!!.mkdirs(); writeText("private") }
        val queued = File(noBackup, "media-outbox/queued.olive").apply { parentFile!!.mkdirs(); writeText("sealed") }

        deletePrivateLeftovers(folder.newFolder("cache"), noBackup)

        assertFalse(unfinished.exists())
        assertTrue(queued.exists())
    }
}
