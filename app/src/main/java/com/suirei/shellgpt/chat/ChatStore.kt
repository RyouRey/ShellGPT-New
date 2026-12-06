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
                    val steps = m.optJSONArray("steps") ?: JSONArray()
                    Message(
                        fromUser = m.getBoolean("user"),
                        text = m.optString("text"),
                        error = m.optString("error").ifBlank { null },
                        steps = (0 until steps.length()).map { k ->
                            val st = steps.getJSONObject(k)
                            Step(
                                command = st.getString("command"),
                                at = st.optInt("at"),
                                // Langkah yang belum selesai saat aplikasi ditutup dianggap terhenti.
                                exitCode = if (st.has("exit")) st.getInt("exit") else -1,
                                note = st.optString("note").ifBlank { null },
                                id = st.getString("id")
                            )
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
                val steps = JSONArray()
                m.steps.forEach { st ->
                    steps.put(
                        JSONObject().put("command", st.command).put("at", st.at)
                            .apply { st.exitCode?.let { put("exit", it) } }
                            .put("note", st.note ?: "").put("id", st.id)
                    )
                }
                messages.put(
                    JSONObject().put("user", m.fromUser).put("text", m.text)
                        .put("error", m.error ?: "").put("steps", steps).put("id", m.id)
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
