// Opens shared images, videos, and documents in the app.
package com.olive.app.ui.users.user.documents

import com.olive.app.ui.shared.OliveIconButton as IconButton
import com.olive.app.ui.shared.OliveTextButton as TextButton
import android.annotation.SuppressLint
import com.olive.app.ui.shared.*
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.ViewGroup
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.automirrored.outlined.RotateRight
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.core.graphics.createBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.olive.app.R
import com.olive.app.data.media.MediaKind
import com.olive.app.data.media.pickerMediaKind
import com.olive.app.data.safety.SafetyDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import com.olive.app.ui.users.shared.camera.followSecureWindow
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.roundToInt


/**
 * Opens an in app image, video, PDF, or text viewer for a safety document.
 *
 * @param document Document being displayed.
 * @param file Decrypted local copy of the document to display.
 * @param actions Optional owner/viewer actions (Evidence toggle and overflow menu with Details).
 * @param onBack Callback invoked when the user navigates back.
 */
@Composable
internal fun SafetyDocumentViewer(
    document: SafetyDocument,
    file: File,
    actions: DocumentViewerActions? = null,
    onBack: () -> Unit,
) {
    val back = rememberOliveBack(preview = !document.mimeType.startsWith("video/"), onBack = onBack)
    var showDetails by remember(document.id) { mutableStateOf(false) }
    val largeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    // Reload the preview when the selected encrypted file changes.
    DisposableEffect(file) { onDispose { file.delete() } }
    if (document.mimeType.startsWith("image/")) {
        ImageViewer(
            document = document,
            file = file,
            back = back,
            actions = actions,
            largeText = largeText,
            onShowDetails = { showDetails = true },
            onBack = onBack,
        )
    } else {
        Column(Modifier.fillMaxSize().oliveBackPreview(back)) {
            OliveTopBar(
                title = {
                    Text(
                        if (actions != null) stringResource(previewBadgeLabel(document.mimeType, document.name))
                        else document.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { heading() },
                    )
                },
                scrolled = true,
                leading = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            stringResource(R.string.back),
                        )
                    }
                },
                actions = if (actions != null) {
                    {
                        if (!largeText && actions.own && actions.onEvidenceChange != null) {
                            ViewerEvidencePill(
                                checked = document.evidence,
                                updating = actions.evidenceUpdating,
                                onDarkPhoto = false,
                                onCheckedChange = actions.onEvidenceChange,
                                modifier = Modifier.testTag("viewer_evidence_${document.id}"),
                            )
                        }
                        DocumentOverflowMenu(
                            file = document,
                            own = actions.own,
                            offline = actions.offline,
                            onDetails = { showDetails = true },
                            onShare = actions.onShare,
                            onSave = actions.onSave,
                            onMakeOffline = actions.onMakeOffline,
                            onRemoveOffline = actions.onRemoveOffline,
                            onDelete = actions.onDelete,
                            buttonTag = "viewer_menu_${document.id}",
                        )
                    }
                } else null,
            )
            if (largeText && actions != null && actions.own && actions.onEvidenceChange != null) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = OliveSpace.lg, vertical = OliveSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ViewerEvidencePill(
                        checked = document.evidence,
                        updating = actions.evidenceUpdating,
                        onDarkPhoto = false,
                        onCheckedChange = actions.onEvidenceChange,
                        modifier = Modifier.testTag("viewer_evidence_${document.id}"),
                    )
                }
            }
            // Opens the correct in app viewer for an image, video, PDF, or text document.
            when {
                pickerMediaKind(document.mimeType) == MediaKind.AUDIO -> UnsupportedViewer()
                document.mimeType.startsWith("video/") -> key(file) { VideoViewer(file) }
                document.mimeType == "application/pdf" || file.extension.equals(
                    "pdf",
                    true
                ) -> PdfViewer(file)

                document.mimeType == "text/plain" || file.extension.equals("txt", true) -> TextViewer(
                    file,
                    false
                )

                document.mimeType == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
                        file.extension.equals("docx", true) -> TextViewer(file, true)

                else -> UnsupportedViewer()
            }
        }
    }
    if (showDetails && actions != null) {
        DocumentDetailsSheet(
            file = document,
            own = actions.own,
            ownerName = actions.ownerName,
            sharedWithCount = actions.sharedWithCount,
            offline = actions.offline,
            onDismiss = { showDetails = false },
        )
    }
}

