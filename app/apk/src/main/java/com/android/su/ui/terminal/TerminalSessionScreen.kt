package com.android.su.ui.terminal

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.getSystemService
import com.android.su.terminal.RootShellSession
import com.android.su.terminal.TerminalEmulator
import kotlinx.coroutines.delay

private const val PTY_COLUMNS = 120
private const val PTY_ROWS = 40

/**
 * Interactive Termux-style root shell. The PTY is provided by busybox `script`;
 * output goes through the same ANSI/xterm emulator that the flash log uses, so
 * colours, cursor movement, `top`, `vi`, etc. behave like a real terminal.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalSessionScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }

    val emulator = remember {
        TerminalEmulator(
            columns = PTY_COLUMNS,
            rows = PTY_ROWS,
            cellWidthPixels = 0,
            cellHeightPixels = 0,
            transcriptRows = null,
        )
    }
    val session = remember(emulator) { RootShellSession(emulator, PTY_COLUMNS, PTY_ROWS) }

    var input by remember { mutableStateOf("") }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }

    DisposableEffect(session) {
        session.start()
        onDispose { session.close() }
    }

    LaunchedEffect(Unit) {
        delay(250)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    fun ctrlCode(c: Char): Char {
        val u = c.uppercaseChar()
        return when {
            u in 'A'..'Z' -> (u.code - 64).toChar()
            c == ' ' -> 0.toChar()
            c == '[' -> 27.toChar()
            c == '\\' -> 28.toChar()
            c == ']' -> 29.toChar()
            c == '^' -> 30.toChar()
            c == '_' -> 31.toChar()
            c == '?' -> 127.toChar()
            else -> c
        }
    }

    fun sendText(text: String) {
        if (text.isEmpty()) return
        val out = StringBuilder()
        for (ch in text) {
            when {
                ctrl -> {
                    out.append(ctrlCode(ch))
                    ctrl = false
                }
                alt -> {
                    out.append('\u001b').append(ch)
                    alt = false
                }
                ch == '\n' -> out.append('\r')
                else -> out.append(ch)
            }
        }
        session.write(out.toString())
    }

    fun sendRaw(text: String) {
        ctrl = false
        alt = false
        session.write(text)
    }

    fun focusTerminal() {
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Terminal") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val text = emulator.screen.transcriptText
                        context.getSystemService<ClipboardManager>()
                            ?.setPrimaryClip(ClipData.newPlainText("terminal", text))
                        Toast.makeText(context, "Terminal copied", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy terminal")
                    }
                    IconButton(onClick = {
                        val clip = context.getSystemService<ClipboardManager>()
                            ?.primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }
                            ?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!text.isNullOrEmpty()) {
                            // Bracketed paste, understood by bash/ash/zsh and most REPLs.
                            session.write("\u001b[200~" + text.replace("\n", "\r") + "\u001b[201~")
                        }
                        focusTerminal()
                    }) {
                        Icon(Icons.Default.ContentPaste, contentDescription = "Paste")
                    }
                    IconButton(onClick = { sendRaw("clear\r"); focusTerminal() }) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Clear")
                    }
                    IconButton(onClick = { focusTerminal() }) {
                        Icon(Icons.Default.Keyboard, contentDescription = "Show keyboard")
                    }
                },
                scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(),
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures { focusTerminal() }
                    }
            ) {
                TerminalScreen(
                    emulator = emulator,
                    modifier = Modifier.fillMaxSize(),
                    minColumns = PTY_COLUMNS,
                )

                // Invisible IME bridge: soft-keyboard text is streamed to the PTY.
                BasicTextField(
                    value = input,
                    onValueChange = { text ->
                        if (text.isNotEmpty()) {
                            sendText(text)
                            input = ""
                        }
                    },
                    modifier = Modifier
                        .size(1.dp)
                        .alpha(0f)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            // Hardware Ctrl/Alt modifiers are applied to the next character.
                            if (event.isCtrlPressed) ctrl = true
                            if (event.isAltPressed) alt = true
                            when (event.key) {
                                Key.Enter -> { sendRaw("\r"); true }
                                Key.Backspace -> { sendRaw("\u007f"); true }
                                Key.Delete -> { sendRaw("\u001b[3~"); true }
                                Key.Escape -> { sendRaw("\u001b"); true }
                                Key.Tab -> { sendRaw("\t"); true }
                                Key.DirectionUp -> { sendRaw("\u001b[A"); true }
                                Key.DirectionDown -> { sendRaw("\u001b[B"); true }
                                Key.DirectionRight -> { sendRaw("\u001b[C"); true }
                                Key.DirectionLeft -> { sendRaw("\u001b[D"); true }
                                Key.MoveHome -> { sendRaw("\u001b[H"); true }
                                Key.MoveEnd -> { sendRaw("\u001b[F"); true }
                                Key.PageUp -> { sendRaw("\u001b[5~"); true }
                                Key.PageDown -> { sendRaw("\u001b[6~"); true }
                                else -> false
                            }
                        },
                    textStyle = TextStyle(color = Color.Transparent, fontSize = 1.sp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.None,
                        capitalization = KeyboardCapitalization.None,
                    ),
                    cursorBrush = SolidColor(Color.Transparent),
                )
            }

            ExtraKeysRow(
                ctrl = ctrl,
                alt = alt,
                onCtrl = { ctrl = !ctrl },
                onAlt = { alt = !alt },
                onKey = { sendRaw(it) },
                onText = { sendText(it) },
                onKeyboard = { focusTerminal() },
            )
        }
    }
}

@Composable
private fun ExtraKeysRow(
    ctrl: Boolean,
    alt: Boolean,
    onCtrl: () -> Unit,
    onAlt: () -> Unit,
    onKey: (String) -> Unit,
    onText: (String) -> Unit,
    onKeyboard: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF101010))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KeyChip("ESC", onClick = { onKey("\u001b") })
        KeyChip("CTRL", active = ctrl, onClick = onCtrl)
        KeyChip("ALT", active = alt, onClick = onAlt)
        KeyChip("TAB", onClick = { onKey("\t") })
        KeyChip("/", onClick = { onText("/") })
        KeyChip("-", onClick = { onText("-") })
        KeyChip("|", onClick = { onText("|") })
        KeyChip("←", onClick = { onKey("\u001b[D") })
        KeyChip("↑", onClick = { onKey("\u001b[A") })
        KeyChip("↓", onClick = { onKey("\u001b[B") })
        KeyChip("→", onClick = { onKey("\u001b[C") })
        KeyChip("HOME", onClick = { onKey("\u001b[H") })
        KeyChip("END", onClick = { onKey("\u001b[F") })
        KeyChip("PGUP", onClick = { onKey("\u001b[5~") })
        KeyChip("PGDN", onClick = { onKey("\u001b[6~") })
        KeyChip("⌫", onClick = { onKey("\u007f") })
        KeyChip("↵", onClick = { onKey("\r") })
        KeyChip("KEY", onClick = onKeyboard)
    }
}

@Composable
private fun KeyChip(
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .background(
                color = if (active) MaterialTheme.colorScheme.primary else Color(0xFF222222),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (active) MaterialTheme.colorScheme.onPrimary else Color(0xFFE6E6E6),
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
        )
    }
}
