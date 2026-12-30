package de.hutube.tv.account

import de.hutube.tv.data.Store
import de.hutube.tv.net.Net
import de.hutube.tv.util.arr
import de.hutube.tv.util.o
import de.hutube.tv.util.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest

@Serializable
data class Segment(val start: Double, val end: Double, val category: String, val uuid: String)

/**
 * SponsorBlock: von der Community markierte Sponsor-Abschnitte, Eigenwerbung und
 * "Abonnieren!"-Aufrufe werden automatisch übersprungen.
 * Aus Datenschutzgründen wird nur ein Hash-Präfix der Video-ID abgefragt.
 */
object SponsorBlock {
    private val json = Json { ignoreUnknownKeys = true }

    val CATEGORY_LABELS = linkedMapOf(
        "sponsor" to "Sponsor",
        "selfpromo" to "Eigenwerbung",
        "interaction" to "Abo-/Like-Aufruf",
        "intro" to "Intro",
        "outro" to "Abspann",
        "music_offtopic" to "Nicht-Musik-Teil (bei Musik)",
    )

    suspend fun segments(videoId: String): List<Segment> = withContext(Dispatchers.IO) {
        val s = Store.settings
        if (!s.sponsorBlock) return@withContext emptyList()
        Store.data.value.sponsorCache[videoId]?.let { return@withContext it.filter { seg -> seg.category in s.sponsorCategories } }
        val hash = MessageDigest.getInstance("SHA-256").digest(videoId.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(4)
        val cats = URLEncoder.encode(CATEGORY_LABELS.keys.joinToString(",", "[", "]") { "\"$it\"" }, "UTF-8")
        val url = "https://sponsor.ajay.app/api/skipSegments/$hash?categories=$cats&actionTypes=%5B%22skip%22%5D"
        val list = runCatching {
            Net.client.newCall(Request.Builder().url(url).header("User-Agent", "HuPlayTV").build()).execute().use { r ->
                if (r.code == 404) return@use emptyList<Segment>()
                if (!r.isSuccessful) return@use null
                val root = json.parseToJsonElement(r.body.string())
                val entry = root.arr().firstOrNull { it.o("videoID").str() == videoId } ?: return@use emptyList<Segment>()
                entry.o("segments").arr().mapNotNull { seg -> parseSeg(seg) }
            }
        }.getOrNull() ?: return@withContext emptyList()
        Store.cacheSegments(videoId, list)
        list.filter { it.category in s.sponsorCategories }
    }

    private fun parseSeg(seg: JsonElement): Segment? {
        val range = seg.o("segment").arr()
        val a = range.getOrNull(0).str()?.toDoubleOrNull() ?: return null
        val b = range.getOrNull(1).str()?.toDoubleOrNull() ?: return null
        return Segment(a, b, seg.o("category").str() ?: "sponsor", seg.o("UUID").str() ?: "$a-$b")
    }
}
