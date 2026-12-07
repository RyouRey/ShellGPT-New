package com.suirei.shellgpt.ui

import android.app.Activity
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.suirei.shellgpt.auth.EncryptedSiwcTokenStore
import com.suirei.shellgpt.auth.SessionExpiredException
import com.suirei.shellgpt.auth.SiwcAuthRepository
import com.suirei.shellgpt.chat.ChatRepository
import com.suirei.shellgpt.chat.ChatStore
import com.suirei.shellgpt.chat.Conversation
import com.suirei.shellgpt.chat.Message
import com.suirei.shellgpt.chat.Model
import com.suirei.shellgpt.chat.ModelCache
import com.suirei.shellgpt.chat.InstalledPlugin
import com.suirei.shellgpt.chat.McpClient
import com.suirei.shellgpt.chat.Persona
import com.suirei.shellgpt.chat.Plugin
import com.suirei.shellgpt.chat.PluginStore
import com.suirei.shellgpt.chat.PluginTools
import com.suirei.shellgpt.chat.ToolUse
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatState(
    /** Terbaru di atas. */
    val conversations: List<Conversation> = emptyList(),
    /** null berarti obrolan baru yang belum dikirim. */
    val currentId: String? = null,
    val connected: Boolean = false,
    val account: String = "",
    val name: String = "",
    val models: List<Model> = emptyList(),
    val selectedModel: String = "",
    val busy: Boolean = false,
    val status: String = "Belum terhubung",
    val plugins: List<InstalledPlugin> = emptyList()
) {
    val messages: List<Message>
        get() = conversations.firstOrNull { it.id == currentId }?.messages.orEmpty()
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private companion object { const val MAX_TOOL_ROUNDS = 8 }

    private val store = EncryptedSiwcTokenStore(application)
    private val auth = SiwcAuthRepository(store, appName = "ShellGPT")
    private val chat = ChatRepository(store) { auth.refreshSession() }
    private val cache = ModelCache(application)
    private val chats = ChatStore(application)
    private val pluginStore = PluginStore(application)
    private var job: Job? = null

    private val _state = MutableStateFlow(
        ChatState(models = cache.load(), selectedModel = cache.selected)
    )
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = chats.load().sortedByDescending { it.updated }
            _state.update { s -> s.copy(conversations = saved + s.conversations) }
            reloadPlugins()
        }
        if (store.siwcAccessToken().isNotBlank()) {
            _state.update { it.copy(connected = true, account = store.accountEmail(), name = store.accountName()) }
            loadModels()
        }
    }

    fun signIn(activity: Activity) = run("Menunggu login di browser...") {
        val result = auth.signIn(activity)
        _state.update { it.copy(connected = true, account = result.email, name = result.name) }
        check(result.planUsageAllowed) { "Login berhasil, tetapi izin pemakaian paket ChatGPT belum diberikan" }
        fetchModels()
    }

    fun loadModels() = run("Memuat model...") { fetchModels() }

    private suspend fun fetchModels() {
        val models = chat.listModels()
        cache.save(models)
        val selected = cache.selected.takeIf { slug -> models.any { it.slug == slug } }
            ?: models.firstOrNull()?.slug.orEmpty()
        cache.selected = selected
        _state.update { it.copy(models = models, selectedModel = selected) }
    }

    fun selectModel(slug: String) {
        cache.selected = slug
        _state.update { it.copy(selectedModel = slug) }
    }

    fun send(raw: String) {
        val text = raw.trim()
        val current = _state.value
        if (text.isEmpty() || current.busy || !current.connected || current.selectedModel.isBlank()) return

        val id = current.currentId ?: UUID.randomUUID().toString()
        val question = Message(fromUser = true, text = text)
        val answer = Message(fromUser = false, text = "")
        val input = JSONArray()
        (current.messages + question).filter { it.text.isNotBlank() }.forEach { m ->
            input.put(JSONObject().put("role", if (m.fromUser) "user" else "assistant").put("content", m.text))
        }
        updateConversation(id) { it + question + answer }

        fun note(use: ToolUse) = editMessage(id, answer.id) { it.copy(tools = it.tools + use) }

        run(
            "ChatGPT sedang menjawab...",
            onError = { message -> editMessage(id, answer.id) { it.copy(error = message) } }
        ) {
            val plugins = PluginTools(current.plugins, connectors(current.plugins, ::note))
            val instructions = listOfNotNull(Persona.instructions(terminalConnected = false), plugins.instructions())
                .joinToString("\n\n")
            val tools = plugins.tools()
            // Putaran berulang: model boleh membaca skill plugin, lalu melanjutkan jawabannya.
            repeat(MAX_TOOL_ROUNDS) {
                val turn = chat.turn(
                    current.selectedModel, instructions, input, tools,
                    onDelta = { delta -> editMessage(id, answer.id) { it.copy(text = it.text + delta) } }
                )
                if (turn.calls.isEmpty()) return@run
                if (turn.text.isNotBlank()) input.put(JSONObject().put("role", "assistant").put("content", turn.text))
                for (call in turn.calls) {
                    input.put(
                        JSONObject().put("type", "function_call").put("call_id", call.callId)
                            .put("name", call.name).put("arguments", call.arguments)
                    )
                    _state.update { it.copy(status = "Memakai plugin...") }
                    val handled = plugins.handle(call)
                    note(handled.note)
                    input.put(JSONObject().put("type", "function_call_output").put("call_id", call.callId).put("output", handled.output))
                    _state.update { it.copy(status = "ChatGPT sedang menjawab...") }
                }
            }
            error("Berhenti setelah $MAX_TOOL_ROUNDS putaran tool")
        }
    }

    // ---- Plugin ----

    /** Koneksi MCP yang sudah terbuka, per plugin + server + header (token). */
    private val mcpCache = mutableMapOf<String, PluginTools.Connector>()

    /** Menghubungkan server MCP dari plugin aktif; kegagalan dicatat di pesan, tidak menghentikan jawaban. */
    private suspend fun connectors(plugins: List<InstalledPlugin>, note: (ToolUse) -> Unit): List<PluginTools.Connector> {
        val result = mutableListOf<PluginTools.Connector>()
        for (p in plugins.filter { it.usable }) {
            for (server in p.plugin.mcpServers) {
                val headers = p.headers(server)
                val key = "${p.plugin.id}|${server.label}|${server.url}|${headers.hashCode()}"
                val cached = mcpCache[key]
                if (cached != null) { result += cached; continue }
                _state.update { it.copy(status = "Menghubungkan ${p.plugin.name}...") }
                try {
                    val client = McpClient(server.url, headers)
                    val tools = client.listTools().let { all ->
                        if (server.allowedTools.isEmpty()) all else all.filter { it.name in server.allowedTools }
                    }
                    val c = PluginTools.Connector(p, server, client, tools)
                    mcpCache[key] = c
                    result += c
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    note(ToolUse(p.plugin.name, "menghubungkan", (e.message ?: e.toString()).take(120)))
                }
            }
        }
        _state.update { it.copy(status = "ChatGPT sedang menjawab...") }
        return result
    }

    private fun reloadPlugins() {
        val list = runCatching { pluginStore.load() }.getOrDefault(emptyList())
        _state.update { it.copy(plugins = list) }
    }

    private fun pluginAction(action: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching(action).onFailure { e -> _state.update { it.copy(status = e.message ?: "Plugin gagal") } }
            reloadPlugins()
        }
    }

    fun setPluginEnabled(id: String, enabled: Boolean) = pluginAction { pluginStore.setEnabled(id, enabled) }

    fun setPluginSecrets(id: String, values: Map<String, String>) = pluginAction {
        pluginStore.setSecrets(id, values)
        mcpCache.keys.removeAll { it.startsWith("$id|") }
    }

    fun removePlugin(id: String) = pluginAction { pluginStore.remove(id) }

    /** Menambah plugin dari teks manifest. Mengembalikan pesan error, atau null bila berhasil. */
    suspend fun addPlugin(json: String): String? = kotlinx.coroutines.withContext(Dispatchers.IO) {
        runCatching { pluginStore.add(Plugin.parse(json)) }
            .also { reloadPlugins() }
            .exceptionOrNull()?.let { it.message ?: "Manifest tidak valid" }
    }

    fun stop() { job?.cancel() }

    fun newChat() {
        if (!_state.value.busy) _state.update { it.copy(currentId = null) }
    }

    fun openChat(id: String) {
        if (!_state.value.busy) _state.update { it.copy(currentId = id) }
    }

    fun signOut() {
        if (_state.value.busy) return
        store.clearSiwcSession()
        cache.clear()
        chats.clear()
        runCatching { pluginStore.clear() }
        _state.value = ChatState(status = "Token lokal dan riwayat dihapus")
        viewModelScope.launch(Dispatchers.IO) { reloadPlugins() }
    }

    /** Satu pekerjaan pada satu waktu, dengan penanganan error seragam. */
    private fun run(status: String, onError: ((String) -> Unit)? = null, block: suspend () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, status = status) }
        job = viewModelScope.launch {
            var result = "Siap"
            try {
                block()
            } catch (e: CancellationException) {
                result = "Dihentikan"
                throw e
            } catch (e: SessionExpiredException) {
                // Refresh token ditolak: sesi lokal dibuang agar tombol Connect muncul. Riwayat obrolan tetap.
                store.clearSiwcSession()
                result = e.message ?: "Sesi login berakhir"
                _state.update { it.copy(connected = false, account = "", name = "") }
                onError?.invoke(result)
            } catch (e: Exception) {
                val message = e.message ?: "Kesalahan tidak diketahui"
                result = message
                onError?.invoke(message)
            } finally {
                _state.update { it.copy(busy = false, status = result) }
                persist()
            }
        }
    }

    private fun persist() {
        val snapshot = _state.value.conversations
        viewModelScope.launch(Dispatchers.IO) { runCatching { chats.save(snapshot) } }
    }

    /** Mengubah isi satu obrolan, memberi judul, dan memindahkannya ke atas daftar. */
    private fun updateConversation(id: String, change: (List<Message>) -> List<Message>) {
        _state.update { s ->
            val old = s.conversations.firstOrNull { it.id == id }
            val messages = change(old?.messages.orEmpty())
            val title = old?.title?.takeIf { it.isNotBlank() }
                ?: messages.firstOrNull { it.fromUser }?.text?.lineSequence()?.first()?.take(48).orEmpty()
            val updated = Conversation(id, title, messages, System.currentTimeMillis())
            s.copy(currentId = id, conversations = listOf(updated) + s.conversations.filter { it.id != id })
        }
    }

    private fun editMessage(conversationId: String, messageId: String, change: (Message) -> Message) {
        updateConversation(conversationId) { list -> list.map { if (it.id == messageId) change(it) else it } }
    }
}
