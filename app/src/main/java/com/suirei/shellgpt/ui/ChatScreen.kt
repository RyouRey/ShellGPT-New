package com.suirei.shellgpt.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.suirei.shellgpt.chat.Message
import com.suirei.shellgpt.chat.Step
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

internal val Bg = Color(0xFF171717)
internal val Field = Color(0xFF262626)
internal val Line = Color(0xFF3A3A3A)
internal val Chip = Color(0xFF333333)
internal val TextMain = Color(0xFFECECEC)
internal val Muted = Color(0xFF9A9A9A)
internal val Accent = Color(0xFF4FD1A5)

@Composable
fun ChatScreen(onOpenTerminal: () -> Unit = {}, vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    var draft by rememberSaveable { mutableStateOf("") }

    var drawer by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = drawer) { drawer = false }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        TopBar(state, onMenu = { drawer = true })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.messages.isEmpty()) {
                EmptyState(state, onConnect = { if (state.busy) vm.stop() else activity?.let(vm::signIn) })
            } else {
                MessageList(state)
            }
        }
        if (state.connected) {
            InputBar(state, draft, { draft = it }, { vm.send(draft); draft = "" }, vm)
        }
    }
    AnimatedVisibility(
        visible = drawer,
        enter = slideInHorizontally { -it },
        exit = slideOutHorizontally { -it }
    ) {
        Drawer(state, vm, onClose = { drawer = false }, onOpenTerminal = onOpenTerminal)
    }
    }
}

@Composable
private fun TopBar(state: ChatState, onMenu: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onMenu) { Icon(Icons.Default.Menu, "Menu", tint = TextMain) }
        Text(
            if (state.status == "Siap") "" else state.status,
            color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(48.dp))
    }
}

@Composable
private fun EmptyState(state: ChatState, onConnect: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Logo(56)
        Spacer(Modifier.height(16.dp))
        Text(
            if (state.connected) greeting(state.name) else "Hubungkan akun ChatGPT",
            color = TextMain, fontSize = 28.sp, fontFamily = FontFamily.Serif, textAlign = TextAlign.Center
        )
        if (!state.connected) {
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onConnect,
                colors = ButtonDefaults.buttonColors(containerColor = TextMain, contentColor = Bg)
            ) { Text(if (state.busy) "Batal" else "Connect") }
        }
    }
}

private fun greeting(name: String): String {
    val first = name.trim().substringBefore(' ')
    return if (first.isBlank() || name == "Akun ChatGPT") "Ada apa nih?" else "Ada apa nih, $first?"
}

@Composable
private fun Logo(size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Accent.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        Text(">_", color = Accent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = (size / 2.6).sp)
    }
}

@Composable
private fun MessageList(state: ChatState) {
    val list = rememberLazyListState()
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.text) {
        list.scrollToItem(state.messages.lastIndex, Int.MAX_VALUE)
    }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(state.messages, key = { it.id }) { message ->
            MessageItem(message, waiting = state.busy && message.id == state.messages.last().id)
        }
    }
}

@Composable
private fun MessageItem(message: Message, waiting: Boolean) {
    if (message.fromUser) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            SelectionContainer {
                Text(
                    message.text, color = TextMain, fontSize = 15.sp,
                    modifier = Modifier.widthIn(max = 300.dp)
                        .background(Field, RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (message.text.isEmpty() && message.steps.isEmpty() && waiting) Logo(28)
            // Teks dipotong di posisi setiap perintah, supaya catatan muncul sesuai urutan kejadian.
            var pos = 0
            message.steps.sortedBy { it.at }.forEach { step ->
                val at = step.at.coerceIn(pos, message.text.length)
                AssistantText(message.text.substring(pos, at))
                StepNote(step)
                pos = at
            }
            AssistantText(message.text.substring(pos))
            message.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun AssistantText(text: String) {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return
    SelectionContainer {
        Text(markdown(trimmed), color = TextMain, fontSize = 15.sp, lineHeight = 22.sp)
    }
}

/** Keterangan satu perintah yang dijalankan ChatGPT: tanpa layar eksekusi, hanya teks. */
@Composable
private fun StepNote(step: Step) {
    val failed = !step.running && step.exitCode != 0
    val color = when {
        step.running -> Muted
        failed -> MaterialTheme.colorScheme.error
        else -> Accent
    }
    val status = when {
        step.running -> "berjalan..."
        step.note != null && failed -> "gagal (exit ${step.exitCode}) · ${step.note}"
        failed -> "gagal (exit ${step.exitCode})"
        else -> "selesai"
    }
    Row(verticalAlignment = Alignment.Top) {
        if (step.running) {
            CircularProgressIndicator(Modifier.padding(top = 2.dp).size(12.dp), color = Muted, strokeWidth = 1.5.dp)
        } else {
            Text(if (failed) "✕" else "✓", color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "$ " + step.command.lineSequence().first() + if (step.command.contains('\n')) " …" else "",
                color = TextMain.copy(alpha = 0.85f), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(status, color = color, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun InputBar(
    state: ChatState,
    draft: String,
    onDraft: (String) -> Unit,
    onSend: () -> Unit,
    vm: ChatViewModel
) {
    val shape = RoundedCornerShape(28.dp)
    Row(
        Modifier.padding(12.dp).fillMaxWidth().clip(shape).background(Field)
            .border(1.dp, Line, shape).padding(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        PlusMenu(state, vm)
        BasicTextField(
            value = draft,
            onValueChange = onDraft,
            textStyle = TextStyle(color = TextMain, fontSize = 17.sp),
            cursorBrush = SolidColor(Accent),
            maxLines = 6,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 11.dp),
            decorationBox = { inner ->
                Box {
                    if (draft.isEmpty()) Text("Chat dengan ChatGPT", color = Muted, fontSize = 17.sp)
                    inner()
                }
            }
        )
        SendButton(state, draft, onSend, vm)
    }
}

@Composable
internal fun CircleButton(
    onClick: () -> Unit,
    color: Color,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(color).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
private fun PlusMenu(state: ChatState, vm: ChatViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        CircleButton(onClick = { open = true }, color = Chip, enabled = !state.busy) {
            Icon(Icons.Default.Add, "Opsi", tint = TextMain)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Chat baru") }, onClick = { vm.newChat(); open = false })
            DropdownMenuItem(text = { Text("Refresh daftar model") }, onClick = { vm.loadModels(); open = false })
        }
    }
}

@Composable
private fun SendButton(state: ChatState, draft: String, onSend: () -> Unit, vm: ChatViewModel) {
    if (state.busy) {
        CircleButton(onClick = vm::stop, color = TextMain) {
            Box(Modifier.size(14.dp).background(Bg, RoundedCornerShape(3.dp)))
        }
    } else {
        val ready = draft.isNotBlank() && state.selectedModel.isNotBlank()
        CircleButton(onClick = onSend, color = if (ready) TextMain else Chip, enabled = ready) {
            Icon(Icons.AutoMirrored.Filled.Send, "Kirim", tint = if (ready) Bg else Muted)
        }
    }
}
