package com.suirei.shellgpt.chat

import com.suirei.shellgpt.auth.SessionExpiredException
import com.suirei.shellgpt.auth.SiwcTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Model(val slug: String, val displayName: String, val hidden: Boolean = false)

/** Inferensi paket ChatGPT lewat Responses API. Kredensial tidak pernah di-log. */
class ChatRepository(
    private val store: SiwcTokenStore,
    private val refresh: suspend () -> Boolean
) {
    private val refreshMutex = Mutex()
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES)
        .build()

    suspend fun listModels(): List<Model> =
        request({ Request.Builder().url("$BASE/models").get() }) { response ->
            val array = JSONObject(response.body?.string().orEmpty()).optJSONArray("models") ?: JSONArray()
            (0 until array.length())
                .mapNotNull { array.optJSONObject(it) }
                .filter { it.optString("slug").isNotBlank() }
                .map {
                    Model(
                        slug = it.optString("slug"),
                        displayName = it.optString("display_name", it.optString("slug")),
                        hidden = it.optString("visibility", "list") != "list"
                    )
                }
                // Model yang ditampilkan resmi di atas, sisanya di bawah.
                .sortedBy { it.hidden }
        }

    /** Panggilan function tool dari model. [arguments] berupa JSON mentah. */
    data class ToolCall(val callId: String, val name: String, val arguments: String)

    /** Panggilan tool MCP yang sudah dijalankan OpenAI selama satu putaran. */
    data class McpCall(val server: String, val tool: String, val error: String?)

    /** Hasil satu putaran: teks jawaban dan function tool yang diminta model (kosong bila selesai). */
    data class Turn(val text: String, val calls: List<ToolCall>)

    /**
     * Satu putaran Responses API (stream). [input] berisi item percakapan; pemanggil menambahkan
     * hasil function tool lalu memanggil lagi sampai [Turn.calls] kosong. Tool MCP dijalankan
     * langsung oleh OpenAI dan hanya dilaporkan lewat [onMcp]. Callback dipanggil dari thread IO.
     */
    suspend fun turn(
        model: String,
        instructions: String?,
        input: JSONArray,
        tools: JSONArray?,
        onDelta: (String) -> Unit,
        onMcp: (McpCall) -> Unit = {}
    ): Turn {
        val body = JSONObject()
            .put("model", model).put("input", input)
            .put("store", false).put("stream", true)
            .apply {
                if (!instructions.isNullOrBlank()) put("instructions", instructions)
                if (tools != null && tools.length() > 0) put("tools", tools).put("parallel_tool_calls", false)
            }
            .toString()

        return request({
            Request.Builder().url("$BASE/responses")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }) { response ->
            val source = response.body?.source() ?: error("Respons kosong")
            val text = StringBuilder()
            val calls = mutableListOf<ToolCall>()
            var completed = false
            while (!completed) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                when (event.optString("type")) {
                    "response.output_text.delta" -> {
                        val delta = event.optString("delta")
                        text.append(delta)
                        onDelta(delta)
                    }
                    "response.output_item.done" -> {
                        val item = event.optJSONObject("item") ?: JSONObject()
                        when (item.optString("type")) {
                            "function_call" -> calls += ToolCall(
                                callId = item.optString("call_id"),
                                name = item.optString("name"),
                                arguments = item.optString("arguments", "{}")
                            )
                            "mcp_call" -> onMcp(
                                McpCall(
                                    server = item.optString("server_label"),
                                    tool = item.optString("name"),
                                    error = item.opt("error")?.takeIf { it != JSONObject.NULL }?.let { e ->
                                        (e as? JSONObject)?.optString("message") ?: e.toString()
                                    }?.ifBlank { null }
                                )
                            )
                            "mcp_list_tools" -> item.opt("error")?.takeIf { it != JSONObject.NULL }?.let { e ->
                                onMcp(McpCall(item.optString("server_label"), "(daftar tool)", e.toString()))
                            }
                        }
                    }
                    "response.completed" -> completed = true
                    "response.incomplete" -> error("Respons terpotong sebelum selesai")
                    "response.failed" -> error(
                        event.optJSONObject("response")?.optJSONObject("error")?.optString("message")
                            ?: "Respons AI gagal"
                    )
                    "error" -> error(
                        event.optJSONObject("error")?.optString("message")
                            ?: event.optString("message", "Stream API error")
                    )
                }
            }
            if (!completed) error("Stream berakhir sebelum selesai")
            Turn(text.toString(), calls)
        }
    }

    /**
     * Menjalankan request dengan token yang masih berlaku; bisa dibatalkan.
     *
     * - Token diperbarui lebih dulu bila kedaluwarsa dalam 5 menit.
     * - Bila server tetap menolak token (401/403, atau 400 tanpa pesan error JSON, yang dipakai
     *   gateway untuk token kedaluwarsa), token diperbarui sekali lalu request diulang.
     * - Refresh token bisa sekali pakai, jadi refresh hanya dilakukan bila belum ada request
     *   lain yang memperbaruinya.
     */
    private suspend fun <T> request(
        builder: () -> Request.Builder,
        handle: suspend (Response) -> T
    ): T = withContext(Dispatchers.IO) {
        check("chatgpt.tokens.use.direct" in store.siwcScopes()) {
            "Izin penggunaan paket ChatGPT tidak tersedia. Login ulang dan setujui izinnya."
        }
        if (store.siwcAccessToken().isBlank()) throw SessionExpiredException()
        if (expiringSoon()) refreshAfter(store.siwcAccessToken())

        val used = store.siwcAccessToken()
        when (val first = execute(builder, handle)) {
            is Outcome.Ok -> first.value
            is Outcome.Rejected -> {
                refreshAfter(used)
                when (val second = execute(builder, handle)) {
                    is Outcome.Ok -> second.value
                    is Outcome.Rejected ->
                        if (second.code == 401) throw SessionExpiredException()
                        else throw apiError(second.code, second.body)
                }
            }
        }
    }

    private fun expiringSoon(): Boolean {
        val expiresAt = store.siwcAccessExpiresAt()
        return expiresAt > 0 && System.currentTimeMillis() > expiresAt - 5 * 60_000
    }

    private suspend fun refreshAfter(usedToken: String) = refreshMutex.withLock {
        if (store.siwcAccessToken() != usedToken) return@withLock // sudah diperbarui request lain
        if (!refresh()) throw SessionExpiredException()
    }

    private sealed interface Outcome<out T> {
        class Ok<T>(val value: T) : Outcome<T>
        class Rejected(val code: Int, val body: String) : Outcome<Nothing>
    }

    private fun looksLikeAuthRejection(code: Int, body: String): Boolean = when (code) {
        401, 403 -> true
        400 -> runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
            .getOrNull().isNullOrBlank()
        else -> false
    }

    private suspend fun <T> execute(
        builder: () -> Request.Builder,
        handle: suspend (Response) -> T
    ): Outcome<T> = coroutineScope {
        val call = http.newCall(
            builder().header("Authorization", "Bearer ${store.siwcAccessToken()}").build()
        )
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { response ->
                if (response.isSuccessful) return@use Outcome.Ok(handle(response))
                val body = response.body?.string().orEmpty()
                if (looksLikeAuthRejection(response.code, body)) Outcome.Rejected(response.code, body)
                else throw apiError(response.code, body)
            }
        } catch (e: IOException) {
            ensureActive()
            throw e
        } finally {
            watcher.cancel()
        }
    }

    private fun apiError(code: Int, body: String): Exception {
        val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
            .getOrNull().takeUnless { it.isNullOrBlank() } ?: body.take(600)
        val hint = when (code) {
            403 -> "Akses paket ChatGPT ditolak."
            429 -> "Batas penggunaan tercapai. Coba lagi nanti."
            else -> "Permintaan API gagal."
        }
        return IllegalStateException("HTTP $code: $hint $detail")
    }

    private companion object { const val BASE = "https://api.openai.com/v1" }
}