/**
 * Lets a page fill the whole window even when its parent keeps space free for system bars.
 * It stays in the page's own layer, so the frame's Quick Exit is still drawn above it and idle locking still works.
 */
@Composable
private fun Modifier.fillWindow(): Modifier {
    val window = LocalWindowInfo.current.containerSize
    return layout { measurable, constraints ->
        val width = if (window.width > 0) window.width else constraints.maxWidth
        val height = if (window.height > 0) window.height else constraints.maxHeight
        val placeable = measurable.measure(Constraints.fixed(width, height))
        layout(
            if (constraints.hasBoundedWidth) constraints.maxWidth else width,
            if (constraints.hasBoundedHeight) constraints.maxHeight else height,
        ) {
            val origin = coordinates?.positionInWindow() ?: Offset.Zero
            placeable.place(-origin.x.roundToInt(), -origin.y.roundToInt())
        }
    }
}

/**
 * Shows an image edge to edge on black, with the back, optional actions and zoom controls laid over it.
 *
 * @param document Metadata record of the image being viewed.
 * @param file Decrypted image file to display.
 * @param back Progress of the system back gesture.
 * @param actions Optional owner/viewer actions for the overlay bar.
 * @param largeText Whether large font scaling requires stacking the Evidence control.
 * @param onShowDetails Opens the details sheet from the overflow menu.
 * @param onBack Closes the viewer.
 */
