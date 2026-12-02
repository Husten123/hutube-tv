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
import okhttp3.Request

@Serializable
data class Votes(val likes: Long, val dislikes: Long, val fetchedAt: Long = System.currentTimeMillis())

/**
 * Anzahl der "Mag ich nicht"-Bewertungen. YouTube veröffentlicht sie nicht mehr;
 * die Zahl stammt vom Projekt Return YouTube Dislike (returnyoutubedislike.com) und ist eine Schätzung
 * aus archivierten Daten und Hochrechnungen.
 */
object Dislikes {
    const val SOURCE_URL = "https://returnyoutubedislike.com"
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAX_AGE_MS = 6 * 60 * 60 * 1000L

    fun cached(videoId: String): Votes? = Store.data.value.voteCache[videoId]

    suspend fun votes(videoId: String): Votes? = withContext(Dispatchers.IO) {
        if (!Store.settings.showDislikes) return@withContext null
        val c = cached(videoId)
        if (c != null && (System.currentTimeMillis() - c.fetchedAt < MAX_AGE_MS || !Net.online.value)) return@withContext c
        if (!Net.online.value) return@withContext c
        runCatching {
            val req = Request.Builder()
                .url("https://returnyoutubedislikeapi.com/votes?videoId=$videoId")
                .header("User-Agent", "HuTubeTV")
                .build()
            Net.client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val root = json.parseToJsonElement(r.body.string())
                val likes = root.o("likes").str()?.toLongOrNull() ?: -1
                val dislikes = root.o("dislikes").str()?.toLongOrNull() ?: return@use null
                Votes(likes, dislikes)
            }
        }.getOrNull()?.also { Store.cacheVotes(videoId, it) } ?: c
    }
}
