package de.hutube.tv.account

import android.util.Log
import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.net.Net
import de.hutube.tv.util.o
import de.hutube.tv.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Kennung der YouTube-TV-App, mit der die Anmeldung läuft. */
data class ClientCredentials(val clientId: String, val clientSecret: String)

data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val intervalSec: Int,
    val expiresAt: Long,
)

data class Tokens(val accessToken: String, val refreshToken: String, val expiresAt: Long)

sealed interface PollResult {
    data class Done(val tokens: Tokens) : PollResult
    data object Pending : PollResult
    data object SlowDown : PollResult
    data class Failed(val message: String) : PollResult
}

/**
 * Anmeldung wie bei der offiziellen YouTube-App für Fernseher ("Code am TV"):
 * 1. Die Kennung (client_id/secret) wird aus dem Skript von youtube.com/tv gelesen –
 *    so wie es auch SmartTube macht. Damit bleibt sie aktuell, ohne die App zu ändern.
 * 2. Der Fernseher bekommt einen kurzen Code, den man am Handy unter yt.be/activate eingibt.
 * 3. Danach erhält die App ein langlebiges "Refresh-Token" (kein Passwort).
 */
object TvAuth {
    private const val TAG = "TvAuth"
    private const val BASE = "https://www.youtube.com/o/oauth2"
    private const val GRANT_DEVICE = "http://oauth.net/grant_type/device/1.0"
    private const val MODEL_NAME = "ytlr::"
    private val JSON_TYPE = "application/json".toMediaType()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Volatile private var cachedCredentials: ClientCredentials? = null

    private val BASE_JS_PATTERNS = listOf(
        Regex("id=\"base-js\" src=\"(.*?)\""),
        Regex("\\.src = '(.*?m=base)'"),
        Regex("\\.src = '(.*?)'; .\\.id = 'base-js'"),
    )
    // Erstes Vorkommen nehmen – spätere Treffer im Skript gehören zu anderen Geräten.
    private val CLIENT_PATTERN =
        Regex("clientId:\"([-\\w]+\\.apps\\.googleusercontent\\.com)\",\\n?[\$\\w]+:\"(\\w+)\"")

