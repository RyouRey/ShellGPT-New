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
import com.suirei.shellgpt.chat.ChatMode
import com.suirei.shellgpt.chat.GeminiClient
import com.suirei.shellgpt.chat.GeminiLimitException
import com.suirei.shellgpt.chat.GeminiStore
import com.suirei.shellgpt.chat.GroupTranscript
import com.suirei.shellgpt.chat.InstalledPlugin
import com.suirei.shellgpt.chat.Speaker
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
    val plugins: List<InstalledPlugin> = emptyList(),
    val mode: ChatMode = ChatMode.SOLO,
    val gemini: GeminiState = GeminiState()
) {
    val messages: List<Message>
        get() = conversations.firstOrNull { it.id == currentId }?.messages.orEmpty()
}

/** Status Gemini. [offlineUntil] > sekarang berarti kuota habis dan Gemini tidak ikut menjawab. */
data class GeminiState(
    val keySet: Boolean = false,
    val model: String = "",
    val models: List<Model> = emptyList(),
    val offlineUntil: Long = 0,
    /** Pemberitahuan "Gemini offline" sudah ditampilkan untuk masa offline ini. */
    val notified: Boolean = false,
    val error: String? = null
) {
    val online: Boolean get() = keySet && model.isNotBlank() && System.currentTimeMillis() >= offlineUntil
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private companion object {
        const val MAX_TOOL_ROUNDS = 8
        const val DEBATE_ROUNDS = 3
    }

    private val store = EncryptedSiwcTokenStore(application)
    private val auth = SiwcAuthRepository(store, appName = "ShellGPT")
    private val chat = ChatRepository(store) { auth.refreshSession() }
    private val cache = ModelCache(application)
    private val chats = ChatStore(application)
    private val pluginStore = PluginStore(application)
    private val geminiStore = GeminiStore(application)
    private var job: Job? = null

    private val _state = MutableStateFlow(
        ChatState(
            models = cache.load(), selectedModel = cache.selected, mode = geminiStore.mode,
            gemini = GeminiState(keySet = geminiStore.apiKey.isNotBlank(), model = geminiStore.model)
        )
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
        updateConversation(id) { it + Message(fromUser = true, text = text) }

        val lower = text.lowercase()
        val onlyGemini = "@gemini" in lower && "@chatgpt" !in lower
        val onlyChatgpt = "@chatgpt" in lower && "@gemini" !in lower

        run("ChatGPT sedang menjawab...") {
            when (current.mode) {
                ChatMode.SOLO -> chatgptTurn(id, current, labelled = false)
                ChatMode.GROUP -> {
                    if (!onlyGemini) chatgptTurn(id, current, labelled = true)
                    if (!onlyChatgpt) geminiTurn(id, debate = false)
                }
                ChatMode.DEBATE -> debate(id, current)
            }
        }
    }

    /** Diskusi otomatis: ChatGPT dan Gemini bergantian, lalu ChatGPT menyimpulkan. */
    private suspend fun debate(id: String, current: ChatState) {
        for (round in 1..DEBATE_ROUNDS) {
            val note = "[Diskusi putaran $round dari $DEBATE_ROUNDS.]"
            chatgptTurn(id, current, labelled = true, extra = Persona.DEBATE, nudge = if (round > 1) note else null)
            if (!geminiTurn(id, debate = true)) break
        }
        chatgptTurn(
            id, current, labelled = true,
            nudge = "[Diskusi selesai. Tulis kesimpulan singkat untuk pengguna: poin yang disepakati, yang masih berbeda, dan saran akhir.]"
        )
    }

    /**
     * Satu jawaban ChatGPT (dengan plugin). [labelled]: pesan diberi label ChatGPT (mode grup/diskusi).
     * [nudge]: catatan tambahan sebagai giliran pengguna, misalnya perintah menyimpulkan.
     */
    private suspend fun chatgptTurn(
        id: String,
        current: ChatState,
        labelled: Boolean,
        extra: String? = null,
        nudge: String? = null
    ) {
        _state.update { it.copy(status = "ChatGPT sedang menjawab...") }
        val history = messagesOf(id)
        val answer = Message(fromUser = false, text = "", speaker = if (labelled) Speaker.CHATGPT else null)
        updateConversation(id) { it + answer }
        fun note(use: ToolUse) = editMessage(id, answer.id) { it.copy(tools = it.tools + use) }

        val input = JSONArray()
        if (labelled) {
            GroupTranscript.build(history, Speaker.CHATGPT).forEach { (mine, t) ->
                input.put(JSONObject().put("role", if (mine) "assistant" else "user").put("content", t))
            }
        } else {
            history.filter { it.text.isNotBlank() && !it.isSystem }.forEach { m ->
                input.put(JSONObject().put("role", if (m.fromUser) "user" else "assistant").put("content", m.text))
            }
        }
        nudge?.let { input.put(JSONObject().put("role", "user").put("content", it)) }

        try {
            val plugins = PluginTools(current.plugins, connectors(current.plugins, ::note))
            val instructions = listOfNotNull(
                Persona.instructions(terminalConnected = false),
                if (labelled) Persona.CHATGPT_GROUP else null,
                extra,
                plugins.instructions()
            ).joinToString("\n\n")
            val tools = plugins.tools()
            // Putaran berulang: model boleh membaca skill plugin, lalu melanjutkan jawabannya.
            repeat(MAX_TOOL_ROUNDS) {
                val turn = chat.turn(
                    current.selectedModel, instructions, input, tools,
                    onDelta = { delta -> editMessage(id, answer.id) { it.copy(text = it.text + delta) } }
                )
                if (turn.calls.isEmpty()) return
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            editMessage(id, answer.id) { it.copy(error = e.message ?: "Kesalahan tidak diketahui") }
            throw e
        }
    }

    /**
     * Satu jawaban Gemini. Mengembalikan false bila Gemini tidak ikut (tanpa key, offline, atau kuota habis).
     * Saat kuota habis, pemberitahuan "Gemini offline" muncul sekali per masa offline, seperti di grup chat.
     */
    private suspend fun geminiTurn(id: String, debate: Boolean): Boolean {
        val g = _state.value.gemini
        if (!g.keySet || g.model.isBlank()) {
            if (!g.notified) {
                systemNotice(id, "Gemini belum diatur. Isi API key Gemini di menu samping.")
                _state.update { it.copy(gemini = it.gemini.copy(notified = true)) }
            }
            return false
        }
        if (!g.online) return false

        _state.update { it.copy(status = "Gemini sedang menjawab...") }
        val history = messagesOf(id)
        val answer = Message(fromUser = false, text = "", speaker = Speaker.GEMINI)
        updateConversation(id) { it + answer }
        val turns = GroupTranscript.build(history, Speaker.GEMINI)
            .map { (mine, t) -> GeminiClient.Turn(if (mine) "model" else "user", t) }
            .dropWhile { it.role == "model" }
        return try {
            GeminiClient(geminiStore.apiKey).stream(g.model, Persona.gemini(debate), turns) { delta ->
                editMessage(id, answer.id) { it.copy(text = it.text + delta) }
            }
            _state.update { it.copy(gemini = it.gemini.copy(notified = false, error = null)) }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: GeminiLimitException) {
            removeMessage(id, answer.id)
            val alreadyNotified = _state.value.gemini.notified
            _state.update { it.copy(gemini = it.gemini.copy(offlineUntil = e.until, notified = true, error = e.message)) }
            if (!alreadyNotified) systemNotice(id, "Gemini offline")
            false
        } catch (e: Exception) {
            editMessage(id, answer.id) { it.copy(error = e.message ?: "Gemini gagal menjawab") }
            false
        }
    }

    private fun systemNotice(id: String, text: String) =
        updateConversation(id) { it + Message(fromUser = false, text = text, speaker = Speaker.SYSTEM) }

    private fun messagesOf(id: String): List<Message> =
        _state.value.conversations.firstOrNull { it.id == id }?.messages.orEmpty()

    private fun removeMessage(id: String, messageId: String) =
        updateConversation(id) { list -> list.filter { it.id != messageId } }

    // ---- Mode dan Gemini ----

    fun setMode(mode: ChatMode) {
        if (_state.value.busy) return
        geminiStore.mode = mode
        _state.update { it.copy(mode = mode) }
    }

    /** Menyimpan API key lalu memuat daftar model Gemini untuk memastikan key berlaku. */
    fun setGeminiKey(key: String) = run("Memeriksa API key Gemini...") {
        geminiStore.apiKey = key
        _state.update { it.copy(gemini = it.gemini.copy(keySet = key.isNotBlank(), error = null, offlineUntil = 0, notified = false)) }
        fetchGeminiModels()
    }

    fun loadGeminiModels() = run("Memuat model Gemini...") { fetchGeminiModels() }

    private suspend fun fetchGeminiModels() {
        try {
            val models = GeminiClient(geminiStore.apiKey).listModels()
            // Bawaan: Flash biasa versi terbaru (gemini-X.Y-flash), yang punya kuota gratis paling longgar.
            // Varian khusus (omni, lite, image, tts, live, preview) sering tanpa kuota gratis.
            val plainFlash = Regex("""gemini-(\d+(?:\.\d+)?)-flash""")
            val chosen = geminiStore.model.takeIf { m -> models.any { it.slug == m } }
                ?: models.mapNotNull { m -> plainFlash.matchEntire(m.slug)?.let { it.groupValues[1].toDouble() to m.slug } }
                    .maxByOrNull { it.first }?.second
                ?: models.firstOrNull { "flash" in it.slug && listOf("omni", "lite", "image", "tts", "live", "preview").none { x -> x in it.slug } }?.slug
                ?: models.firstOrNull()?.slug.orEmpty()
            geminiStore.model = chosen
            _state.update { it.copy(gemini = it.gemini.copy(models = models, model = chosen, error = null)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(gemini = it.gemini.copy(error = e.message)) }
            throw e
        }
    }

    fun selectGeminiModel(slug: String) {
        geminiStore.model = slug
        _state.update { it.copy(gemini = it.gemini.copy(model = slug, offlineUntil = 0, notified = false)) }
    }

    fun removeGeminiKey() {
        if (_state.value.busy) return
        geminiStore.apiKey = ""
        geminiStore.model = ""
        _state.update { it.copy(gemini = GeminiState()) }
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
        runCatching { geminiStore.clear() }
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
