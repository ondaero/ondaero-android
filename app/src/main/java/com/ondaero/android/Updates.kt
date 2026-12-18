// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.provider.Settings
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Ondaero updating itself: from the person's own server (phone/release.ps1 puts each new build there), or, with a
 * cloud account, from the app's releases on GitHub (the APK checked against its `.sha256`). The phone looks every
 * few hours, and Android asks the person before it installs (as for any app from outside a store); Android itself
 * takes only a build signed as this one.
 */
object Updates {
    private const val TAG = "Ondaero"

    data class Version(val code: Long, val name: String)

    enum class Step { Idle, Downloading, Installing, Failed }

    private val _available = MutableStateFlow<Version?>(null)
    private val _step = MutableStateFlow(Step.Idle)
    val available: StateFlow<Version?> = _available
    val step: StateFlow<Step> = _step

    private fun client(context: Context): OkHttpClient? =
        Hub.http(context, OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS))

    fun installed(context: Context): Long =
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode

    /**
     * Whether new builds are looked for: always. A self-hosted hub serves the app it was given (`/v1/app`); a cloud
     * hub serves none, so then they come from GitHub's releases ([fromGitHub]). (The name is kept for its callers.)
     */
    @Suppress("UNUSED_PARAMETER")
    fun fromHub(cloud: Boolean): Boolean = true

    fun fromHub(context: Context): Boolean = fromHub(Hub.isCloud(context))

    /** Whether new builds come from GitHub's releases rather than the hub: with a cloud hub. */
    fun fromGitHub(context: Context): Boolean = Hub.isCloud(context)

    /** The newest release on GitHub that is neither a draft nor a pre-release. */
    private const val RELEASES = "https://api.github.com/repos/ondaero/ondaero-android/releases/latest"

    /** A build on GitHub: its version, the APK's address and its checksum file's. */
    data class Release(val version: Version, val apk: String, val sha256: String)

    /** The release GitHub lists, if it has both the APK (`ondaero-<version>-android.apk`) and its `.sha256`. */
    fun release(json: JSONObject): Release? {
        if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
        val name = json.optString("tag_name").removePrefix("v")
        if (parts(name) == null) return null
        val apk = "ondaero-$name-android.apk"
        val assets = json.optJSONArray("assets") ?: return null
        val urls = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            .filter { it.optString("state", "uploaded") == "uploaded" }
            .associate { it.optString("name") to it.optString("browser_download_url") }
        val file = urls[apk]?.takeIf { it.startsWith("https://") } ?: return null
        val sums = urls["$apk.sha256"]?.takeIf { it.startsWith("https://") } ?: return null
        return Release(Version(0, name), file, sums)
    }

    /** `0.8.2` as numbers; null for anything else. */
    private fun parts(name: String): List<Int>? {
        val words = name.split('.')
        if (words.size !in 2..4) return null
        return words.map { it.toIntOrNull() ?: return null }
    }

    /** Whether version [name] is newer than the [installed] one. */
    fun newer(name: String, installed: String): Boolean {
        val a = parts(name) ?: return false
        val b = parts(installed.substringBefore('-')) ?: return true
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The checksum a `.sha256` file gives for [file]: its first word, if it is one; null otherwise. */
    fun checksum(text: String, file: String): String? {
        val words = text.removePrefix("\uFEFF").trim().split(Regex("\\s+"))
        val hash = words.firstOrNull()?.lowercase() ?: return null
        if (hash.length != 64 || hash.any { it !in "0123456789abcdef" }) return null
        val named = words.getOrNull(1)?.removePrefix("*")
        return hash.takeIf { named == null || named == file }
    }

    private val github by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    private fun githubRequest(url: String) = Request.Builder().url(url)
        .header("User-Agent", "Ondaero-Android").header("Accept", "application/vnd.github+json").build()

    /** The release found on GitHub at the last look. */
    @Volatile private var found: Release? = null

    private fun lookOnGitHub(context: Context): Boolean = try {
        github.newCall(githubRequest(RELEASES)).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "update: GitHub answered ${response.code}")
                false
            } else {
                val release = release(JSONObject(response.body?.string().orEmpty()))
                val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
                found = release
                _available.value = release?.version?.takeIf { newer(it.name, installed) }
                true
            }
        }
    } catch (error: Exception) {
        Log.w(TAG, "update: GitHub: ${error.message}")
        false
    }

    /** The APK found on GitHub written into an installer session, checked against its `.sha256`, then committed. */
    private fun installFromGitHub(context: Context) {
        val release = found ?: return
        _step.value = Step.Downloading
        val installer = context.packageManager.packageInstaller
        var id = -1
        try {
            val file = release.apk.substringAfterLast('/')
            val wanted = github.newCall(githubRequest(release.sha256)).execute().use { response ->
                if (!response.isSuccessful) error("checksum: HTTP ${response.code}")
                checksum(response.body?.string().orEmpty(), file) ?: error("checksum unreadable")
            }
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                .apply { setAppPackageName(context.packageName) }
            id = installer.createSession(params)
            installer.openSession(id).use { session ->
                val digest = MessageDigest.getInstance("SHA-256")
                github.newCall(githubRequest(release.apk)).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    val body = response.body ?: error("empty")
                    session.openWrite("ondaero.apk", 0, body.contentLength()).use { out ->
                        DigestInputStream(body.byteStream(), digest).copyTo(out)
                        session.fsync(out)
                    }
                }
                val got = digest.digest().joinToString("") { "%02x".format(it) }
                if (got != wanted) error("checksum differs")
                _step.value = Step.Installing
                val done = PendingIntent.getBroadcast(
                    context, 7, Intent(context, UpdateReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(done.intentSender)
                id = -1
            }
        } catch (error: Exception) {
            Log.w(TAG, "install: ${error.message}")
            if (id >= 0) runCatching { installer.abandonSession(id) }
            _step.value = Step.Failed
        }
    }

    /** Looks now, and then every six hours, while the service runs. */
    suspend fun check(context: Context) {
        if (!fromHub(context)) return
        while (true) {
            look(context)
            delay(6 * 3600_000L)
        }
    }

    /** Whether the server answered (at any of its addresses, the first that does). */
    suspend fun look(context: Context): Boolean = withContext(Dispatchers.IO) {
        if (fromGitHub(context)) return@withContext lookOnGitHub(context)
        val client = client(context) ?: return@withContext false
        for (address in Hub.ordered(context)) {
            try {
                val request = Request.Builder().url("$address/v1/app")
                    .header("Authorization", "Bearer ${Hub.deviceToken(context)}").build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "update: $address answered ${response.code}")
                        return@use
                    }
                    val json = JSONObject(response.body?.string().orEmpty())
                    val version = Version(json.optLong("version_code"), json.optString("version_name"))
                    _available.value = version.takeIf { it.code > installed(context) }
                    working = address
                    return@withContext true
                }
            } catch (error: Exception) {
                Log.w(TAG, "update: $address: ${error.message}")
            }
        }
        false
    }

    /** The address that answered last, for the download. */
    @Volatile private var working: String? = null

    /** Whether Android lets Ondaero install (the person turns it on once, in the system's settings). */
    fun allowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    fun allow(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** The new build fetched and handed to Android's installer, which asks the person. */
    suspend fun install(context: Context) = withContext(Dispatchers.IO) {
        if (fromGitHub(context)) return@withContext installFromGitHub(context)
        val address = working ?: Hub.addresses(context).firstOrNull() ?: return@withContext
        _step.value = Step.Downloading
        try {
            val request = Request.Builder().url("$address/v1/app/apk")
                .header("Authorization", "Bearer ${Hub.deviceToken(context)}").build()
            val installer = context.packageManager.packageInstaller
            // Only a new version of this very app: Android refuses any other package from this session.
            val client = client(context) ?: error("not paired")
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                .apply { setAppPackageName(context.packageName) }
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    val body = response.body ?: error("empty")
                    session.openWrite("ondaero.apk", 0, body.contentLength()).use { out ->
                        body.byteStream().copyTo(out)
                        session.fsync(out)
                    }
                }
                _step.value = Step.Installing
                val done = PendingIntent.getBroadcast(
                    context, 7, Intent(context, UpdateReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(done.intentSender)
            }
        } catch (error: Exception) {
            Log.w(TAG, "install: ${error.message}")
            _step.value = Step.Failed
        }
    }

    internal fun finished(ok: Boolean) {
        _step.value = if (ok) Step.Idle else Step.Failed
    }
}

/** Android's installer answering: it needs the person's yes (shown), or it is done. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val ask = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Updates.finished(true)
            else -> Updates.finished(false)
        }
    }
}
