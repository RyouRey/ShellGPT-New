package com.suirei.shellgpt.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Klien MCP sederhana (transport Streamable HTTP, JSON-RPC 2.0) yang berjalan di aplikasi.
 * Endpoint paket ChatGPT menolak tool `mcp` bawaan Responses API, jadi aplikasi sendiri yang
 * memanggil server MCP; token tetap di perangkat dan tidak dikirim ke OpenAI.
 */
class McpClient(private val url: String, private val headers: Map<String, String>) {

    data class Tool(val name: String, val description: String, val inputSchema: JSONObject)

    private var sessionId: String? = null
    private var initialized = false
    private val ids = AtomicInteger(1)

    suspend fun listTools(): List<Tool> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val tools = mutableListOf<Tool>()
        var cursor: String? = null
        do {
            val params = JSONObject().apply { cursor?.let { put("cursor", it) } }
            val result = call("tools/list", params)
            val arr = result.optJSONArray("tools") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i)
                tools += Tool(
                    name = t.getString("name"),
                    description = t.optString("description"),
                    inputSchema = t.optJSONObject("inputSchema") ?: JSONObject().put("type", "object")
                )
            }
            cursor = result.optString("nextCursor").ifBlank { null }
        } while (cursor != null && tools.size < 500)
        tools
    }

    /** Memanggil tool; mengembalikan (teks hasil, apakah error). */
    suspend fun callTool(name: String, arguments: JSONObject): Pair<String, Boolean> = withContext(Dispatchers.IO) {
        ensureInitialized()
        val result = call("tools/call", JSONObject().put("name", name).put("arguments", arguments))
        val content = result.optJSONArray("content") ?: JSONArray()
        val text = buildString {
            for (i in 0 until content.length()) {
                val c = content.getJSONObject(i)
                if (isNotEmpty()) append('\n')
                when (c.optString("type")) {
                    "text" -> append(c.optString("text"))
                    "resource" -> append(c.optJSONObject("resource")?.optString("text") ?: "[resource]")
                    else -> append("[").append(c.optString("type")).append("]")
                }
            }
            if (isEmpty()) result.optJSONObject("structuredContent")?.let { append(it.toString()) }
        }
        text to result.optBoolean("isError", false)
    }

    private fun ensureInitialized() {
        if (initialized) return
        call(
            "initialize",
            JSONObject()
                .put("protocolVersion", PROTOCOL)
                .put("capabilities", JSONObject())
                .put("clientInfo", JSONObject().put("name", "ShellGPT").put("version", "0.3"))
        )
        notify("notifications/initialized")
        initialized = true
    }

    private fun call(method: String, params: JSONObject): JSONObject {
        val id = ids.getAndIncrement()
        val body = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params)
        val response = post(body)
        val error = response.optJSONObject("error")
        if (error != null) error("MCP $method: ${error.optString("message", error.toString())}")
        return response.optJSONObject("result") ?: JSONObject()
    }

    private fun notify(method: String) {
        runCatching { post(JSONObject().put("jsonrpc", "2.0").put("method", method), expectReply = false) }
    }

    /** POST satu pesan; balasan bisa JSON biasa atau stream SSE berisi pesan JSON-RPC. */
    private fun post(message: JSONObject, expectReply: Boolean = true): JSONObject {
        val request = Request.Builder().url(url)
            .header("Accept", "application/json, text/event-stream")
            .header("MCP-Protocol-Version", PROTOCOL)
            .apply {
                headers.forEach { (k, v) -> header(k, v) }
                sessionId?.let { header("Mcp-Session-Id", it) }
            }
            .post(message.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            response.header("Mcp-Session-Id")?.let { sessionId = it }
            if (!expectReply) return JSONObject()
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("HTTP ${response.code}${if (raw.isNotBlank()) ": " + raw.take(300) else ""}")
            }
            val isSse = response.header("Content-Type").orEmpty().contains("text/event-stream")
            val wantedId = message.opt("id")
            val candidates = if (isSse) {
                raw.lineSequence().filter { it.startsWith("data:") }.map { it.removePrefix("data:").trim() }.toList()
            } else listOf(raw)
            for (c in candidates) {
                val o = runCatching { JSONObject(c) }.getOrNull() ?: continue
                if (o.opt("id")?.toString() == wantedId?.toString()) return o
            }
            error("Balasan MCP tidak dikenali")
        }
    }

    private companion object {
        const val PROTOCOL = "2025-06-18"
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
