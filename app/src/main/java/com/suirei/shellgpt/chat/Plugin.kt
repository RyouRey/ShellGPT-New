package com.suirei.shellgpt.chat

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Plugin ShellGPT: paket kemampuan untuk satu bidang. Satu plugin bisa berisi:
 * - skill: instruksi (markdown) yang dibaca ChatGPT lewat tool `read_plugin` saat dibutuhkan;
 * - mcp_servers: konektor MCP jarak jauh, dipanggil langsung oleh OpenAI lewat tool `mcp`;
 * - packages: paket Termux yang dipasang otomatis (diabaikan di ShellGPT-Test, yang tanpa terminal).
 *
 * Format manifest: docs/PLUGINS.md.
 */
data class Plugin(
    val id: String,
    val name: String,
    val description: String,
    val version: String,
    val author: String,
    val skill: String,
    val mcpServers: List<McpServer>,
    val secrets: List<Secret>,
    val packages: List<String>,
    val builtin: Boolean,
    /** Manifest asli, disimpan apa adanya untuk plugin tambahan pengguna. */
    val raw: String
) {
    data class McpServer(val label: String, val url: String, val headers: Map<String, String>, val allowedTools: List<String>)
    data class Secret(val key: String, val label: String, val help: String)

    companion object {
        private val ID = Regex("[a-z0-9][a-z0-9-]{1,39}")
        private val LABEL = Regex("[a-zA-Z0-9_-]{1,40}")

        /** Membaca manifest; melempar IllegalArgumentException dengan pesan yang bisa ditampilkan. */
        fun parse(json: String, builtin: Boolean = false): Plugin {
            val o = runCatching { JSONObject(json) }.getOrElse { throw IllegalArgumentException("Bukan JSON yang valid: ${it.message}") }
            fun req(key: String) = o.optString(key).trim().ifEmpty { throw IllegalArgumentException("Field \"$key\" wajib diisi") }
            val id = req("id")
            require(ID.matches(id)) { "id hanya boleh huruf kecil, angka, dan '-' (2-40 karakter)" }
            val servers = o.optJSONArray("mcp_servers")?.let { arr ->
                (0 until arr.length()).map { i ->
                    val s = arr.getJSONObject(i)
                    val label = s.optString("label").trim()
                    val url = s.optString("url").trim()
                    require(LABEL.matches(label)) { "mcp_servers[$i].label tidak valid" }
                    require(url.startsWith("https://")) { "mcp_servers[$i].url harus https://" }
                    val headers = s.optJSONObject("headers")?.let { h -> h.keys().asSequence().associateWith { h.getString(it) } }.orEmpty()
                    McpServer(label, url, headers, strings(s.optJSONArray("allowed_tools")))
                }
            }.orEmpty()
            val secrets = o.optJSONArray("secrets")?.let { arr ->
                (0 until arr.length()).map { i ->
                    val s = arr.getJSONObject(i)
                    Secret(s.getString("key"), s.optString("label", s.getString("key")), s.optString("help"))
                }
            }.orEmpty()
            val skill = o.optString("skill").trim()
            require(skill.isNotEmpty() || servers.isNotEmpty()) { "Plugin harus punya \"skill\" atau \"mcp_servers\"" }
            require(servers.map { it.label }.toSet().size == servers.size) { "label mcp_servers harus unik" }
            return Plugin(
                id = id, name = req("name"), description = req("description"),
                version = o.optString("version", "1.0"), author = o.optString("author"),
                skill = skill, mcpServers = servers, secrets = secrets,
                packages = strings(o.optJSONArray("packages")), builtin = builtin, raw = json
            )
        }

        private fun strings(a: JSONArray?): List<String> = a?.let { (0 until it.length()).map(it::getString) }.orEmpty()
    }
}

/** Plugin beserta status di perangkat ini. */
data class InstalledPlugin(val plugin: Plugin, val enabled: Boolean, val secrets: Map<String, String>) {
    val missingSecrets: List<Plugin.Secret>
        get() = plugin.secrets.filter { secrets[it.key].isNullOrBlank() }

