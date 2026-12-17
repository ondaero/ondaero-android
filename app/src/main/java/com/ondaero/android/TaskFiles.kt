// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * A task's files at the hub (0.10.0): attached from any app's file, fetched to open, removed. The hub keeps the
 * list on the task and puts the task again after each change, so the screens only wait for that.
 */
object TaskFiles {
    const val MAX_FILE = 25L * 1024 * 1024

    sealed interface Result {
        data object Done : Result
        data object TooBig : Result
        data object NotAllowed : Result
        data object NoHub : Result
        data object Failed : Result
        data object Uncertain : Result
    }

    /** Attach a picked file to the task. Runs on the caller's thread: call it off the main one. */
    fun attach(context: Context, taskId: String, uri: Uri): Result {
        if (!Hub.configured(context)) return Result.NoHub
        val resolver = context.contentResolver
        var name = "file"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (!it.isNull(1)) size = it.getLong(1)
            }
        }
        if (size > MAX_FILE) return Result.TooBig
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        // OkHttp asks for the body only once the line is open and the request's head went out: from then on the hub
        // may have (part of) the file. Set before the first byte, so even an empty file counts.
        val started = java.util.concurrent.atomic.AtomicBoolean(false)
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                val input = resolver.openInputStream(uri) ?: throw IOException("Document could not be read")
                started.set(true)
                input.use { it.copyTo(sink.outputStream()) }
            }
        }
        val client = Hub.http(context, OkHttpClient.Builder().retryOnConnectionFailure(false)
            .followRedirects(false).followSslRedirects(false)) ?: return Result.NoHub
        val encoded = Uri.encode(name)
        return upload(Hub.ordered(context), started::get,
            send = { address ->
                val request = Request.Builder().url("$address/v1/tasks/$taskId/attachments?name=$encoded")
                    .header("Authorization", "Bearer ${Hub.deviceToken(context)}").post(body).build()
                client.newCall(request).execute().use { response ->
                    response.code to (if (response.isSuccessful) response.body?.string() else null)
                }
            },
            keep = { file -> Sync.attachments(taskId) { list -> list.filter { it.id != file.id } + file } },
        )
    }

    /**
     * The hub's addresses in turn, as long as no byte of the file has gone out ([started]): a line that never
     * opened sent nothing, so the next address is safe. POST has no idempotency key at the hub: once bytes went
     * out, an answer lost is Uncertain and never replayed anywhere.
     */
    internal fun upload(
        addresses: List<String>, started: () -> Boolean, send: (String) -> Pair<Int, String?>, keep: (Sync.Attachment) -> Unit,
    ): Result {
        if (addresses.isEmpty()) return Result.NoHub
        for (address in addresses) {
            try {
                val (status, payload) = send(address)
                return judge(status, payload, keep)
            } catch (_: IOException) {
                if (started()) return Result.Uncertain
            }
        }
        return Result.Failed
    }

    /** One send whose bytes may have gone out: never replayed. */
    internal fun uploadOnce(send: () -> Pair<Int, String?>, keep: (Sync.Attachment) -> Unit): Result =
        upload(listOf("once"), { true }, { send() }, keep)

    /** Only a parseable attachment returned by the server confirms a successful upload. */
    private fun judge(status: Int, payload: String?, keep: (Sync.Attachment) -> Unit): Result =
        when (status) {
            in 200..299 -> {
                val attachment = parseUploadReceipt(payload)
                if (attachment == null) Result.Uncertain
                else {
                    keep(attachment)
                    Result.Done
                }
            }
            403 -> Result.NotAllowed
            413 -> Result.TooBig
            400, 401, 404, 405, 410, 415, 422, 429 -> Result.Failed
            else -> Result.Uncertain
        }

    private fun parseUploadReceipt(payload: String?): Sync.Attachment? {
        val json = runCatching { JSONObject(payload.orEmpty()) }.getOrNull() ?: return null
        val id = (json.opt("id") as? String)?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]{1,80}")) } ?: return null
        val name = (json.opt("name") as? String)?.takeIf { it.isNotBlank() } ?: return null
        val size = (json.opt("size") as? Number)?.toString()?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
        return Sync.Attachment(id, name, size, json.optString("mime", "application/octet-stream"),
            json.optLong("created_ms"), json.optString("by"))
    }

    /** The file fetched into the cache and handed to an app that opens it; false when it could not be fetched. */
    fun open(context: Context, file: Sync.Attachment): Boolean {
        val dir = File(context.cacheDir, "attachments").apply { mkdirs() }
        val safe = file.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifEmpty { "file" }
        val target = File(dir, "${file.id.take(8)}-$safe")
        if (!target.exists() || target.length() != file.size) {
            val client = Hub.http(context) ?: return false
            val got = Hub.ordered(context).any { address ->
                try {
                    val request = Request.Builder().url("$address/v1/attachments/${file.id}")
                        .header("Authorization", "Bearer ${Hub.deviceToken(context)}").build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@any false
                        response.body?.byteStream()?.use { input -> target.outputStream().use { input.copyTo(it) } }
                        true
                    }
                } catch (_: Exception) {
                    false
                }
            }
            if (!got) return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", target)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, file.mime.ifEmpty { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(Intent.createChooser(view, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }

    fun remove(context: Context, taskId: String, file: Sync.Attachment): Boolean {
        val client = Hub.http(context) ?: return false
        return Hub.ordered(context).any { address ->
            try {
                val request = Request.Builder().url("$address/v1/attachments/${file.id}")
                    .header("Authorization", "Bearer ${Hub.deviceToken(context)}").delete().build()
                client.newCall(request).execute().use { response ->
                    Log.i("Ondaero", "file removal ${file.id.take(6)} on ${taskId.take(8)}: ${response.code}")
                    response.isSuccessful
                }.also { gone -> if (gone) Sync.attachments(taskId) { list -> list.filter { it.id != file.id } } }
            } catch (error: Exception) {
                Log.w("Ondaero", "file removal: ${error.javaClass.simpleName}")
                false
            }
        }
    }

    fun sizeText(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "${bytes / 1024} KB"
        else -> "$bytes B"
    }
}
