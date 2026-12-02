package de.hutube.tv.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Einfacher Datenspeicher: alles liegt in einer JSON-Datei im App-Speicher
 * (übernommen aus HuTube, ohne Downloads und Datenzähler).
 */
object Store {
    private const val TAG = "Store"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var file: File
    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data.asStateFlow()

    val settings: Settings get() = _data.value.settings

    @OptIn(FlowPreview::class)
    fun init(context: Context) {
        file = File(context.filesDir, "app_data.json")
        _data.value = load()
        _data.drop(1).debounce(600).onEach { save(it) }.launchIn(scope)
    }

    private fun load(): AppData = try {
        if (file.exists()) json.decodeFromString(AppData.serializer(), file.readText()) else AppData()
    } catch (e: Exception) {
        Log.e(TAG, "Konnte Daten nicht laden", e)
        runCatching { file.copyTo(File(file.parentFile, "app_data.broken.json"), overwrite = true) }
        AppData()
    }

    @Synchronized
    private fun save(d: AppData) {
        try {
            val tmp = File(file.parentFile, "app_data.json.tmp")
            tmp.writeText(json.encodeToString(AppData.serializer(), d))
            if (!tmp.renameTo(file)) {
                file.delete(); tmp.renameTo(file)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Konnte Daten nicht speichern", e)
        }
    }

    fun flushNow() = save(_data.value)

    fun update(block: (AppData) -> AppData) = _data.update(block)

    fun updateSettings(block: (Settings) -> Settings) = update { it.copy(settings = block(it.settings)) }

    // ------------------------------------------------------------ Wiedergabeposition
    fun savePosition(videoId: String, positionMs: Long, durationMs: Long) {
        if (videoId.isBlank() || durationMs <= 0) return
        val finished = positionMs >= durationMs - 15_000 || positionMs >= durationMs * 0.97
        update { d ->
            val map = d.watch.toMutableMap()
            map[videoId] = WatchState(
                positionMs = if (finished) 0 else positionMs,
                durationMs = durationMs,
                updatedAt = System.currentTimeMillis(),
                finished = finished,
            )
            val trimmed = if (map.size > 3000)
                map.entries.sortedByDescending { it.value.updatedAt }.take(2500).associate { it.key to it.value }
            else map
            d.copy(watch = trimmed)
        }
    }

    fun positionFor(videoId: String): WatchState? = _data.value.watch[videoId]

    // ------------------------------------------------------------ Verlauf (lokal)
    fun addHistory(video: VideoRef) = update { d ->
        val list = listOf(HistoryEntry(video, System.currentTimeMillis())) +
            d.history.filter { it.video.id != video.id }
        d.copy(history = list.take(300))
    }

    fun clearLocalHistory() = update { it.copy(history = emptyList(), watch = emptyMap()) }

    fun addSearch(q: String) = update { d ->
        val t = q.trim()
        if (t.isEmpty()) d else d.copy(searchHistory = (listOf(t) + d.searchHistory.filter { !it.equals(t, true) }).take(30))
    }

    fun removeSearch(q: String) = update { d -> d.copy(searchHistory = d.searchHistory - q) }

    // ------------------------------------------------------------ Zwischenspeicher
    fun cacheSegments(videoId: String, segments: List<de.hutube.tv.account.Segment>) = update { d ->
        val m = d.sponsorCache.toMutableMap()
        m[videoId] = segments
        d.copy(sponsorCache = if (m.size > 1500) m.entries.toList().takeLast(1200).associate { it.key to it.value } else m)
    }

    fun cacheVotes(videoId: String, votes: de.hutube.tv.account.Votes) = update { d ->
        val m = d.voteCache.toMutableMap()
        m[videoId] = votes
        d.copy(voteCache = if (m.size > 2000) m.entries.sortedByDescending { it.value.fetchedAt }.take(1500).associate { it.key to it.value } else m)
    }
}
