package com.suirei.shellgpt.chat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Menyimpan riwayat obrolan di penyimpanan privat aplikasi. */
class ChatStore(context: Context) {
    private val file = File(context.filesDir, "chats.json")

    @Synchronized
    fun load(): List<Conversation> = runCatching {
        val array = JSONArray(file.readText())
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val messages = item.getJSONArray("messages")
            Conversation(
                id = item.getString("id"),
                title = item.optString("title"),
                updated = item.optLong("updated"),
                messages = (0 until messages.length()).map { j ->
                    val m = messages.getJSONObject(j)
                    val tools = m.optJSONArray("tools") ?: JSONArray()
                    Message(
                        fromUser = m.getBoolean("user"),
                        text = m.optString("text"),
                        error = m.optString("error").ifBlank { null },
                        speaker = m.optString("speaker").ifBlank { null },
                        to = m.optString("to").ifBlank { null },
                        tools = (0 until tools.length()).map { k ->
                            val t = tools.getJSONObject(k)
                            ToolUse(t.optString("plugin"), t.optString("action"), t.optString("error").ifBlank { null })
                        },
                        id = m.getString("id")
                    )
                }
            )
        }
    }.getOrDefault(emptyList())

    @Synchronized
    fun save(conversations: List<Conversation>) {
        val array = JSONArray()
        conversations.filter { it.messages.isNotEmpty() }.forEach { c ->
            val messages = JSONArray()
            c.messages.forEach { m ->
                val tools = JSONArray()
                m.tools.forEach { t ->
                    tools.put(JSONObject().put("plugin", t.plugin).put("action", t.action).put("error", t.error ?: ""))
                }
                messages.put(
                    JSONObject().put("user", m.fromUser).put("text", m.text)
                        .put("error", m.error ?: "").put("tools", tools)
                        .put("speaker", m.speaker ?: "").put("to", m.to ?: "").put("id", m.id)
                )
            }
            array.put(
                JSONObject().put("id", c.id).put("title", c.title)
                    .put("updated", c.updated).put("messages", messages)
            )
        }
        val tmp = File(file.parentFile, "chats.json.tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(file)
    }

    @Synchronized
    fun clear() { file.delete() }
}
