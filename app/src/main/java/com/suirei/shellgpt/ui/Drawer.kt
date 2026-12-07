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
fun Drawer(state: ChatState, vm: ChatViewModel, onClose: () -> Unit, onOpenPlugins: () -> Unit) {
    val groups = remember(state.conversations) { groupByDate(state.conversations.filter { it.messages.isNotEmpty() }) }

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
                NavRow(Icons.AutoMirrored.Rounded.LibraryBooks, "Pustaka") {}
                NavRow(Icons.Rounded.Folder, "Proyek") {}
                NavRow(Icons.Rounded.Terminal, "Terminal") {}
                NavRow(Icons.Rounded.Extension, "Plugin", onClick = onOpenPlugins)
                HorizontalDivider(Modifier.padding(vertical = Space.md), color = Line)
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
                    ChatRow(c, selected = c.id == state.currentId, enabled = !state.busy) {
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
        PillButton(
            "Obrolan baru", { vm.newChat(); onClose() }, icon = Icons.Rounded.EditNote,
            enabled = !state.busy,
            modifier = Modifier.align(Alignment.BottomStart).padding(Space.lg).shadow(8.dp, CircleShape)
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

/** Baris menu: ikon + label, tinggi seragam. */
@Composable
private fun NavRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(Size.row - 4.dp).clip(RoundedCornerShape(Radius.sm))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = TextMain, modifier = Modifier.size(Size.icon))
        Spacer(Modifier.width(Space.lg))
        Text(label, style = MaterialTheme.typography.labelLarge, color = TextMain)
    }
}

@Composable
private fun ChatRow(c: Conversation, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        c.title.ifBlank { "Obrolan" },
        style = MaterialTheme.typography.bodyMedium,
        color = if (selected) TextMain else TextMain.copy(alpha = 0.82f),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm))
            .background(if (selected) Field else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.md, vertical = Space.md)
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
    val shape = RoundedCornerShape(Radius.lg)
    val modelName = state.models.firstOrNull { it.slug == state.selectedModel }?.displayName ?: "Pilih model"

    Column(Modifier.fillMaxWidth().clip(shape).background(Field).border(1.dp, Line, shape)) {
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
    }

    if (accountSheet) AccountSheet(state, vm) { accountSheet = false }
    if (modelSheet) ModelSheet(state, vm) { modelSheet = false }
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
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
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
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = Space.lg), content = content)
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
                        .clickable(enabled = !state.busy, role = Role.Button) { vm.selectModel(model.slug); onDismiss() }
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

@Composable
private fun SheetRow(icon: ImageVector, label: String, color: Color, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.md).height(Size.row).clip(RoundedCornerShape(Radius.sm))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(Size.icon))
        Spacer(Modifier.width(Space.lg))
        Text(label, style = MaterialTheme.typography.labelLarge, color = color)
    }
}
