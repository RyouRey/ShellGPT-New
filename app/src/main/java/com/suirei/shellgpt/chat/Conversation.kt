package com.suirei.shellgpt.chat

import java.util.UUID

/** Catatan pemakaian plugin dalam satu jawaban, misalnya skill yang dibaca atau tool MCP yang dipanggil. */
data class ToolUse(val plugin: String, val action: String, val error: String? = null)

data class Message(
    val fromUser: Boolean,
    val text: String,
    val error: String? = null,
    val tools: List<ToolUse> = emptyList(),
    val id: String = UUID.randomUUID().toString()
)

data class Conversation(
    val id: String,
    val title: String,
    val messages: List<Message>,
    val updated: Long
)