@Composable
private fun ImageViewer(
    document: SafetyDocument,
    file: File,
    back: State<Float>,
    actions: DocumentViewerActions?,
    largeText: Boolean,
    onShowDetails: () -> Unit,
    onBack: () -> Unit,
) {
    val name = document.name
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var rotation by rememberSaveable(file.absolutePath) { mutableIntStateOf(0) }
    val image by key(file) {
        produceState<Result<Bitmap>?>(null) {
            value = withContext(Dispatchers.IO) { runCatching { requireNotNull(decodeImageWithExif(file)) } }
        }
    }
    val zoomPercent = (scale * 100).toInt()
    val zoomIn = stringResource(R.string.a11y_zoom_in)
    val zoomOut = stringResource(R.string.a11y_zoom_out)
    val reset = stringResource(R.string.a11y_reset_zoom)
    val zoomState = stringResource(R.string.a11y_zoom_percent, zoomPercent)
    val imageModifier = Modifier.fillMaxSize().semantics {
        stateDescription = zoomState
        customActions = listOf(
            CustomAccessibilityAction(zoomIn) {
                scale = (scale * 1.25f).coerceAtMost(5f)
                true
            },
            CustomAccessibilityAction(zoomOut) {
                scale = (scale / 1.25f).coerceAtLeast(1f)
                true
            },
            CustomAccessibilityAction(reset) {
                scale = 1f
                offsetX = 0f
                offsetY = 0f
                true
            },
        )
    }.pointerInput(Unit) {
        detectTransformGestures { _, pan, zoom, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            offsetX += pan.x
            offsetY += pan.y
            if (scale == 1f) {
                offsetX = 0f
                offsetY = 0f
            }
        }
    }
    // The page around the viewer may already have used up these insets, so they are read directly.
    val safeArea = WindowInsets.safeDrawing.asPaddingValues()
    Box(
        Modifier.fillWindow().background(Color.Black).testTag("image_viewer_full_screen").oliveBackPreview(back),
        contentAlignment = Alignment.Center,
    ) {
        Box(imageModifier, contentAlignment = Alignment.Center) {
            val bitmap = image?.getOrNull()
            if (image == null) LoadingSkeleton(SkeletonLayout.Image, Modifier.fillMaxWidth().padding(16.dp))
            else if (bitmap == null) AccessibleMessage(
                stringResource(R.string.documents_preview_unavailable), color = Color.White,
            )
            else Image(
                bitmap.asImageBitmap(), contentDescription = name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offsetX,
                    translationY = offsetY,
                    rotationZ = rotation.toFloat(),
                )
            )
        }
        val overlayButtonColors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Black.copy(alpha = .76f),
            contentColor = Color.White,
        )
        Column(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(safeArea)
                .padding(horizontal = OliveSpace.md, vertical = OliveSpace.xs)
                .padding(end = LocalTopEndReserve.current),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(48.dp),
                    colors = overlayButtonColors,
                ) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
                if (actions == null) {
                    Surface(
                        Modifier.weight(1f, fill = false),
                        shape = OlivePill,
                        color = Color.Black.copy(alpha = .76f),
                        contentColor = Color.White,
                    ) {
                        Text(
                            name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = OliveSpace.sm).semantics { heading() },
                        )
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                    if (!largeText && actions.own && actions.onEvidenceChange != null) {
                        ViewerEvidencePill(
                            checked = document.evidence,
                            updating = actions.evidenceUpdating,
                            onDarkPhoto = true,
                            onCheckedChange = actions.onEvidenceChange,
                            modifier = Modifier.testTag("viewer_evidence_${document.id}"),
                        )
                    }
                    DocumentOverflowMenu(
                        file = document,
                        own = actions.own,
                        offline = actions.offline,
                        onDetails = onShowDetails,
                        onShare = actions.onShare,
                        onSave = actions.onSave,
                        onMakeOffline = actions.onMakeOffline,
                        onRemoveOffline = actions.onRemoveOffline,
                        onDelete = actions.onDelete,
                        buttonTag = "viewer_menu_${document.id}",
                        buttonColors = overlayButtonColors,
                    )
                }
            }
            if (largeText && actions != null && actions.own && actions.onEvidenceChange != null) {
                ViewerEvidencePill(
                    checked = document.evidence,
                    updating = actions.evidenceUpdating,
                    onDarkPhoto = true,
                    onCheckedChange = actions.onEvidenceChange,
                    modifier = Modifier.testTag("viewer_evidence_${document.id}"),
                )
            }
        }
        ZoomControls(
            scale = scale,
            onZoomOut = {
                scale = (scale / 1.25f).coerceAtLeast(1f)
                if (scale == 1f) { offsetX = 0f; offsetY = 0f }
            },
            onReset = { scale = 1f; offsetX = 0f; offsetY = 0f },
            onZoomIn = { scale = (scale * 1.25f).coerceAtMost(5f) },
            onRotate = { rotation = (rotation + 90) % 360 },
            // Stays above the bottom-end Quick Exit, which sits in the corner.
            modifier = Modifier.align(Alignment.BottomCenter).padding(safeArea)
                .padding(start = OliveSpace.md, end = OliveSpace.md, bottom = ViewerQuickExitClearance),
        )
    }
}

/**
 * Plays a saved safety video inside the app.
 *
 * @param file Decrypted video file to play.
 */
@Composable
private fun VideoViewer(file: File) {
    val context = LocalContext.current
    var player by remember { mutableStateOf<VideoView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var scale by rememberSaveable(file.absolutePath) { mutableFloatStateOf(1f) }
    var rotation by rememberSaveable(file.absolutePath) { mutableIntStateOf(0) }
    // Prepare and release video playback with the viewer lifecycle.
    DisposableEffect(Unit) { onDispose { player?.stopPlayback() } }
    Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
        AndroidView(factory = {
            VideoView(context).apply {
                followSecureWindow(context)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                val controls =
                    MediaController(context)
                controls.setAnchorView(this)
                setMediaController(
                    controls
                )
                setOnPreparedListener {
                    it.isLooping = false
                    seekTo(1)
                    ready = true
                }
                setOnErrorListener { _, _, _ ->
                    failed = true
                    true
                }
                setVideoPath(file.absolutePath)
                player = this
            }
        }, update = { view ->
            view.alpha = if (ready && !failed) 1f else 0f
            view.isEnabled = ready && !failed
        }, modifier = Modifier.fillMaxSize().padding(bottom = ViewerQuickExitClearance).graphicsLayer(
            scaleX = scale,
            scaleY = scale,
            rotationZ = rotation.toFloat(),
        ))
        if (failed) ViewerUnavailableNotice(Modifier.padding(OliveSpace.xl))
        else if (!ready) LoadingSkeleton(SkeletonLayout.Video, Modifier.fillMaxWidth().padding(16.dp))
        else ZoomControls(
            scale = scale,
            onZoomOut = { scale = (scale / 1.25f).coerceAtLeast(1f) },
            onReset = { scale = 1f },
            onZoomIn = { scale = (scale * 1.25f).coerceAtMost(5f) },
            onRotate = { rotation = (rotation + 90) % 360 },
            modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
        )
    }
}

