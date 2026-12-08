package com.suirei.shellgpt.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.itemsIndexed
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

    // Izin notifikasi (Android 13+) diminta saat obrolan grup dibuka, untuk pesan grup saat aplikasi ditutup.
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val context = LocalContext.current
    LaunchedEffect(state.mode, state.groupBackground) {
        if (state.mode == ChatMode.GROUP && state.groupBackground && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Obrolan spontan di grup hanya berjalan selama aplikasi tampil di layar.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> vm.setForeground(true)
                Lifecycle.Event.ON_PAUSE -> vm.setForeground(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.setForeground(false)
        }
    }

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
    val canNew = state.connected && !state.busy && state.messages.isNotEmpty()
    val subtitleColor = if (state.busy) Accent else Muted
    when {
        // iOS: bilah navigasi tembus pandang, judul kecil di tengah, tombol biru tanpa latar, garis tipis di bawah.
        IsIos -> Column(Modifier.fillMaxWidth().background(Bg.copy(alpha = 0.94f))) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.xs, vertical = Space.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconCircleButton(Icons.Rounded.Menu, "Menu", onMenu, tone = Tone.Ghost)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), color = TextMain
                    )
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconCircleButton(Icons.Rounded.EditNote, "Obrolan baru", onNewChat, tone = Tone.Ghost, enabled = canNew)
            }
            HorizontalDivider(thickness = 0.5.dp, color = Line)
        }
        // Expressive: judul besar rata kiri yang tebal, tombol tonal.
        IsExpressive -> Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconCircleButton(Icons.Rounded.Menu, "Menu", onMenu, tone = Tone.Neutral)
            Column(Modifier.weight(1f).padding(horizontal = Space.md)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = TextMain)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconCircleButton(Icons.Rounded.EditNote, "Obrolan baru", onNewChat, tone = Tone.Neutral, enabled = canNew)
        }
        else -> Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconCircleButton(Icons.Rounded.Menu, "Menu", onMenu, tone = Tone.Ghost)
            Column(Modifier.weight(1f).padding(horizontal = Space.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium, color = TextMain)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconCircleButton(Icons.Rounded.EditNote, "Obrolan baru", onNewChat, tone = Tone.Ghost, enabled = canNew)
        }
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
                "Ngobrol santai bertiga: kamu, ChatGPT, dan Groq. Basa-basi dan obrolan ringan saja, tanpa plugin " +
                    "atau fitur lain. Kalau grup sepi, mereka bisa memulai obrolan sendiri. Obrolan ini tidak masuk " +
                    "riwayat dan direset 7 hari setelah dimulai.",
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

/** Kunci pengirim untuk mengelompokkan pesan beruntun dari pihak yang sama. */
private fun senderKey(m: Message): String = when {
    m.fromUser -> "user"
    m.isSystem -> "system-${m.id}"
    else -> m.aiName
}

@Composable
private fun MessageList(state: ChatState) {
    val list = rememberLazyListState()
    val messages = state.messages
    LaunchedEffect(messages.size, messages.lastOrNull()?.text) {
        list.scrollToItem(messages.lastIndex, Int.MAX_VALUE)
    }
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = if (IsIos) Space.md else Space.lg, vertical = Space.sm)
    ) {
        itemsIndexed(messages, key = { _, m -> m.id }) { i, message ->
            val joinsAbove = i > 0 && senderKey(messages[i - 1]) == senderKey(message)
            val joinsBelow = i < messages.lastIndex && senderKey(messages[i + 1]) == senderKey(message)
            // Jarak antarpesan: bawaan selalu lega; Expressive dan iOS merapatkan pesan beruntun dari pengirim yang sama.
            val gap = when {
                i == 0 -> 0.dp
                IsIos -> if (joinsAbove) 2.dp else Space.md
                IsExpressive -> if (joinsAbove) 3.dp else Space.lg
                else -> Space.xl
            }
            val appear = if (IsExpressive) Modifier.animateItem(
                fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                placementSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMediumLow)
            ) else Modifier
            Box(appear.padding(top = gap)) {
                MessageItem(
                    message,
                    waiting = state.busy && message.id == messages.last().id,
                    joinsAbove = joinsAbove,
                    joinsBelow = joinsBelow,
                    isNew = i == messages.lastIndex
                )
            }
        }
    }
}

