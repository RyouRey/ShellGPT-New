package com.suirei.shellgpt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.suirei.shellgpt.R
import com.suirei.shellgpt.chat.Conversation
import java.util.Calendar

/** Menu samping layar penuh. */
@Composable
fun Drawer(
    state: ChatState,
    vm: ChatViewModel,
    onClose: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenSettings: () -> Unit
) {
    // Riwayat hanya berisi obrolan solo; obrolan grup dibuka lewat tombolnya sendiri.
    val groups = remember(state.conversations) { groupByDate(state.history) }
    var deleting by remember { mutableStateOf<Conversation?>(null) }

    Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.lg, end = Space.lg, top = Space.sm, bottom = 112.dp)
        ) {
            item { Header(onClose) }
            item { Spacer(Modifier.height(Space.lg)); SettingsCard(state, vm) }
            item {
                Spacer(Modifier.height(Space.md))
                // Pustaka, Proyek, dan Terminal belum punya fungsi di branch main-test.
                // iOS: baris dikelompokkan dalam kartu dengan ikon berlatar warna dan panah, seperti aplikasi Pengaturan.
                val rows: @Composable () -> Unit = {
                    NavRow(Icons.AutoMirrored.Rounded.LibraryBooks, "Pustaka", Color(0xFFFF9F0A)) {}
                    NavRow(Icons.Rounded.Folder, "Proyek", Color(0xFF0A84FF), divider = true) {}
                    NavRow(Icons.Rounded.Terminal, "Terminal", Color(0xFF636366), divider = true) {}
                    NavRow(Icons.Rounded.Extension, "Plugin", Color(0xFFBF5AF2), divider = true, onClick = onOpenPlugins)
                    NavRow(Icons.Rounded.Settings, "Pengaturan", Color(0xFF8E8E93), divider = true, onClick = onOpenSettings)
                }
                if (IsIos) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(Field)) { rows() }
                    Spacer(Modifier.height(Space.md))
                } else {
                    rows()
                    HorizontalDivider(Modifier.padding(vertical = Space.md), color = Line)
                }
            }
            if (groups.isEmpty()) {
                item {
                    Text(
                        "Belum ada obrolan. Mulai dengan tombol Obrolan baru di bawah.",
                        style = MaterialTheme.typography.bodySmall, color = Muted,
                        modifier = Modifier.padding(horizontal = Space.md, vertical = Space.sm)
                    )
                }
            }
            groups.forEach { (label, chats) ->
                item(key = "h-$label") { SectionLabel(label) }
                items(chats, key = { it.id }) { c ->
                    ChatRow(
                        c, selected = c.id == state.currentId, enabled = !state.busy,
                        onDelete = { deleting = c }
                    ) {
                        vm.openChat(c.id); onClose()
                    }
                }
            }
        }

        // Daftar memudar di belakang tombol Obrolan baru.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(112.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Bg, Bg)))
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(Space.lg),
            horizontalArrangement = Arrangement.spacedBy(Space.sm)
        ) {
            PillButton(
                "Obrolan baru", { vm.newChat(); onClose() }, icon = Icons.Rounded.EditNote,
                enabled = !state.busy,
                modifier = Modifier.weight(1f).shadow(8.dp, CircleShape), horizontalPadding = Space.lg
            )
            PillButton(
                "Obrolan grup", { vm.openGroup(); onClose() }, icon = Icons.Rounded.Groups,
                tone = if (state.currentId == GROUP_ID) Tone.Primary else Tone.Neutral,
                enabled = !state.busy && state.connected,
                modifier = Modifier.weight(1f).shadow(8.dp, CircleShape), horizontalPadding = Space.lg
            )
        }
    }

    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus obrolan?") },
            text = { Text("\"${c.title.ifBlank { "Obrolan" }}\" dihapus dari riwayat dan tidak bisa dikembalikan.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteChat(c.id); deleting = null }) { Text("Hapus", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal", color = TextMain) } },
            containerColor = Field
        )
    }
}

@Composable
private fun Header(onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Logo(40)
        Spacer(Modifier.width(Space.md))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, color = TextMain, modifier = Modifier.weight(1f))
        IconCircleButton(Icons.Rounded.Close, "Tutup", onClose, tone = Tone.Neutral)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Muted,
        modifier = Modifier.padding(start = Space.md, top = Space.md, bottom = Space.xs)
    )
}

