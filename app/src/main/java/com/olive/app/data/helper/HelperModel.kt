// Optional on-device helper model: what the helper screen sees and calls.
package com.olive.app.data.helper

import android.content.Context
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Approximate download size shown before the person agrees to it. */
internal const val HELPER_MODEL_BYTES_LABEL_MB = 347

/** Where the optional helper model currently stands on this phone. */
internal sealed interface HelperModelState {
    data object Unsupported : HelperModelState
    data object NotInstalled : HelperModelState
    data class Downloading(val fraction: Float) : HelperModelState
    data object Verifying : HelperModelState
    data object Ready : HelperModelState
    data class Failed(val reason: Reason) : HelperModelState

    /** Why the model could not be downloaded or used. */
    enum class Reason { NETWORK, STORAGE, CHECKSUM, LOAD }
}

/** Downloads, verifies, runs and removes the helper model. Questions are never stored or logged. */
internal class HelperModel(private val environment: HelperModelEnvironment) {
    constructor(context: Context) : this(androidHelperModelEnvironment(context))

    private val modelFile = File(environment.modelDir, MODEL_FILE_NAME)
    private val partFile = File(environment.modelDir, "$MODEL_FILE_NAME.part")
    private val loadMarker = File(environment.modelDir, "pack-01.lock")

    // Never cancelled: cleanup launched by close() and delete() has to finish.
    private val scope = CoroutineScope(SupervisorJob() + environment.io)
    private val engineLock = Mutex()
    private val chatGuard = Any()
    private val stopCount = AtomicInteger()
    private var runtime: HelperRuntime? = null
    private var activeChat: HelperChat? = null
    private var downloadJob: Job? = null
    private var removalJob: Job? = null

    @Volatile private var closed = false

    private val mutableState = MutableStateFlow(initialState())
    val state: StateFlow<HelperModelState> = mutableState.asStateFlow()

    /** Starts or resumes the download. Only call this after the person asked for it. */
    @Synchronized
    fun download(allowMetered: Boolean) {
        if (closed || !environment.supported || downloadJob?.isActive == true) return
        val removal = removalJob
        mutableState.value = HelperModelState.Downloading(0f)
        downloadJob = scope.launch {
            val job = coroutineContext.job
            removal?.join()
            try {
                downloadLock.withLock { install(allowMetered) { publish(job, it) } }
                publish(job, HelperModelState.Ready)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: HelperDownloadException) {
                publish(job, HelperModelState.Failed(failure.reason))
            } catch (_: Exception) {
                publish(job, HelperModelState.Failed(HelperModelState.Reason.NETWORK))
            }
        }
    }

    /** Pauses the download; the part already received is kept for next time. */
    @Synchronized
    fun cancelDownload() {
        val job = downloadJob ?: return
        if (!job.isActive) return
        downloadJob = null
        job.cancel()
        mutableState.value = HelperModelState.NotInstalled
    }

    /** Removes the model, any partial download and the runtime's cache. */
    @Synchronized
    fun delete() {
        if (!environment.supported) return
        stop()
        downloadJob?.cancel()
        downloadJob = null
        mutableState.value = HelperModelState.NotInstalled
        removalJob = scope.launch {
            downloadLock.withLock {
                engineLock.withLock {
                    closeRuntime()
                    modelFile.delete()
                    partFile.delete()
                    loadMarker.delete()
                    environment.cacheDir.deleteRecursively()
                }
            }
        }
    }

    /**
     * Answers one question from [facts] only, with no memory of earlier questions.
     * Emits the whole answer so far each time, and throws if the model cannot answer.
     *
     * @param general Whether an everyday question may be answered from general knowledge as well.
     */
    fun reply(question: String, facts: String, languageTag: String, general: Boolean = false): Flow<String> {
        val stopsBefore = stopCount.get()
        return flow {
            engineLock.withLock {
                val loaded = loadRuntime()
                if (stopCount.get() != stopsBefore) return@withLock
                val chat = loaded.open(helperSystemInstruction(languageTag, general))
                val chunks = Channel<String>(Channel.UNLIMITED)
                var generation: Deferred<Result<Unit>>? = null
                try {
                    synchronized(chatGuard) { activeChat = chat }
                    // Runs outside the collector so a cancelled reply can wait for native work to end.
                    val running = scope.async(environment.compute) {
                        runCatching { chat.send(helperPrompt(question, facts)).collect { chunks.trySend(it) } }
                            .also { chunks.close() }
                    }
                    generation = running
                    val answer = StringBuilder()
                    for (chunk in chunks) {
                        if (stopCount.get() != stopsBefore) break
                        answer.append(chunk)
                        val shown = cleanHelperReply(answer.toString(), general)
                        if (shown.isNotEmpty()) emit(shown)
                    }
                    if (stopCount.get() == stopsBefore) {
                        running.await().onFailure { throw IllegalStateException("The helper could not answer.", it) }
                    }
                } finally {
                    withContext(NonCancellable) { finish(chat, generation) }
                }
            }
        }.buffer(Channel.CONFLATED).flowOn(environment.compute)
    }

