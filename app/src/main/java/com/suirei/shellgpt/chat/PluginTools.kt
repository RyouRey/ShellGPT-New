package com.suirei.shellgpt.chat

import org.json.JSONArray
import org.json.JSONObject

/**
 * Menerjemahkan plugin aktif menjadi instruksi dan function tools untuk Responses API.
 *
 * - Skill dimuat bertahap: instruksi hanya berisi nama dan deskripsi; isi lengkap dibaca model
 *   lewat function `read_plugin` (dijawab aplikasi, tanpa jaringan).
 * - Tool dari server MCP didaftarkan sebagai function `mcp_<label>__<tool>`; aplikasi yang
 *   memanggil server MCP-nya (lihat [McpClient]), jadi token tidak dikirim ke OpenAI.
 */
class PluginTools(private val plugins: List<InstalledPlugin>, private val connectors: List<Connector>) {

    /** Server MCP yang berhasil dihubungkan beserta daftar tool-nya. */
    class Connector(
        val plugin: InstalledPlugin,
        val server: Plugin.McpServer,
        val client: McpClient,
        val tools: List<McpClient.Tool>
    )

    private val active = plugins.filter { it.usable }

    /** nama function -> (connector, nama tool asli). */
    private val mcpFunctions: Map<String, Pair<Connector, String>> = buildMap {
        connectors.forEach { c ->
            c.tools.forEach { t ->
                val name = functionName(c.server.label, t.name)
                if (name !in this && size < MAX_TOOLS) put(name, c to t.name)
            }
        }
    }

    fun instructions(): String? {
        if (active.isEmpty()) return null
        return buildString {
            append("Plugins enabled by the user (each gives you knowledge or connectors for one field):\n")
            active.forEach { p ->
                append("- ").append(p.plugin.id).append(" (").append(p.plugin.name).append("): ").append(p.plugin.description)
                val labels = connectors.filter { it.plugin.plugin.id == p.plugin.id }.map { it.server.label }
                if (labels.isNotEmpty()) append(" Its connector tools start with: ").append(labels.joinToString { "mcp_${it}__" }).append('.')
                append('\n')
            }
            if (active.any { it.plugin.skill.isNotEmpty() }) {
                append("When a request falls in a plugin's field, call `read_plugin` with its id before answering, ")
                append("then follow its instructions. ")
            }
            append("Do not mention plugins unless the user asks.")
        }
    }

    fun tools(): JSONArray {
        val tools = JSONArray()
        val withSkill = active.filter { it.plugin.skill.isNotEmpty() }
        if (withSkill.isNotEmpty()) {
            tools.put(
                function(
                    READ_PLUGIN, "Load the full instructions of an enabled plugin.",
                    JSONObject().put("type", "object")
                        .put(
                            "properties",
                            JSONObject().put("id", JSONObject().put("type", "string").put("enum", JSONArray(withSkill.map { it.plugin.id })))
                        )
                        .put("required", JSONArray().put("id"))
                )
            )
        }
        mcpFunctions.forEach { (name, target) ->
            val (connector, toolName) = target
            val tool = connector.tools.first { it.name == toolName }
            tools.put(
                function(
                    name,
                    "[${connector.plugin.plugin.name}] ${tool.description}".take(1000),
                    tool.inputSchema
                )
            )
        }
        return tools
    }

    /** Catatan pemakaian untuk pesan, lalu output untuk model. */
    data class Handled(val note: ToolUse, val output: String)

    suspend fun handle(call: ChatRepository.ToolCall): Handled {
        if (call.name == READ_PLUGIN) {
            val id = runCatching { JSONObject(call.arguments).optString("id") }.getOrNull().orEmpty()
            val plugin = active.firstOrNull { it.plugin.id == id }?.plugin
                ?: return Handled(ToolUse(id.ifBlank { "plugin" }, "membaca petunjuk", "tidak aktif"), "error: plugin \"$id\" is not enabled")
            val note = if (plugin.packages.isNotEmpty()) {
                "\n\n(Termux packages this plugin expects: ${plugin.packages.joinToString(" ")}. " +
                    "They are not installed in this build.)"
            } else ""
            return Handled(ToolUse(plugin.name, "membaca petunjuk"), plugin.skill + note)
        }
        val (connector, toolName) = mcpFunctions[call.name]
            ?: return Handled(ToolUse(call.name, "gagal", "tool tidak dikenal"), "error: unknown tool ${call.name}")
        val pluginName = connector.plugin.plugin.name
        val args = runCatching { JSONObject(call.arguments.ifBlank { "{}" }) }.getOrElse {
            return Handled(ToolUse(pluginName, toolName, "argumen tidak valid"), "error: arguments are not valid JSON")
        }
        return try {
            val (text, isError) = connector.client.callTool(toolName, args)
            Handled(
                ToolUse(pluginName, toolName, if (isError) text.lineSequence().firstOrNull()?.take(120) ?: "error" else null),
                (if (isError) "error: " else "") + trim(text.ifBlank { "(empty result)" })
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: e.toString()
            Handled(ToolUse(pluginName, toolName, msg.take(120)), "error: $msg")
        }
    }

    private fun function(name: String, description: String, parameters: JSONObject) = JSONObject()
        .put("type", "function")
        .put("name", name)
        .put("description", description)
        .put("parameters", parameters)
        .put("strict", false)

    private fun trim(text: String, limit: Int = 16_000): String {
        if (text.length <= limit) return text
        return text.take(limit) + "\n[... ${text.length - limit} characters omitted ...]"
    }

    companion object {
        const val READ_PLUGIN = "read_plugin"
        private const val MAX_TOOLS = 100
        private val UNSAFE = Regex("[^a-zA-Z0-9_-]")

        /** Nama function yang sah untuk API: huruf, angka, '_', '-'; maksimal 64 karakter. */
        fun functionName(label: String, tool: String): String =
            "mcp_${label}__${tool}".replace(UNSAFE, "_").take(64)
    }
}
