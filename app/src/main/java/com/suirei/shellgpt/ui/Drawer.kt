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
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suirei.shellgpt.chat.Conversation
import java.util.Calendar

/** Menu samping layar penuh. */
@Composable
fun Drawer(state: ChatState, vm: ChatViewModel, onClose: () -> Unit, onOpenTerminal: () -> Unit) {
    val groups = remember(state.conversations) { groupByDate(state.conversations.filter { it.messages.isNotEmpty() }) }

    Box(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)
        ) {
            item { Header(onClose) }
            item { Spacer(Modifier.height(12.dp)); SettingsCard(state, vm) }
            item {
                Spacer(Modifier.height(12.dp))
                // Pustaka, Proyek, dan Plugin belum punya fungsi.
                DrawerItem(Icons.AutoMirrored.Outlined.LibraryBooks, "Pustaka") {}
                DrawerItem(Icons.Outlined.Folder, "Proyek") {}
                DrawerItem(Icons.Outlined.Terminal, "Terminal") { onClose(); onOpenTerminal() }
                DrawerItem(Icons.Outlined.Extension, "Plugin") {}
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = Line)
            }
            if (groups.isEmpty()) {
                item {
                    Text(
                        "Belum ada obrolan. Mulai dengan tombol Obrolan di bawah.",
                        color = Muted, fontSize = 14.sp, modifier = Modifier.padding(12.dp)
                    )
                }
            }
            groups.forEach { (label, chats) ->
                item(key = "h-$label") {
                    Text(
                        label, color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp)
                    )
                }
                items(chats, key = { it.id }) { c ->
                    ChatRow(c, selected = c.id == state.currentId, enabled = !state.busy) {
                        vm.openChat(c.id); onClose()
                    }
                }
            }
        }

        // Gradasi agar daftar memudar di belakang tombol.
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(96.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Bg)))
        )
        Row(
            Modifier.align(Alignment.BottomStart).padding(16.dp).height(52.dp)
                .shadow(8.dp, CircleShape).clip(CircleShape).background(Accent)
                .clickable(enabled = !state.busy) { vm.newChat(); onClose() }
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Edit, null, tint = Bg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Obrolan", color = Bg, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Header(onClose: () -> Unit) {
    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(Accent.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) { Text(">_", color = Accent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        Spacer(Modifier.width(12.dp))
        Text("ShellGPT", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Box(
            Modifier.size(42.dp).clip(CircleShape).background(Field).clickable(onClick = onClose),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Outlined.Close, "Tutup", tint = TextMain, modifier = Modifier.size(20.dp)) }
    }
}

@Composable
private fun DrawerItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = TextMain, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChatRow(c: Conversation, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        c.title.ifBlank { "Obrolan" },
        color = if (selected) TextMain else TextMain.copy(alpha = 0.85f),
        fontSize = 15.sp,
        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Field else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp)
    )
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
    val shape = RoundedCornerShape(20.dp)
    val modelName = state.models.firstOrNull { it.slug == state.selectedModel }?.displayName ?: "Pilih model"

    Column(Modifier.fillMaxWidth().clip(shape).background(Field).border(1.dp, Line, shape)) {
        CardRow(
            leading = { Avatar(state, 28) },
            label = "Akun",
            value = state.name.ifBlank { state.account.ifBlank { "Belum login" } },
            onClick = { accountSheet = true }
        )
        HorizontalDivider(Modifier.padding(start = 58.dp), color = Line)
        CardRow(
            leading = { Icon(Icons.Outlined.AutoAwesome, null, tint = Accent, modifier = Modifier.size(22.dp)) },
            label = "Model",
            value = modelName,
            enabled = state.connected,
            onClick = { modelSheet = true }
        )
    }

    if (accountSheet) AccountSheet(state, vm) { accountSheet = false }
    if (modelSheet) ModelSheet(state, vm) { modelSheet = false }
}

@Composable
private fun Avatar(state: ChatState, size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(Accent),
        contentAlignment = Alignment.Center
    ) { Text(initials(state), color = Bg, fontSize = (size * 0.38).sp, fontWeight = FontWeight.Bold) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Field,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Line) }
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp), content = content)
    }
}

@Composable
private fun AccountSheet(state: ChatState, vm: ChatViewModel, onDismiss: () -> Unit) {
    Sheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Avatar(state, 72)
            Spacer(Modifier.height(14.dp))
            Text(
                state.name.ifBlank { "Belum login" },
                color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
            )
            if (state.account.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(state.account, color = Muted, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (state.connected) "Terhubung lewat akun ChatGPT" else "Belum terhubung",
                color = if (state.connected) Accent else Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                modifier = Modifier.clip(CircleShape).background(Bg).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        if (state.connected) {
            HorizontalDivider(Modifier.padding(vertical = 16.dp), color = Line)
            SheetAction(Icons.AutoMirrored.Outlined.Logout, "Keluar", MaterialTheme.colorScheme.error, enabled = !state.busy) {
                vm.signOut(); onDismiss()
            }
            Text(
                "Keluar akan menghapus token dan riwayat obrolan di perangkat ini.",
                color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
    }
}

@Composable
private fun ModelSheet(state: ChatState, vm: ChatViewModel, onDismiss: () -> Unit) {
    Sheet(onDismiss) {
        Row(Modifier.padding(start = 24.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Pilih model", color = TextMain, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = vm::loadModels, enabled = !state.busy) {
                Icon(Icons.Outlined.Refresh, "Muat ulang", tint = if (state.busy) Muted else TextMain)
            }
        }
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 24.dp), color = Accent, trackColor = Line)
        if (state.models.isEmpty()) {
            Text(
                "Belum ada model. Ketuk muat ulang.",
                color = Muted, fontSize = 14.sp, modifier = Modifier.padding(24.dp)
            )
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
            items(state.models, key = { it.slug }) { model ->
                val selected = model.slug == state.selectedModel
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable(enabled = !state.busy) { vm.selectModel(model.slug); onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(model.displayName, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                            if (model.hidden) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "tersembunyi", color = Muted, fontSize = 11.sp,
                                    modifier = Modifier.clip(CircleShape).background(Bg)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (model.slug != model.displayName) {
                            Text(model.slug, color = Muted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    if (selected) Icon(Icons.Outlined.Check, "Dipilih", tint = Accent)
                }
            }
        }
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = color, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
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
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { leading() }
        Spacer(Modifier.width(14.dp))
        Text(label, color = TextMain, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(16.dp))
        Text(
            value, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(4.dp))
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Muted, modifier = Modifier.size(20.dp))
    }
}
