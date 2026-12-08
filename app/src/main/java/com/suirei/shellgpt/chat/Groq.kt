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
import java.util.concurrent.TimeUnit

/** Kuota Groq habis. [until] kapan boleh dicoba lagi (epoch ms). */
class GroqLimitException(val until: Long, val daily: Boolean, message: String) : Exception(message)

/**
 * Groq lewat API kompatibel OpenAI (Chat Completions, streaming SSE). API key gratis dari
 * console.groq.com/keys; kunci hanya dikirim di header Authorization.
 */
class GroqClient(private val apiKey: String) {

    data class Turn(val role: String, val text: String) // role: "user" atau "assistant"

    suspend fun listModels(): List<Model> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$BASE/models").header("Authorization", "Bearer $apiKey").get().build()
        http.newCall(request).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw failure(r.code, body, r.header("retry-after"))
            val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .filter { m ->
                    val id = m.optString("id")
                    m.optBoolean("active", true) && NOT_CHAT.none { it in id.lowercase() }
                }
                .map { m -> Model(m.getString("id"), m.getString("id")) }
                .sortedBy { it.slug }
        }
    }

    suspend fun stream(model: String, system: String, turns: List<Turn>, onDelta: (String) -> Unit): String =
        withContext(Dispatchers.IO) {
            val messages = JSONArray().put(JSONObject().put("role", "system").put("content", system))
            turns.forEach { messages.put(JSONObject().put("role", it.role).put("content", it.text)) }
            val body = JSONObject().put("model", model).put("messages", messages).put("stream", true).toString()
            val request = Request.Builder()
                .url("$BASE/chat/completions")
                .header("Authorization", "Bearer $apiKey")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            http.newCall(request).execute().use { r ->
                if (!r.isSuccessful) throw failure(r.code, r.body?.string().orEmpty(), r.header("retry-after"))
                val source = r.body?.source() ?: error("Respons Groq kosong")
                val text = StringBuilder()
                while (true) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val event = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    event.optJSONObject("error")?.let { throw failure(500, event.toString(), null) }
                    val delta = event.optJSONArray("choices")?.optJSONObject(0)
                        ?.optJSONObject("delta")?.optString("content").orEmpty()
                    if (delta.isNotEmpty()) { text.append(delta); onDelta(delta) }
                }
                text.toString()
            }
        }

    /** 429 menjadi [GroqLimitException] (memakai retry-after); error lain menjadi pesan yang bisa dibaca. */
    private fun failure(code: Int, body: String, retryAfter: String?): Exception {
        val err = runCatching { JSONObject(body).optJSONObject("error") }.getOrNull()
        val message = err?.optString("message")?.ifBlank { null } ?: "HTTP $code"
        if (code == 429) {
            val daily = Regex("""per day|\(RPD\)|\(TPD\)""", RegexOption.IGNORE_CASE).containsMatchIn(message)
            val retryMs = retryAfter?.trim()?.toDoubleOrNull()?.let { (it * 1000).toLong() }
                ?: parseTryAgain(message)
                ?: 60_000L
            return GroqLimitException(System.currentTimeMillis() + retryMs + 1000, daily, message)
        }
        if (code == 401) return IllegalStateException("API key Groq tidak valid")
        return IllegalStateException("Groq: $message")
    }

    /** "Please try again in 7m12.5s" -> milidetik. */
    private fun parseTryAgain(message: String): Long? {
        val m = Regex("""try again in ((?:\d+h)?(?:\d+m)?(?:[\d.]+s)?)""").find(message) ?: return null
        var total = 0.0
        Regex("""([\d.]+)([hms])""").findAll(m.groupValues[1]).forEach {
            val v = it.groupValues[1].toDoubleOrNull() ?: 0.0
            total += when (it.groupValues[2]) { "h" -> v * 3600; "m" -> v * 60; else -> v }
        }
        return if (total > 0) (total * 1000).toLong() else null
    }

    companion object {
        private const val BASE = "https://api.groq.com/openai/v1"
        /** Model Groq yang bukan untuk obrolan teks. */
        private val NOT_CHAT = listOf("whisper", "tts", "guard", "playai", "orpheus", "embed", "vision-preview")
        private val http = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build()
    }
}

/** Jenis obrolan: solo dengan ChatGPT (riwayat, plugin), atau grup bertiga (ngobrol biasa). */
enum class ChatMode(val label: String) { SOLO("Solo"), GROUP("Ngobrol") }

