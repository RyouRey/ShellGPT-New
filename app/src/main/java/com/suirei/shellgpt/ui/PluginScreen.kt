package com.suirei.shellgpt.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.suirei.shellgpt.chat.InstalledPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Daftar plugin: aktifkan, isi token, tambah dari manifest JSON, hapus. */
@Composable
fun PluginScreen(state: ChatState, vm: ChatViewModel, onBack: () -> Unit) {
    var detailId by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", onBack, tone = Tone.Ghost)
            Column(Modifier.weight(1f).padding(horizontal = Space.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Plugin", style = MaterialTheme.typography.titleMedium, color = TextMain)
                val active = state.plugins.count { it.usable }
                Text(
                    if (active == 0) "Belum ada yang aktif" else "$active aktif",
                    style = MaterialTheme.typography.bodySmall, color = Muted
                )
            }
            IconCircleButton(Icons.Rounded.Add, "Tambah plugin", { adding = true }, tone = Tone.Ghost)
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.md)
        ) {
            item {
                Text(
                    "Plugin menambah pengetahuan dan konektor untuk satu bidang. ChatGPT memakainya sendiri saat relevan.",
                    style = MaterialTheme.typography.bodySmall, color = Muted,
                    modifier = Modifier.padding(bottom = Space.xs)
                )
            }
            items(state.plugins, key = { it.plugin.id }) { p ->
                PluginCard(p, onToggle = { vm.setPluginEnabled(p.plugin.id, it) }, onOpen = { detailId = p.plugin.id })
            }
        }
    }

    state.plugins.firstOrNull { it.plugin.id == detailId }?.let { p ->
        PluginDetailSheet(p, vm, onDismiss = { detailId = null })
    }
    if (adding) AddPluginSheet(vm, onDismiss = { adding = false })
}

@Composable
private fun PluginCard(p: InstalledPlugin, onToggle: (Boolean) -> Unit, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(Radius.lg)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Field).border(1.dp, Line, shape)
            .clickable(role = Role.Button, onClick = onOpen).padding(Space.lg),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(Accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Rounded.Extension, null, tint = Accent, modifier = Modifier.size(Size.icon)) }
        Spacer(Modifier.width(Space.md))
        Column(Modifier.weight(1f)) {
            Text(p.plugin.name, style = MaterialTheme.typography.labelLarge, color = TextMain)
            Text(
                p.plugin.description, style = MaterialTheme.typography.bodySmall, color = Muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(Space.xs + 2.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                if (p.plugin.builtin) Tag("bawaan")
                if (p.plugin.skill.isNotEmpty()) Tag("skill")
                if (p.plugin.mcpServers.isNotEmpty()) Tag("konektor")
                if (p.enabled && p.missingSecrets.isNotEmpty()) Tag("perlu token", color = Danger)
            }
        }
        Spacer(Modifier.width(Space.sm))
        Switch(
            checked = p.enabled, onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = OnAccent, checkedTrackColor = Accent,
                uncheckedThumbColor = Muted, uncheckedTrackColor = Chip, uncheckedBorderColor = Line
            )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PluginSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = Radius.lg, topEnd = Radius.lg),
        containerColor = Field,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Line) }
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = Space.xl).padding(bottom = Space.xl),
            content = content
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Muted,
        modifier = Modifier.padding(top = Space.lg, bottom = Space.xs)
    )
}

