package com.suirei.shellgpt.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.suirei.shellgpt.termux.BootstrapInstaller
import com.suirei.shellgpt.termux.TermuxRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class TerminalEntry(
    val command: String,
    val output: String = "",
    val exitCode: Int? = null,
    val note: String? = null,
    val running: Boolean = true,
    val id: String = UUID.randomUUID().toString()
)

data class TerminalState(
    val install: BootstrapInstaller.State = BootstrapInstaller.State.Checking,
    val entries: List<TerminalEntry> = emptyList(),
    val busy: Boolean = false
)

/** Terminal manual untuk mencoba Termux internal: satu perintah dijalankan pada satu waktu. */
class TerminalViewModel(application: Application) : AndroidViewModel(application) {
    private val termux = TermuxRuntime.get(application)
    private val _state = MutableStateFlow(TerminalState())
    val state = _state.asStateFlow()
    private var job: Job? = null

    init {
        viewModelScope.launch { termux.installer.state.collect { s -> _state.update { it.copy(install = s) } } }
        install()
    }

    fun install() {
        viewModelScope.launch { runCatching { termux.installer.ensureInstalled() } }
    }

    fun run(raw: String) {
        val command = raw.trim()
        if (command.isEmpty() || _state.value.busy || !termux.installer.isReady) return
        val entry = TerminalEntry(command)
        _state.update { it.copy(entries = it.entries + entry, busy = true) }
        job = viewModelScope.launch {
            try {
                val r = termux.shell.run(command, timeoutMs = 10 * 60_000)
                edit(entry.id) { it.copy(output = r.output, exitCode = r.exitCode, note = r.note, running = false) }
            } catch (e: CancellationException) {
                edit(entry.id) { it.copy(note = "Dihentikan", exitCode = -1, running = false) }
                throw e
            } catch (e: Exception) {
                edit(entry.id) { it.copy(note = e.message ?: e.toString(), exitCode = -1, running = false) }
            } finally {
                _state.update { it.copy(busy = false) }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun clear() {
        if (!_state.value.busy) _state.update { it.copy(entries = emptyList()) }
    }

    private fun edit(id: String, change: (TerminalEntry) -> TerminalEntry) {
        _state.update { s -> s.copy(entries = s.entries.map { if (it.id == id) change(it) else it }) }
    }
}
