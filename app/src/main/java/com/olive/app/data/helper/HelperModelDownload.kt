// Resumable, verified download of the helper model, independent of Android and the HTTP library.
package com.olive.app.data.helper

import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Fetches the model file starting at a byte offset. */
internal fun interface HelperModelSource {
    fun open(offset: Long): HelperModelResponse
}

/** One HTTP answer. Closing it also aborts a read that is still waiting. */
internal class HelperModelResponse(
    val code: Int,
    val contentRange: String?,
    val contentLength: Long,
    val body: InputStream,
    private val onClose: () -> Unit = {},
) : Closeable {
    override fun close() = onClose()
}

/** A download failure with a reason the screen can explain. */
internal class HelperDownloadException(val reason: HelperModelState.Reason, cause: Throwable? = null) :
    Exception(reason.name, cause)

/** What to do with an answer to a ranged request. A [total] of -1 means unknown. */
internal sealed interface RangePlan {
    data class Append(val total: Long) : RangePlan
    data class Restart(val total: Long) : RangePlan
    data object AlreadyComplete : RangePlan
    data object Discard : RangePlan
    data object Reject : RangePlan
}

private val contentRangePattern = Regex("""bytes (\d+)-(\d+)/(\d+)""")

/** Decides how to use a response, never appending bytes that do not continue the saved file. */
internal fun planRange(code: Int, offset: Long, contentRange: String?, contentLength: Long): RangePlan = when (code) {
    200 -> RangePlan.Restart(if (contentLength > 0) contentLength else -1)
    206 -> {
        val values = contentRange?.let { contentRangePattern.matchEntire(it.trim()) }
            ?.groupValues?.drop(1)?.mapNotNull { it.toLongOrNull() }
        if (values != null && values.size == 3 && values[0] == offset && values[1] == values[2] - 1) {
            RangePlan.Append(values[2])
        } else {
            RangePlan.Discard
        }
    }
    416 -> if (offset > 0 && contentRange?.trim() == "bytes */$offset") {
        RangePlan.AlreadyComplete
    } else {
        RangePlan.Discard
    }
    else -> RangePlan.Reject
}

/** Lowercase SHA-256 of a file, stopping early if the caller is cancelled. */
internal suspend fun sha256Of(file: File): String = coroutineScope {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(BUFFER_BYTES)
        while (true) {
            ensureActive()
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

private const val BUFFER_BYTES = 64 * 1024
private const val NETWORK_CHECK_BYTES = 4L * 1024 * 1024

/** Downloads into [partFile] and moves it to [finalFile] only after its checksum matches. */
internal class HelperModelDownloader(
    private val source: HelperModelSource,
    private val partFile: File,
    private val finalFile: File,
    private val sha256: String,
    private val expectedBytes: Long,
    private val usableSpace: () -> Long,
    private val networkAllowed: () -> Boolean,
    private val spareBytes: Long = 200L * 1024 * 1024,
) {
    /** Runs one attempt, resuming any saved part. Throws [HelperDownloadException] on failure. */
    suspend fun run(onProgress: (Float) -> Unit, onVerifying: () -> Unit) {
        // A second pass is only needed when the saved part turns out to be unusable.
        if (!transfer(onProgress) && !transfer(onProgress)) fail(HelperModelState.Reason.NETWORK)
        onVerifying()
        val actual = try {
            sha256Of(partFile)
        } catch (error: IOException) {
            fail(HelperModelState.Reason.STORAGE, error)
        }
        if (actual != sha256) {
            partFile.delete()
            fail(HelperModelState.Reason.CHECKSUM)
        }
        try {
            Files.move(partFile.toPath(), finalFile.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (error: IOException) {
            fail(HelperModelState.Reason.STORAGE, error)
        }
    }

    private suspend fun transfer(onProgress: (Float) -> Unit): Boolean = coroutineScope {
        if (!networkAllowed()) fail(HelperModelState.Reason.NETWORK)
        val offset = partFile.length()
        requireSpace(expectedBytes - offset)
        val response = try {
            source.open(offset)
        } catch (error: IOException) {
            ensureActive()
            fail(HelperModelState.Reason.NETWORK, error)
        }
        // Closing the response is what unblocks a waiting read when the person cancels.
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                response.close()
            }
        }
        try {
            when (val plan = planRange(response.code, offset, response.contentRange, response.contentLength)) {
                RangePlan.AlreadyComplete -> true
                RangePlan.Discard -> {
                    partFile.delete()
                    false
                }
                RangePlan.Reject -> fail(HelperModelState.Reason.NETWORK)
                is RangePlan.Append -> {
                    write(response.body, offset, plan.total, onProgress)
                    true
                }
                is RangePlan.Restart -> {
                    write(response.body, 0, plan.total, onProgress)
                    true
                }
            }
        } finally {
            watcher.cancel()
            response.close()
        }
    }

    private suspend fun write(body: InputStream, start: Long, total: Long, onProgress: (Float) -> Unit) =
        coroutineScope {
            val size = if (total > 0) total else expectedBytes
            // Stops a wrong or hostile server from filling the phone.
            val limit = if (total > 0) total else expectedBytes * 2
            requireSpace(size - start)
            val output = try {
                FileOutputStream(partFile, start > 0)
            } catch (error: IOException) {
                fail(HelperModelState.Reason.STORAGE, error)
            }
            output.use {
                val buffer = ByteArray(BUFFER_BYTES)
                var written = start
                var checkedAt = start
                var reported = -1f
                while (true) {
                    ensureActive()
                    val read = try {
                        body.read(buffer)
                    } catch (error: IOException) {
                        ensureActive()
                        fail(HelperModelState.Reason.NETWORK, error)
                    }
                    if (read < 0) break
                    if (written + read > limit) fail(HelperModelState.Reason.NETWORK)
                    try {
                        output.write(buffer, 0, read)
                    } catch (error: IOException) {
                        fail(HelperModelState.Reason.STORAGE, error)
                    }
                    written += read
                    if (written - checkedAt >= NETWORK_CHECK_BYTES) {
                        checkedAt = written
                        // Wi-Fi can drop to mobile data part way through.
                        if (!networkAllowed()) fail(HelperModelState.Reason.NETWORK)
                    }
                    val fraction = (written.toFloat() / size).coerceIn(0f, 1f)
                    if (fraction - reported >= 0.005f || fraction == 1f && reported < 1f) {
                        reported = fraction
                        onProgress(fraction)
                    }
                }
                // A short file is kept so the next attempt can continue it.
                if (total > 0 && written < total) fail(HelperModelState.Reason.NETWORK)
            }
        }

    private fun requireSpace(remaining: Long) {
        if (usableSpace() < remaining.coerceAtLeast(0) + spareBytes) fail(HelperModelState.Reason.STORAGE)
    }

    private fun fail(reason: HelperModelState.Reason, cause: Throwable? = null): Nothing =
        throw HelperDownloadException(reason, cause)
}
