package com.suirei.shellgpt.chat

import org.json.JSONArray
import org.json.JSONObject

/**
 * Menerjemahkan plugin aktif menjadi instruksi dan tools untuk Responses API.
 *
 * - Skill dimuat bertahap: instruksi hanya berisi nama dan deskripsi; isi lengkap dibaca model
 *   lewat function `read_plugin` (dijawab aplikasi, tanpa jaringan).
 * - Server MCP dikirim sebagai tool `mcp`; OpenAI yang memanggil servernya.
 */
class PluginTools(private val plugins: List<InstalledPlugin>) {
    private val active = plugins.filter { it.usable }

    fun instructions(): String? {
        if (active.isEmpty()) return null
        return buildString {
            append("Plugins enabled by the user (each gives you knowledge or connectors for one field):\n")
            active.forEach { p ->
                append("- ").append(p.plugin.id).append(" (").append(p.plugin.name).append("): ").append(p.plugin.description)
                if (p.plugin.mcpServers.isNotEmpty()) append(" Connectors: ").append(p.plugin.mcpServers.joinToString { it.label }).append('.')
                append('\n')
            }
            if (active.any { it.plugin.skill.isNotEmpty() }) {
                append("When a request falls in a plugin's field, call `read_plugin` with its id before answering, ")
                append("then follow its instructions. Do not mention plugins unless the user asks.")
            }
        }
    }

    fun tools(): JSONArray {
        val tools = JSONArray()
        val withSkill = active.filter { it.plugin.skill.isNotEmpty() }
        if (withSkill.isNotEmpty()) {
            tools.put(
                JSONObject()
                    .put("type", "function")
                    .put("name", READ_PLUGIN)
                    .put("description", "Load the full instructions of an enabled plugin.")
                    .put(
                        "parameters",
                        JSONObject().put("type", "object")
                            .put(
                                "properties",
                                JSONObject().put(
                                    "id",
                                    JSONObject().put("type", "string").put("enum", JSONArray(withSkill.map { it.plugin.id }))
                                )
                            )
                            .put("required", JSONArray().put("id"))
                            .put("additionalProperties", false)
                    )
            )
        }
        active.forEach { p ->
            p.plugin.mcpServers.forEach { server ->
                tools.put(
                    JSONObject()
                        .put("type", "mcp")
                        .put("server_label", server.label)
                        .put("server_url", server.url)
                        .put("require_approval", "never")
                        .apply {
                            val headers = p.headers(server)
                            if (headers.isNotEmpty()) put("headers", JSONObject(headers))
                            if (server.allowedTools.isNotEmpty()) put("allowed_tools", JSONArray(server.allowedTools))
                        }
                )
            }
        }
        return tools
    }

    /** Nama plugin untuk catatan di pesan. */
    fun nameOf(id: String): String = plugins.firstOrNull { it.plugin.id == id }?.plugin?.name ?: id

    /** Pemilik server MCP berlabel [label], untuk catatan di pesan. */
    fun pluginOfServer(label: String): String =
        active.firstOrNull { p -> p.plugin.mcpServers.any { it.label == label } }?.plugin?.name ?: label

    /** Menjawab function call dari model. Mengembalikan (id plugin atau null, output untuk model). */
    fun handle(call: ChatRepository.ToolCall): Pair<String?, String> {
        if (call.name != READ_PLUGIN) return null to "error: unknown tool ${call.name}"
        val id = runCatching { JSONObject(call.arguments).optString("id") }.getOrNull().orEmpty()
        val plugin = active.firstOrNull { it.plugin.id == id }?.plugin
            ?: return null to "error: plugin \"$id\" is not enabled"
        val note = if (plugin.packages.isNotEmpty()) {
            "\n\n(Termux packages this plugin expects: ${plugin.packages.joinToString(" ")}. " +
                "They are not installed in this build.)"
        } else ""
        return plugin.id to plugin.skill + note
    }

    companion object { const val READ_PLUGIN = "read_plugin" }
}
