// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AssistantChatWireTest {
    @Test fun sendOnlyContainsTextAndEnvelope() {
        val msg = AssistantChatWire.request("id", AssistantChatWire.Operation.Send, "test")!!
        assertEquals(setOf("text", "t", "op", "request_id"), msg.keys().asSequence().toSet())
        assertEquals("test", msg.getString("text"))
        assertNull(AssistantChatWire.request("id", AssistantChatWire.Operation.Send, "⚡".repeat(1400)))
        assertNull(AssistantChatWire.request("id", AssistantChatWire.Operation.Send, " "))
        assertFalse(AssistantChatWire.request("id", AssistantChatWire.Operation.History)!!.has("text"))
    }

    @Test fun unrelatedRepliesAndNonChatRolesAreIgnored() {
        val message = JSONObject("""{"t":"assistant_chat_result","request_id":"id","messages":[{"role":"assistant","text":"Answer"},{"role":"tool","text":"run"},{"role":"user","text":42}]}""")
        assertTrue(AssistantChatWire.matches(message, "id"))
        assertFalse(AssistantChatWire.matches(message, "other"))
        assertEquals(listOf(AssistantChatWire.Line("assistant", "Answer")), AssistantChatWire.history(message))
    }

    @Test fun uncertainSendOnlyAllowsEditedTextOrExplicitHistoryRefresh() {
        val held = AssistantChatWire.RetryGuard().uncertain("message")
        assertTrue(held.blocks(" message "))
        assertFalse(held.blocks("Edited message"))
        assertTrue(held.historyConfirmed(explicit = false).blocks("message"))
        assertFalse(held.historyConfirmed(explicit = true).blocks("message"))
    }

    @Test fun localRefusalIsCorrelatedAndNeverLooksLikeAnAcceptedSend() {
        val response = AssistantChatWire.localRefusal("local-id")
        assertTrue(AssistantChatWire.matches(response, "local-id"))
        assertFalse(AssistantChatWire.matches(response, "another-id"))
        assertFalse(response.getBoolean("ok"))
        assertEquals("transport_refused", response.getString("error"))
        assertFalse(response.has("text"))
    }

    @Test fun privacyTextNamesTheProviderFromTheCapabilitiesReply() {
        assertEquals("OpenAI", AssistantChatWire.provider(org.json.JSONObject("""{"ok":true,"configured":true,"provider":"openai"}""")))
        assertEquals("mistral", AssistantChatWire.provider(org.json.JSONObject("""{"provider":"Mistral"}""")))
        assertNull(AssistantChatWire.provider(org.json.JSONObject("""{"ok":true,"configured":true}""")))
    }
}
