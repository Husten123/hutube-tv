package de.hutube.tv.player

import android.util.Log
import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.net.Net
import de.hutube.tv.util.arr
import de.hutube.tv.util.bool
import de.hutube.tv.util.o
import de.hutube.tv.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Ausweich-Wege, falls YouTube den direkten Zugriff (NewPipe) gerade blockiert:
 * öffentliche Piped- und Invidious-Server laden das Video stellvertretend.
 * Die Serverlisten kommen aus der Einstellungsdatei und aus öffentlichen Listen.
 */
object AltSources {
    private const val TAG = "AltSources"
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile private var publicPiped: List<String> = emptyList()
    @Volatile private var publicInvidious: List<String> = emptyList()
    @Volatile private var listsLoadedAt = 0L

    /** Zuletzt erfolgreicher Server zuerst probieren. */
    @Volatile private var lastGood: String? = null

    private fun fastClient(): OkHttpClient = Net.client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private fun getJson(client: OkHttpClient, url: String): JsonElement {
        val req = Request.Builder().url(url).header("User-Agent", "HuTubeTV").build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return json.parseToJsonElement(r.body.string())
        }
    }

    private fun loadPublicLists(client: OkHttpClient) {
        if (!RemoteConfig.current.loadPublicInstanceLists) return
        if (System.currentTimeMillis() - listsLoadedAt < 6 * 60 * 60 * 1000L) return
        listsLoadedAt = System.currentTimeMillis()
        runCatching {
            publicPiped = getJson(client, "https://piped-instances.kavin.rocks/").arr()
                .mapNotNull { it.o("api_url").str()?.trimEnd('/') }
                .take(8)
        }.onFailure { Log.i(TAG, "Piped-Liste: ${it.message}") }
        runCatching {
            publicInvidious = getJson(client, "https://api.invidious.io/instances.json?sort_by=health").arr()
                .mapNotNull { entry ->
                    val info = entry.arr().getOrNull(1)
                    val ok = info.o("api").bool() == true && info.o("type").str() == "https"
                    if (ok) info.o("uri").str()?.trimEnd('/') else null
                }
                .take(8)
        }.onFailure { Log.i(TAG, "Invidious-Liste: ${it.message}") }
    }

    /** Versucht nacheinander [kind] = "piped" oder "invidious". */
    suspend fun load(kind: String, videoId: String): StreamSet = withContext(Dispatchers.IO) {
        val client = fastClient()
        loadPublicLists(client)
        val cfg = RemoteConfig.current
        val list = when (kind) {
            "piped" -> (cfg.pipedInstances + publicPiped)
            else -> (cfg.invidiousInstances + publicInvidious)
        }.map { it.trimEnd('/') }.distinct()
        val ordered = lastGood?.let { lg -> list.sortedBy { if (it == lg) 0 else 1 } } ?: list
        var lastError: Exception? = null
        for (host in ordered.take(6)) {
            try {
                val set = if (kind == "piped") piped(client, host, videoId) else invidious(client, host, videoId)
                if (set.videos.isEmpty() && set.hlsUrl == null) throw IOException("keine Streams")
                lastGood = host
                return@withContext set
            } catch (e: Exception) {
                Log.i(TAG, "$host: ${e.message}")
                lastError = e
            }
        }
        throw IOException("Kein $kind-Server erreichbar", lastError)
    }

    private fun piped(client: OkHttpClient, host: String, id: String): StreamSet {
        val r = getJson(client, "$host/streams/$id")
        r.o("error").str()?.let { throw IOException(it) }
        val videos = r.o("videoStreams").arr().mapNotNull { v ->
            val url = v.o("url").str() ?: return@mapNotNull null
            val mime = v.o("mimeType").str() ?: "video/mp4"
            if (!mime.startsWith("video")) return@mapNotNull null
            VStream(
                url = url,
                height = v.o("height").str()?.toIntOrNull()
                    ?: Regex("(\\d+)p").find(v.o("quality").str() ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                width = v.o("width").str()?.toIntOrNull() ?: 0,
                fps = v.o("fps").str()?.toIntOrNull() ?: 30,
                codec = StreamSelector.codecFamily(v.o("codec").str()),
                bitrate = v.o("bitrate").str()?.toIntOrNull() ?: 0,
                mime = mime,
                videoOnly = v.o("videoOnly").bool() ?: true,
            )
        }
        val audios = r.o("audioStreams").arr().mapNotNull { a ->
            val url = a.o("url").str() ?: return@mapNotNull null
            val track = a.o("audioTrackType").str()
            AStream(
                url = url,
                kbps = (a.o("bitrate").str()?.toIntOrNull() ?: 0) / 1000,
                mime = a.o("mimeType").str() ?: "audio/mp4",
                original = track == null || track == "ORIGINAL",
            )
        }
        val subs = r.o("subtitles").arr().mapNotNull { s ->
            val url = s.o("url").str() ?: return@mapNotNull null
            if (s.o("mimeType").str()?.contains("vtt") == false) return@mapNotNull null
            Subtitle(s.o("code").str() ?: "", s.o("name").str() ?: "", url, s.o("autoGenerated").bool() == true)
        }
        val chapters = r.o("chapters").arr().map { c ->
            Chapter(c.o("title").str() ?: "", (c.o("start").str()?.toLongOrNull() ?: 0L) * 1000)
        }
        val frames = r.o("previewFrames").arr().maxByOrNull { it.o("frameWidth").str()?.toIntOrNull() ?: 0 }
        val sb = frames?.let { f ->
            Storyboard(
                f.o("urls").arr().mapNotNull { it.str() },
                f.o("frameWidth").str()?.toIntOrNull() ?: 0,
                f.o("frameHeight").str()?.toIntOrNull() ?: 0,
                f.o("totalCount").str()?.toIntOrNull() ?: 0,
                f.o("durationPerFrame").str()?.toIntOrNull() ?: 0,
                f.o("framesPerPageX").str()?.toIntOrNull() ?: 0,
                f.o("framesPerPageY").str()?.toIntOrNull() ?: 0,
            )
        }
        val hls = r.o("hls").str()?.takeIf { it.isNotBlank() }
        return StreamSet("Piped (${host.removePrefix("https://")})", videos, audios, hls,
            r.o("livestream").bool() == true, subs, chapters, sb)
    }

    private fun invidious(client: OkHttpClient, host: String, id: String): StreamSet {
        val r = getJson(client, "$host/api/v1/videos/$id?local=true")
        r.o("error").str()?.let { throw IOException(it) }
        fun abs(u: String) = if (u.startsWith("/")) "$host$u" else u
        val videos = mutableListOf<VStream>()
        val audios = mutableListOf<AStream>()
        r.o("adaptiveFormats").arr().forEach { f ->
            val url = f.o("url").str() ?: return@forEach
            val type = f.o("type").str() ?: ""
            val codecs = Regex("codecs=\"([^\"]+)\"").find(type)?.groupValues?.get(1)
            val bitrate = f.o("bitrate").str()?.toIntOrNull() ?: 0
            if (type.startsWith("video")) {
                val size = f.o("size").str() ?: ""
                videos += VStream(
                    url = abs(url),
                    height = size.substringAfter('x', "").toIntOrNull()
                        ?: Regex("(\\d+)p").find(f.o("resolution").str() ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                    width = size.substringBefore('x').toIntOrNull() ?: 0,
                    fps = f.o("fps").str()?.toIntOrNull() ?: 30,
                    codec = StreamSelector.codecFamily(codecs),
                    bitrate = bitrate,
                    mime = type.substringBefore(';'),
                    videoOnly = true,
                )
            } else if (type.startsWith("audio")) {
                val track = f.o("audioTrack").o("audioIsDefault").bool()
                audios += AStream(abs(url), bitrate / 1000, type.substringBefore(';'), track != false)
            }
        }
        r.o("formatStreams").arr().forEach { f ->
            val url = f.o("url").str() ?: return@forEach
            val type = f.o("type").str() ?: ""
            val size = f.o("size").str() ?: ""
            videos += VStream(
                url = abs(url),
                height = size.substringAfter('x', "").toIntOrNull()
                    ?: Regex("(\\d+)p").find(f.o("resolution").str() ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0,
                width = size.substringBefore('x').toIntOrNull() ?: 0,
                fps = f.o("fps").str()?.toIntOrNull() ?: 30,
                codec = StreamSelector.codecFamily(Regex("codecs=\"([^\"]+)\"").find(type)?.groupValues?.get(1)),
                bitrate = f.o("bitrate").str()?.toIntOrNull() ?: 0,
                mime = type.substringBefore(';'),
                videoOnly = false,
            )
        }
        val subs = r.o("captions").arr().mapNotNull { c ->
            val url = c.o("url").str() ?: return@mapNotNull null
            val label = c.o("label").str() ?: ""
            Subtitle(c.o("language_code").str() ?: c.o("languageCode").str() ?: "", label, abs(url), label.contains("auto", true))
        }
        val hls = r.o("hlsUrl").str()?.let { abs(it) }
        return StreamSet("Invidious (${host.removePrefix("https://")})", videos, audios, hls,
            r.o("liveNow").bool() == true, subs, emptyList(), null)
    }
}
