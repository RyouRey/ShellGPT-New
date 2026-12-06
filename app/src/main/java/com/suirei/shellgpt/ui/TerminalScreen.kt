package com.suirei.shellgpt.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.suirei.shellgpt.termux.BootstrapInstaller

/** Teks terminal: monospace, sedikit lebih kecil dari teks obrolan. */
@Composable
private fun termText() = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono)

/** Terminal manual: dikendalikan pengguna, sesi bash terpisah dari sesi ChatGPT. */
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.md, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconCircleButton(Icons.AutoMirrored.Rounded.ArrowBack, "Kembali", onBack, tone = Tone.Ghost)
            Column(Modifier.weight(1f).padding(horizontal = Space.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Terminal", style = MaterialTheme.typography.titleMedium, color = TextMain)
                Text(
                    statusText(state.install), style = MaterialTheme.typography.bodySmall,
                    color = if (ready) Muted else Accent, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            IconCircleButton(
                Icons.Rounded.DeleteSweep, "Bersihkan", vm::clear, tone = Tone.Ghost,
                enabled = !state.busy && state.entries.isNotEmpty()
            )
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
            contentPadding = PaddingValues(horizontal = Space.lg, vertical = Space.md),
            verticalArrangement = Arrangement.spacedBy(Space.lg)
        ) {
            if (state.entries.isEmpty() && ready) {
                item {
                    Text(
                        "Termux siap. Coba: uname -a, pkg list-installed, atau pkg install python",
                        style = termText(), color = Muted
                    )
                }
            }
            items(state.entries, key = { it.id }) { EntryItem(it) }
        }

        val shape = RoundedCornerShape(Radius.lg + 4.dp)
        val send = { vm.run(draft); draft = "" }
        Row(
            Modifier.padding(horizontal = Space.md, vertical = Space.sm).fillMaxWidth().clip(shape)
                .background(Field).border(1.dp, Line, shape).padding(Space.xs + 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "$", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono, fontWeight = FontWeight.Bold),
                color = Accent, modifier = Modifier.padding(start = Space.md)
            )
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                enabled = ready,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono, color = TextMain),
                cursorBrush = SolidColor(Accent),
                maxLines = 5,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Send
                ),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f).padding(horizontal = Space.sm, vertical = 10.dp)
            )
            if (state.busy) {
                IconCircleButton(Icons.Rounded.Stop, "Hentikan", vm::stop, tone = Tone.Neutral)
            } else {
                IconCircleButton(
                    Icons.Rounded.ArrowUpward, "Jalankan", { send() }, tone = Tone.Primary,
                    enabled = ready && draft.isNotBlank()
                )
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
    val shape = RoundedCornerShape(Radius.lg)
    Column(
        Modifier.padding(Space.md).fillMaxWidth().clip(shape).background(Danger.copy(alpha = 0.08f))
            .border(1.dp, Danger.copy(alpha = 0.3f), shape).padding(Space.lg)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.ErrorOutline, null, tint = Danger, modifier = Modifier.size(Size.icon))
            Spacer(Modifier.width(Space.sm))
            Text("Termux gagal dipasang", style = MaterialTheme.typography.labelLarge, color = Danger)
        }
        Spacer(Modifier.height(Space.sm))
        SelectionContainer {
            Text(
                message, style = termText(), color = TextMain,
                modifier = Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())
            )
        }
        Spacer(Modifier.height(Space.md))
        PillButton("Coba lagi", onRetry, icon = Icons.Rounded.Refresh, tone = Tone.Neutral)
    }
}

@Composable
private fun EntryItem(e: TerminalEntry) {
    SelectionContainer {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.Top) {
                Text("$ ", style = termText().copy(fontWeight = FontWeight.Bold), color = Accent)
                Text(
                    e.command, style = termText().copy(fontWeight = FontWeight.SemiBold), color = TextMain,
                    modifier = Modifier.weight(1f)
                )
            }
            if (e.output.isNotEmpty()) {
                Text(
                    e.output, style = termText(), color = TextMain.copy(alpha = 0.85f),
                    modifier = Modifier.padding(top = Space.xs)
                )
            }
            val footer = when {
                e.running -> "berjalan..."
                e.note != null -> e.note + (e.exitCode?.let { " (exit $it)" } ?: "")
                e.exitCode != null && e.exitCode != 0 -> "exit ${e.exitCode}"
                else -> null
            }
            footer?.let {
                Text(
                    it, style = MaterialTheme.typography.labelSmall.copy(fontFamily = Mono),
                    modifier = Modifier.padding(top = Space.xs),
                    color = if (e.running) Accent else if (e.exitCode == 0) Muted else Danger
                )
            }
        }
    }
}
