// Phone specific parts of the helper model: device check, network rules, HTTPS and the runtime.
package com.olive.app.data.helper

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Process
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import okhttp3.OkHttpClient
import okhttp3.Request

private const val MODEL_URL =
    "https://huggingface.co/litert-community/Qwen3-0.6B-int4/resolve/" +
        "677c3daa175e7950962460ef052355a7f92e3049/qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm"
private const val MODEL_SHA256 = "2df6821ec12702dafd33915e7a1a1adc7c4b053f3672fd9555dfaf3a114c4139"

/** Rounded up, so the free space check errs on the safe side. */
private const val MODEL_EXPECTED_BYTES = 365L * 1000 * 1000

/** Phones sold as 4 GB report a little less than that. */
private const val MINIMUM_RAM_BYTES = 3_500_000_000L

/** Builds the real environment. Nothing native is loaded and nothing is downloaded here. */
internal fun androidHelperModelEnvironment(context: Context): HelperModelEnvironment {
    val app = context.applicationContext ?: context
    return HelperModelEnvironment(
        supported = supportsHelperModel(app),
        modelDir = File(app.noBackupFilesDir, "resources"),
        cacheDir = File(app.cacheDir, "resources"),
        source = httpsHelperModelSource(),
        sha256 = MODEL_SHA256,
        expectedBytes = MODEL_EXPECTED_BYTES,
        usableSpace = { app.noBackupFilesDir.usableSpace },
        networkAllowed = { allowMetered -> helperNetworkAllowed(app, allowMetered) },
        loader = ::LiteRtHelperRuntime,
    )
}

private fun supportsHelperModel(context: Context): Boolean {
    if (!Process.is64Bit()) return false
    if (Build.SUPPORTED_64_BIT_ABIS.none { it == "arm64-v8a" || it == "x86_64" }) return false
    val manager = context.getSystemService(ActivityManager::class.java) ?: return false
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    return memory.totalMem >= MINIMUM_RAM_BYTES
}

private fun helperNetworkAllowed(context: Context, allowMetered: Boolean): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        (allowMetered || !manager.isActiveNetworkMetered)
}

/** Anonymous HTTPS request: no account, cookies, device details or app name. */
private fun httpsHelperModelSource(): HelperModelSource {
    val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followSslRedirects(false)
            .build()
    }
    return HelperModelSource { offset ->
        val request = Request.Builder()
            .url(MODEL_URL)
            .header("User-Agent", "Mozilla/5.0")
            // Byte ranges only line up when the body is not compressed.
            .header("Accept-Encoding", "identity")
            .apply { if (offset > 0) header("Range", "bytes=$offset-") }
            .build()
        val call = client.newCall(request)
        val response = call.execute()
        if (!response.request.url.isHttps) {
            response.close()
            throw IOException("Insecure download address")
        }
        val body = response.body
        HelperModelResponse(
            code = response.code,
            contentRange = response.header("Content-Range"),
            contentLength = body.contentLength(),
            body = body.byteStream(),
            onClose = {
                // Cancel first so closing does not wait to drain the rest of a large body.
                call.cancel()
                runCatching { response.close() }
            },
        )
    }
}

/** A loaded model that can start independent conversations. */
internal interface HelperRuntime {
    fun open(systemInstruction: String): HelperChat
    fun close()
}

/** One question and its answer, streamed as pieces of text. */
internal interface HelperChat {
    fun send(prompt: String): Flow<String>
    fun cancel()
    fun close()
}

private const val MAXIMUM_REPLY_TOKENS = 220

/** LiteRT-LM on the CPU. Construction is slow and must happen off the main thread. */
private class LiteRtHelperRuntime(modelPath: String, cacheDir: String) : HelperRuntime {
    private val engine = Engine(EngineConfig(modelPath = modelPath, backend = Backend.CPU(), cacheDir = cacheDir))

    init {
        engine.initialize()
    }

    override fun open(systemInstruction: String): HelperChat = LiteRtHelperChat(
        engine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(systemInstruction),
                samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.3),
                maxOutputToken = MAXIMUM_REPLY_TOKENS,
            ),
        ),
    )

    override fun close() = engine.close()
}

private class LiteRtHelperChat(private val conversation: Conversation) : HelperChat {
    override fun send(prompt: String): Flow<String> = conversation.sendMessageStream(prompt).map { it.toString() }

    override fun cancel() = conversation.cancelProcess()

    override fun close() = conversation.close()
}
