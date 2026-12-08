package com.suirei.shellgpt.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pengaturan: jenis tampilan (tema) dan riwayat obrolan. */
@Composable
fun SettingsScreen(state: ChatState, vm: ChatViewModel, onBack: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    BackHandler(onBack = onBack)

    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", onBack, tone = Tone.Ghost)
            Text(
                "Pengaturan", style = MaterialTheme.typography.titleMedium, color = TextMain,
                modifier = Modifier.weight(1f).padding(horizontal = Space.sm)
            )
            Spacer(Modifier.width(Size.button))
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = Space.lg, vertical = Space.sm),
            verticalArrangement = Arrangement.spacedBy(Space.md)
        ) {
            SectionTitle("Tampilan")
            Text(
                "Semua tema memakai mode gelap; yang berbeda gaya tampilannya.",
                style = MaterialTheme.typography.bodySmall, color = Muted
            )
            UiStyle.entries.forEach { style ->
                ThemeOption(style, selected = Looks.style == style) { Looks.select(style) }
            }

            Spacer(Modifier.height(Space.sm))
            SectionTitle("Riwayat obrolan")
            val count = state.history.size
            Text(
                if (count == 0) "Belum ada riwayat. Riwayat hanya berisi obrolan solo dengan ChatGPT."
                else "$count obrolan solo tersimpan. Obrolan grup tidak masuk riwayat.",
                style = MaterialTheme.typography.bodySmall, color = Muted
            )
            PillButton(
                "Hapus semua riwayat", { confirmClear = true }, icon = Icons.Rounded.DeleteSweep,
                tone = Tone.Neutral, enabled = count > 0 && !state.busy
            )

            Spacer(Modifier.height(Space.sm))
            SectionTitle("Obrolan grup")
            val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            val context = LocalContext.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Tetap ngobrol saat aplikasi ditutup", style = MaterialTheme.typography.labelLarge, color = TextMain)
                    Text(
                        "ChatGPT atau Groq sesekali memulai obrolan dan kamu dapat notifikasi. " +
                            "Tidak ada pesan antara jam 23.00 dan 07.00. Memakai kuota ChatGPT dan Groq.",
                        style = MaterialTheme.typography.bodySmall, color = Muted
                    )
                }
                Spacer(Modifier.width(Space.md))
                Switch(
                    checked = state.groupBackground,
                    onCheckedChange = { on ->
                        vm.setGroupBackground(on)
                        if (on && Build.VERSION.SDK_INT >= 33 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
                    colors = appSwitchColors()
                )
            }
            Text(
                if (state.groupStarted == 0L) "Belum dimulai. Obrolan grup direset 7 hari setelah pesan pertama."
                else "Direset otomatis pada ${dateText(state.groupStarted + GROUP_LIFETIME)}.",
                style = MaterialTheme.typography.bodySmall, color = Muted
            )
            Spacer(Modifier.height(Space.xl))
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Hapus semua riwayat?") },
            text = { Text("Semua obrolan solo dihapus dari HP ini dan tidak bisa dikembalikan. Obrolan grup tidak ikut terhapus.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteAllChats(); confirmClear = false }) { Text("Hapus", color = Danger) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Batal", color = TextMain) } },
            containerColor = Field
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = TextMain, modifier = Modifier.padding(top = Space.sm))
}

/** Pilihan tema dengan pratinjau kecil: latar, gelembung pengguna, gelembung AI, dan tombol aksi. */
@Composable
private fun ThemeOption(style: UiStyle, selected: Boolean, onClick: () -> Unit) {
    val look = Looks.lookOf(style)
    val shape = RoundedCornerShape(Radius.lg)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Field)
            .border(if (selected) 2.dp else 1.dp, if (selected) Accent else Line, shape)
            .tap(role = Role.RadioButton, onClick = onClick)
            .padding(Space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Preview(look)
        Column(Modifier.weight(1f).padding(horizontal = Space.md)) {
            Text(style.label, style = MaterialTheme.typography.labelLarge, color = TextMain)
            Spacer(Modifier.height(2.dp))
            Text(style.description, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Icon(
            if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
            tint = if (selected) Accent else Muted, modifier = Modifier.size(Size.icon)
        )
    }
}

@Composable
private fun Preview(look: Look) {
    Column(
        Modifier.width(76.dp).clip(RoundedCornerShape(look.radiusSm)).background(look.bg)
            .border(1.dp, look.line, RoundedCornerShape(look.radiusSm)).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            Modifier.align(Alignment.End).width(40.dp).height(12.dp)
                .clip(RoundedCornerShape(look.radiusMd / 3)).background(look.userBubble)
        )
        Box(
            Modifier.width(48.dp).height(12.dp).clip(RoundedCornerShape(look.radiusMd / 3)).background(look.aiBubble)
                .then(if (look.aiBorder) Modifier.border(1.dp, look.line, RoundedCornerShape(look.radiusMd / 3)) else Modifier)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).height(12.dp).clip(CircleShape).background(look.field))
            Spacer(Modifier.width(4.dp))
            Box(Modifier.size(12.dp).clip(CircleShape).background(look.accent))
        }
    }
}

private fun dateText(time: Long): String =
    SimpleDateFormat("EEEE, d MMMM yyyy HH:mm", Locale("id", "ID")).format(Date(time))
