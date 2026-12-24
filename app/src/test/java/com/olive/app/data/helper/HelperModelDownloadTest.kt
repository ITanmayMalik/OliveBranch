// Range handling and verified download of the helper model, using a fake source.
package com.olive.app.data.helper

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HelperModelDownloadTest {
    @get:Rule val folder = TemporaryFolder()

    private val data = ByteArray(200_000) { (it % 251).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(data)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private val offsets = mutableListOf<Long>()

    private val part: File get() = File(folder.root, "model.part")
    private val done: File get() = File(folder.root, "model")

    private fun ranged(bytes: ByteArray = data) = HelperModelSource { offset ->
        offsets += offset
        val rest = bytes.copyOfRange(offset.toInt(), bytes.size)
        HelperModelResponse(
            code = if (offset > 0) 206 else 200,
            contentRange = if (offset > 0) "bytes $offset-${bytes.size - 1}/${bytes.size}" else null,
            contentLength = rest.size.toLong(),
            body = rest.inputStream(),
        )
    }

    private fun failure(
        source: HelperModelSource = ranged(),
        space: Long = Long.MAX_VALUE,
        allowed: Boolean = true,
    ): HelperModelState.Reason? = try {
        runBlocking {
            HelperModelDownloader(source, part, done, hash, data.size.toLong(), { space }, { allowed }, 10L)
                .run(onProgress = {}, onVerifying = {})
        }
        null
    } catch (error: HelperDownloadException) {
        error.reason
    }

    @Test fun planAcceptsOnlyAContinuingRange() {
        assertEquals(RangePlan.Append(10), planRange(206, 4, "bytes 4-9/10", 6))
        assertEquals(RangePlan.Discard, planRange(206, 4, "bytes 0-9/10", 10))
        assertEquals(RangePlan.Discard, planRange(206, 4, null, 6))
        assertEquals(RangePlan.Restart(10), planRange(200, 4, null, 10))
        assertEquals(RangePlan.AlreadyComplete, planRange(416, 10, "bytes */10", 0))
        assertEquals(RangePlan.Discard, planRange(416, 12, "bytes */10", 0))
        assertEquals(RangePlan.Reject, planRange(503, 0, null, 0))
    }

    @Test fun freshDownloadIsMovedIntoPlace() {
        assertEquals(null, failure())
        assertArrayEquals(data, done.readBytes())
        assertFalse(part.exists())
    }

    @Test fun savedPartIsResumed() {
        part.writeBytes(data.copyOfRange(0, 50_000))
        assertEquals(null, failure())
        assertEquals(listOf(50_000L), offsets)
        assertArrayEquals(data, done.readBytes())
    }

    @Test fun serverIgnoringTheRangeStartsOver() {
        part.writeBytes(ByteArray(50))
        val whole = HelperModelSource { HelperModelResponse(200, null, data.size.toLong(), data.inputStream()) }
        assertEquals(null, failure(whole))
        assertArrayEquals(data, done.readBytes())
    }

    @Test fun wrongContentIsDiscarded() {
        assertEquals(HelperModelState.Reason.CHECKSUM, failure(ranged(ByteArray(data.size))))
        assertFalse(part.exists())
        assertFalse(done.exists())
    }

    @Test fun cutOffDownloadKeepsThePart() {
        val short = HelperModelSource {
            HelperModelResponse(200, null, data.size.toLong(), data.copyOfRange(0, 1_000).inputStream())
        }
        assertEquals(HelperModelState.Reason.NETWORK, failure(short))
        assertEquals(1_000L, part.length())
        assertFalse(done.exists())
    }

    @Test fun connectionErrorIsANetworkFailure() {
        assertEquals(HelperModelState.Reason.NETWORK, failure(HelperModelSource { throw IOException("offline") }))
    }

    @Test fun lowSpaceOrMeteredNetworkNeverMakesARequest() {
        assertEquals(HelperModelState.Reason.STORAGE, failure(space = 1_000L))
        assertEquals(HelperModelState.Reason.NETWORK, failure(allowed = false))
        assertEquals(emptyList<Long>(), offsets)
    }
}
