package com.suirei.shellgpt.chat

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

    /** [history] berisi pasangan role ke teks. [onDelta] dipanggil dari thread IO. */
    suspend fun stream(model: String, history: List<Pair<String, String>>, onDelta: (String) -> Unit) {
        val input = JSONArray()
        history.forEach { (role, text) -> input.put(JSONObject().put("role", role).put("content", text)) }
        val body = JSONObject()
            .put("model", model).put("input", input)
            .put("store", false).put("stream", true)
            .toString()

        request({
            Request.Builder().url("$BASE/responses")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        }) { response ->
            val source = response.body?.source() ?: error("Respons kosong")
            var completed = false
            while (!completed) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                when (event.optString("type")) {
                    "response.output_text.delta" -> onDelta(event.optString("delta"))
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
        }
    }

    /** Menjalankan request; sekali refresh token bila 401; bisa dibatalkan. */
    private suspend fun <T> request(
        builder: () -> Request.Builder,
        handle: suspend (Response) -> T
    ): T = withContext(Dispatchers.IO) {
        check("chatgpt.tokens.use.direct" in store.siwcScopes()) {
            "Izin penggunaan paket ChatGPT tidak tersedia. Login ulang dan setujui izinnya."
        }
        var response = execute(builder, handle)
        if (response == null) {
            check(refreshMutex.withLock { refresh() }) { "Sesi kedaluwarsa. Silakan login ulang." }
            response = execute(builder, handle) ?: error("HTTP 401: silakan login ulang.")
        }
        response.value
    }

    private class Result<T>(val value: T)

    /** Mengembalikan null bila server menjawab 401. */
    private suspend fun <T> execute(
        builder: () -> Request.Builder,
        handle: suspend (Response) -> T
    ): Result<T>? = coroutineScope {
        val call = http.newCall(
            builder().header("Authorization", "Bearer ${store.siwcAccessToken()}").build()
        )
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { response ->
                when {
                    response.code == 401 -> null
                    !response.isSuccessful -> throw apiError(response.code, response.body?.string().orEmpty())
                    else -> Result(handle(response))
                }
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