    /** Siap dipakai model: aktif dan semua secret terisi. */
    val usable: Boolean get() = enabled && missingSecrets.isEmpty()

    /** Header MCP dengan ${KEY} diganti nilai secret. */
    fun headers(server: Plugin.McpServer): Map<String, String> =
        server.headers.mapValues { (_, v) -> secrets.entries.fold(v) { acc, (k, s) -> acc.replace("\${$k}", s) } }
}

/**
 * Plugin bawaan (file JSON di folder assets/plugins) dan plugin tambahan pengguna. Status aktif, nilai secret,
 * dan manifest tambahan disimpan terenkripsi karena secret bisa berupa token.
 */
class PluginStore(private val context: Context) {
    private val prefs = EncryptedSharedPreferences.create(
        context,
        "shellgpt_plugins",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    @Synchronized
    fun load(): List<InstalledPlugin> {
        val builtins = context.assets.list("plugins").orEmpty().filter { it.endsWith(".json") }.sorted().mapNotNull { f ->
            runCatching { Plugin.parse(context.assets.open("plugins/$f").bufferedReader().readText(), builtin = true) }.getOrNull()
        }
        val ids = builtins.map { it.id }.toSet()
        val custom = JSONArray(prefs.getString(KEY_CUSTOM, "[]")).let { a ->
            (0 until a.length()).mapNotNull { runCatching { Plugin.parse(a.getString(it)) }.getOrNull() }
        }.filter { it.id !in ids }
        val state = state()
        return (builtins + custom).map { p ->
            val s = state.optJSONObject(p.id)
            val secrets = s?.optJSONObject("secrets")?.let { o -> o.keys().asSequence().associateWith { o.getString(it) } }.orEmpty()
            InstalledPlugin(p, enabled = s?.optBoolean("enabled", false) ?: false, secrets = secrets)
        }
    }

    /** Menambah atau mengganti plugin tambahan. Plugin bawaan tidak bisa ditimpa. */
    @Synchronized
    fun add(plugin: Plugin) {
        require(load().none { it.plugin.builtin && it.plugin.id == plugin.id }) { "id \"${plugin.id}\" dipakai plugin bawaan" }
        val list = JSONArray(prefs.getString(KEY_CUSTOM, "[]"))
        val kept = JSONArray()
        for (i in 0 until list.length()) {
            val raw = list.getString(i)
            if (runCatching { JSONObject(raw).optString("id") }.getOrNull() != plugin.id) kept.put(raw)
        }
        kept.put(plugin.raw)
        prefs.edit().putString(KEY_CUSTOM, kept.toString()).commit()
    }

    @Synchronized
    fun remove(id: String) {
        val list = JSONArray(prefs.getString(KEY_CUSTOM, "[]"))
        val kept = JSONArray()
        for (i in 0 until list.length()) {
            val raw = list.getString(i)
            if (runCatching { JSONObject(raw).optString("id") }.getOrNull() != id) kept.put(raw)
        }
        val state = state().apply { remove(id) }
        prefs.edit().putString(KEY_CUSTOM, kept.toString()).putString(KEY_STATE, state.toString()).commit()
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) = editState(id) { it.put("enabled", enabled) }

    @Synchronized
    fun setSecrets(id: String, values: Map<String, String>) = editState(id) { s ->
        val o = s.optJSONObject("secrets") ?: JSONObject()
        values.forEach { (k, v) -> if (v.isBlank()) o.remove(k) else o.put(k, v.trim()) }
        s.put("secrets", o)
    }

    @Synchronized
    fun clear() { prefs.edit().clear().commit() }

    private fun state() = runCatching { JSONObject(prefs.getString(KEY_STATE, "{}")!!) }.getOrDefault(JSONObject())

    private fun editState(id: String, change: (JSONObject) -> Unit) {
        val all = state()
        val s = all.optJSONObject(id) ?: JSONObject()
        change(s)
        all.put(id, s)
        prefs.edit().putString(KEY_STATE, all.toString()).commit()
    }

    private companion object {
        const val KEY_CUSTOM = "custom"
        const val KEY_STATE = "state"
    }
}
