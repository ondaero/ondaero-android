// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject

internal object AssistantChatWire {
    const val MAX_BYTES = 4000
    data class Line(val role: String, val text: String)
    enum class Operation(val command: String) { Capabilities("capabilities"), History("history"), Send("send") }

    fun request(id: String, operation: Operation, text: String? = null): JSONObject? {
        if (operation == Operation.Send && (text.isNullOrBlank() || text.toByteArray(Charsets.UTF_8).size > MAX_BYTES)) return null
        return JSONObject().put("t", "assistant_chat").put("op", operation.command).put("request_id", id)
            .apply { if (operation == Operation.Send) put("text", text) }
    }

    fun localRefusal(id: String): JSONObject = JSONObject()
        .put("t", "assistant_chat_result").put("request_id", id).put("ok", false)
        .put("error", "transport_refused")

    /** Holds uncertain sends only in this sheet, never in persistent storage. */
    data class RetryGuard(private val held: List<String> = emptyList()) {
        fun uncertain(text: String): RetryGuard = RetryGuard((held + text.trim()).distinct().takeLast(20))
        fun blocks(text: String): Boolean = text.trim() in held
        fun historyConfirmed(explicit: Boolean): RetryGuard = if (explicit) RetryGuard() else this
    }

    /** The provider the hub sends messages to, as its `capabilities` reply names it (`provider:"openai"`). */
    fun provider(response: JSONObject): String? = when (val id = response.optString("provider").trim().lowercase()) {
        "" -> null
        "openai" -> "OpenAI"
        "anthropic" -> "Anthropic"
        "ollama" -> "Ollama"
        else -> id
    }

    fun matches(response: JSONObject, id: String): Boolean =
        response.optString("t") == "assistant_chat_result" && response.optString("request_id") == id

    fun history(response: JSONObject): List<Line> {
        val messages = response.optJSONArray("messages") ?: return emptyList()
        return (0 until messages.length()).mapNotNull { index ->
            val message = messages.optJSONObject(index) ?: return@mapNotNull null
            val role = message.optString("role")
            val text = message.opt("text") as? String ?: return@mapNotNull null
            if (role == "user" || role == "assistant") Line(role, text) else null
        }.takeLast(20)
    }
}
