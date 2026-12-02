package de.hutube.tv.player

import android.text.Html
import de.hutube.tv.net.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException

data class Cue(val startMs: Long, val endMs: Long, val text: String)

/**
 * Untertitel (WebVTT) laden und selbst anzeigen – so lassen sie sich fürs TV
 * groß und gut lesbar darstellen.
 */
object Captions {
    private val TIME = Regex("(?:(\\d+):)?(\\d{2}):(\\d{2})[.,](\\d{3})")
    private val TAGS = Regex("<[^>]+>")

    suspend fun load(url: String): List<Cue> = withContext(Dispatchers.IO) {
        val u = if (url.contains("fmt=") || !url.contains("timedtext")) url else "$url&fmt=vtt"
        val req = Request.Builder().url(u).header("User-Agent", Net.FIREFOX_UA).build()
        val text = Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Untertitel: HTTP ${r.code}")
            r.body.string()
        }
        parse(text)
    }

    private fun ms(m: MatchResult): Long {
        val (h, mi, s, f) = m.destructured
        return ((h.toLongOrNull() ?: 0) * 3600 + mi.toLong() * 60 + s.toLong()) * 1000 + f.toLong()
    }

    fun parse(vtt: String): List<Cue> {
        val out = mutableListOf<Cue>()
        val blocks = vtt.replace("\r\n", "\n").split(Regex("\n\\s*\n"))
        for (b in blocks) {
            val lines = b.lines()
            val idx = lines.indexOfFirst { it.contains("-->") }
            if (idx < 0) continue
            val times = TIME.findAll(lines[idx]).toList()
            if (times.size < 2) continue
            val raw = lines.drop(idx + 1).joinToString("\n") { it.replace(TAGS, "") }
            val clean = Html.fromHtml(raw.replace("\n", "<br>"), Html.FROM_HTML_MODE_LEGACY).toString().trim()
            if (clean.isEmpty()) continue
            out += Cue(ms(times[0]), ms(times[1]), clean)
        }
        // Automatische Untertitel wiederholen die vorige Zeile – doppelte Zeilen entfernen
        val dedup = mutableListOf<Cue>()
        for (c in out.sortedBy { it.startMs }) {
            val prev = dedup.lastOrNull()
            if (prev != null && prev.text == c.text) {
                dedup[dedup.size - 1] = prev.copy(endMs = maxOf(prev.endMs, c.endMs))
            } else if (prev != null && c.text.startsWith(prev.text + "\n")) {
                dedup += c.copy(text = c.text.removePrefix(prev.text + "\n"))
            } else dedup += c
        }
        return dedup
    }

    /** Text, der zu [positionMs] angezeigt werden soll. */
    fun at(cues: List<Cue>, positionMs: Long): String {
        if (cues.isEmpty()) return ""
        // Binärsuche nach dem letzten Cue, der schon begonnen hat
        var lo = 0
        var hi = cues.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= positionMs) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        if (found < 0) return ""
        val parts = mutableListOf<String>()
        var i = found
        while (i >= 0 && found - i < 3) {
            val c = cues[i]
            if (positionMs < c.endMs) parts.add(0, c.text)
            i--
        }
        return parts.joinToString("\n").lines().takeLast(2).joinToString("\n")
    }
}
