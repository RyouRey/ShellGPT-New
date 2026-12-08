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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.res.stringResource
import com.suirei.shellgpt.R
import com.suirei.shellgpt.chat.Message
import com.suirei.shellgpt.chat.ChatMode
import com.suirei.shellgpt.chat.Speaker
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import com.suirei.shellgpt.chat.ToolUse
import androidx.compose.material.icons.rounded.Extension

@Composable
fun ChatScreen(vm: ChatViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current as? Activity
    var draft by rememberSaveable { mutableStateOf("") }
    var drawer by rememberSaveable { mutableStateOf(false) }
    var plugins by rememberSaveable { mutableStateOf(false) }
    var settings by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = drawer && !plugins && !settings) { drawer = false }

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
            Drawer(
                state, vm, onClose = { drawer = false },
                onOpenPlugins = { drawer = false; plugins = true },
                onOpenSettings = { drawer = false; settings = true }
            )
        }
        AnimatedVisibility(
            visible = plugins,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it }
        ) {
            PluginScreen(state, vm, onBack = { plugins = false })
        }
        AnimatedVisibility(
            visible = settings,
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it }
        ) {
            SettingsScreen(state, vm, onBack = { settings = false })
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
        state.mode == ChatMode.SOLO -> model ?: "Belum ada model"
        else -> "Obrolan grup · ${model ?: "ChatGPT"} + " + when {
            !state.groq.keySet -> "Groq (belum diatur)"
            state.groq.online -> "Groq"
            else -> "Groq offline"
        }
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
        if (state.connected && state.mode == ChatMode.GROUP) {
            Text("Obrolan grup", style = MaterialTheme.typography.headlineSmall, color = TextMain, textAlign = TextAlign.Center)
            Spacer(Modifier.height(Space.sm))
            Text(
                "Ngobrol santai bertiga: kamu, ChatGPT, dan Groq. Di sini tidak ada plugin atau fitur lain, " +
                    "dan obrolannya tidak masuk riwayat: isinya direset 7 hari setelah dimulai.",
                style = MaterialTheme.typography.bodyMedium, color = Muted, textAlign = TextAlign.Center
            )
            return@Column
        }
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
        // Gelembung pengguna: kanan, warna aksen tipis, sudut kanan bawah lebih tajam.
        Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
            SelectionContainer {
                Text(
                    message.text, style = MaterialTheme.typography.bodyLarge, color = OnUserBubble,
                    modifier = Modifier
                        .clip(RoundedCornerShape(Radius.md, Radius.md, Space.xs, Radius.md))
                        .background(UserBubble)
                        .padding(horizontal = Space.lg, vertical = Space.md)
                )
            }
        }
    } else if (message.isSystem) {
        // Pemberitahuan sistem, seperti "Groq offline" di grup WhatsApp.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                message.text, style = MaterialTheme.typography.labelMedium, color = Muted,
                modifier = Modifier.clip(CircleShape).background(Field).padding(horizontal = Space.md, vertical = Space.xs + 2.dp)
            )
        }
    } else {
        val empty = message.text.isBlank() && message.tools.isEmpty() && message.error == null
        if (empty && !waiting) return
        // Gelembung AI: kiri, permukaan gelap bergaris, sudut kiri bawah lebih tajam. Groq bergaris biru.
        val isGroq = message.speaker == Speaker.GROQ
        val shape = RoundedCornerShape(Radius.md, Radius.md, Radius.md, Space.xs)
        Column(
            Modifier.padding(end = Space.xl).clip(shape).background(AiBubble)
                .border(
                    1.dp,
                    when {
                        isGroq -> GroqOrange.copy(alpha = 0.45f)
                        AiBorder -> Line
                        else -> androidx.compose.ui.graphics.Color.Transparent
                    },
                    shape
                )
                .padding(horizontal = Space.lg, vertical = Space.md)
        ) {
            if (message.speaker != null) {
                // Nama pengirim, lalu tujuan pesan di mode Ngobrol (seperti balasan yang menyebut nama di grup chat).
                val target = when (message.to) {
                    Speaker.USER -> "kamu"
                    Speaker.CHATGPT -> "ChatGPT"
                    Speaker.GROQ -> "Groq"
                    else -> null
                }
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = if (isGroq) GroqOrange else Accent)) { append(if (isGroq) "Groq" else "ChatGPT") }
                        if (target != null) withStyle(SpanStyle(color = Muted)) { append("  ↪ $target") }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(bottom = Space.xs)
                )
            }
            if (message.tools.isNotEmpty()) {
                Column(
                    Modifier.padding(bottom = if (message.text.isNotBlank()) Space.sm else 0.dp),
                    verticalArrangement = Arrangement.spacedBy(Space.xs)
                ) {
                    message.tools.forEach { ToolNote(it) }
                }
            }
            if (message.text.isBlank() && waiting) TypingDots()
            if (message.text.isNotBlank()) MarkdownView(message.text)
            message.error?.let { ErrorNote(it) }
        }
    }
}

/** Catatan pemakaian plugin: satu baris kecil, tanpa detail teknis. */
@Composable
private fun ToolNote(use: ToolUse) {
    val failed = use.error != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (failed) Icons.Rounded.ErrorOutline else Icons.Rounded.Extension, null,
            tint = if (failed) Danger else Accent, modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(Space.sm))
        Text(
            buildString {
                append(use.plugin).append(" · ").append(use.action)
                use.error?.let { append(" · ").append(it) }
            },
            style = MaterialTheme.typography.labelMedium, color = if (failed) Danger else Muted,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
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
                    if (draft.isEmpty()) Text(
                        when (state.mode) {
                            ChatMode.SOLO -> "Chat dengan ChatGPT"
                            ChatMode.GROUP -> "Ngobrol bareng ChatGPT dan Groq"
                        },
                        style = MaterialTheme.typography.bodyLarge, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    inner()
                }
            }
        )
        // Di mode Ngobrol pengguna boleh menyela saat AI masih mengetik, seperti di grup chat.
        val canInterrupt = state.mode == ChatMode.GROUP && draft.isNotBlank()
        if (state.busy && !canInterrupt) {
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
