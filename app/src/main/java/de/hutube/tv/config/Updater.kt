package de.hutube.tv.config

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import de.hutube.tv.BuildConfig
import de.hutube.tv.net.Net
import de.hutube.tv.util.arr
import de.hutube.tv.util.o
import de.hutube.tv.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.IOException

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val notes: String)

sealed interface UpdateState {
    data object Idle : UpdateState
    data class Downloading(val percent: Int) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/**
 * Updates direkt aus der App: prüft das neueste Release im GitHub-Repo,
 * lädt die APK und startet die Installation.
 */
object Updater {
    private val json = Json { ignoreUnknownKeys = true }

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    /** Nummer aus "v1.0.42" / "build-42" → 42 */
    private fun codeFromTag(tag: String): Int =
        Regex("(\\d+)\\D*$").find(tag)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    @Volatile private var lastCheckAt = 0L

    /** Prüft nur, wenn die letzte Prüfung länger als [maxAgeMs] her ist (Fernseher bleiben oft tagelang an). */
    suspend fun checkIfDue(maxAgeMs: Long = 6 * 60 * 60 * 1000L): UpdateInfo? =
        if (System.currentTimeMillis() - lastCheckAt < maxAgeMs) _available.value else check()

    /** Prüft auf eine neuere Version. Gibt sie zurück (oder null). */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        lastCheckAt = System.currentTimeMillis()
        val req = Request.Builder()
            .url("https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "HuPlayTV")
            .build()
        val info = Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("GitHub: HTTP ${r.code}")
            val root = json.parseToJsonElement(r.body.string())
            val tag = root.o("tag_name").str() ?: return@use null
            val apk = root.o("assets").arr().firstOrNull { it.o("name").str()?.endsWith(".apk") == true }
                ?.o("browser_download_url").str() ?: return@use null
            UpdateInfo(codeFromTag(tag), tag.removePrefix("v"), apk, root.o("body").str() ?: "")
        }
        val newer = info?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        _available.value = newer
        newer
    }

    /** Darf die App Pakete installieren? (Android 8+: "Unbekannte Apps installieren") */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** Lädt die APK und öffnet den Installationsdialog von Android. */
    suspend fun downloadAndInstall(context: Context, info: UpdateInfo) {
        _state.value = UpdateState.Downloading(0)
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "HuPlayTV-${info.versionName}.apk")
                val req = Request.Builder().url(info.apkUrl).header("User-Agent", "HuPlayTV").build()
                Net.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) throw IOException("Download: HTTP ${r.code}")
                    val total = r.body.contentLength()
                    r.body.byteStream().use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) _state.value = UpdateState.Downloading((done * 100 / total).toInt())
                            }
                        }
                    }
                }
                out
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            _state.value = UpdateState.Idle
        } catch (e: Exception) {
            _state.value = UpdateState.Failed(e.message ?: "Update fehlgeschlagen")
        }
    }
}
