package com.olive.app.ui.users.shared.messaging

import android.media.MediaPlayer
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.olive.app.R
import com.olive.app.data.media.MediaTransferStatus
import com.olive.app.data.media.MediaUploadPresentation
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.OliveHairline
import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveLevel
import com.olive.app.ui.shared.OlivePill
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTextButton as TextButton
import com.olive.app.ui.shared.OliveTint
import com.olive.app.ui.shared.OliveTrack
import com.olive.app.ui.shared.Paper
import com.olive.app.ui.shared.oliveLayer
import com.olive.app.ui.shared.olivePress
import com.olive.app.ui.shared.rememberOliveInteraction
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Composes the voice message upload status UI element.
 *
 * @param onRetry Called when the user retries the failed operation.
 */
@Composable
internal fun VoiceMessageUploadStatus(upload: MediaUploadPresentation? = null, onRetry: (() -> Unit)? = null) {
    val failed = upload?.status == MediaTransferStatus.FAILED
    val scheme = MaterialTheme.colorScheme
    val container = if (failed) scheme.errorContainer else OliveTrack
    val content = if (failed) scheme.onErrorContainer else scheme.onSurfaceVariant
    val edge = if (failed) BorderStroke(1.dp, scheme.error.copy(alpha = .32f)) else null
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(16.dp),
        border = edge,
        modifier = Modifier
            .oliveSwap(failed, onEntry = true)
            .fillMaxWidth()
            .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs),
    ) {
        Row(
            Modifier.padding(start = OliveSpace.md, end = OliveSpace.xs, top = OliveSpace.xs, bottom = OliveSpace.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            if (failed) Icon(Icons.Outlined.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp), tint = content)
            Column(Modifier.weight(1f).padding(vertical = OliveSpace.xs)) {
                Text(
                    stringResource(if (failed) R.string.voice_send_failed else R.string.voice_sending),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = content,
                )
                upload?.error?.takeIf { failed }?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = content)
                }
            }
            if (failed && onRetry != null) TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.retry), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Composes the voice message composer UI element.
 *
 * @param enabled Whether this feature or control is currently enabled.
 * @param withMicrophonePermission Action or callback executed for with microphone permission.
 * @param onSend Function used to transform or provide on send.
 * @param content Composable content lambda rendered inside this container.
 */
