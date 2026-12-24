// State changes of the helper model with a fake phone, download and runtime.
package com.olive.app.data.helper

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HelperModelStateTest {
    @get:Rule val folder = TemporaryFolder()

    private val data = "model".toByteArray()
    private var closedChats = 0

    private val chat = object : HelperChat {
        override fun send(prompt: String): Flow<String> = flowOf("Hel", "lo")
        override fun cancel() = Unit
        override fun close() { closedChats++ }
    }

    private fun model(
        supported: Boolean = true,
        loader: (String, String) -> HelperRuntime = { _, _ ->
            object : HelperRuntime {
                override fun open(systemInstruction: String) = chat
                override fun close() = Unit
            }
        },
    ) = HelperModel(
        HelperModelEnvironment(
            supported = supported,
            modelDir = File(folder.root, "model"),
            cacheDir = File(folder.root, "cache"),
            source = { HelperModelResponse(200, null, data.size.toLong(), data.inputStream()) },
            sha256 = MessageDigest.getInstance("SHA-256").digest(data)
                .joinToString("") { "%02x".format(it.toInt() and 255) },
            expectedBytes = data.size.toLong(),
            usableSpace = { Long.MAX_VALUE },
            networkAllowed = { true },
            loader = loader,
        ),
    )

    private suspend fun HelperModel.await(wanted: HelperModelState) {
        withTimeout(5_000) { state.first { it == wanted } }
    }

    @Test fun unsupportedPhonesStayUnsupported() {
        val model = model(supported = false)
        model.download(allowMetered = true)
        assertEquals(HelperModelState.Unsupported, model.state.value)
    }

    @Test fun downloadThenAnswerThenDelete() = runBlocking {
        val model = model()
        assertEquals(HelperModelState.NotInstalled, model.state.value)
        model.download(allowMetered = false)
        model.await(HelperModelState.Ready)
        assertEquals("Hello", model.reply("Hi?", "Facts", "en").toList().last())
        assertEquals(1, closedChats)
        model.delete()
        model.await(HelperModelState.NotInstalled)
        model.close()
    }

    @Test fun loadFailureIsReportedWithoutCrashing() = runBlocking {
        val model = model(loader = { _, _ -> throw UnsatisfiedLinkError("missing") })
        model.download(allowMetered = false)
        model.await(HelperModelState.Ready)
        val result = runCatching { model.reply("Hi?", "Facts", "en").toList() }
        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(HelperModelState.Failed(HelperModelState.Reason.LOAD), model.state.value)
    }
}
