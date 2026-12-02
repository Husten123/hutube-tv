package de.hutube.tv.config

import android.content.Context
import android.util.Log
import de.hutube.tv.BuildConfig
import de.hutube.tv.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File

/**
 * Einstellungen, die ohne neue APK geändert werden können.
 * Sie liegen als `config/remote.json` im GitHub-Repo der App. Fehlt die Datei oder ist
 * GitHub nicht erreichbar, gilt die zuletzt geladene Version (bzw. die eingebauten Werte).
 */
@Serializable
data class RemoteConfigData(
    /** Version des YouTube-TV-Clients, als die sich die App ausgibt */
    val tvClientVersion: String = "7.20260901.15.00",
    val tvUserAgent: String = DEFAULT_TV_UA,
    /** Optional: feste Anmelde-Kennung, falls das automatische Auslesen nicht mehr klappt */
    val oauthClientId: String = "",
    val oauthClientSecret: String = "",
    val oauthScope: String = "http://gdata.youtube.com https://www.googleapis.com/auth/youtube-paid-content",
    /** Reihenfolge der Wege, ein Video zu laden: "newpipe", "piped", "invidious" */
    val sources: List<String> = listOf("newpipe", "piped", "invidious"),
    val pipedInstances: List<String> = listOf(
        "https://pipedapi.kavin.rocks",
        "https://pipedapi.adminforge.de",
        "https://api.piped.private.coffee",
    ),
    val invidiousInstances: List<String> = listOf(
        "https://inv.nadeko.net",
        "https://invidious.nerdvpn.de",
        "https://yewtu.be",
    ),
    /** Weitere Server automatisch aus den öffentlichen Listen holen */
    val loadPublicInstanceLists: Boolean = true,
    /** Optionaler Hinweis, der in der App angezeigt wird (z. B. "Update verfügbar, bitte installieren") */
    val message: String = "",
) {
    companion object {
        const val DEFAULT_TV_UA =
            "Mozilla/5.0 (Linux armeabi-v7a; Android 7.1.2; Fire OS 6.0) Cobalt/22.lts.3.306369-gold (unlike Gecko) " +
                "v8/8.8.278.8-jit gles Starboard/13, Amazon_ATV_mediatek8695_2019/NS6294 (Amazon, AFTMM, Wireless) " +
                "com.amazon.firetv.youtube/22.3.r2.v66.0"
    }
}

object RemoteConfig {
    private const val TAG = "RemoteConfig"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; isLenient = true }
    private lateinit var cacheFile: File

    private val _value = MutableStateFlow(RemoteConfigData())
    val value: StateFlow<RemoteConfigData> = _value
    val current: RemoteConfigData get() = _value.value

    val url: String get() = "https://raw.githubusercontent.com/${BuildConfig.GITHUB_REPO}/main/config/remote.json"

    fun init(context: Context) {
        cacheFile = File(context.filesDir, "remote_config.json")
        runCatching {
            if (cacheFile.exists()) _value.value = json.decodeFromString(RemoteConfigData.serializer(), cacheFile.readText())
        }.onFailure { Log.w(TAG, "Zwischengespeicherte Einstellungen defekt", it) }
    }

    /** Neueste Datei von GitHub laden. Fehler sind egal – dann bleibt die alte Version. */
    suspend fun refresh() = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
            Net.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use
                val text = r.body.string()
                val parsed = json.decodeFromString(RemoteConfigData.serializer(), text)
                _value.value = parsed
                cacheFile.writeText(text)
            }
        }.onFailure { Log.i(TAG, "Einstellungsdatei nicht geladen: ${it.message}") }
    }
}