/**
 * Space kept above the safe bottom edge in the viewer, so its bottom controls and page or video never sit under
 * the bottom-end Quick Exit (12 dp gap, 56 dp button, and a margin).
 */
private val ViewerQuickExitClearance = 88.dp

private data class PdfPage(val bitmap: Bitmap, val count: Int, val index: Int)

/**
 * Renders a saved PDF one page at a time inside the app.
 *
 * @param file Decrypted PDF file to display.
 */
@Composable
private fun PdfViewer(file: File) {
    var page by rememberSaveable(file.absolutePath) { mutableIntStateOf(0) }
    var scale by rememberSaveable(file.absolutePath) { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var rotation by rememberSaveable(file.absolutePath) { mutableIntStateOf(0) }
    var rendered by remember(file) { mutableStateOf<PdfPage?>(null) }
    var failedPage by remember(file, page) { mutableStateOf(false) }
    LaunchedEffect(file, page) {
        val result = withContext(Dispatchers.IO) { runCatching { renderPdfPage(file, page) } }
        result.onSuccess { rendered = it }.onFailure { failedPage = true }
    }
    LaunchedEffect(page) {
        scale = 1f
        offsetX = 0f
        offsetY = 0f
    }
    val result = rendered
    when {
        result == null && failedPage -> Box(
            Modifier.fillMaxSize().padding(OliveSpace.xl),
            contentAlignment = Alignment.Center,
        ) { ViewerUnavailableNotice() }
        result == null -> Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) { LoadingSkeleton(SkeletonLayout.DocumentPage, Modifier.fillMaxWidth().padding(16.dp)) }
        else -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            // Keep page controls above the preview in a compact pill bar, clear of floating safety actions.
            Surface(
                modifier = Modifier.padding(top = OliveSpace.sm, bottom = OliveSpace.xs)
                    .oliveLayer(OliveLevel.Group, OlivePill, rim = false),
                shape = OlivePill,
                color = OliveTint.Sky.soft,
                contentColor = Ink,
            ) {
                Row(
                    Modifier.padding(horizontal = OliveSpace.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm),
                ) {
                    IconButton(onClick = { page-- }, enabled = page > 0,
                        modifier = Modifier.size(48.dp).testTag("pdf_previous_page")) {
                        Icon(Icons.AutoMirrored.Outlined.NavigateBefore, stringResource(R.string.ui_previous_safe_page))
                    }
                    Text(
                        stringResource(R.string.documents_pdf_page, page + 1, result.count),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.testTag("pdf_page_number"),
                    )
                    IconButton(onClick = { page++ }, enabled = page + 1 < result.count,
                        modifier = Modifier.size(48.dp).testTag("pdf_next_page")) {
                        Icon(Icons.AutoMirrored.Outlined.NavigateNext, stringResource(R.string.next))
                    }
                }
            }
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(bottom = ViewerQuickExitClearance).clipToBounds()
                    .testTag("pdf_page_content").pointerInput(file, page, result.count) {
                    val swipeThreshold = 72.dp.toPx()
                    awaitEachGesture {
                        awaitFirstDown()
                        var swipeEligible = scale <= 1.01f
                        var dragX = 0f
                        var dragY = 0f
                        var cancelled = false
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.any { it.isConsumed }) cancelled = true
                            if (event.changes.count { it.pressed || it.previousPressed } > 1) swipeEligible = false
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            if (!cancelled) {
                                dragX += pan.x
                                dragY += pan.y
                                scale = (scale * zoom).coerceIn(1f, 5f)
                                if (scale > 1.01f) swipeEligible = false
                                offsetX = if (scale > 1f) offsetX + pan.x else 0f
                                offsetY = if (scale > 1f) offsetY + pan.y else 0f
                                if (pan.x != 0f || pan.y != 0f || zoom != 1f) {
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                        // One page per completed horizontal swipe. Zoomed gestures remain pans.
                        if (!cancelled && swipeEligible && abs(dragX) >= swipeThreshold && abs(dragX) > abs(dragY) * 1.5f) {
                            page = (page + if (dragX < 0f) 1 else -1).coerceIn(0, result.count - 1)
                        }
                    }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (failedPage) ViewerUnavailableNotice(Modifier.padding(OliveSpace.xl))
                else if (result.index != page) LoadingSkeleton(SkeletonLayout.DocumentPage, Modifier.fillMaxWidth().padding(16.dp))
                else Image(
                    result.bitmap.asImageBitmap(),
                    contentDescription = stringResource(
                        R.string.documents_pdf_page,
                        page + 1,
                        result.count
                    ),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp).graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY,
                        rotationZ = rotation.toFloat(),
                    )
                )
                ZoomControls(
                    scale = scale,
                    onZoomOut = {
                        scale = (scale / 1.25f).coerceAtLeast(1f)
                        if (scale == 1f) { offsetX = 0f; offsetY = 0f }
                    },
                    onReset = { scale = 1f; offsetX = 0f; offsetY = 0f },
                    onZoomIn = { scale = (scale * 1.25f).coerceAtMost(5f) },
                    onRotate = { rotation = (rotation + 90) % 360 },
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                )
            }
        }
    }
}