/** API key Groq (terenkripsi), model terpilih, dan awal obrolan grup. */
class GroqStore(context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "shellgpt_groq",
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

    /** Obrolan grup tetap berjalan (dengan notifikasi) saat aplikasi ditutup. */
    var backgroundEnabled: Boolean
        get() = prefs.getBoolean("background", true)
        set(v) { prefs.edit().putBoolean("background", v).commit() }

    /** Topik spontan berturut-turut yang belum ditanggapi pengguna (dipakai layar dan latar belakang). */
    var unanswered: Int
        get() = prefs.getInt("unanswered", 0)
        set(v) { prefs.edit().putInt("unanswered", v).commit() }

    /** Kapan obrolan grup yang sekarang dimulai (0 = belum ada). */
    var groupStarted: Long
        get() = prefs.getLong("group_started", 0)
        set(v) { prefs.edit().putLong("group_started", v).commit() }

    fun clear() { prefs.edit().clear().commit() }
}

/** Menyusun riwayat dari sudut pandang satu AI: pesannya sendiri sebagai jawaban, yang lain sebagai masukan bernama. */
object GroupTranscript {
    fun name(speaker: String?): String = when (speaker) {
        Speaker.GROQ -> "Groq"
        else -> "ChatGPT"
    }

    /** Nama tujuan untuk tanda [ke: ...]. */
    fun target(to: String?, user: String): String = when (to) {
        Speaker.USER -> user
        Speaker.CHATGPT -> "ChatGPT"
        Speaker.GROQ -> "Groq"
        else -> "semua"
    }

    /**
     * Pasangan (isSelf, teks). Pesan berurutan dari pihak yang sama digabung (giliran bergantian lebih rapi
     * untuk kedua model). Pesan pengguna diberi [user], biasanya nama depan akunnya.
     */
    fun build(messages: List<Message>, self: String, user: String): List<Pair<Boolean, String>> {
        val out = mutableListOf<Pair<Boolean, String>>()
        for (m in messages) {
            if (m.isSystem || m.text.isBlank()) continue
            val mine = !m.fromUser && m.aiName == self
            val text = when {
                mine -> "[ke: ${target(m.to, user)}] ${m.text}"
                m.fromUser -> "$user: ${m.text}"
                else -> "${name(m.aiName)} (ke ${target(m.to, user)}): ${m.text}"
            }
            val last = out.lastOrNull()
            if (last != null && last.first == mine) out[out.lastIndex] = mine to (last.second + "\n\n" + text)
            else out += mine to text
        }
        return out
    }
}

/**
 * Menyaring balasan AI di mode Ngobrol selama streaming: membaca tanda tujuan `[ke: ...]` di awal,
 * menahan [Persona.PASS], dan membuang nama sendiri di awal pesan.
 */
class ReplyFilter(private val user: String) {
    private val raw = StringBuilder()
    private val namePrefix = Regex("""^\s*\**(ChatGPT|Groq)\**\s*(\(ke [^)]*\))?\s*:\s*""", RegexOption.IGNORE_CASE)
    private val tag = Regex("""^\s*\[\s*(?:ke|to|untuk)\s*:?\s*([^\]]*)\]\s*""", RegexOption.IGNORE_CASE)

    fun add(delta: String) { raw.append(delta) }

    private val body: String get() = raw.toString().replaceFirst(namePrefix, "")

    /** Masih menunggu tanda di awal selesai ditulis (belum ada "]"). */
    private val pending: Boolean
        get() {
            val t = body.trimStart()
            return t.isEmpty() || (t.startsWith("[") && ']' !in t)
        }

    /** Tujuan pesan: [Speaker.USER], [Speaker.CHATGPT], [Speaker.GROQ], atau null (semua). */
    val to: String?
        get() {
            val name = tag.find(body)?.groupValues?.get(1)?.trim()?.lowercase() ?: return null
            return when {
                name.isEmpty() || name.startsWith("semua") || name.startsWith("kalian") -> null
                "chatgpt" in name || name == "gpt" -> Speaker.CHATGPT
                "groq" in name -> Speaker.GROQ
                else -> Speaker.USER
            }
        }

    /** Isi pesan tanpa tanda. */
    val text: String get() = body.replaceFirst(tag, "")

    /** Teks yang boleh ditampilkan sekarang. */
    val visible: String get() = if (pending || isPass) "" else text

    /** Peserta memilih diam (atau tidak menulis apa pun). */
    val isPass: Boolean
        get() {
            val t = text.trim().lowercase().trimEnd('.', '!')
            return t.isEmpty() || t == Persona.PASS || t == "diam"
        }
}
