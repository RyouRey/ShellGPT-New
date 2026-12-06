package com.suirei.shellgpt.chat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Cache non-rahasia: katalog model dan pilihan terakhir. */
class ModelCache(context: Context) {
    private val prefs = context.getSharedPreferences("model_cache", Context.MODE_PRIVATE)

    var selected: String
        get() = prefs.getString("selected", "").orEmpty()
        set(value) { prefs.edit().putString("selected", value).apply() }

    fun load(): List<Model> = runCatching {
        val array = JSONArray(prefs.getString("models", "[]"))
        (0 until array.length()).map {
            val item = array.getJSONObject(it)
            Model(item.getString("slug"), item.getString("name"), item.optBoolean("hidden"))
        }
    }.getOrDefault(emptyList())

    fun save(models: List<Model>) {
        val array = JSONArray()
        models.forEach { array.put(JSONObject().put("slug", it.slug).put("name", it.displayName).put("hidden", it.hidden)) }
        prefs.edit().putString("models", array.toString()).apply()
    }

    fun clear() { prefs.edit().clear().apply() }
}
