package com.suirei.shellgpt.chat

import java.util.UUID

/** Catatan pemakaian plugin dalam satu jawaban, misalnya skill yang dibaca atau tool MCP yang dipanggil. */
data class ToolUse(val plugin: String, val action: String, val error: String? = null)

/** Pengirim pesan AI dan pemberitahuan sistem di obrolan grup. */
object Speaker {
    const val CHATGPT = "chatgpt"
    const val GROQ = "groq"
    const val SYSTEM = "system"
    /** Tujuan pesan: pengguna. Tujuan null berarti untuk semua. */
    const val USER = "user"
}

data class Message(
    val fromUser: Boolean,
    val text: String,
    val error: String? = null,
    val tools: List<ToolUse> = emptyList(),
    /** null: jawaban ChatGPT di mode solo (tanpa label). Lihat [Speaker]. */
    val speaker: String? = null,
    /** Mode Ngobrol: pesan AI ini ditujukan kepada siapa ([Speaker.USER], CHATGPT, GROQ; null = semua). */
    val to: String? = null,
    val id: String = UUID.randomUUID().toString()
) {
    val isSystem: Boolean get() = speaker == Speaker.SYSTEM
    /** Siapa yang menulis pesan AI ini (ChatGPT bila tanpa label). */
    val aiName: String get() = speaker ?: Speaker.CHATGPT
}

data class Conversation(
    val id: String,
    val title: String,
    val messages: List<Message>,
    val updated: Long
)
