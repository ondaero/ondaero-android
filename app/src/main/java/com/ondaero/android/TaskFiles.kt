// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.File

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
        val body = object : RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                resolver.openInputStream(uri)?.use { input -> input.copyTo(sink.outputStream()) }
            }
        }
        val client = Hub.http(context) ?: return Result.NoHub
        for (address in Hub.ordered(context)) {
            try {
                val request = Request.Builder().url("$address/v1/tasks/$taskId/attachments?name=${Uri.encode(name)}")
                    .header("Authorization", "Bearer ${Hub.deviceToken(context)}").post(body).build()
                client.newCall(request).execute().use { response ->
                    when (response.code) {
                        201, 200 -> {
                            runCatching { JSONObject(response.body?.string().orEmpty()) }.getOrNull()?.let { j ->
                                val file = Sync.Attachment(j.optString("id"), j.optString("name", name), j.optLong("size"),
                                    j.optString("mime", mime), j.optLong("created_ms"), j.optString("by"))
                                if (file.id.isNotEmpty()) Sync.attachments(taskId) { list -> list.filter { it.id != file.id } + file }
                            }
                            return Result.Done
                        }
                        403 -> return Result.NotAllowed
                        413 -> return Result.TooBig
                        in 400..499 -> return Result.Failed
                    }
                }
            } catch (_: Exception) {
                continue
            }
        }
        return Result.Failed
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
                    if (!response.isSuccessful) Log.w("Ondaero", "file removal: ${response.code}")
                    response.isSuccessful || response.code == 404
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