/**
 * Renders one bounded PDF page into a bitmap for the in app document viewer.
 *
 * @param file Decrypted PDF file to render from.
 * @param index Zero based item index.
 */
private fun renderPdfPage(file: File, index: Int): PdfPage {
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            val safeIndex = index.coerceIn(0, (renderer.pageCount - 1).coerceAtLeast(0))
            renderer.openPage(safeIndex).use { page ->
                val ratio = (1600f / page.width).coerceAtMost(2f)
                val bitmap =
                    createBitmap((page.width * ratio).toInt(), (page.height * ratio).toInt())
                bitmap.eraseColor(android.graphics.Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
return PdfPage(bitmap, renderer.pageCount, safeIndex)
            }
        }
    }
}

/**
 * User safety document viewer shows this text viewer view so the user can view its details and use its actions.
 *
 * @param file Decrypted text or DOCX file to display.
 */
@Composable
private fun TextViewer(file: File, docx: Boolean) {
    var scale by rememberSaveable(file.absolutePath) { mutableFloatStateOf(1f) }
    val content by key(file, docx) {
        produceState<Result<String>?>(null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    if (docx) readDocx(file) else file.readText().take(500_000)
                }
            }
        }
    }
    if (content == null) Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) { LoadingSkeleton(SkeletonLayout.TextDocument, Modifier.fillMaxWidth().padding(16.dp), rows = 3) }
    else if (content?.isFailure == true) Box(
        Modifier.fillMaxSize().padding(OliveSpace.xl),
        contentAlignment = Alignment.Center,
    ) { ViewerUnavailableNotice() }
    else Column(Modifier.fillMaxSize()) {
        ZoomControls(
            scale = scale,
            onZoomOut = { scale = (scale / 1.2f).coerceAtLeast(1f) },
            onReset = { scale = 1f },
            onZoomIn = { scale = (scale * 1.2f).coerceAtMost(3f) },
            modifier = Modifier.align(Alignment.End).padding(OliveSpace.sm),
        )
        val listState = rememberLazyListState()
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().oliveScrollbar(listState),
            state = listState,
            contentPadding = PaddingValues(
                start = OliveSpace.xl,
                top = OliveSpace.xl,
                end = OliveSpace.xl,
                bottom = maxOf(ViewerQuickExitClearance, LocalPrivateBottomClearance.current),
            ),
        ) {
            item {
                Text(
                    content?.getOrNull().orEmpty(),
                    fontSize = (16f * scale).sp,
                    lineHeight = (24f * scale).sp,
                    color = Ink,
                )
            }
        }
    }
}