    private fun ua() = RemoteConfig.current.tvUserAgent

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", ua()).build()
        Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} bei $url")
            return r.body.string()
        }
    }

    /** client_id/secret der YouTube-TV-App ermitteln (mit Ersatzwert aus der Einstellungsdatei). */
    suspend fun credentials(force: Boolean = false): ClientCredentials = withContext(Dispatchers.IO) {
        if (!force) cachedCredentials?.let { return@withContext it }
        val cfg = RemoteConfig.current
        if (cfg.oauthClientId.isNotBlank() && cfg.oauthClientSecret.isNotBlank()) {
            return@withContext ClientCredentials(cfg.oauthClientId, cfg.oauthClientSecret).also { cachedCredentials = it }
        }
        val page = get("https://www.youtube.com/tv")
        val src = BASE_JS_PATTERNS.firstNotNullOfOrNull { it.find(page)?.groupValues?.get(1) }
            ?: throw IOException("YouTube-TV-Skript nicht gefunden")
        val scriptUrl = when {
            src.startsWith("http") -> src
            src.startsWith("//") -> "https:$src"
            else -> "https://www.youtube.com$src"
        }
        val script = get(scriptUrl.replace("\\/", "/"))
        val m = CLIENT_PATTERN.find(script) ?: throw IOException("Anmelde-Kennung im YouTube-TV-Skript nicht gefunden")
        ClientCredentials(m.groupValues[1], m.groupValues[2]).also { cachedCredentials = it }
    }

    private fun post(url: String, body: JsonElement): JsonElement {
        val req = Request.Builder().url(url)
            .header("User-Agent", ua())
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/tv")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .build()
        Net.client.newCall(req).execute().use { r ->
            val text = r.body.string()
            // Der YouTube-Endpunkt liefert Fehler oft als HTTP 200 mit "error"-Feld
            val parsed = runCatching { json.parseToJsonElement(text) }.getOrNull()
                ?: throw IOException("Unerwartete Antwort (HTTP ${r.code})")
            return parsed
        }
    }

    /** Schritt 1: Code für den Fernseher anfordern. */
    suspend fun requestCode(deviceId: String): Pair<DeviceCode, ClientCredentials> = withContext(Dispatchers.IO) {
        var creds = credentials()
        var r = post("$BASE/device/code", buildJsonObject {
            put("client_id", creds.clientId)
            put("device_id", deviceId)
            put("model_name", MODEL_NAME)
            put("scope", RemoteConfig.current.oauthScope)
        })
        if (r.o("error").str() != null) {
            // Kennung evtl. veraltet → einmal frisch auslesen
            Log.w(TAG, "device/code: ${r.o("error").str()} – Kennung wird neu gelesen")
            creds = credentials(force = true)
            r = post("$BASE/device/code", buildJsonObject {
                put("client_id", creds.clientId)
                put("device_id", deviceId)
                put("model_name", MODEL_NAME)
                put("scope", RemoteConfig.current.oauthScope)
            })
        }
        r.o("error").str()?.let { throw IOException("Anmeldung nicht möglich: $it") }
        val code = DeviceCode(
            deviceCode = r.o("device_code").str() ?: throw IOException("Kein Gerätecode erhalten"),
            userCode = r.o("user_code").str() ?: throw IOException("Kein Code erhalten"),
            verificationUrl = r.o("verification_url").str() ?: "https://yt.be/activate",
            intervalSec = r.o("interval").str()?.toIntOrNull() ?: 5,
            expiresAt = System.currentTimeMillis() + (r.o("expires_in").str()?.toLongOrNull() ?: 1800L) * 1000,
        )
        code to creds
    }

    /** Schritt 2: nachfragen, ob der Code am Handy bestätigt wurde. */
    suspend fun poll(code: DeviceCode, creds: ClientCredentials): PollResult = withContext(Dispatchers.IO) {
        val r = runCatching {
            post("$BASE/token", buildJsonObject {
                put("code", code.deviceCode)
                put("client_id", creds.clientId)
                put("client_secret", creds.clientSecret)
                put("grant_type", GRANT_DEVICE)
            })
        }.getOrElse { return@withContext PollResult.Pending } // Netzfehler: einfach weiter warten
        when (val err = r.o("error").str()) {
            null -> {
                val access = r.o("access_token").str() ?: return@withContext PollResult.Failed("Kein Zugangsschlüssel erhalten")
                val refresh = r.o("refresh_token").str() ?: return@withContext PollResult.Failed("Kein Refresh-Token erhalten")
                val exp = r.o("expires_in").str()?.toLongOrNull() ?: 3600L
                PollResult.Done(Tokens(access, refresh, System.currentTimeMillis() + exp * 1000))
            }
            "authorization_pending" -> PollResult.Pending
            "slow_down" -> PollResult.SlowDown
            "access_denied" -> PollResult.Failed("Anmeldung wurde am Handy abgelehnt.")
            "expired_token" -> PollResult.Failed("Der Code ist abgelaufen. Bitte neu starten.")
            else -> PollResult.Failed("Anmeldung fehlgeschlagen ($err)")
        }
    }

    /** Neuen Zugangsschlüssel mit dem Refresh-Token holen (läuft nach ca. 1 Stunde ab). */
    suspend fun refresh(refreshToken: String, creds: ClientCredentials): Tokens = withContext(Dispatchers.IO) {
        val r = post("$BASE/token", buildJsonObject {
            put("refresh_token", refreshToken)
            put("client_id", creds.clientId)
            put("client_secret", creds.clientSecret)
            put("grant_type", "refresh_token")
        })
        r.o("error").str()?.let { err ->
            if (err == "invalid_grant") throw SignedOutException()
            throw IOException("Anmeldung konnte nicht erneuert werden ($err)")
        }
        val access = r.o("access_token").str() ?: throw IOException("Kein Zugangsschlüssel erhalten")
        val exp = r.o("expires_in").str()?.toLongOrNull() ?: 3600L
        Tokens(access, r.o("refresh_token").str() ?: refreshToken, System.currentTimeMillis() + exp * 1000)
    }
}

/** Die Anmeldung wurde bei Google widerrufen – Profil muss neu angemeldet werden. */
class SignedOutException : IOException("Die Anmeldung ist abgelaufen. Bitte neu anmelden.")
