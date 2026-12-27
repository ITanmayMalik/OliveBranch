package com.olive.app.ui.users.shared.messaging

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CallEnd
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.ui.shared.*
import java.time.LocalDate
import java.time.ZoneId

/** Quick Exit is always a sibling of the illustration. */
@Composable
internal fun DemoLayer(modifier: Modifier, label: String? = null, content: @Composable () -> Unit) {
    Box(
        modifier.testTag("demo_illustration").clearAndSetSemantics { if (label != null) contentDescription = label }
            .focusProperties { onEnter = { cancelFocusChange() } }.focusGroup(),
    ) {
        content()
        Box(Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent().changes.forEach { it.consume() }
            }
        })
    }
}

@Composable
internal fun WalkthroughDemoChat(inCall: Boolean, exit: (() -> Unit)?) {
    val name = stringResource(R.string.guide_chat_name)
    if (inCall) {
        ExampleCall(name, exit)
        return
    }
    Column(Modifier.fillMaxSize().background(ChatPageBackground)) {
        ConversationHeaderContent(
            title = name, subtitle = stringResource(R.string.guide_example_chat),
            focus = remember { FocusRequester() }, showBack = true, exit = exit,
            onBack = {}, onOpenInfo = {}, onSearch = {},
            avatar = { OliveAvatar(name, size = OliveSpace.chapter) },
            calls = { ExampleCallButton() },
            example = true,
        )
        HorizontalDivider(thickness = 0.5.dp, color = OliveHairline)
        DemoLayer(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxSize().imePadding()) {
                ExampleMessages(name, Modifier.weight(1f))
                Box(Modifier.fillMaxWidth().walkthroughTarget("demo_chat_composer")) {
                    ConversationComposerContent(
                        draft = "", replyHeader = "", canAttachMedia = true, voiceOpen = false,
                        mic = { ExampleMic() }, loading = false,
                        onDraftChange = {}, onAttach = {}, onSend = {}, example = true,
                    )
                }
            }
        }
    }
}

// The live button also sets up the permission launcher and call picker.
@Composable
private fun ExampleCallButton() {
    Box(
        Modifier.padding(end = OliveSpace.xs).size(48.dp).walkthroughTarget("demo_chat_calls")
            .oliveLayer(OliveLevel.Group, CircleShape, rim = false)
            .clip(CircleShape).background(OliveTint.Olive.soft)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .28f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.Call, null, Modifier.size(24.dp), tint = OliveTint.Olive.solid)
    }
}

@Composable
private fun ExampleMic() {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = OliveTint.Olive.soft) {
            Icon(Icons.Outlined.Mic, null, Modifier.padding(OliveSpace.xs).size(OliveSpace.xl), tint = OliveTint.Olive.solid)
        }
    }
}

@Composable
private fun ExampleMessages(name: String, modifier: Modifier) {
    val messages = remember {
        listOf(
            true to R.string.guide_chat_hello,
            true to R.string.guide_chat_free,
            false to R.string.guide_chat_yes,
            false to R.string.guide_chat_question,
            true to R.string.guide_chat_reply,
            true to R.string.guide_chat_park,
            false to R.string.guide_chat_terrace,
            true to R.string.guide_chat_goodbye,
        )
    }
    val start = remember { LocalDate.now().atTime(11, 20).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
    LazyColumn(
        modifier.fillMaxWidth(), userScrollEnabled = false,
        state = rememberLazyListState(initialFirstVisibleItemIndex = messages.lastIndex),
        contentPadding = PaddingValues(OliveSpace.lg),
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        items(messages.size) { index ->
            val (mine, body) = messages[index]
            val starts = messages.getOrNull(index - 1)?.first != mine
            val ends = messages.getOrNull(index + 1)?.first != mine
            Column(
                Modifier.fillMaxWidth().padding(top = if (starts) OliveSpace.sm else 0.dp),
                horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
            ) {
                if (index == 0) ChatDayMarker(start)
                ChatBubble(mine, name, starts, ends, footer = {
                    ChatBubbleFooter(start + index * 60_000L, ends, index == messages.lastIndex, read = true)
                }) {
                    Text(stringResource(body), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

// Stay in the tour window so the coachmark and the call share coordinates.
@Composable
private fun ExampleCall(name: String, exit: (() -> Unit)?) {
    val label = stringResource(R.string.guide_example_call)
    CompositionLocalProvider(LocalOliveDark provides true) {
        MaterialTheme(colorScheme = oliveDarkColors) {
            Surface(Modifier.fillMaxSize(), color = CallPalette.Background, contentColor = Color.White) {
                Box(Modifier.fillMaxSize()) {
                    DemoLayer(Modifier.fillMaxSize(), label) {
                        ActiveCallLayout(
                            name = name, status = label, detail = stringResource(R.string.guide_call_time),
                            failed = false, isGroupCall = false, connected = true, reaching = false,
                            wide = isWideCallScreen(), videoVisible = false,
                            quickExitRoom = if (exit != null) CallQuickExitRoom else 0.dp,
                            onMinimize = {},
                            controlsModifier = Modifier.walkthroughTarget("demo_call_controls"),
                            toggles = { CallControls(true, false, {}, {}, {}, {}) },
                            finish = {
                                CallAction(
                                    label = stringResource(R.string.ui_end_call),
                                    icon = Icons.Outlined.CallEnd, color = CallRed,
                                    tag = "finish_voice_call", size = CallMainButton, onClick = {},
                                )
                            },
                        )
                    }
                    if (exit != null) FloatingActionButton(
                        onClick = exit, shape = CircleShape, containerColor = QuickExitRed, contentColor = Color.White,
                        elevation = FloatingActionButtonDefaults.elevation(3.dp, 3.dp, 3.dp, 3.dp),
                        modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(OliveSpace.lg)
                            .background(CallPalette.Bottom, CircleShape).padding(3.dp).size(CallQuickExitSize - 6.dp)
                            .walkthroughTarget("quick_exit").testTag("call_quick_exit"),
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.ExitToApp, stringResource(R.string.a11y_quick_exit))
                    }
                }
            }
        }
    }
}