@Composable
internal fun VoiceMessageComposer(
    enabled: Boolean,
    withMicrophonePermission: (() -> Unit) -> Unit,
    onSend: (File, String) -> Boolean,
    content: @Composable (Boolean, (@Composable () -> Unit)?) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val recording = remember { VoiceRecording(context) }
    var startedAt by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf<File?>(null) }
    val recentSamples = remember { mutableStateListOf<Int>() }
    val samples = remember { VoiceSamples() }
    var mounted by remember { mutableStateOf(false) }

    /**
     * Discards the target.
     */
    fun discard() {
        recording.discard()
        draft = null
        startedAt = 0
        feedback = 0
        recentSamples.clear()
        samples.clear()
    }
    DisposableEffect(lifecycle, recording) {
        mounted = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) discard()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mounted = false
            discard()
        }
    }

    /**
     * Starts active tracking and listeners.
     */
    fun start() {
        if (!mounted || !enabled || startedAt != 0L || draft != null ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        feedback = 0
        elapsed = 0
        recentSamples.clear()
        samples.clear()
        if (recording.start()) {
            startedAt = SystemClock.elapsedRealtime()
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        } else feedback = R.string.fb_errchat_mic_start
    }

    /**
     * Stops active listeners and releases callbacks.
     */
    fun stop() {
        val startTime = startedAt
        if (startTime == 0L) return
        elapsed = (SystemClock.elapsedRealtime() - startTime).coerceIn(0L, VOICE_MESSAGE_LIMIT_MS).toInt()
        startedAt = 0
        draft = recording.stop()
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (draft == null) {
            recording.discard()
            feedback = R.string.fb_errchat_mic_short
        }
    }

    val recordingStartTime = startedAt
    LaunchedEffect(recordingStartTime) {
        while (recordingStartTime != 0L && startedAt == recordingStartTime) {
            val remaining = VOICE_MESSAGE_LIMIT_MS - (SystemClock.elapsedRealtime() - recordingStartTime)
            if (remaining <= 0) {
                stop()
                break
            }
            delay(minOf(100L, remaining).milliseconds)
            if (startedAt != recordingStartTime) break
            elapsed = (SystemClock.elapsedRealtime() - recordingStartTime)
                .coerceIn(0L, VOICE_MESSAGE_LIMIT_MS).toInt()
            val sample = recording.amplitude()
            if (recentSamples.size == WAVEFORM_BARS) recentSamples.removeAt(0)
            recentSamples.add(sample)
            samples.add(sample)
        }
    }

    val active = startedAt != 0L
    val recordingLabel = stringResource(if (active) R.string.voice_stop else R.string.voice_record)
    BackHandler(enabled = active || draft != null, onBack = ::discard)

    Column {
        if (active || draft != null || feedback != 0) {
            val trayShape = MaterialTheme.shapes.large
            Surface(
                color = ElevatedPaper,
                shape = trayShape,
                border = BorderStroke(1.dp, OliveHairline),
                modifier = Modifier
                    .padding(horizontal = OliveSpace.md)
                    .padding(top = OliveSpace.sm)
                    .fillMaxWidth()
                    .oliveLayer(OliveLevel.Group, trayShape, rim = false)
                    .oliveSwap(active to (draft != null), onEntry = true),
            ) {
                Column(Modifier.padding(horizontal = OliveSpace.sm, vertical = OliveSpace.xs)) {
                    if (active) {
                        val recordingStatus = stringResource(R.string.voice_recording)
                        Row(
                            modifier = Modifier.semantics { stateDescription = recordingStatus },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = ::discard) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.cancel))
                            }
                            VoiceLevelDot(recentSamples.lastOrNull() ?: 0)
                            Text(
                                "${voiceTime(elapsed)} / ${voiceTime(VOICE_MESSAGE_LIMIT_MS.toInt())}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            VoiceWaveform(
                                recentSamples.toList(), 1f,
                                Modifier.weight(1f).widthIn(min = 48.dp).padding(horizontal = OliveSpace.sm),
                                MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    draft?.let { file ->
                        val duration by produceState(elapsed, file) {
                            withContext(Dispatchers.IO) { readVoiceDuration(file) }?.let { value = it }
                        }
                        val waveform = samples.waveform()
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
                        ) {
                            IconButton(onClick = ::discard) {
                                Icon(Icons.Outlined.Close, stringResource(R.string.cancel))
                            }
                            VoiceAudioButton(
                                modifier = Modifier.weight(1f),
                                initialDuration = duration,
                                samples = waveform,
                                load = { ready -> ready(file) },
                            )
                            IconButton(
                                enabled = enabled,
                                onClick = {
                                    val metadata = "$duration,${waveform.joinToString("")}"
                                    if (onSend(file, metadata)) {
                                        recording.detach()
                                        discard()
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(if (enabled) OliveTint.Olive.fill else OliveTrack, CircleShape),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.Send,
                                    stringResource(R.string.send),
                                    tint = if (enabled) OliveTint.Olive.onSolid else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                    if (feedback != 0) Text(
                        stringResource(feedback),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = OliveSpace.md, vertical = OliveSpace.sm),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        content(active || draft != null) {
            val tint = MaterialTheme.colorScheme.primary
            val motion = rememberMessagingMotion()
            val canTap = active || (enabled && draft == null)
            val source = rememberOliveInteraction()
            // A soft ring around the stop button follows how loud the voice is.
            val halo by animateFloatAsState(
                if (active) (recentSamples.lastOrNull() ?: 0) / 9f else 0f,
                if (motion) tween(120) else snap(),
                label = "Voice halo",
            )
            androidx.compose.material3.IconButton(
                onClick = {
                    if (active) stop()
                    else withMicrophonePermission(::start)
                },
                enabled = canTap,
                interactionSource = source,
                modifier = Modifier
                    .size(48.dp)
                    .olivePress(source, canTap, depth = .08f)
                    .drawBehind {
                        if (active) drawCircle(tint.copy(alpha = .22f), size.minDimension * (.36f + .2f * halo))
                    }
                    .testTag("record_voice_message"),
            ) {
                Surface(
                    shape = CircleShape,
                    color = when {
                        active -> tint
                        enabled && draft == null -> OliveTint.Olive.soft
                        else -> Color.Transparent
                    },
                    shadowElevation = if (active) 4.dp else 0.dp,
                ) {
                    Icon(
                        if (active) Icons.Outlined.Stop else Icons.Outlined.Mic,
                        contentDescription = recordingLabel,
                        tint = when {
                            active -> MaterialTheme.colorScheme.onPrimary
                            enabled && draft == null -> OliveTint.Olive.solid
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(6.dp).size(24.dp),
                    )
                }
            }
        }
    }
}

/** A dot that swells with the recording level. */
@Composable
private fun VoiceLevelDot(level: Int) {
    val motion = rememberMessagingMotion()
    val shown by animateFloatAsState(level / 9f, if (motion) tween(120) else snap(), label = "Voice level")
    val tint = MaterialTheme.colorScheme.primary
    Canvas(Modifier.padding(end = 8.dp).size(20.dp)) {
        drawCircle(tint.copy(alpha = .24f), size.minDimension * (.25f + .25f * shown))
        drawCircle(tint, size.minDimension * .2f)
    }
}

/** The mic while voice messages cannot be recorded: in place but off, with no circle behind it. */
@Composable
internal fun VoiceMessageButtonUnavailable() {
    androidx.compose.material3.IconButton(
        onClick = {},
        enabled = false,
        modifier = Modifier.size(48.dp).testTag("record_voice_message"),
    ) {
        Icon(
            Icons.Outlined.Mic,
            contentDescription = stringResource(R.string.voice_record),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * Composes the voice waveform UI element.
 *
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
private fun VoiceWaveform(samples: List<Int>, progress: Float, modifier: Modifier, tint: Color) {
    Canvas(modifier.height(28.dp)) {
        val bars = samples.ifEmpty { List(WAVEFORM_BARS) { 0 } }
        val step = size.width / bars.size
        bars.forEachIndexed { index, level ->
            val x = (index + .5f) * step
            val height = size.height * (.16f + level * .84f / 9f)
            drawLine(
                color = tint.copy(alpha = if (index < progress * bars.size) 1f else .42f),
                start = Offset(x, (size.height - height) / 2),
                end = Offset(x, (size.height + height) / 2),
                strokeWidth = minOf(3.dp.toPx(), step * .58f),
                cap = StrokeCap.Round,
            )
        }
    }
}

/**
 * Composes the voice message bubble UI element.
 *
 * @param mediaId Unique identifier of the encrypted media object.
 * @param session Shared session view model owning application state and actions.
 */
@Composable
internal fun VoiceMessageBubble(mediaId: String, metadata: String, session: SessionViewModel, mine: Boolean) {
    val uid = session.coverAccountId ?: return
    val opening = mediaId in session.documents.state.openingDocumentIds
    val error = session.documents.state.attachmentErrors[mediaId]
    val (duration, samples) = remember(metadata) {
        val length = metadata.substringBefore(',').toIntOrNull()
            ?.takeIf { it > 0 && it.toLong() <= VOICE_MESSAGE_LIMIT_MS } ?: 0
        val bars = metadata.substringAfter(',', "").take(WAVEFORM_BARS).mapNotNull { it.digitToIntOrNull() }
        length to bars
    }
    VoiceAudioButton(
        opening = opening, deleteOnClose = true,
        initialDuration = duration, samples = samples,
        tint = if (mine) Paper else MaterialTheme.colorScheme.primary,
        load = { loaded ->
            session.documents.openShared(uid, mediaId) { document, file ->
                if (document.mimeType.startsWith("audio/")) loaded(file)
                else {
                    file.delete()
                    loaded(null)
                }
            }
        },
    )
    error?.let {
        Text(it, color = if (mine) Paper else MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Renders the voice audio button composable.
 *
 * @param modifier Compose modifier applied to the root layout.
 * @param load Action or callback executed for load.
 */
@Composable
private fun VoiceAudioButton(
    modifier: Modifier = Modifier,
    initialDuration: Int = 0,
    samples: List<Int> = emptyList(),
    tint: Color = MaterialTheme.colorScheme.primary,
    opening: Boolean = false,
    deleteOnClose: Boolean = false,
    load: ((File?) -> Unit) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var localFile by remember { mutableStateOf<File?>(null) }
    var playing by remember { mutableStateOf(false) }
    var duration by remember(initialDuration) { mutableIntStateOf(initialDuration) }
    var position by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
    var failed by remember { mutableStateOf<Int?>(null) }
    var generation by remember { mutableIntStateOf(0) }

    /**
     * Releases the current audio player and invalidates pending callbacks.
     */
    fun release() {
        generation++
        player?.release()
        player = null
        playing = false
        position = 0
        speed = 1f
        if (deleteOnClose) localFile?.delete()
        localFile = null
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) release()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            release()
        }
    }
    LaunchedEffect(playing, player) {
        val current = player ?: return@LaunchedEffect
        while (playing) {
            position = runCatching { current.currentPosition }.getOrDefault(0)
            delay(80.milliseconds)
        }
    }
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        IconButton(
            enabled = !opening,
            onClick = {
                val current = player
                if (current != null) {
                    runCatching {
                        if (playing) {
                            current.pause()
                            position = current.currentPosition
                        } else current.start()
                        playing = !playing
                    }.onFailure {
                        release()
                        failed = R.string.fb_errchat_voice_play
                    }
                } else {
                    val token = generation
                    failed = null
                    load { file ->
                        if (token != generation) {
                            if (deleteOnClose) file?.delete()
                        } else if (file == null) {
                            failed = R.string.fb_errchat_voice_download
                        } else {
                            localFile = file
                            runCatching {
                                val next = MediaPlayer()
                                player = next
                                next.setDataSource(file.absolutePath)
                                next.setOnCompletionListener {
                                    playing = false
                                    position = 0
                                }
                                next.setOnErrorListener { _, _, _ ->
                                    release()
                                    failed = R.string.fb_errchat_voice_play
                                    true
                                }
                                next.prepare()
                                duration = next.duration.coerceAtLeast(0)
                                next.start()
                                playing = true
                            }.onFailure {
                                release()
                                failed = R.string.fb_errchat_voice_play
                            }
                        }
                    }
                }
            },
            modifier = Modifier.size(48.dp).background(tint.copy(alpha = .14f), CircleShape),
        ) {
            if (opening) CircularProgressIndicator(Modifier.size(20.dp), color = tint, strokeWidth = 2.dp)
            else Icon(
                if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                stringResource(if (playing) R.string.voice_pause else R.string.voice_play),
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
        Column(Modifier.weight(1f).widthIn(min = 64.dp).padding(end = OliveSpace.xs)) {
            VoiceWaveform(
                samples, if (duration > 0) position.toFloat() / duration else 0f,
                Modifier.fillMaxWidth(), tint,
            )
            Text(
                when {
                    failed != null -> stringResource(failed!!)
                    duration <= 0 -> stringResource(R.string.voice_message)
                    else -> voiceTime(if (playing || position > 0) position else duration)
                },
                color = tint,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (playing) {
            val speedLabel = when (speed) {
                1.5f -> "1.5×"
                2f -> "2×"
                else -> "1×"
            }
            val speedDescription = stringResource(R.string.voice_playback_speed, speedLabel)
            TextButton(
                onClick = {
                    val nextSpeed = when (speed) {
                        1f -> 1.5f
                        1.5f -> 2f
                        else -> 1f
                    }
                    val current = player ?: return@TextButton
                    runCatching { current.playbackParams = current.playbackParams.setSpeed(nextSpeed) }
                        .onSuccess { speed = nextSpeed }
                },
                shape = OlivePill,
                contentPadding = PaddingValues(horizontal = OliveSpace.sm),
                modifier = Modifier
                    .widthIn(min = 48.dp)
                    .heightIn(min = 48.dp)
                    .padding(vertical = OliveSpace.xs)
                    .background(tint.copy(alpha = .14f), OlivePill)
                    .semantics {
                        contentDescription = speedDescription
                    },
            ) {
                Text(
                    speedLabel,
                    color = tint,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
