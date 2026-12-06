package com.suirei.shellgpt.chat

import java.util.UUID

/**
 * Satu perintah yang dijalankan ChatGPT di Termux. Hanya keterangan yang ditampilkan di pesan;
 * output lengkap dikirim ke model, tidak disimpan.
 */
data class Step(
    val command: String,
    /** Posisi di [Message.text] tempat langkah ini terjadi, untuk urutan tampilan. */
    val at: Int,
    val exitCode: Int? = null,
    val note: String? = null,
    val id: String = UUID.randomUUID().toString()
) {
    val running: Boolean get() = exitCode == null
}

data class Message(
    val fromUser: Boolean,
    val text: String,
    val error: String? = null,
    val steps: List<Step> = emptyList(),
    val id: String = UUID.randomUUID().toString()
)

data class Conversation(
    val id: String,
    val title: String,
    val messages: List<Message>,
    val updated: Long
)

/** Teks pesan dengan catatan perintah disisipkan, untuk riwayat yang dikirim ke model. */
fun Message.textWithSteps(): String {
    if (steps.isEmpty()) return text
    val sb = StringBuilder()
    var pos = 0
    steps.sortedBy { it.at }.forEach { s ->
        val at = s.at.coerceIn(pos, text.length)
        sb.append(text, pos, at)
        sb.append("\n[menjalankan: ").append(s.command).append(" → exit ").append(s.exitCode ?: "?").append("]\n")
        pos = at
    }
    sb.append(text, pos, text.length)
    return sb.toString().trim()
}