/**
 * Baris menu: ikon + label, tinggi seragam. Bawaan: ikon polos. Expressive: ikon dalam lingkaran tonal,
 * baris berbentuk kapsul saat ditekan. iOS: ikon putih di atas petak berwarna, panah di kanan, garis pemisah.
 */
@Composable
private fun NavRow(icon: ImageVector, label: String, tile: Color, divider: Boolean = false, onClick: () -> Unit) {
    if (IsIos) {
        Column {
            if (divider) HorizontalDivider(Modifier.padding(start = 56.dp), thickness = 0.5.dp, color = Line)
            Row(
                Modifier.fillMaxWidth().height(Size.row - 6.dp).tap(onClick = onClick).padding(horizontal = Space.md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(29.dp).clip(RoundedCornerShape(7.dp)).background(tile), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(Space.md + 2.dp))
                Text(label, style = MaterialTheme.typography.bodyLarge, color = TextMain, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Muted, modifier = Modifier.size(Size.icon))
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().height(Size.row - 4.dp)
            .clip(if (IsExpressive) CircleShape else RoundedCornerShape(Radius.sm))
            .tap(onClick = onClick).padding(horizontal = if (IsExpressive) Space.sm else Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (IsExpressive) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Chip), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Accent, modifier = Modifier.size(Size.iconSmall + 2.dp))
            }
            Spacer(Modifier.width(Space.md))
        } else {
            Icon(icon, null, tint = TextMain, modifier = Modifier.size(Size.icon))
            Spacer(Modifier.width(Space.lg))
        }
        Text(label, style = MaterialTheme.typography.labelLarge, color = TextMain)
    }
}

@Composable
private fun ChatRow(c: Conversation, selected: Boolean, enabled: Boolean, onDelete: () -> Unit, onClick: () -> Unit) {
    // Obrolan terpilih: bawaan dan iOS memakai latar abu; Expressive memakai kapsul tonal (warna primer).
    val shape = if (IsExpressive) CircleShape else RoundedCornerShape(Radius.sm)
    val selectedBg = when {
        IsExpressive -> UserBubble
        IsIos -> Chip
        else -> Field
    }
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (selected) selectedBg else Color.Transparent)
            .tap(enabled = enabled, onClick = onClick)
            .padding(start = Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            c.title.ifBlank { "Obrolan" },
            style = MaterialTheme.typography.bodyMedium,
            color = when {
                selected && IsExpressive -> OnUserBubble
                selected -> TextMain
                else -> TextMain.copy(alpha = 0.82f)
            },
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = Space.md)
        )
        // Hapus dari riwayat (dengan konfirmasi).
        IconButton(onClick = onDelete, enabled = enabled) {
            Icon(
                Icons.Rounded.DeleteOutline, "Hapus obrolan",
                tint = if (IsIos) Danger else Muted, modifier = Modifier.size(Size.iconSmall)
            )
        }
    }
}

/** Mengelompokkan obrolan: Hari ini, Kemarin, 7 hari terakhir, Lebih lama. */
private fun groupByDate(chats: List<Conversation>): List<Pair<String, List<Conversation>>> {
    val start = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val day = 24L * 60 * 60 * 1000
    return chats.groupBy {
        when {
            it.updated >= start -> "Hari ini"
            it.updated >= start - day -> "Kemarin"
            it.updated >= start - 7 * day -> "7 hari terakhir"
            else -> "Lebih lama"
        }
    }.toList()
}

private fun initials(state: ChatState): String =
    state.name.split(' ').filter { it.isNotBlank() && state.name != "Akun ChatGPT" }
        .take(2).joinToString("") { it.first().uppercase() }
        .ifBlank { state.account.take(1).uppercase().ifBlank { "?" } }