    /** Stops the answer being written, keeping what was already shown. */
    fun stop() {
        stopCount.incrementAndGet()
        synchronized(chatGuard) { activeChat?.let { runCatching { it.cancel() } } }
    }

    /** Releases memory held by the model. An unfinished download can be resumed later. */
    @Synchronized
    fun close() {
        closed = true
        stop()
        downloadJob?.cancel()
        downloadJob = null
        scope.launch { engineLock.withLock { closeRuntime() } }
    }

    private suspend fun install(allowMetered: Boolean, publish: (HelperModelState) -> Unit) {
        environment.modelDir.mkdirs()
        if (modelFile.isFile) {
            // A repeat request after a load failure checks whether the saved file was damaged.
            publish(HelperModelState.Verifying)
            if (sha256Of(modelFile) == environment.sha256) {
                loadMarker.delete()
                return
            }
            modelFile.delete()
        }
        HelperModelDownloader(
            source = environment.source,
            partFile = partFile,
            finalFile = modelFile,
            sha256 = environment.sha256,
            expectedBytes = environment.expectedBytes,
            usableSpace = environment.usableSpace,
            networkAllowed = { environment.networkAllowed(allowMetered) },
        ).run(
            onProgress = { publish(HelperModelState.Downloading(it)) },
            onVerifying = { publish(HelperModelState.Verifying) },
        )
        loadMarker.delete()
    }

    /** Loads the model on first use. Must be called while holding [engineLock]. */
    private fun loadRuntime(): HelperRuntime {
        check(!closed && environment.supported) { "The helper is not available." }
        check(modelFile.isFile) { "The helper model is not installed." }
        runtime?.let { return it }
        check(!crashedWhileLoading()) { "The helper model could not be loaded." }
        loading.set(true)
        try {
            // A native crash cannot be caught, so the marker stops it from repeating on the next visit.
            loadMarker.createNewFile()
            environment.cacheDir.mkdirs()
            val loaded = environment.loader(modelFile.absolutePath, environment.cacheDir.absolutePath)
            runtime = loaded
            mutableState.value = HelperModelState.Ready
            return loaded
        } catch (failure: Throwable) {
            // Includes missing native libraries and running out of memory.
            mutableState.value = HelperModelState.Failed(HelperModelState.Reason.LOAD)
            throw IllegalStateException("The helper model could not be loaded.", failure)
        } finally {
            loadMarker.delete()
            loading.set(false)
        }
    }

    private suspend fun finish(chat: HelperChat, generation: Deferred<Result<Unit>>?) {
        var ended = generation == null || generation.isCompleted
        if (!ended) {
            synchronized(chatGuard) { runCatching { chat.cancel() } }
            ended = withTimeoutOrNull(STOP_WAIT_MILLIS) { generation?.join() } != null
        }
        synchronized(chatGuard) {
            activeChat = null
            // Freeing a conversation that is still running can crash natively, so it is left open instead.
            if (ended) runCatching { chat.close() }
        }
    }

    private fun closeRuntime() {
        runtime?.let { runCatching { it.close() } }
        runtime = null
    }

    @Synchronized
    private fun publish(job: Job, state: HelperModelState) {
        if (downloadJob === job) mutableState.value = state
    }

    private fun crashedWhileLoading(): Boolean = loadMarker.exists() && !loading.get()

    private fun initialState(): HelperModelState = when {
        !environment.supported -> HelperModelState.Unsupported
        !modelFile.isFile -> HelperModelState.NotInstalled
        crashedWhileLoading() -> HelperModelState.Failed(HelperModelState.Reason.LOAD)
        else -> HelperModelState.Ready
    }

    private companion object {
        const val STOP_WAIT_MILLIS = 5_000L

        /** Shared so two screens never write the same partial file together. */
        val downloadLock = Mutex()
        val loading = AtomicBoolean(false)
    }
}

/** Neutral name so the file does not describe the app; the runtime expects this extension. */
internal const val MODEL_FILE_NAME = "pack-01.litertlm"

/** Everything [HelperModel] needs from the phone, kept separate so tests can use fakes. */
internal class HelperModelEnvironment(
    val supported: Boolean,
    val modelDir: File,
    val cacheDir: File,
    val source: HelperModelSource,
    val sha256: String,
    val expectedBytes: Long,
    val usableSpace: () -> Long,
    val networkAllowed: (allowMetered: Boolean) -> Boolean,
    val loader: (modelPath: String, cacheDir: String) -> HelperRuntime,
    val io: CoroutineDispatcher = Dispatchers.IO,
    val compute: CoroutineDispatcher = Dispatchers.Default,
)
