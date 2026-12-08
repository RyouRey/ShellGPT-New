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
import com.suirei.shellgpt.chat.GroqClient
import com.suirei.shellgpt.chat.GroqLimitException
import com.suirei.shellgpt.chat.GroqStore
import com.suirei.shellgpt.chat.GroupTranscript
import com.suirei.shellgpt.chat.ReplyFilter
import com.suirei.shellgpt.chat.AppVisibility
import com.suirei.shellgpt.chat.GroupChatWorker
import com.suirei.shellgpt.chat.GroupNav
import com.suirei.shellgpt.chat.GroupScheduler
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
import kotlinx.coroutines.delay
import java.util.UUID
import kotlin.random.Random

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
    val groq: GroqState = GroqState(),
    /** Kapan obrolan grup yang sekarang dimulai (0 = belum ada). Obrolan grup direset setelah 7 hari. */
    val groupStarted: Long = 0,
    /** Obrolan grup tetap berjalan dengan notifikasi saat aplikasi ditutup. */
    val groupBackground: Boolean = true
) {
    val messages: List<Message>
        get() = conversations.firstOrNull { it.id == currentId }?.messages.orEmpty()

    /** Obrolan grup punya id tetap; obrolan lain adalah obrolan solo dengan ChatGPT. */
    val mode: ChatMode get() = if (currentId == GROUP_ID) ChatMode.GROUP else ChatMode.SOLO

    /** Riwayat: hanya obrolan solo. */
    val history: List<Conversation>
        get() = conversations.filter { it.id != GROUP_ID && it.messages.isNotEmpty() }
}

/** Id obrolan grup (satu saja, tidak masuk riwayat). */
const val GROUP_ID = "group"

/** Obrolan grup direset setiap 7 hari. */
const val GROUP_LIFETIME = 7L * 24 * 60 * 60 * 1000

