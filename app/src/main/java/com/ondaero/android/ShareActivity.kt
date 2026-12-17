// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.ondaero.android.ui.GlassCard
import com.ondaero.android.ui.rowInset
import com.ondaero.android.ui.GlassRow
import com.ondaero.android.ui.IconTile
import com.ondaero.android.ui.IsleTheme
import com.ondaero.android.ui.LocalPalette
import com.ondaero.android.ui.LookStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * «Отправить через Ondaero» in the share sheet: a link opens on the device, text lands on its clipboard, a photo or file
 * is saved in its Downloads. The device (a computer or another phone) is picked on a glass sheet over what was shared
 * from.
 */
class ShareActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        LookStore.load(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        Sync.warm(this)
        if (Hub.configured(this) && Hub.on(this)) LinkService.start(this)
        val given = Shared.of(intent)
        if (given == null) {
            finish()
            return
        }
        setContent { IsleTheme { Sheet(given) { finish() } } }
    }
}

/** What was shared: a link, words, or files. */
data class Shared(val text: String?, val files: List<Uri>) {
    fun what(context: android.content.Context): String =
        when {
            files.size > 1 -> context.resources.getQuantityString(R.plurals.share_files, files.size, files.size)
            files.size == 1 -> context.getString(R.string.share_file)
            text != null && Asks.link(text) -> context.getString(R.string.share_link)
            else -> context.getString(R.string.share_text)
        }

    companion object {
        fun of(intent: Intent): Shared? {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()?.takeIf { it.isNotEmpty() }
            @Suppress("DEPRECATION")
            val files = when (intent.action) {
                Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
                Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                else -> emptyList()
            }
            return if (text == null && files.isEmpty()) null else Shared(text, files)
        }
    }
}

/** Sending, off the main thread: files first to the server, then the computer told. */
object Sender {
    private fun builder() = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.MINUTES).readTimeout(60, TimeUnit.SECONDS)

    suspend fun send(context: Context, to: String, shared: Shared): Boolean = withContext(Dispatchers.IO) {
        // The line may be coming up (the sheet opened with the app closed).
        repeat(40) { if (Sync.status.value != Sync.Status.Online) delay(200) }
        if (Sync.status.value != Sync.Status.Online) return@withContext false
        val peer = Sync.devices.value.firstOrNull { it.id == to }?.name ?: "device"
        for (uri in shared.files) {
            val sent = upload(context, uri, peer) ?: return@withContext false
            Sync.command(to, "file", mapOf("id" to sent.getString("id"), "name" to sent.getString("name"),
                "size" to sent.getLong("size")))
        }
        val text = shared.text
        if (text != null) {
            // A link alone opens; any other text goes to the clipboard.
            if (Asks.link(text)) Sync.command(to, "open", mapOf("url" to text))
            else Sync.command(to, "clip", mapOf("text" to text))
        }
        true
    }

    /** The file put on the server, at the first of its addresses that takes it. */
    private fun upload(context: Context, uri: Uri, peer: String): JSONObject? {
        val resolver = context.contentResolver
        var name = "file"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (!it.isNull(1)) size = it.getLong(1)
            }
        }
        val transfer = Transfers.start(context, Transfers.Way.Out, name, peer, maxOf(size, 0))
        val report = Transfers.reporter(context, transfer)
        val sent = Hub.ordered(context).firstNotNullOfOrNull { upload(context, uri, it, name, size, report) }
        Transfers.finish(context, transfer, sent != null, size = sent?.optLong("size")?.takeIf { it > 0 })
        return sent
    }

    private fun upload(
        context: Context,
        uri: Uri,
        address: String,
        name: String,
        size: Long,
        report: (Long, Long) -> Unit,
    ): JSONObject? {
        val resolver = context.contentResolver
        val body = object : RequestBody() {
            override fun contentType() = resolver.getType(uri)?.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                resolver.openInputStream(uri)?.use { input ->
                    val chunk = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val read = input.read(chunk)
                        if (read < 0) break
                        sink.write(chunk, 0, read)
                        done += read
                        report(done, if (size > 0) size else done)
                    }
                }
            }
        }
        val request = Request.Builder().url("$address/v1/files?name=${Uri.encode(name)}")
            .header("Authorization", "Bearer ${Hub.deviceToken(context)}").post(body).build()
        val client = Hub.http(context, builder()) ?: return null
        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) JSONObject(response.body?.string() ?: "") else null
            }
        } catch (error: Exception) {
            null
        }
    }
}

@Composable
private fun Sheet(shared: Shared, done: () -> Unit) {
    val palette = LocalPalette.current
    val devices by Sync.devices.collectAsStateWithLifecycle()
    val status by Sync.status.collectAsStateWithLifecycle()
    // Every device but this phone (and the old hub's, which can't fetch anything): computers and other phones.
    val computers = devices.filter { !it.legacy && it.id != Sync.me }
        .sortedWith(compareBy({ !it.online }, { !it.computer }, { it.name }))
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { shown = true }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))
            .clickable(remember { MutableInteractionSource() }, null) { done() },
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(shown, enter = slideInVertically { it / 2 } + fadeIn()) {
            GlassCard(
                Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(12.dp)
                    .clickable(remember { MutableInteractionSource() }, null) {},
            ) {
                Text(stringResource(R.string.share_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.rowInset())
                Text(
                    state ?: listOfNotNull(shared.what(context), shared.text?.take(80)).joinToString(" · "),
                    color = palette.secondary, maxLines = 2,
                    modifier = Modifier.rowInset(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (computers.isEmpty()) {
                        Text(
                            stringResource(if (status == Sync.Status.Online) R.string.share_no_devices else R.string.shade_connecting),
                            color = palette.secondary, modifier = Modifier.rowInset(),
                        )
                    }
                    computers.forEach { computer ->
                        GlassRow(
                            computer.name,
                            stringResource(if (computer.online) R.string.devices_online else R.string.devices_offline),
                            leading = {
                                IconTile(when (computer.kind) {
                                    "phone" -> Icons.Rounded.PhoneAndroid
                                    "gnome" -> Icons.Rounded.Laptop
                                    else -> Icons.Rounded.Computer
                                },
                                    if (computer.online) palette.accent else palette.secondary)
                            },
                            onClick = {
                                if (state != null || !computer.online) return@GlassRow
                                state = context.getString(R.string.share_sending, computer.name)
                                scope.launch {
                                    val ok = Sender.send(context, computer.id, shared)
                                    state = if (ok) context.getString(R.string.share_sent, computer.name) else context.getString(R.string.share_failed)
                                    // Kept in the shade too (files have their own note): the sheet closes in a moment.
                                    if (shared.files.isEmpty()) Shade.note(context, context.getString(if (ok) R.string.share_sent else R.string.share_not_sent, computer.name),
                                        context.getString(if (ok) R.string.share_waits else R.string.share_refused),
                                        Shade.SHARE_CHANNEL, null)
                                    delay(if (ok) 700 else 1600)
                                    done()
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}