/** Kartu berisi baris Akun dan Model. */
@Composable
private fun SettingsCard(state: ChatState, vm: ChatViewModel) {
    var accountSheet by remember { mutableStateOf(false) }
    var modelSheet by remember { mutableStateOf(false) }
    var groqSheet by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Radius.lg)
    val modelName = state.models.firstOrNull { it.slug == state.selectedModel }?.displayName ?: "Pilih model"

    Column(
        Modifier.fillMaxWidth().clip(shape).background(Field)
            .then(if (AiBorder) Modifier.border(1.dp, Line, shape) else Modifier)
    ) {
        CardRow(
            leading = { Avatar(initials(state), 28) },
            label = "Akun",
            value = state.name.ifBlank { state.account.ifBlank { "Belum login" } },
            onClick = { accountSheet = true }
        )
        HorizontalDivider(Modifier.padding(start = 60.dp), color = Line)
        CardRow(
            leading = { Icon(Icons.Rounded.AutoAwesome, null, tint = Accent, modifier = Modifier.size(Size.icon)) },
            label = "Model",
            value = modelName,
            enabled = state.connected,
            onClick = { modelSheet = true }
        )
        HorizontalDivider(Modifier.padding(start = 60.dp), color = Line)
        CardRow(
            leading = {
                Box(Modifier.size(28.dp).clip(CircleShape).background(GroqOrange.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Text("G", style = MaterialTheme.typography.labelLarge, color = GroqOrange)
                }
            },
            label = "Groq",
            value = when {
                !state.groq.keySet -> "Belum diatur"
                state.groq.online -> state.groq.models.firstOrNull { it.slug == state.groq.model }?.displayName ?: state.groq.model
                else -> "Offline (kuota habis)"
            },
            onClick = { groqSheet = true }
        )
    }

    if (accountSheet) AccountSheet(state, vm) { accountSheet = false }
    if (modelSheet) ModelSheet(state, vm) { modelSheet = false }
    if (groqSheet) GroqSheet(state, vm) { groqSheet = false }
}

@Composable
private fun CardRow(
    leading: @Composable () -> Unit,
    label: String,
    value: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().height(Size.row + 4.dp)
            .tap(enabled = enabled, onClick = onClick)
            .padding(horizontal = Space.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(Space.lg))
        Text(label, style = MaterialTheme.typography.labelLarge, color = TextMain)
        Spacer(Modifier.width(Space.lg))
        Text(
            value, style = MaterialTheme.typography.bodyMedium, color = Muted,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(Space.xs))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Muted, modifier = Modifier.size(Size.iconSmall + 2.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = Radius.lg, topEnd = Radius.lg),
        containerColor = Field,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Line) }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(bottom = Space.lg), content = content)
    }
}

@Composable
private fun AccountSheet(state: ChatState, vm: ChatViewModel, onDismiss: () -> Unit) {
    Sheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Avatar(initials(state), 72)
            Spacer(Modifier.height(Space.md))
            Text(
                state.name.ifBlank { "Belum login" },
                style = MaterialTheme.typography.titleMedium, color = TextMain, textAlign = TextAlign.Center
            )
            if (state.account.isNotBlank()) {
                Text(state.account, style = MaterialTheme.typography.bodyMedium, color = Muted)
            }
            Spacer(Modifier.height(Space.md))
            Tag(
                if (state.connected) "Terhubung lewat akun ChatGPT" else "Belum terhubung",
                color = if (state.connected) Accent else Muted
            )
        }
        if (state.connected) {
            HorizontalDivider(Modifier.padding(vertical = Space.lg), color = Line)
            SheetRow(Icons.AutoMirrored.Rounded.Logout, "Keluar", Danger, enabled = !state.busy) {
                vm.signOut(); onDismiss()
            }
            Text(
                "Keluar menghapus token, riwayat obrolan, dan pengaturan plugin di perangkat ini.",
                style = MaterialTheme.typography.bodySmall, color = Muted,
                modifier = Modifier.padding(horizontal = Space.xl, vertical = Space.xs)
            )
        }
    }
}

@Composable
private fun ModelSheet(state: ChatState, vm: ChatViewModel, onDismiss: () -> Unit) {
    Sheet(onDismiss) {
        Row(
            Modifier.padding(start = Space.xl, end = Space.md, bottom = Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Pilih model", style = MaterialTheme.typography.titleMedium, color = TextMain, modifier = Modifier.weight(1f))
            IconCircleButton(Icons.Rounded.Refresh, "Muat ulang", vm::loadModels, tone = Tone.Ghost, enabled = !state.busy)
        }
        if (state.busy) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(horizontal = Space.xl, vertical = Space.xs),
                color = Accent, trackColor = Line
            )
        }
        if (state.models.isEmpty()) {
            Text(
                "Belum ada model. Ketuk muat ulang.",
                style = MaterialTheme.typography.bodyMedium, color = Muted, modifier = Modifier.padding(Space.xl)
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(horizontal = Space.md)) {
            items(state.models, key = { it.slug }) { model ->
                val selected = model.slug == state.selectedModel
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md))
                        .background(if (selected) Accent.copy(alpha = 0.12f) else Color.Transparent)
                        .tap(enabled = !state.busy) { vm.selectModel(model.slug); onDismiss() }
                        .padding(horizontal = Space.md, vertical = Space.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(model.displayName, style = MaterialTheme.typography.labelLarge, color = TextMain)
                            if (model.hidden) {
                                Spacer(Modifier.width(Space.sm))
                                Tag("tersembunyi")
                            }
                        }
                        if (model.slug != model.displayName) {
                            Text(model.slug, style = MaterialTheme.typography.bodySmall, color = Muted, fontFamily = Mono)
                        }
                    }
                    if (selected) Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = Accent, modifier = Modifier.size(Size.icon))
                }
            }
        }
    }
}

