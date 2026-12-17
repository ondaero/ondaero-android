// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskFilesReceiptTest {
    @Test fun validAttachmentConfirmsOnlyOnce() {
        val kept = mutableListOf<Sync.Attachment>()
        val response = """{"id":"fixture-1","name":"fixture.txt","size":12,"mime":"text/plain"}"""
        val result = TaskFiles.uploadOnce({ 201 to response }, kept::add)
        assertEquals(TaskFiles.Result.Done, result)
        assertEquals(listOf("fixture-1"), kept.map { it.id })
    }

    @Test fun brokenSuccessResponsesStayUnconfirmed() {
        val malformed = listOf(null, "bad", "{}", """{"id":"fixture-1"}""",
            """{"id":"../outside","name":"fixture.txt","size":12}""",
            """{"id":"fixture-1","name":"fixture.txt","size":1.5}""")
        var kept = 0
        for (response in malformed) {
            for (status in listOf(200, 201, 204)) {
                assertEquals(TaskFiles.Result.Uncertain, TaskFiles.uploadOnce({ status to response }) { kept++ })
            }
        }
        assertEquals(0, kept)
    }

    @Test fun lostResponseAndTimeoutDoNotTriggerSecondSend() {
        var attempts = 0
        val result = TaskFiles.uploadOnce({ attempts++; throw IOException("lost reply") }) { error("unexpected receipt") }
        assertEquals(TaskFiles.Result.Uncertain, result)
        assertEquals(1, attempts)
        for (status in listOf(307, 408, 500, 503)) {
            assertTrue(TaskFiles.uploadOnce({ status to null }) { error("unexpected receipt") } is TaskFiles.Result.Uncertain)
        }
    }

    @Test fun explicitLimitAndPermissionDenialsAreNotCalledSuccess() {
        assertEquals(TaskFiles.Result.NotAllowed, TaskFiles.uploadOnce({ 403 to null }) { error("unexpected receipt") })
        assertEquals(TaskFiles.Result.TooBig, TaskFiles.uploadOnce({ 413 to null }) { error("unexpected receipt") })
    }

    @Test fun aLineThatNeverOpenedTriesTheNextAddress() {
        val tried = mutableListOf<String>()
        val response = """{"id":"fixture-2","name":"fixture.txt","size":12}"""
        val result = TaskFiles.upload(listOf("https://a", "https://b"), { false }, { address ->
            tried += address
            if (address == "https://a") throw IOException("connect refused") else 201 to response
        }) {}
        assertEquals(TaskFiles.Result.Done, result)
        assertEquals(listOf("https://a", "https://b"), tried)
    }

    @Test fun onceBytesWentOutNoOtherAddressIsTried() {
        var started = false
        val tried = mutableListOf<String>()
        val result = TaskFiles.upload(listOf("https://a", "https://b"), { started }, { address ->
            tried += address
            started = true
            throw IOException("reply lost")
        }) { error("unexpected receipt") }
        assertEquals(TaskFiles.Result.Uncertain, result)
        assertEquals(listOf("https://a"), tried)
    }

    @Test fun noAddressReachedIsAFailureNotUnconfirmed() {
        val result = TaskFiles.upload(listOf("https://a", "https://b"), { false }, { throw IOException("unreachable") }) {
            error("unexpected receipt")
        }
        assertEquals(TaskFiles.Result.Failed, result)
        assertEquals(TaskFiles.Result.NoHub, TaskFiles.upload(emptyList(), { false }, { error("no send") }) {})
    }
}
