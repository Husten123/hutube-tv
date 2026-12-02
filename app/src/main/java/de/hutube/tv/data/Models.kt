package de.hutube.tv.data

import kotlinx.serialization.Serializable

/** Ein Video, so wie es in Listen, Verlauf und Playlists gezeigt wird. */
@Serializable
data class VideoRef(
    val id: String,
    val title: String,
    val uploader: String = "",
    val uploaderUrl: String = "",
    val thumbnail: String = "",
    val durationSec: Long = 0,
    val viewCount: Long = -1,
    val uploadDate: String = "",
    val isLive: Boolean = false,
    val isShort: Boolean = false,
    /** Von YouTube gemeldeter Fortschritt (0..100), -1 = unbekannt */
    val watchedPercent: Int = -1,
) {
    val url: String get() = "https://www.youtube.com/watch?v=$id"
    val thumbOrDefault: String get() = thumbnail.ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" }
}

@Serializable
data class ChannelRef(
    val url: String,
    val name: String,
    val avatar: String = "",
    val subscriberCount: Long = -1,
)

/** Eine Playlist (eigene YouTube-Playlist oder öffentliche). */
data class PlaylistRef(
    val id: String,
    val title: String,
    val thumbnail: String = "",
    val count: String = "",
)

/** Ein Eintrag in einer Liste: Video, Kanal oder Playlist. */
sealed interface Item {
    val key: String

    data class Video(val video: VideoRef) : Item {
        override val key: String get() = "v:" + video.id
    }

    data class Channel(val channel: ChannelRef) : Item {
        override val key: String get() = "c:" + channel.url
    }

    data class Playlist(val playlist: PlaylistRef) : Item {
        override val key: String get() = "p:" + playlist.id
    }
}

/** Eine Reihe auf dem Bildschirm (z. B. "Empfohlen", "Neu von deinen Abos"). */
data class Shelf(
    val title: String,
    val items: List<Item>,
    /** Kennung, um weitere Einträge dieser Reihe nachzuladen */
    val continuation: String? = null,
)

/** Gespeicherte Wiedergabeposition. */
@Serializable
data class WatchState(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val finished: Boolean = false,
) {
    val progress: Float
        get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

@Serializable
data class HistoryEntry(val video: VideoRef, val watchedAt: Long)

// ---------------------------------------------------------------- Einstellungen

@Serializable
enum class ThemeChoice(val label: String) {
    NEON("Neon"),
    DARK("Schlicht dunkel"),
}

@Serializable
enum class CodecPref(val label: String) {
    AUTO("Automatisch (beste Qualität, die das Gerät kann)"),
    COMPATIBLE("Kompatibel (H.264) – für ältere Sticks"),
}

@Serializable
enum class SponsorMode(val label: String) {
    AUTO("Automatisch überspringen"),
    ASK("Nur Hinweis mit Überspringen-Taste"),
}

@Serializable
enum class ProxyType { HTTP, SOCKS }

@Serializable
data class Settings(
    val theme: ThemeChoice = ThemeChoice.NEON,
    // Wiedergabe
    val quality: Int = 1080,
    val codec: CodecPref = CodecPref.AUTO,
    val autoplayNext: Boolean = true,
    val resumePlayback: Boolean = true,
    val playbackSpeed: Float = 1.0f,
    /** Sprachkürzel der bevorzugten Untertitel, "" = aus */
    val subtitleLang: String = "",
    val subtitleLarge: Boolean = false,
    // Konto
    val reportHistory: Boolean = true,
    // Blocker & Anzeige
    val sponsorBlock: Boolean = true,
    val sponsorMode: SponsorMode = SponsorMode.AUTO,
    val sponsorCategories: Set<String> = setOf("sponsor", "selfpromo", "interaction"),
    val showDislikes: Boolean = true,
    val showShorts: Boolean = false,
    val hideWatched: Boolean = false,
    // Netz
    val proxyEnabled: Boolean = false,
    val proxyType: ProxyType = ProxyType.HTTP,
    val proxyHost: String = "",
    val proxyPort: Int = 8080,
    // App
    val autoUpdateCheck: Boolean = true,
)

@Serializable
data class AppData(
    val settings: Settings = Settings(),
    val watch: Map<String, WatchState> = emptyMap(),
    /** Lokaler Verlauf (wird genutzt, wenn nicht angemeldet) */
    val history: List<HistoryEntry> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val sponsorCache: Map<String, List<de.hutube.tv.account.Segment>> = emptyMap(),
    val voteCache: Map<String, de.hutube.tv.account.Votes> = emptyMap(),
    /** Zuletzt übersprungene Update-Version (Hinweis nicht erneut zeigen) */
    val skippedUpdate: Int = 0,
)

val QUALITY_STEPS = listOf(360, 480, 720, 1080, 1440, 2160)