/** Pengaturan Groq: API key gratis, model, dan status kuota. */
@Composable
private fun GroqSheet(state: ChatState, vm: ChatViewModel, onDismiss: () -> Unit) {
    val g = state.groq
    var key by remember { mutableStateOf("") }
    LaunchedEffect(g.keySet) { if (g.keySet && g.models.isEmpty() && !state.busy) vm.loadGroqModels() }

    Sheet(onDismiss) {
        Column(Modifier.padding(horizontal = Space.xl)) {
            Text("Groq", style = MaterialTheme.typography.titleMedium, color = TextMain)
            Text(
                "Dipakai di obrolan grup. Pakai API key gratis dari console.groq.com/keys. " +
                    "Tier gratis dibatasi per menit dan per hari; jangan kirim data sensitif.",
                style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = Space.xs)
            )
            Spacer(Modifier.height(Space.md))
            Tag(
                when {
                    !g.keySet -> "Belum diatur"
                    g.online -> "Online"
                    else -> "Offline sampai " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(g.offlineUntil))
                },
                color = when { !g.keySet -> Muted; g.online -> GroqOrange; else -> Danger }
            )
            g.error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Danger, modifier = Modifier.padding(top = Space.sm))
            }

            Text(
                if (g.keySet) "GANTI API KEY" else "API KEY", style = MaterialTheme.typography.labelMedium, color = Muted,
                modifier = Modifier.padding(top = Space.lg, bottom = Space.xs)
            )
            val shape = RoundedCornerShape(Radius.sm)
            androidx.compose.foundation.text.BasicTextField(
                value = key, onValueChange = { key = it }, singleLine = true,
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextMain, fontFamily = Mono),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                modifier = Modifier.fillMaxWidth().clip(shape).background(Bg).border(1.dp, Line, shape)
                    .padding(horizontal = Space.md, vertical = Space.md)
            )
            Spacer(Modifier.height(Space.md))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                PillButton("Simpan", { vm.setGroqKey(key); key = "" }, enabled = key.isNotBlank() && !state.busy)
                if (g.keySet) PillButton("Hapus key", { vm.removeGroqKey() }, tone = Tone.Ghost, enabled = !state.busy)
            }
        }

        if (g.models.isNotEmpty()) {
            Text(
                "MODEL", style = MaterialTheme.typography.labelMedium, color = Muted,
                modifier = Modifier.padding(start = Space.xl, top = Space.lg, bottom = Space.xs)
            )
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), contentPadding = PaddingValues(horizontal = Space.md)) {
                items(g.models, key = { it.slug }) { model ->
                    val selected = model.slug == g.model
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.md))
                            .background(if (selected) GroqOrange.copy(alpha = 0.12f) else Color.Transparent)
                            .tap(enabled = !state.busy) { vm.selectGroqModel(model.slug) }
                            .padding(horizontal = Space.md, vertical = Space.md),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(model.displayName, style = MaterialTheme.typography.labelLarge, color = TextMain)
                            if (model.slug != model.displayName) Text(model.slug, style = MaterialTheme.typography.bodySmall, color = Muted, fontFamily = Mono)
                        }
                        if (selected) Icon(Icons.Rounded.CheckCircle, "Dipilih", tint = GroqOrange, modifier = Modifier.size(Size.icon))
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetRow(icon: ImageVector, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.md).height(Size.row).clip(RoundedCornerShape(Radius.sm))
            .tap(enabled = enabled, onClick = onClick).padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(Size.icon))
        Spacer(Modifier.width(Space.lg))
        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