/** Expressive: pesan baru muncul dengan pegas (membesar dari 85%). */
@Composable
private fun Modifier.springIn(enabled: Boolean): Modifier {
    if (!enabled) return this
    val scale = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) { scale.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)) }
    return this.graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

@Composable
private fun MessageItem(message: Message, waiting: Boolean, joinsAbove: Boolean, joinsBelow: Boolean, isNew: Boolean) {
    val pop = IsExpressive && isNew
    if (message.fromUser) {
        // Gelembung pengguna di kanan. Bentuknya mengikuti tema: bawaan bersudut tajam di kanan bawah,
        // Expressive menyambung dengan pesan beruntun, iOS berekor seperti iMessage.
        val shape = when {
            IsIos -> TailBubbleShape(Radius.md, tailRight = true, tail = !joinsBelow)
            IsExpressive -> groupedBubbleShape(Radius.md, rightSide = true, joinsAbove, joinsBelow)
            else -> RoundedCornerShape(Radius.md, Radius.md, Space.xs, Radius.md)
        }
        Box(Modifier.fillMaxWidth().padding(start = 48.dp), contentAlignment = Alignment.CenterEnd) {
            SelectionContainer {
                Text(
                    message.text, style = MaterialTheme.typography.bodyLarge, color = OnUserBubble,
                    modifier = Modifier
                        .springIn(pop)
                        .clip(shape)
                        .background(UserBubble)
                        .padding(
                            start = if (IsIos) Space.md + 2.dp else Space.lg,
                            end = if (IsIos) Space.md + 2.dp + TailWidth else Space.lg,
                            top = if (IsIos) Space.sm else Space.md,
                            bottom = if (IsIos) Space.sm else Space.md
                        )
                )
            }
        }
    } else if (message.isSystem) {
        // Pemberitahuan sistem, seperti "Groq offline" di grup WhatsApp. iOS: teks kecil tanpa kapsul.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(
                message.text, style = MaterialTheme.typography.labelMedium, color = Muted,
                modifier = if (IsIos) Modifier.padding(vertical = Space.xs)
                else Modifier.clip(CircleShape).background(Field).padding(horizontal = Space.md, vertical = Space.xs + 2.dp)
            )
        }
    } else {
        val empty = message.text.isBlank() && message.tools.isEmpty() && message.error == null
        if (empty && !waiting) return
        val isGroq = message.speaker == Speaker.GROQ
        val nameColor = if (isGroq) GroqOrange else Accent
        val target = when (message.to) {
            Speaker.USER -> "kamu"
            Speaker.CHATGPT -> "ChatGPT"
            Speaker.GROQ -> "Groq"
            else -> null
        }
        val label = buildAnnotatedString {
            withStyle(SpanStyle(color = nameColor)) { append(if (isGroq) "Groq" else "ChatGPT") }
            if (target != null) withStyle(SpanStyle(color = Muted)) { append("  ↪ $target") }
        }
        val shape = when {
            IsIos -> TailBubbleShape(Radius.md, tailRight = false, tail = !joinsBelow)
            IsExpressive -> groupedBubbleShape(Radius.md, rightSide = false, joinsAbove, joinsBelow)
            else -> RoundedCornerShape(Radius.md, Radius.md, Radius.md, Space.xs)
        }
        Column(Modifier.springIn(pop)) {
            // iOS: nama pengirim kecil di atas gelembung, sekali per rangkaian (seperti grup iMessage).
            if (IsIos && message.speaker != null && !joinsAbove) {
                Text(
                    label, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = TailWidth + Space.md, bottom = 2.dp)
                )
            }
            Column(
                Modifier.padding(end = Space.xl).clip(shape).background(AiBubble)
                    .border(
                        1.dp,
                        when {
                            IsIos -> androidx.compose.ui.graphics.Color.Transparent
                            isGroq -> GroqOrange.copy(alpha = if (IsExpressive) 0.35f else 0.45f)
                            AiBorder -> Line
                            else -> androidx.compose.ui.graphics.Color.Transparent
                        },
                        shape
                    )
                    .padding(
                        start = if (IsIos) Space.md + 2.dp + TailWidth else Space.lg,
                        end = if (IsIos) Space.md + 2.dp else Space.lg,
                        top = if (IsIos) Space.sm else Space.md,
                        bottom = if (IsIos) Space.sm else Space.md
                    )
            ) {
                // Bawaan dan Expressive: nama di dalam gelembung. Expressive: nama sebagai kapsul tonal, sekali per rangkaian.
                if (!IsIos && message.speaker != null && !(IsExpressive && joinsAbove)) {
                    Text(
                        label, style = MaterialTheme.typography.labelMedium,
                        modifier = if (IsExpressive) Modifier.padding(bottom = Space.sm).clip(CircleShape)
                            .background(nameColor.copy(alpha = 0.14f)).padding(horizontal = Space.sm, vertical = 2.dp)
                        else Modifier.padding(bottom = Space.xs)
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
    val placeholder = when (state.mode) {
        ChatMode.SOLO -> "Chat dengan ChatGPT"
        ChatMode.GROUP -> "Ngobrol bareng ChatGPT dan Groq"
    }
    // Di obrolan grup pengguna boleh menyela saat AI masih mengetik, seperti di grup chat.
    val canInterrupt = state.mode == ChatMode.GROUP && draft.isNotBlank()
    val stop = state.busy && !canInterrupt
    val canSend = draft.isNotBlank() && state.selectedModel.isNotBlank()

    @Composable
    fun TextInput(modifier: Modifier, padding: PaddingValues) = BasicTextField(
        value = draft,
        onValueChange = onDraft,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextMain),
        cursorBrush = SolidColor(Accent),
        maxLines = 6,
        modifier = modifier.padding(padding),
        decorationBox = { inner ->
            Box {
                if (draft.isEmpty()) Text(
                    placeholder, style = MaterialTheme.typography.bodyLarge, color = Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                inner()
            }
        }
    )

    if (IsIos) {
        // iOS: seperti iMessage. Tombol + abu di kiri, kolom teks kapsul bergaris tipis, tombol kirim biru kecil
        // di dalam kolom (muncul saat ada teks).
        Column(Modifier.fillMaxWidth().background(Bg.copy(alpha = 0.94f))) {
            HorizontalDivider(thickness = 0.5.dp, color = Line)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm),
                verticalAlignment = Alignment.Bottom
            ) {
                PlusMenu(state, vm)
                Spacer(Modifier.width(Space.sm))
                val capsule = RoundedCornerShape(20.dp)
                Row(
                    Modifier.weight(1f).heightIn(min = Size.button).clip(capsule).background(Bg)
                        .border(1.dp, Line, capsule).padding(start = Space.md, end = 4.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    TextInput(Modifier.weight(1f), PaddingValues(vertical = 9.dp))
                    when {
                        stop -> IosRoundButton(Icons.Rounded.Stop, "Hentikan", vm::stop, filled = false)
                        canSend -> IosRoundButton(Icons.Rounded.ArrowUpward, "Kirim", onSend, filled = true)
                    }
                }
            }
        }
        return
    }

    val shape = RoundedCornerShape(Radius.lg + 4.dp)
    Row(
        Modifier.padding(horizontal = Space.md, vertical = Space.sm).fillMaxWidth()
            // Expressive: toolbar mengambang dengan bayangan, tanpa garis.
            .then(if (IsExpressive) Modifier.shadow(6.dp, shape) else Modifier)
            .clip(shape).background(Field)
            .then(if (IsExpressive) Modifier else Modifier.border(1.dp, Line, shape))
            .padding(Space.xs + 2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        PlusMenu(state, vm)
        TextInput(Modifier.weight(1f), PaddingValues(horizontal = Space.md, vertical = 10.dp))
        if (stop) {
            IconCircleButton(Icons.Rounded.Stop, "Hentikan", vm::stop, tone = Tone.Neutral)
        } else {
            IconCircleButton(Icons.Rounded.ArrowUpward, "Kirim", onSend, tone = Tone.Primary, enabled = canSend)
        }
    }
}

/** Tombol bulat kecil di dalam kolom teks iOS. */
@Composable
private fun IosRoundButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit, filled: Boolean) {
    Box(
        Modifier.padding(bottom = 4.dp).size(32.dp).clip(CircleShape)
            .background(if (filled) Accent else Chip)
            .tap(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, description, tint = if (filled) OnAccent else TextMain, modifier = Modifier.size(18.dp))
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
