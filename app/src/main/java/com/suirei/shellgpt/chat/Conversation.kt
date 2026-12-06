package com.suirei.shellgpt.chat

import java.util.UUID

data class Message(
    val fromUser: Boolean,
    val text: String,
    val error: String? = null,
    val id: String = UUID.randomUUID().toString()
)

data class Conversation(
    val id: String,
    val title: String,
    val messages: List<Message>,
    val updated: Long
)
