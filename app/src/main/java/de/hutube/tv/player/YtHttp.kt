package de.hutube.tv.player

import de.hutube.tv.net.Net
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

class HttpStatusException(val code: Int) : IOException("HTTP $code")

/**
 * Lädt einen Byte-Bereich einer Stream-URL – bei YouTube-Servern so, wie es die
 * YouTube-Clients tun (POST mit "range"-Parameter; aus HuTube übernommen).
 * Andere Server (Piped/Invidious) bekommen einen normalen Range-Request.
 */
object YtHttp {
    private val POST_BODY = byteArrayOf(0x78, 0)
    private val requestNumber = AtomicLong(0)

    fun isYoutubeMedia(url: String) = url.contains("googlevideo.com") && url.contains("/videoplayback")

    /** Öffnet [start]..[endInclusive] (endInclusive < 0 = bis zum Ende). Aufrufer schließt die Antwort. */
    fun open(url: String, start: Long, endInclusive: Long): Response {
        val req = if (isYoutubeMedia(url)) {
            val sep = if (url.contains('?')) "&" else "?"
            val full = buildString {
                append(url)
                if (!url.contains("&rn=")) append(sep).append("rn=").append(requestNumber.getAndIncrement())
                append("&range=").append(start).append('-')
                if (endInclusive >= 0) append(endInclusive)
            }
            val ua = if (YoutubeParsingHelper.isVisionOsStreamingUrl(url))
                YoutubeParsingHelper.getVisionOsUserAgent(null) else Net.FIREFOX_UA
            val b = Request.Builder()
                .url(full)
                .post(POST_BODY.toRequestBody())
                .header("User-Agent", ua)
                .header("Accept-Encoding", "identity")
            if (YoutubeParsingHelper.isWebStreamingUrl(url)) {
                b.header("Origin", "https://www.youtube.com")
                    .header("Referer", "https://www.youtube.com")
                    .header("Sec-Fetch-Dest", "empty")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Site", "cross-site")
            }
            b.build()
        } else {
            Request.Builder()
                .url(url)
                .get()
                .header("User-Agent", Net.FIREFOX_UA)
                .header("Accept-Encoding", "identity")
                .header("Range", "bytes=$start-" + if (endInclusive >= 0) "$endInclusive" else "")
                .build()
        }
        val resp = Net.client.newCall(req).execute()
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            throw HttpStatusException(code)
        }
        return resp
    }

    /** Gesamtgröße aus dem "clen"-Parameter der URL (YouTube liefert ihn fast immer mit). */
    fun clenFromUrl(url: String): Long =
        Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: -1L

    /** Gesamtgröße aus "Content-Range: bytes 0-99/12345". */
    fun totalFromContentRange(resp: Response): Long =
        resp.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
}