/** Status Groq. [offlineUntil] > sekarang berarti kuota habis dan Groq tidak ikut menjawab. */
data class GroqState(
    val keySet: Boolean = false,
    val model: String = "",
    val models: List<Model> = emptyList(),
    val offlineUntil: Long = 0,
    /** Pemberitahuan "Groq offline" sudah ditampilkan untuk masa offline ini. */
    val notified: Boolean = false,
    val error: String? = null
) {
    val online: Boolean get() = keySet && model.isNotBlank() && System.currentTimeMillis() >= offlineUntil
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private companion object {
        const val MAX_TOOL_ROUNDS = 8
        /**
         * Pengaman, bukan jatah: AI memilih sendiri kapan berhenti, tetapi bila keduanya saling membalas tanpa
         * henti, rangkaian diputus di sini supaya kuota tidak habis.
         */
        const val SAFETY_CAP = 20
        /** Grup harus sepi selama waktu acak di rentang ini sebelum ada yang memulai obrolan sendiri. */
        const val SPONTANEOUS_MIN_QUIET = 90_000L
        const val SPONTANEOUS_MAX_QUIET = 8 * 60_000L
        /** Paling banyak topik spontan berturut-turut tanpa tanggapan pengguna. */
        const val SPONTANEOUS_MAX_UNANSWERED = 3
    }

    private val store = EncryptedSiwcTokenStore(application)
    private val auth = SiwcAuthRepository(store, appName = "ShellGPT")
    private val chat = ChatRepository(store) { auth.refreshSession() }
    private val cache = ModelCache(application)
    private val chats = ChatStore(application)
    private val pluginStore = PluginStore(application)
    private val groqStore = GroqStore(application)
    private var job: Job? = null

    private val _state = MutableStateFlow(
        ChatState(
            models = cache.load(), selectedModel = cache.selected, groupStarted = groqStore.groupStarted,
            groupBackground = groqStore.backgroundEnabled,
            groq = GroqState(keySet = groqStore.apiKey.isNotBlank(), model = groqStore.model)
        )
    )
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = chats.load().sortedByDescending { it.updated }
            _state.update { s -> s.copy(conversations = saved + s.conversations) }
            resetGroupIfExpired()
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
        if (text.isEmpty() || !current.connected || current.selectedModel.isBlank()) return
        if (current.busy) {
            // Di mode Ngobrol pengguna boleh menyela: obrolan AI yang berjalan dihentikan, lalu pesan baru dikirim.
            if (current.mode != ChatMode.GROUP) return
            val running = job
            running?.cancel()
            viewModelScope.launch {
                running?.join()
                send(text)
            }
            return
        }

        if (current.mode == ChatMode.GROUP) {
            unanswered = 0
            resetGroupIfExpired()
            if (groqStore.groupStarted == 0L) {
                val now = System.currentTimeMillis()
                groqStore.groupStarted = now
                _state.update { it.copy(groupStarted = now) }
            }
        }
        val id = current.currentId ?: UUID.randomUUID().toString()
        updateConversation(id) { it + Message(fromUser = true, text = text) }

        when (current.mode) {
            ChatMode.SOLO -> run("ChatGPT sedang menjawab...") { chatgptTurn(id, current, group = false) }
            ChatMode.GROUP -> {
                val first = firstSpeaker(text)
                run("Sedang mengetik...") { groupChat(id, current, first) }
            }
        }
    }

    /** Yang disebut (groq atau chatgpt) menjawab duluan; kalau tidak ada, acak seperti obrolan biasa. */
    private fun firstSpeaker(text: String): String {
        val lower = text.lowercase()
        val groq = "@groq" in lower || Regex("""\bgroq\b""").containsMatchIn(lower)
        val chatgpt = "@chatgpt" in lower || Regex("""\b(chatgpt|gpt)\b""").containsMatchIn(lower)
        return when {
            !groqAvailable() -> Speaker.CHATGPT
            groq && !chatgpt -> Speaker.GROQ
            chatgpt && !groq -> Speaker.CHATGPT
            else -> if (Random.nextBoolean()) Speaker.CHATGPT else Speaker.GROQ
        }
    }

    private fun groqAvailable() = _state.value.groq.online

    /** Hasil satu giliran AI yang benar-benar bicara: kepada siapa pesannya ditujukan. */
    private data class Said(val to: String?)

    /**
     * Ngobrol bertiga tanpa jatah giliran: AI bergantian memilih sendiri mau bicara atau diam.
     * Pesan untuk AI lain wajib dibalas AI itu. Rangkaian berhenti saat ada yang memilih diam setelah
     * obrolan berjalan (atau keduanya diam), lalu giliran pengguna. Pengguna juga bisa menyela kapan saja.
     */
    private suspend fun groupChat(id: String, current: ChatState, first: String, opener: String? = null) {
        val user = userName(current)
        var speaker = first
        var mustReply = false
        var spoke = 0
        var passes = 0
        while (spoke < SAFETY_CAP) {
            val nudge = when {
                // Pembuka obrolan spontan: hanya untuk pembicara pertama.
                opener != null && spoke == 0 && passes == 0 -> opener
                mustReply -> Persona.yourTurn(GroupTranscript.name(other(speaker)))
                else -> null
            }
            val said = if (speaker == Speaker.CHATGPT) chatgptTurn(id, current, group = true, nudge = nudge)
            else groqTurn(id, user, nudge)

            if (said == null) {
                passes++
                // Yang lain baru saja bicara (atau sudah diam juga): tidak ada yang mau menambahkan, giliran pengguna.
                if (spoke > 0 || passes >= 2) break
            } else {
                spoke++
                passes = 0
            }

            val next = other(speaker)
            if (next == Speaker.GROQ && !groqAvailable()) {
                // Groq belum diatur: pemberitahuan sekali. Offline: Groq tidak ikut.
                if (!_state.value.groq.keySet) groqTurn(id, user)
                break
            }
            mustReply = said?.to == next
            speaker = next
        }
    }

    private fun other(speaker: String) = if (speaker == Speaker.CHATGPT) Speaker.GROQ else Speaker.CHATGPT

    /** Nama depan akun sebagai nama pengguna di grup. */
    private fun userName(current: ChatState): String =
        current.name.trim().split(" ").firstOrNull()?.takeIf { it.isNotBlank() } ?: "Pengguna"

    /**
     * Satu pesan ChatGPT (dengan plugin). [group]: mode Ngobrol, pesan diberi label dan boleh diam.
     * [nudge]: catatan tersembunyi sebagai giliran pengguna. Mengembalikan false bila ChatGPT memilih diam.
     */
    private suspend fun chatgptTurn(
        id: String,
        current: ChatState,
        group: Boolean,
        nudge: String? = null
    ): Said? {
        _state.update { it.copy(status = if (group) "ChatGPT sedang mengetik..." else "ChatGPT sedang menjawab...") }
        val user = userName(current)
        val history = messagesOf(id)
        val answer = Message(fromUser = false, text = "", speaker = if (group) Speaker.CHATGPT else null)
        updateConversation(id) { it + answer }
        fun note(use: ToolUse) = editMessage(id, answer.id) { it.copy(tools = it.tools + use) }
        val reply = ReplyFilter(user)

        val input = JSONArray()
        if (group) {
            GroupTranscript.build(history, Speaker.CHATGPT, user).forEach { (mine, t) ->
                input.put(JSONObject().put("role", if (mine) "assistant" else "user").put("content", t))
            }
        } else {
            history.filter { it.text.isNotBlank() && !it.isSystem }.forEach { m ->
                input.put(JSONObject().put("role", if (m.fromUser) "user" else "assistant").put("content", m.text))
            }
        }
        nudge?.let { input.put(JSONObject().put("role", "user").put("content", it)) }

        try {
            // Plugin, terminal, dan fitur eksklusif lain hanya di obrolan solo. Grup: ngobrol biasa.
            val active = if (group) emptyList() else current.plugins
            val plugins = PluginTools(active, if (group) emptyList() else connectors(active, ::note))
            val instructions = if (group) {
                Persona.chatgptGroup(user)
            } else {
                listOfNotNull(Persona.instructions(terminalConnected = false), plugins.instructions()).joinToString("\n\n")
            }
            val tools = plugins.tools()
            // Putaran berulang: model boleh membaca skill plugin, lalu melanjutkan jawabannya.
            repeat(MAX_TOOL_ROUNDS) {
                val turn = chat.turn(
                    current.selectedModel, instructions, input, tools,
                    onDelta = { delta ->
                        reply.add(delta)
                        val shown = if (group) reply.visible else null
                        editMessage(id, answer.id) {
                            if (shown == null) it.copy(text = it.text + delta) else it.copy(text = shown, to = reply.to)
                        }
                    }
                )
                if (turn.calls.isEmpty()) {
                    if (!group) return Said(null)
                    if (reply.isPass && messageOf(id, answer.id)?.tools.isNullOrEmpty()) {
                        removeMessage(id, answer.id)
                        return null
                    }
                    editMessage(id, answer.id) { it.copy(text = reply.text.trim(), to = reply.to) }
                    return Said(reply.to)
                }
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
                    _state.update { it.copy(status = if (group) "ChatGPT sedang mengetik..." else "ChatGPT sedang menjawab...") }
                }
            }
            error("Berhenti setelah $MAX_TOOL_ROUNDS putaran tool")
        } catch (e: CancellationException) {
            dropIfEmpty(id, answer.id)
            throw e
        } catch (e: Exception) {
            editMessage(id, answer.id) { it.copy(error = e.message ?: "Kesalahan tidak diketahui") }
            throw e
        }
    }

    /**
     * Satu pesan Groq. Mengembalikan false bila Groq tidak ikut bicara: memilih diam, belum diatur, offline,
     * atau kuota habis. Saat kuota habis, pemberitahuan "Groq offline" muncul sekali, seperti di grup WhatsApp.
     */
    private suspend fun groqTurn(id: String, user: String, nudge: String? = null): Said? {
        val g = _state.value.groq
        if (!g.keySet || g.model.isBlank()) {
            if (!g.notified) {
                systemNotice(id, "Groq belum diatur. Isi API key Groq di menu samping.")
                _state.update { it.copy(groq = it.groq.copy(notified = true)) }
            }
            return null
        }
        if (!g.online) return null

        _state.update { it.copy(status = "Groq sedang mengetik...") }
        val history = messagesOf(id)
        val answer = Message(fromUser = false, text = "", speaker = Speaker.GROQ)
        updateConversation(id) { it + answer }
        val turns = (GroupTranscript.build(history, Speaker.GROQ, user)
            .map { (mine, t) -> GroqClient.Turn(if (mine) "assistant" else "user", t) } +
            listOfNotNull(nudge?.let { GroqClient.Turn("user", it) }))
            .dropWhile { it.role == "assistant" }
        val reply = ReplyFilter(user)
        return try {
            GroqClient(groqStore.apiKey).stream(g.model, Persona.groq(user), turns) { delta ->
                reply.add(delta)
                editMessage(id, answer.id) { it.copy(text = reply.visible, to = reply.to) }
            }
            _state.update { it.copy(groq = it.groq.copy(notified = false, error = null)) }
            if (reply.isPass) {
                removeMessage(id, answer.id)
                null
            } else {
                editMessage(id, answer.id) { it.copy(text = reply.text.trim(), to = reply.to) }
                Said(reply.to)
            }
        } catch (e: CancellationException) {
            dropIfEmpty(id, answer.id)
            throw e
        } catch (e: GroqLimitException) {
            removeMessage(id, answer.id)
            val alreadyNotified = _state.value.groq.notified
            _state.update { it.copy(groq = it.groq.copy(offlineUntil = e.until, notified = true, error = e.message)) }
            if (!alreadyNotified) systemNotice(id, "Groq offline")
            null
        } catch (e: Exception) {
            editMessage(id, answer.id) { it.copy(error = e.message ?: "Groq gagal menjawab") }
            null
        }
    }

    private fun messageOf(id: String, messageId: String): Message? = messagesOf(id).firstOrNull { it.id == messageId }

    /** Pesan yang terpotong sebelum ada isinya dibuang, supaya tidak ada gelembung kosong. */
    private fun dropIfEmpty(id: String, messageId: String) {
        val m = messageOf(id, messageId) ?: return
        if (m.text.isBlank() && m.tools.isEmpty() && m.error == null) removeMessage(id, messageId)
    }

    private fun systemNotice(id: String, text: String) =
        updateConversation(id) { it + Message(fromUser = false, text = text, speaker = Speaker.SYSTEM) }

    private fun messagesOf(id: String): List<Message> =
        _state.value.conversations.firstOrNull { it.id == id }?.messages.orEmpty()

    private fun removeMessage(id: String, messageId: String) =
        updateConversation(id) { list -> list.filter { it.id != messageId } }

    // ---- Obrolan grup ----

    /** Membuka obrolan grup (bertiga dengan ChatGPT dan Groq). */
    fun openGroup() {
        if (_state.value.busy) return
        resetGroupIfExpired()
        groupOpenedAt = System.currentTimeMillis()
        _state.update { it.copy(currentId = GROUP_ID) }
        // Pesan latar belakang sudah dibaca: hapus notifikasinya.
        runCatching {
            androidx.core.app.NotificationManagerCompat.from(getApplication())
                .cancel(GroupChatWorker.NOTIFICATION_ID)
        }
        updateSpontaneous()
    }

    // ---- Obrolan spontan di grup ----

    /** Aplikasi sedang tampil di layar. */
    private var foreground = false
    private var spontaneousJob: Job? = null
    private var groupOpenedAt = 0L
    /** Lama sepi (ms) sebelum ada yang memulai obrolan; diacak ulang setiap kali. */
    private var quietThreshold = randomQuiet()
    /** Topik spontan berturut-turut yang belum ditanggapi pengguna (tersimpan, dipakai juga di latar belakang). */
    private var unanswered: Int
        get() = groqStore.unanswered
        set(v) { groqStore.unanswered = v }

    private fun randomQuiet() = Random.nextLong(SPONTANEOUS_MIN_QUIET, SPONTANEOUS_MAX_QUIET)

    /** Dipanggil layar saat aplikasi tampil atau ditinggalkan. */
    fun setForeground(value: Boolean) {
        foreground = value
        AppVisibility.foreground = value
        if (value) {
            if (groqStore.backgroundEnabled) GroupScheduler.ensure(getApplication())
            // Pesan grup yang ditulis di latar belakang saat aplikasi tertutup.
            if (!_state.value.busy) reloadConversations()
            if (GroupNav.openRequested) {
                GroupNav.openRequested = false
                openGroup()
            }
        }
        updateSpontaneous()
    }

    private fun reloadConversations() {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = chats.load().sortedByDescending { it.updated }
            if (_state.value.busy) return@launch
            _state.update { s ->
                s.copy(
                    conversations = saved,
                    currentId = s.currentId?.takeIf { id -> id == GROUP_ID || saved.any { it.id == id } }
                )
            }
            resetGroupIfExpired()
        }
    }

    /** Menyalakan atau mematikan obrolan grup di latar belakang (dengan notifikasi). */
    fun setGroupBackground(enabled: Boolean) {
        groqStore.backgroundEnabled = enabled
        _state.update { it.copy(groupBackground = enabled) }
        if (enabled) GroupScheduler.ensure(getApplication()) else GroupScheduler.cancel(getApplication())
    }

    /**
     * Saat obrolan grup terbuka di layar, ChatGPT atau Groq sesekali memulai obrolan sendiri setelah grup
     * sepi selama waktu acak, dengan topik acak. Berhenti saat aplikasi ditutup atau pindah obrolan.
     */
    private fun updateSpontaneous() {
        val active = foreground && _state.value.currentId == GROUP_ID
        if (!active) {
            spontaneousJob?.cancel()
            spontaneousJob = null
            return
        }
        if (spontaneousJob?.isActive == true) return
        spontaneousJob = viewModelScope.launch {
            while (true) {
                delay(Random.nextLong(15_000, 40_000))
                maybeStartTopic()
            }
        }
    }

    private fun maybeStartTopic() {
        val s = _state.value
        if (s.busy || !s.connected || s.selectedModel.isBlank() || s.currentId != GROUP_ID) return
        // Kalau beberapa topik tidak ditanggapi, mereka berhenti memulai sampai pengguna menulis lagi (hemat kuota).
        if (unanswered >= SPONTANEOUS_MAX_UNANSWERED) return
        val last = s.conversations.firstOrNull { it.id == GROUP_ID }?.updated ?: groupOpenedAt
        if (System.currentTimeMillis() - last < quietThreshold) return
        quietThreshold = randomQuiet()
        unanswered++

        resetGroupIfExpired()
        if (groqStore.groupStarted == 0L) {
            val now = System.currentTimeMillis()
            groqStore.groupStarted = now
            _state.update { it.copy(groupStarted = now) }
        }
        val first = if (groqAvailable() && Random.nextBoolean()) Speaker.GROQ else Speaker.CHATGPT
        val user = userName(s)
        val opener = Persona.opener(
            user = user,
            other = if (first == Speaker.CHATGPT) "Groq" else "ChatGPT",
            topic = Persona.TOPICS.random(),
            time = timeOfDay()
        )
        run("Sedang mengetik...") { groupChat(GROUP_ID, _state.value, first, opener) }
    }

    /** Waktu setempat untuk pembuka obrolan, misalnya "Rabu malam, 21.15". */
    private fun timeOfDay(): String {
        val c = java.util.Calendar.getInstance()
        val hour = c.get(java.util.Calendar.HOUR_OF_DAY)
        val part = when (hour) {
            in 4..10 -> "pagi"
            in 11..14 -> "siang"
            in 15..17 -> "sore"
            else -> "malam"
        }
        val day = java.text.SimpleDateFormat("EEEE", java.util.Locale("id", "ID")).format(c.time)
        val clock = java.text.SimpleDateFormat("HH.mm", java.util.Locale("id", "ID")).format(c.time)
        return "$day $part, $clock"
    }

    /** Obrolan grup tidak masuk riwayat: isinya dihapus 7 hari setelah dimulai. */
    private fun resetGroupIfExpired() {
        val started = groqStore.groupStarted
        if (started == 0L || System.currentTimeMillis() - started < GROUP_LIFETIME) return
        groqStore.groupStarted = 0
        _state.update { s ->
            s.copy(conversations = s.conversations.filter { it.id != GROUP_ID }, groupStarted = 0)
        }
        persist()
    }

    // ---- Riwayat ----

    /** Menghapus satu obrolan solo dari riwayat. */
    fun deleteChat(id: String) {
        if (_state.value.busy || id == GROUP_ID) return
        _state.update { s ->
            s.copy(
                conversations = s.conversations.filter { it.id != id },
                currentId = if (s.currentId == id) null else s.currentId
            )
        }
        persist()
    }

    /** Menghapus semua riwayat obrolan solo. Obrolan grup tidak ikut terhapus. */
    fun deleteAllChats() {
        if (_state.value.busy) return
        _state.update { s ->
            s.copy(
                conversations = s.conversations.filter { it.id == GROUP_ID },
                currentId = if (s.currentId == GROUP_ID) GROUP_ID else null
            )
        }
        persist()
    }

    /** Menyimpan API key lalu memuat daftar model Groq untuk memastikan key berlaku. */
    fun setGroqKey(key: String) = run("Memeriksa API key Groq...") {
        groqStore.apiKey = key
        _state.update { it.copy(groq = it.groq.copy(keySet = key.isNotBlank(), error = null, offlineUntil = 0, notified = false)) }
        fetchGroqModels()
    }

    fun loadGroqModels() = run("Memuat model Groq...") { fetchGroqModels() }

    private suspend fun fetchGroqModels() {
        try {
            val models = GroqClient(groqStore.apiKey).listModels()
            // Bawaan: model besar yang umum di Groq, lalu model pertama yang tersedia.
            val preferred = listOf("openai/gpt-oss-120b", "llama-3.3-70b-versatile", "openai/gpt-oss-20b")
            val chosen = groqStore.model.takeIf { m -> models.any { it.slug == m } }
                ?: preferred.firstOrNull { p -> models.any { it.slug == p } }
                ?: models.firstOrNull()?.slug.orEmpty()
            groqStore.model = chosen
            _state.update { it.copy(groq = it.groq.copy(models = models, model = chosen, error = null)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(groq = it.groq.copy(error = e.message)) }
            throw e
        }
    }

    fun selectGroqModel(slug: String) {
        groqStore.model = slug
        _state.update { it.copy(groq = it.groq.copy(model = slug, offlineUntil = 0, notified = false)) }
    }

    fun removeGroqKey() {
        if (_state.value.busy) return
        groqStore.apiKey = ""
        groqStore.model = ""
        _state.update { it.copy(groq = GroqState()) }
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
        updateSpontaneous()
    }

    fun openChat(id: String) {
        if (!_state.value.busy) _state.update { it.copy(currentId = id) }
        updateSpontaneous()
    }

    fun signOut() {
        if (_state.value.busy) return
        store.clearSiwcSession()
        cache.clear()
        chats.clear()
        runCatching { pluginStore.clear() }
        runCatching { groqStore.clear() }
        GroupScheduler.cancel(getApplication())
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