/**
 * Gives every saved-media viewer the same visible zoom buttons and current zoom level.
 *
 * @param onZoomOut Called to zoom the content out.
 * @param onReset Called to reset the zoom level.
 * @param onZoomIn Called to zoom the content in.
 * @param onRotate Called to rotate the content.
 * @param modifier Compose modifier applied to the root layout.
 */
@Composable
private fun ZoomControls(
    scale: Float,
    onZoomOut: () -> Unit,
    onReset: () -> Unit,
    onZoomIn: () -> Unit,
    onRotate: (() -> Unit)? = null,
    @SuppressLint("ModifierParameter")
    //modifier wants to be the first optional parameter.
    modifier: Modifier = Modifier,
) {
    val resetDescription = stringResource(R.string.a11y_reset_zoom)
    Surface(
        modifier.oliveLayer(OliveLevel.Floating, OlivePill),
        shape = OlivePill,
        color = ElevatedPaper,
        contentColor = Ink,
    ) {
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically) {
            if (onRotate != null) IconButton(
                onClick = onRotate,
                modifier = Modifier.testTag("media_rotate"),
            ) { Icon(Icons.AutoMirrored.Outlined.RotateRight, stringResource(R.string.a11y_rotate_clockwise)) }
            IconButton(
                onClick = onZoomOut,
                enabled = scale > 1.01f,
                modifier = Modifier.testTag("media_zoom_out"),
            ) { Icon(Icons.Outlined.Remove, stringResource(R.string.a11y_zoom_out)) }
            TextButton(
                onClick = onReset,
                modifier = Modifier.semantics { contentDescription = resetDescription }
                    .testTag("media_zoom_reset"),
            ) {
                Text("${(scale * 100).toInt()}%", fontWeight = FontWeight.SemiBold)
            }
            IconButton(
                onClick = onZoomIn,
                enabled = scale < 4.99f,
                modifier = Modifier.testTag("media_zoom_in"),
            ) { Icon(Icons.Outlined.Add, stringResource(R.string.a11y_zoom_in)) }
        }
    }
}

/**
 * Uses the photo's EXIF orientation so camera images are upright before the viewer adds user rotation.
 *
 * @param file Decrypted image file with its EXIF metadata.
 */
private fun decodeImageWithExif(file: File): Bitmap? {
    val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
    val orientation = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matrix = Matrix().apply {
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                setRotate(-90f)
                postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
        }
    }
    if (orientation == ExifInterface.ORIENTATION_NORMAL || matrix.isIdentity) return bitmap
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
        if (it !== bitmap) bitmap.recycle()
    }
}

/**
 * Extracts readable paragraph text from the main XML file inside a DOCX archive.
 *
 * @param file Decrypted DOCX file to read.
 */
private fun readDocx(file: File): String {
    ZipFile(file).use { zip ->
        val entry = zip.getEntry("word/document.xml") ?: error("Missing document content")
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(zip.getInputStream(entry), "UTF-8")
        val text = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && text.length < 500_000) {
            if (event == XmlPullParser.START_TAG && parser.name.substringAfterLast(':') == "t") text.append(parser.nextText())
            else if (event == XmlPullParser.END_TAG && parser.name.substringAfterLast(':') == "p") text.append('\n')
            event = parser.next()
        }
        return text.toString().trim()
    }
}

@Composable
private fun ViewerUnavailableNotice(modifier: Modifier = Modifier) {
    OliveNotice(
        text = stringResource(R.string.documents_preview_unavailable),
        modifier = modifier,
        icon = Icons.Outlined.ErrorOutline,
        tint = MaterialTheme.colorScheme.error,
    )
}

/**
 * User safety document viewer shows this unsupported viewer view so the user can view its details and use its actions.
 */
@Composable
private fun UnsupportedViewer() {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        OliveEmptyState(
            icon = Icons.Outlined.Description,
            title = stringResource(R.string.documents_preview_unavailable),
            message = stringResource(R.string.documents_preview_supported),
        )
    }
}
