package com.suirei.shellgpt.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.res.stringResource
import com.suirei.shellgpt.R
import com.suirei.shellgpt.chat.Message
import com.suirei.shellgpt.chat.Step
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.shape.CircleShape

@Composable
fun ChatScreen(onOpenTerminal: () -> Unit = {}, vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    var draft by rememberSaveable { mutableStateOf("") }
    var drawer by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = drawer) { drawer = false }

    Box(Modifier.fillMaxSize().background(Bg)) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar(state, onMenu = { drawer = true }, onNewChat = vm::newChat)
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
private fun TopBar(state: ChatState, onMenu: () -> Unit, onNewChat: () -> Unit) {
    val model = state.models.firstOrNull { it.slug == state.selectedModel }?.displayName
    val subtitle = when {
        state.busy -> state.status
        !state.connected -> "Belum terhubung"
        state.status != "Siap" && state.status.isNotBlank() -> state.status
        else -> model ?: "Belum ada model"
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconCircleButton(Icons.Rounded.Menu, "Menu", onMenu, tone = Tone.Ghost)
        Column(Modifier.weight(1f).padding(horizontal = Space.sm), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = TextMain)
            Text(
                subtitle, style = MaterialTheme.typography.bodySmall,
                color = if (state.busy) Accent else Muted, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        IconCircleButton(
            Icons.Rounded.EditNote, "Obrolan baru", onNewChat, tone = Tone.Ghost,
            enabled = state.connected && !state.busy && state.messages.isNotEmpty()
        )
    }
}

@Composable
private fun EmptyState(state: ChatState, onConnect: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(Space.xl),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Logo(64)
        Spacer(Modifier.height(Space.lg))
        Text(
            if (state.connected) greeting(state.name) else "Hubungkan akun ChatGPT",
            style = MaterialTheme.typography.headlineSmall, color = TextMain, textAlign = TextAlign.Center
        )
        if (!state.connected) {
            Spacer(Modifier.height(Space.sm))
            Text(
                "Masuk dengan akun ChatGPT untuk mulai mengobrol.",
                style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center
            )
            if (state.status.isNotBlank() && state.status != "Belum terhubung") {
                Spacer(Modifier.height(Space.md))
                Text(state.status, style = MaterialTheme.typography.bodySmall, color = Muted, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(Space.xl))
            if (state.busy) PillButton("Batal", onConnect, tone = Tone.Neutral)
            else PillButton("Connect", onConnect, icon = Icons.AutoMirrored.Rounded.Login)
        }
    }
}

private fun greeting(name: String): String {
    val first = name.trim().substringBefore(' ')
    return if (first.isBlank() || name == "Akun ChatGPT") "Ada apa nih?" else "Ada apa nih, $first?"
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
        contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.xl)
    ) {
        items(state.messages, key = { it.id }) { message ->
            MessageItem(message, waiting = state.busy && message.id == state.messages.last().id)
        }
    }
}

@Composable
private fun MessageItem(message: Message, waiting: Boolean) {
    if (message.fromUser) {
        Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
            SelectionContainer {
                Text(
                    message.text, style = MaterialTheme.typography.bodyLarge, color = TextMain,
                    modifier = Modifier.clip(RoundedCornerShape(Radius.md)).background(Field)
                        .padding(horizontal = Space.lg, vertical = Space.md)
                )
            }
        }
    } else {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
            // Teks dipotong di posisi setiap perintah, supaya catatan muncul sesuai urutan kejadian.
            var pos = 0
            message.steps.sortedBy { it.at }.forEach { step ->
                val at = step.at.coerceIn(pos, message.text.length)
                AssistantText(message.text.substring(pos, at))
                StepNote(step)
                pos = at
            }
            AssistantText(message.text.substring(pos))
            if (waiting && message.steps.none { it.running } && message.text.substring(pos).isBlank()) TypingDots()
            message.error?.let { ErrorNote(it) }
        }
    }
}

