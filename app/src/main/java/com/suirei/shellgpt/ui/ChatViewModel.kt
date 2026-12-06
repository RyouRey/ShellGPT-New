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
import com.suirei.shellgpt.chat.ShellTool
import com.suirei.shellgpt.chat.Step
import com.suirei.shellgpt.chat.textWithSteps
import com.suirei.shellgpt.termux.TermuxRuntime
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
    val status: String = "Belum terhubung"
) {
    val messages: List<Message>
        get() = conversations.firstOrNull { it.id == currentId }?.messages.orEmpty()
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private companion object { const val MAX_TOOL_ROUNDS = 24 }

    private val store = EncryptedSiwcTokenStore(application)
    private val auth = SiwcAuthRepository(store, appName = "ShellGPT")
    private val chat = ChatRepository(store) { auth.refreshSession() }
    private val cache = ModelCache(application)
    private val chats = ChatStore(application)
    private val shellTool = ShellTool(TermuxRuntime.get(application))
    private var job: Job? = null

    private val _state = MutableStateFlow(
        ChatState(models = cache.load(), selectedModel = cache.selected)
    )
    val state = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val saved = chats.load().sortedByDescending { it.updated }
            _state.update { s -> s.copy(conversations = saved + s.conversations) }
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
        (current.messages + question)
            .filter { it.text.isNotBlank() || it.steps.isNotEmpty() }
            .forEach { m ->
                input.put(JSONObject().put("role", if (m.fromUser) "user" else "assistant").put("content", m.textWithSteps()))
            }
        updateConversation(id) { it + question + answer }

        run(
            "ChatGPT sedang menjawab...",
            onError = { message -> editMessage(id, answer.id) { it.copy(error = message) } }
        ) {
            // Putaran berulang: model boleh menjalankan perintah, lalu melanjutkan jawabannya.
            repeat(MAX_TOOL_ROUNDS) {
                val turn = chat.turn(current.selectedModel, shellTool.instructions, input, shellTool.definitions) { delta ->
                    editMessage(id, answer.id) { it.copy(text = it.text + delta) }
                }
                if (turn.calls.isEmpty()) return@run
                if (turn.text.isNotBlank()) input.put(JSONObject().put("role", "assistant").put("content", turn.text))
                // Pisahkan teks sebelum dan sesudah perintah.
                editMessage(id, answer.id) { m -> if (m.text.isBlank() || m.text.endsWith("\n\n")) m else m.copy(text = m.text + "\n\n") }

                for (call in turn.calls) {
                    input.put(
                        JSONObject().put("type", "function_call").put("call_id", call.callId)
                            .put("name", call.name).put("arguments", call.arguments)
                    )
                    var stepId: String? = null
                    _state.update { it.copy(status = "Menjalankan perintah...") }
                    val outcome = shellTool.execute(call) { command ->
                        val step = Step(command = command, at = currentText(id, answer.id).length)
                        stepId = step.id
                        editMessage(id, answer.id) { it.copy(steps = it.steps + step) }
                    }
                    stepId?.let { sid ->
                        editMessage(id, answer.id) { m ->
                            m.copy(steps = m.steps.map { if (it.id == sid) it.copy(exitCode = outcome.exitCode, note = outcome.note) else it })
                        }
                    }
                    input.put(
                        JSONObject().put("type", "function_call_output").put("call_id", call.callId)
                            .put("output", outcome.forModel)
                    )
                    persist()
                }
                _state.update { it.copy(status = "ChatGPT sedang menjawab...") }
            }
            error("Berhenti setelah $MAX_TOOL_ROUNDS putaran perintah")
        }
    }

    private fun currentText(conversationId: String, messageId: String): String =
        _state.value.conversations.firstOrNull { it.id == conversationId }
            ?.messages?.firstOrNull { it.id == messageId }?.text.orEmpty()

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
        _state.value = ChatState(status = "Token lokal dan riwayat dihapus")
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
                _state.update { s ->
                    s.copy(busy = false, status = result, conversations = s.conversations.map { c ->
                        if (c.messages.none { m -> m.steps.any { it.running } }) c
                        else c.copy(messages = c.messages.map { m ->
                            m.copy(steps = m.steps.map { if (it.running) it.copy(exitCode = -1, note = "Dihentikan") else it })
                        })
                    })
                }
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
