package com.suirei.shellgpt.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suirei.shellgpt.termux.BootstrapInstaller

@Composable
fun TerminalScreen(onBack: () -> Unit, vm: TerminalViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var draft by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val ready = state.install == BootstrapInstaller.State.Ready
    BackHandler(onBack = onBack)

    LaunchedEffect(state.entries.size, state.entries.lastOrNull()?.output) {
        if (state.entries.isNotEmpty()) list.scrollToItem(state.entries.lastIndex, Int.MAX_VALUE)
    }

    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Kembali", tint = TextMain) }
            Column(Modifier.weight(1f)) {
                Text("Terminal", color = TextMain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(statusText(state.install), color = Muted, fontSize = 12.sp, maxLines = 1)
            }
            IconButton(onClick = vm::clear, enabled = !state.busy && state.entries.isNotEmpty()) {
                Icon(Icons.Outlined.DeleteSweep, "Bersihkan", tint = TextMain)
            }
        }

        when (val s = state.install) {
            is BootstrapInstaller.State.Installing, BootstrapInstaller.State.Checking ->
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Line)
            is BootstrapInstaller.State.Failed -> FailedCard(s.message, vm::install)
            else -> {}
        }

        LazyColumn(
            state = list,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (state.entries.isEmpty() && ready) {
                item {
                    Text(
                        "Termux siap. Coba: uname -a, pkg list-installed, atau pkg install python",
                        color = Muted, fontSize = 13.sp, fontFamily = FontFamily.Monospace
                    )
                }
            }
            items(state.entries, key = { it.id }) { EntryItem(it) }
        }

        val shape = RoundedCornerShape(24.dp)
        val send = { vm.run(draft); draft = "" }
        Row(
            Modifier.padding(12.dp).fillMaxWidth().clip(shape).background(Field).border(1.dp, Line, shape).padding(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$", color = Accent, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 10.dp))
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                enabled = ready,
                textStyle = TextStyle(color = TextMain, fontSize = 15.sp, fontFamily = FontFamily.Monospace),
                cursorBrush = SolidColor(Accent),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 10.dp)
            )
            if (state.busy) {
                CircleButton(onClick = vm::stop, color = TextMain) {
                    Box(Modifier.size(14.dp).background(Bg, RoundedCornerShape(3.dp)))
                }
            } else {
                val can = ready && draft.isNotBlank()
                CircleButton(onClick = send, color = if (can) TextMain else Chip, enabled = can) {
                    Icon(Icons.AutoMirrored.Filled.Send, "Jalankan", tint = if (can) Bg else Muted)
                }
            }
        }
    }
}

private fun statusText(s: BootstrapInstaller.State): String = when (s) {
    BootstrapInstaller.State.Checking -> "Memeriksa Termux..."
    is BootstrapInstaller.State.Installing -> s.step
    BootstrapInstaller.State.Ready -> "Siap"
    is BootstrapInstaller.State.Failed -> "Pemasangan gagal"
}

@Composable
private fun FailedCard(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.padding(12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Field).padding(14.dp)
    ) {
        Text("Termux gagal dipasang", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        SelectionContainer {
            Text(message, color = TextMain, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()))
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = TextMain, contentColor = Bg)) {
            Text("Coba lagi")
        }
    }
}

@Composable
private fun EntryItem(e: TerminalEntry) {
    SelectionContainer {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                Text("$ ", color = Accent, fontFamily = FontFamily.Monospace, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(e.command, color = TextMain, fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            }
            if (e.output.isNotEmpty()) {
                Text(e.output, color = TextMain.copy(alpha = 0.85f), fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
            }
            val footer = when {
                e.running -> "berjalan..."
                e.note != null -> e.note + (e.exitCode?.let { " (exit $it)" } ?: "")
                e.exitCode != null && e.exitCode != 0 -> "exit ${e.exitCode}"
                else -> null
            }
            footer?.let {
                Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 4.dp),
                    color = if (e.running) Accent else if (e.exitCode == 0) Muted else MaterialTheme.colorScheme.error)
            }
        }
    }
}
