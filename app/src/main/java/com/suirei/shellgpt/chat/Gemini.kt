package com.suirei.shellgpt.chat

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/** Kuota Gemini habis. [until] kapan boleh dicoba lagi (epoch ms). */
class GeminiLimitException(val until: Long, val daily: Boolean, message: String) : Exception(message)

/**
 * Gemini lewat Gemini API (API key gratis dari Google AI Studio). Hanya teks, streaming SSE.
 * Kunci dikirim lewat header, tidak di URL, supaya tidak ikut tercatat.
 */
class GeminiClient(private val apiKey: String) {

    data class Turn(val role: String, val text: String) // role: "user" atau "model"

    suspend fun listModels(): List<Model> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$BASE/models?pageSize=200").header("x-goog-api-key", apiKey).get().build()
        http.newCall(request).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw failure(r.code, body)
            val arr = JSONObject(body).optJSONArray("models") ?: JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { m ->
                    val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    (0 until methods.length()).any { methods.getString(it) == "generateContent" } &&
                        m.optString("name").startsWith("models/gemini")
                }
                .map { m -> Model(m.getString("name").removePrefix("models/"), m.optString("displayName").ifBlank { m.getString("name") }) }
        }
    }

    suspend fun stream(model: String, system: String, turns: List<Turn>, onDelta: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val contents = JSONArray()
            turns.forEach { t ->
                contents.put(JSONObject().put("role", t.role).put("parts", JSONArray().put(JSONObject().put("text", t.text))))
            }
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .toString()
            val request = Request.Builder()
                .url("$BASE/models/$model:streamGenerateContent?alt=sse")
                .header("x-goog-api-key", apiKey)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw failure(r.code, r.body?.string().orEmpty())
                val source = r.body?.source() ?: error("Respons Gemini kosong")
                val text = StringBuilder()
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val event = runCatching { JSONObject(line.removePrefix("data:").trim()) }.getOrNull() ?: continue
                    event.optJSONObject("error")?.let { throw failure(it.optInt("code", 500), event.toString()) }
                    val parts = event.optJSONArray("candidates")?.optJSONObject(0)
                        ?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                    for (i in 0 until parts.length()) {
                        val p = parts.getJSONObject(i)
                        if (p.optBoolean("thought")) continue
                        val delta = p.optString("text")
                        if (delta.isNotEmpty()) { text.append(delta); onDelta(delta) }
                    }
                }
                text.toString()
            }
        }

    /** 429 / RESOURCE_EXHAUSTED menjadi [GeminiLimitException]; error lain menjadi pesan yang bisa dibaca. */
    private fun failure(code: Int, body: String): Exception {
        val err = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val status = err?.optString("status").orEmpty()
        val message = err?.optString("message")?.ifBlank { null } ?: "HTTP $code"
        // "limit: 0" berarti model ini sama sekali tidak punya kuota gratis: bukan offline, tapi salah model.
        if ((code == 429 || status == "RESOURCE_EXHAUSTED") && Regex("""limit:\s*0\b""").containsMatchIn(message)) {
            return IllegalStateException("Model Gemini ini tidak punya kuota gratis. Pilih model Gemini lain di menu samping.")
        }
        if (code == 429 || status == "RESOURCE_EXHAUSTED") {
            val details = err?.optJSONArray("details") ?: JSONArray()
            var retryMs = 60_000L
            var daily = false
            for (i in 0 until details.length()) {
                val d = details.optJSONObject(i) ?: continue
                d.optString("retryDelay").removeSuffix("s").toDoubleOrNull()?.let { retryMs = (it * 1000).toLong() + 1000 }
                val violations = d.optJSONArray("violations") ?: continue
                for (j in 0 until violations.length()) {
                    if (violations.optJSONObject(j)?.optString("quotaId").orEmpty().contains("PerDay", ignoreCase = true)) daily = true
                }
            }
            // Kuota harian direset tengah malam waktu Pasifik.
            val until = if (daily) {
                LocalDate.now(PACIFIC).plusDays(1).atStartOfDay(PACIFIC).toInstant().toEpochMilli()
            } else System.currentTimeMillis() + retryMs
            return GeminiLimitException(until, daily, message)
        }
        if (code == 400 && message.contains("API key", ignoreCase = true)) return IllegalStateException("API key Gemini tidak valid")
        return IllegalStateException("Gemini: $message")
    }

    companion object {
        private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
        private val PACIFIC: ZoneId = ZoneId.of("America/Los_Angeles")
        private val http = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build()
    }
}

/** Mode obrolan: hanya ChatGPT, grup bertiga, atau diskusi otomatis ChatGPT dan Gemini. */
enum class ChatMode(val label: String) { SOLO("Solo"), GROUP("Grup"), DEBATE("Diskusi") }

/** API key Gemini (terenkripsi), model terpilih, dan mode obrolan. */
class GeminiStore(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "shellgpt_gemini",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var apiKey: String
        get() = prefs.getString("key", "").orEmpty()
        set(v) { prefs.edit().putString("key", v.trim()).commit() }

    var model: String
        get() = prefs.getString("model", "").orEmpty()
        set(v) { prefs.edit().putString("model", v).commit() }

    var mode: ChatMode
        get() = runCatching { ChatMode.valueOf(prefs.getString("mode", "SOLO")!!) }.getOrDefault(ChatMode.SOLO)
        set(v) { prefs.edit().putString("mode", v.name).commit() }

    fun clear() { prefs.edit().clear().commit() }
}

/** Menyusun riwayat dari sudut pandang satu AI: pesannya sendiri sebagai jawaban, yang lain sebagai masukan bernama. */
object GroupTranscript {
    fun name(speaker: String?): String = when (speaker) {
        Speaker.GEMINI -> "Gemini"
        else -> "ChatGPT"
    }

    /** Pasangan (isSelf, teks). Pesan berurutan dari pihak yang sama digabung (Gemini mewajibkan giliran bergantian). */
    fun build(messages: List<Message>, self: String): List<Pair<Boolean, String>> {
        val out = mutableListOf<Pair<Boolean, String>>()
        for (m in messages) {
            if (m.isSystem || m.text.isBlank()) continue
            val mine = !m.fromUser && m.aiName == self
            val text = when {
                mine -> m.text
                m.fromUser -> "Pengguna: ${m.text}"
                else -> "${name(m.aiName)}: ${m.text}"
            }
            val last = out.lastOrNull()
            if (last != null && last.first == mine) out[out.lastIndex] = mine to (last.second + "\n\n" + text)
            else out += mine to text
        }
        return out
    }
}