@Composable
private fun PluginDetailSheet(p: InstalledPlugin, vm: ChatViewModel, onDismiss: () -> Unit) {
    val plugin = p.plugin
    var showSkill by remember { mutableStateOf(false) }
    val values = remember(plugin.id) { mutableStateMapOf<String, String>() }

    PluginSheet(onDismiss) {
        Text(plugin.name, style = MaterialTheme.typography.titleMedium, color = TextMain)
        Text(
            listOfNotNull("versi ${plugin.version}", plugin.author.ifBlank { null }).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = Muted
        )
        Spacer(Modifier.height(Space.sm))
        Text(plugin.description, style = MaterialTheme.typography.bodyMedium, color = TextMain)

        if (plugin.secrets.isNotEmpty()) {
            SectionTitle("TOKEN")
            plugin.secrets.forEach { s ->
                val saved = !p.secrets[s.key].isNullOrBlank()
                SecretField(
                    label = s.label + if (saved) " (tersimpan)" else "",
                    value = values[s.key].orEmpty(),
                    onValue = { values[s.key] = it }
                )
                if (s.help.isNotBlank()) {
                    Text(s.help, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(top = Space.xs))
                }
                Spacer(Modifier.height(Space.sm))
            }
            PillButton(
                "Simpan token", { vm.setPluginSecrets(plugin.id, values.toMap()); values.clear() },
                icon = Icons.Rounded.Key, enabled = values.values.any { it.isNotBlank() }
            )
        }

        if (plugin.mcpServers.isNotEmpty()) {
            SectionTitle("KONEKTOR (MCP)")
            plugin.mcpServers.forEach { s ->
                Text(s.label, style = MaterialTheme.typography.labelLarge, color = TextMain)
                Text(s.url, style = MaterialTheme.typography.bodySmall, color = Muted, fontFamily = Mono)
                Spacer(Modifier.height(Space.xs))
            }
            Text(
                "Konektor dipanggil oleh server OpenAI, termasuk token di atas.",
                style = MaterialTheme.typography.bodySmall, color = Muted
            )
        }

        if (plugin.skill.isNotEmpty()) {
            SectionTitle("PETUNJUK UNTUK CHATGPT")
            if (showSkill) {
                Text(
                    plugin.skill, style = MaterialTheme.typography.bodySmall, color = TextMain,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sm)).background(Bg).padding(Space.md)
                )
            } else {
                Text(
                    "Lihat petunjuk (${plugin.skill.lines().size} baris)",
                    style = MaterialTheme.typography.labelLarge, color = Accent,
                    modifier = Modifier.clickable(role = Role.Button) { showSkill = true }.padding(vertical = Space.xs)
                )
            }
        }

        if (plugin.packages.isNotEmpty()) {
            SectionTitle("PAKET TERMUX")
            Text(plugin.packages.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = TextMain, fontFamily = Mono)
            Text(
                "Tidak dipasang di ShellGPT-Test (tanpa terminal).",
                style = MaterialTheme.typography.bodySmall, color = Muted
            )
        }

        if (!plugin.builtin) {
            Spacer(Modifier.height(Space.xl))
            PillButton(
                "Hapus plugin", { vm.removePlugin(plugin.id); onDismiss() },
                icon = Icons.Rounded.Delete, tone = Tone.Ghost
            )
        }
    }
}

@Composable
private fun SecretField(label: String, value: String, onValue: (String) -> Unit) {
    val shape = RoundedCornerShape(Radius.sm)
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextMain)
        Spacer(Modifier.height(Space.xs))
        BasicTextField(
            value = value, onValueChange = onValue, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextMain, fontFamily = Mono),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth().clip(shape).background(Bg).border(1.dp, Line, shape)
                .padding(horizontal = Space.md, vertical = Space.md)
        )
    }
}

@Composable
private fun AddPluginSheet(vm: ChatViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)!!.use { s ->
                        val bytes = s.readNBytesCompat(256 * 1024)
                        String(bytes, Charsets.UTF_8)
                    }
                }.getOrElse { e -> error = "Gagal membaca file: ${e.message}"; "" }
            }
        }
    }

    PluginSheet(onDismiss) {
        Text("Tambah plugin", style = MaterialTheme.typography.titleMedium, color = TextMain)
        Spacer(Modifier.height(Space.xs))
        Text(
            "Tempel manifest JSON plugin, atau pilih file .json. Format: docs/PLUGINS.md di repo ShellGPT.",
            style = MaterialTheme.typography.bodySmall, color = Muted
        )
        Spacer(Modifier.height(Space.md))
        val shape = RoundedCornerShape(Radius.sm)
        BasicTextField(
            value = text, onValueChange = { text = it; error = null },
            textStyle = MaterialTheme.typography.bodySmall.copy(color = TextMain, fontFamily = Mono),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 320.dp).clip(shape).background(Bg)
                .border(1.dp, if (error != null) Danger else Line, shape).padding(Space.md),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) Text("{ \"id\": \"...\", \"name\": \"...\", ... }", style = MaterialTheme.typography.bodySmall, color = Muted, fontFamily = Mono)
                    inner()
                }
            }
        )
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Danger, modifier = Modifier.padding(top = Space.sm))
        }
        Spacer(Modifier.height(Space.lg))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            PillButton("Pilih file", { pick.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }, icon = Icons.Rounded.FileOpen, tone = Tone.Neutral)
            PillButton(
                "Tambah", {
                    busy = true
                    scope.launch {
                        val e = vm.addPlugin(text)
                        busy = false
                        if (e == null) onDismiss() else error = e
                    }
                },
                icon = Icons.Rounded.Add, enabled = text.isNotBlank() && !busy
            )
        }
    }
}

/** InputStream.readNBytes baru ada di API 33; minSdk 26. */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    require(read() < 0) { "File lebih dari ${limit / 1024} KB" }
    return out.toByteArray()
}