@Composable
private fun AssistantText(text: String) {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return
    SelectionContainer {
        Text(markdown(trimmed), style = MaterialTheme.typography.bodyLarge, color = TextMain)
    }
}

/** Keterangan satu perintah yang dijalankan ChatGPT: tanpa layar eksekusi, hanya teks. */
@Composable
private fun StepNote(step: Step) {
    val failed = !step.running && step.exitCode != 0
    val color = when {
        step.running -> Muted
        failed -> Danger
        else -> Accent
    }
    val status = when {
        step.running -> "Berjalan..."
        failed && step.note != null -> "Gagal (exit ${step.exitCode}) · ${step.note}"
        failed -> "Gagal (exit ${step.exitCode})"
        else -> "Selesai"
    }
    val firstLine = step.command.lineSequence().first()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(Field)
            .padding(horizontal = Space.md, vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(20.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            when {
                step.running -> CircularProgressIndicator(Modifier.size(12.dp), color = Muted, strokeWidth = 1.5.dp)
                failed -> Icon(Icons.Rounded.Close, null, tint = color, modifier = Modifier.size(14.dp))
                else -> Icon(Icons.Rounded.Check, null, tint = color, modifier = Modifier.size(14.dp))
            }
        }
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(
                "$ " + firstLine + if (step.command.contains('\n')) " …" else "",
                style = MaterialTheme.typography.bodySmall, fontFamily = Mono, color = TextMain,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Text(status, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ErrorNote(text: String) {
    Row(
        Modifier.padding(top = Space.sm).fillMaxWidth().clip(RoundedCornerShape(Radius.sm))
            .background(Danger.copy(alpha = 0.10f)).padding(Space.md),
        verticalAlignment = Alignment.Top
    ) {
        Icon(Icons.Rounded.ErrorOutline, null, tint = Danger, modifier = Modifier.size(Size.iconSmall))
        Spacer(Modifier.width(Space.sm))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Danger)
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
    val shape = RoundedCornerShape(Radius.lg + 4.dp)
    Row(
        Modifier.padding(horizontal = Space.md, vertical = Space.sm).fillMaxWidth().clip(shape)
            .background(Field).border(1.dp, Line, shape).padding(Space.xs + 2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        PlusMenu(state, vm)
        BasicTextField(
            value = draft,
            onValueChange = onDraft,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextMain),
            cursorBrush = SolidColor(Accent),
            maxLines = 6,
            modifier = Modifier.weight(1f).padding(horizontal = Space.md, vertical = 10.dp),
            decorationBox = { inner ->
                Box {
                    if (draft.isEmpty()) Text("Chat dengan ChatGPT", style = MaterialTheme.typography.bodyLarge, color = Muted)
                    inner()
                }
            }
        )
        if (state.busy) {
            IconCircleButton(Icons.Rounded.Stop, "Hentikan", vm::stop, tone = Tone.Neutral)
        } else {
            IconCircleButton(
                Icons.Rounded.ArrowUpward, "Kirim", onSend, tone = Tone.Primary,
                enabled = draft.isNotBlank() && state.selectedModel.isNotBlank()
            )
        }
    }
}

@Composable
private fun PlusMenu(state: ChatState, vm: ChatViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconCircleButton(Icons.Rounded.Add, "Opsi", { open = true }, tone = Tone.Neutral, enabled = !state.busy)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, shape = RoundedCornerShape(Radius.md)) {
            MenuItem(Icons.Rounded.EditNote, "Obrolan baru") { vm.newChat(); open = false }
            MenuItem(Icons.Rounded.Refresh, "Muat ulang daftar model") { vm.loadModels(); open = false }
        }
    }
}

@Composable
internal fun MenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: androidx.compose.ui.graphics.Color = TextMain, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, style = MaterialTheme.typography.bodyMedium, color = color) },
        leadingIcon = { Icon(icon, null, tint = color, modifier = Modifier.size(Size.iconSmall + 2.dp)) },
        onClick = onClick
    )
}
