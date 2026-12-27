package com.olive.app.ui.shared

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize

internal const val TourSheetExit = "walkthrough_sheet_exit"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WalkthroughScrim(onDismiss: () -> Unit, opacity: Float) {
    val color = BottomSheetDefaults.ScrimColor
    val window = LocalWindowInfo.current.containerSize
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow() }
            // Draw through the system bars without moving the sheet or its targets.
            .drawBehind {
                drawRect(color.copy(alpha = opacity), -origin, if (window.height > 0) window.toSize() else size)
            }
            .clearAndSetSemantics {}
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    )
}

// A caller can be inside a scrolling page. Keep the pop-up's own scroll area bounded.
@Composable
private fun popupBounds(): Modifier {
    val height = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return if (height > 0.dp) Modifier.heightIn(max = height).fillMaxSize() else Modifier.fillMaxSize()
}

/** Uses the sheet inside ModalBottomSheet, leaving the coachmark in the same window. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalkthroughInWindowBottomSheet(
    sheetTargetId: String,
    onDismiss: () -> Unit,
    title: String? = null,
    quickExit: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // A separate sheet window would take focus from the editor underneath.
    val focus = LocalFocusManager.current
    LaunchedEffect(sheetTargetId) { focus.clearFocus() }
    val motion = rememberOliveMotion()
    val state = rememberBottomSheetState(
        initialValue = if (motion) SheetValue.Hidden else SheetValue.Expanded,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    if (motion && state.hasExpandedState) LaunchedEffect(state) { state.show() }
    val opacity by animateFloatAsState(
        if (state.targetValue == SheetValue.Hidden) 0f else 1f,
        if (motion) MaterialTheme.motionScheme.defaultEffectsSpec<Float>() else snap(),
    )
    Box(popupBounds()) {
        WalkthroughScrim(onDismiss, BottomSheetDefaults.ScrimColor.alpha * opacity)
        BottomSheet(
            modifier = Modifier.align(Alignment.TopCenter),
            state = state,
            onDismissRequest = onDismiss,
            shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
            containerColor = RaisedPaper,
            contentColor = Ink,
            tonalElevation = 0.dp,
            dragHandle = null,
            contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
        ) {
            // Measure inside the draggable surface, after its animated offset.
            Column(
                Modifier.fillMaxWidth().walkthroughTarget(sheetTargetId).accessibilityTraversalGroup()
                    .windowInsetsPadding(BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Bottom)),
            ) {
                Box(
                    Modifier.align(Alignment.CenterHorizontally).sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    BottomSheetDefaults.DragHandle(
                        width = 40.dp, height = 5.dp, color = MaterialTheme.colorScheme.outline.copy(alpha = .55f),
                    )
                }
                val settle = Modifier.sheetSettle()
                Column(
                    Modifier.fillMaxWidth().then(if (quickExit == null) settle else Modifier)
                        .padding(horizontal = OliveSpace.lg).padding(bottom = OliveSpace.xl)
                        .semantics { if (!title.isNullOrBlank()) paneTitle = title },
                    verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                ) {
                    if (!title.isNullOrBlank()) {
                        Text(
                            title, (if (quickExit == null) Modifier else settle).semantics { heading() },
                            style = MaterialTheme.typography.headlineMedium,
                        )
                    }
                    if (quickExit == null) content() else {
                        val typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                        if (typing) OliveSheetQuickExit(quickExit, Modifier.walkthroughTarget(TourSheetExit))
                        // The content shrinks first, so Quick Exit always keeps its place.
                        Column(
                            Modifier.weight(1f, fill = false).then(settle),
                            verticalArrangement = Arrangement.spacedBy(OliveSpace.lg),
                            content = content,
                        )
                        if (!typing) OliveSheetQuickExit(quickExit, Modifier.walkthroughTarget(TourSheetExit))
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.sheetSettle(): Modifier {
    val progress = remember { Animatable(0f) }
    val motion = rememberOliveMotion()
    LaunchedEffect(Unit) {
        if (motion) progress.animateTo(1f, tween(380, easing = OliveArrive)) else progress.snapTo(1f)
    }
    return graphicsLayer {
        val share = if (motion) progress.value else 1f
        alpha = .3f + .7f * share
        translationY = 22.dp.toPx() * (1f - share)
    }
}

/** AlertDialog layout without the separate Android dialog window. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WalkthroughInWindowDialog(
    dialogTargetId: String,
    title: @Composable () -> Unit,
    onDismiss: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    text: @Composable () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val context = LocalContext.current
    val dim = remember(context) {
        val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.backgroundDimAmount))
        try { attrs.getFloat(0, .32f) } finally { attrs.recycle() }
    }
    Box(popupBounds(), contentAlignment = Alignment.Center) {
        WalkthroughScrim(onDismiss, dim)
        Surface(
            Modifier.padding(horizontal = 32.dp).widthIn(min = 280.dp, max = 560.dp)
                .walkthroughTarget(dialogTargetId).accessibilityTraversalGroup(),
            shape = oliveBlockShape(),
            color = RaisedPaper,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(Modifier.padding(24.dp)) {
                CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.titleContentColor) {
                    Box(Modifier.padding(bottom = 16.dp).semantics { heading() }) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall, title)
                    }
                }
                CompositionLocalProvider(LocalContentColor provides AlertDialogDefaults.textContentColor) {
                    Box(Modifier.weight(1f, fill = false).padding(bottom = 24.dp)) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                    }
                }
                // Confirm goes last on one line and first when the buttons wrap.
                val direction = LocalLayoutDirection.current
                val reversed = if (direction == LayoutDirection.Ltr) LayoutDirection.Rtl else LayoutDirection.Ltr
                Box(Modifier.align(Alignment.End)) {
                    CompositionLocalProvider(LocalLayoutDirection provides reversed) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                                confirmButton()
                                dismissButton?.invoke()
                            }
                        }
                    }
                }
            }
        }
    }
}
