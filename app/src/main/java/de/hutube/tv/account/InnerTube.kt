package de.hutube.tv.account

import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.net.Net
import de.hutube.tv.util.o
import de.hutube.tv.util.path
import de.hutube.tv.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Locale
import java.util.TimeZone

class NotSignedInException : IOException("Nicht angemeldet")

/**
 * Angemeldete Anfragen an die interne YouTube-Schnittstelle ("InnerTube") –
 * so, wie die YouTube-App für Fernseher (Client "TVHTML5") sie stellt.
 * Die Anmeldung läuft über den Zugangsschlüssel aus [TvAuth] ("Bearer"-Token).
 */
object InnerTube {
    private const val ORIGIN = "https://www.youtube.com"
    private const val BASE = "$ORIGIN/youtubei/v1/"
    private const val CLIENT_NAME = "TVHTML5"
    private const val CLIENT_NAME_ID = "7"
    private val JSON_TYPE = "application/json".toMediaType()
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile private var visitorData: String = ""

    private fun lang(): Pair<String, String> {
        val l = Locale.getDefault()
        return l.language.ifEmpty { "de" } to l.country.ifEmpty { "DE" }
    }

    private fun browserVersion(ua: String): String =
        Regex("Cobalt/([a-zA-Z0-9.-]+)").find(ua)?.groupValues?.get(1) ?: "22.lts.3.306369-gold"

    /**
     * POST an einen InnerTube-Endpunkt. [body] ergänzt die Anfrage.
     * Mit [requireAuth] = false geht die Anfrage auch ohne Anmeldung (dann ohne Token).
     */
    suspend fun post(endpoint: String, requireAuth: Boolean = true, body: JsonObjectBuilder.() -> Unit): JsonElement =
        withContext(Dispatchers.IO) {
            if (requireAuth && !Profiles.signedIn) throw NotSignedInException()
            try {
                execute(endpoint, Profiles.accessToken(), body)
            } catch (e: AuthRejected) {
                // Token evtl. gerade abgelaufen → einmal erneuern und wiederholen
                execute(endpoint, Profiles.accessToken(forceRefresh = true), body)
            }
        }

    private class AuthRejected : IOException("401")

    private fun execute(endpoint: String, token: String?, body: JsonObjectBuilder.() -> Unit): JsonElement {
        val cfg = RemoteConfig.current
        val version = cfg.tvClientVersion
        val ua = cfg.tvUserAgent
        val (hl, gl) = lang()
        val offset = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", CLIENT_NAME)
                    put("clientVersion", version)
                    put("clientScreen", "WATCH")
                    put("userAgent", ua)
                    put("browserName", "Cobalt")
                    put("browserVersion", browserVersion(ua))
                    putJsonObject("tvAppInfo") {
                        put("appQuality", "TV_APP_QUALITY_FULL_ANIMATION")
                        put("zylonLeftNav", true)
                    }
                    put("webpSupport", false)
                    put("animatedWebpSupport", true)
                    put("hl", hl)
                    put("gl", gl)
                    put("acceptLanguage", hl)
                    put("acceptRegion", gl)
                    put("utcOffsetMinutes", offset)
                    if (visitorData.isNotEmpty()) put("visitorData", visitorData)
                }
                putJsonObject("user") {
                    put("enableSafetyMode", false)
                    put("lockedSafetyMode", false)
                }
            }
            put("racyCheckOk", true)
            put("contentCheckOk", true)
            body()
        }
        val b = Request.Builder()
            .url("$BASE$endpoint?prettyPrint=false")
            .header("User-Agent", ua)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/tv")
            .header("X-Youtube-Client-Name", CLIENT_NAME_ID)
            .header("X-Youtube-Client-Version", version)
            .post(payload.toString().toRequestBody(JSON_TYPE))
        if (token != null) b.header("Authorization", "Bearer $token")
        if (visitorData.isNotEmpty()) b.header("X-Goog-Visitor-Id", visitorData)
        Net.client.newCall(b.build()).execute().use { resp ->
            val text = resp.body.string()
            if (resp.code == 401 && token != null) throw AuthRejected()
            if (resp.code == 401 || resp.code == 403) {
                throw IOException("YouTube hat die Anfrage abgelehnt (HTTP ${resp.code}).")
            }
            if (!resp.isSuccessful) throw IOException("YouTube-Fehler HTTP ${resp.code}")
            val root = json.parseToJsonElement(text)
            root.path("responseContext", "visitorData").str()?.let { visitorData = it }
            return root
        }
    }

    /** Einfacher GET mit Anmeldung (für Verlaufs-Meldungen an YouTube). */
    suspend fun get(url: String): Int = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(url)
            .header("User-Agent", RemoteConfig.current.tvUserAgent)
            .header("Origin", ORIGIN)
            .header("Referer", "$ORIGIN/tv")
        Profiles.accessToken()?.let { b.header("Authorization", "Bearer $it") }
        Net.client.newCall(b.get().build()).execute().use { it.code }
    }

    /** Fehlermeldung aus einer YouTube-Antwort (falls vorhanden). */
    fun errorOf(root: JsonElement): String? = root.o("error").o("message").str()
}
