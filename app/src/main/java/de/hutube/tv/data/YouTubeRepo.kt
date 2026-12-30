package de.hutube.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.concurrent.ConcurrentHashMap

data class PageResult(val items: List<Item>, val nextPage: Page?, val suggestion: String? = null)

/** Ein Reiter auf der Kanalseite (Videos, Shorts, Live, Playlists). */
data class ChannelTab(val label: String, val filter: String, val handler: ListLinkHandler)

data class ChannelPage(
    val channel: ChannelRef,
    val banner: String,
    val description: String,
    val tabs: List<ChannelTab>,
)

/** Zugriffe ohne Anmeldung laufen über NewPipe Extractor (aus HuPlay übernommen). */
object YouTubeRepo {
    private val yt get() = ServiceList.YouTube
    private const val INFO_TTL_MS = 3 * 60 * 60 * 1000L // Stream-URLs laufen nach ~6 h ab

    private data class Cached(val info: StreamInfo, val time: Long)
    private val infoCache = ConcurrentHashMap<String, Cached>()

    fun idFromUrl(url: String): String? = runCatching { yt.streamLHFactory.getId(url) }.getOrNull()

    // -------------------------------------------------------------- Suche
    private fun searchHandler(query: String): SearchQueryHandler =
        yt.searchQHFactory.fromQuery(query, listOf("all"), "")

    suspend fun search(query: String): PageResult = withContext(Dispatchers.IO) {
        val info = SearchInfo.getInfo(yt, searchHandler(query))
        PageResult(
            items = info.relatedItems.mapNotNull { it.toItem() },
            nextPage = if (info.hasNextPage()) info.nextPage else null,
            suggestion = info.searchSuggestion?.takeIf { it.isNotBlank() },
        )
    }

    suspend fun searchMore(query: String, page: Page): PageResult = withContext(Dispatchers.IO) {
        val more = SearchInfo.getMoreItems(yt, searchHandler(query), page)
        PageResult(more.items.mapNotNull { it.toItem() }, if (more.hasNextPage()) more.nextPage else null)
    }

    suspend fun suggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) emptyList()
        else runCatching { yt.suggestionExtractor.suggestionList(query).take(8) }.getOrDefault(emptyList())
    }

    // -------------------------------------------------------------- Video-Details
    fun cachedInfo(videoId: String): StreamInfo? =
        infoCache[videoId]?.takeIf { System.currentTimeMillis() - it.time < INFO_TTL_MS }?.info

    fun dropCached(videoId: String) { infoCache.remove(videoId) }

    suspend fun streamInfo(videoId: String, force: Boolean = false): StreamInfo = withContext(Dispatchers.IO) {
        if (!force) cachedInfo(videoId)?.let { return@withContext it }
        val info = StreamInfo.getInfo(yt, "https://www.youtube.com/watch?v=$videoId")
        infoCache[videoId] = Cached(info, System.currentTimeMillis())
        info
    }

    fun related(info: StreamInfo): List<Item> = info.relatedItems.mapNotNull { it.toItem() }

    fun refFromInfo(info: StreamInfo): VideoRef = VideoRef(
        id = info.id,
        title = info.name,
        uploader = info.uploaderName ?: "",
        uploaderUrl = info.uploaderUrl ?: "",
        thumbnail = pickImage(info.thumbnails, false),
        durationSec = info.duration,
        viewCount = info.viewCount,
        uploadDate = info.textualUploadDate ?: "",
        isLive = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM,
    )

    // -------------------------------------------------------------- Kanal
    suspend fun channel(url: String): ChannelPage = withContext(Dispatchers.IO) {
        val info = ChannelInfo.getInfo(yt, url)
        val wanted = listOf(
            ChannelTabs.VIDEOS to "Videos",
            ChannelTabs.SHORTS to "Shorts",
            ChannelTabs.LIVESTREAMS to "Live",
            ChannelTabs.PLAYLISTS to "Playlists",
        )
        val tabs = wanted.mapNotNull { (filter, label) ->
            info.tabs.firstOrNull { it.contentFilters.contains(filter) }?.let { ChannelTab(label, filter, it) }
        }
        ChannelPage(
            channel = ChannelRef(info.url, info.name, pickImage(info.avatars, true), info.subscriberCount),
            banner = pickImage(info.banners, false),
            description = info.description ?: "",
            tabs = tabs,
        )
    }

    suspend fun channelTab(tab: ListLinkHandler): PageResult = withContext(Dispatchers.IO) {
        val t = ChannelTabInfo.getInfo(yt, tab)
        PageResult(t.relatedItems.mapNotNull { it.toItem() }, if (t.hasNextPage()) t.nextPage else null)
    }

    suspend fun channelMore(tab: ListLinkHandler, page: Page): PageResult = withContext(Dispatchers.IO) {
        val more = ChannelTabInfo.getMoreItems(yt, tab, page)
        PageResult(more.items.mapNotNull { it.toItem() }, if (more.hasNextPage()) more.nextPage else null)
    }

    // -------------------------------------------------------------- Öffentliche Playlist
    suspend fun playlist(id: String): Pair<String, PageResult> = withContext(Dispatchers.IO) {
        val info = PlaylistInfo.getInfo(yt, "https://www.youtube.com/playlist?list=$id")
        info.name to PageResult(info.relatedItems.mapNotNull { it.toItem() }, if (info.hasNextPage()) info.nextPage else null)
    }

    suspend fun playlistMore(id: String, page: Page): PageResult = withContext(Dispatchers.IO) {
        val more = PlaylistInfo.getMoreItems(yt, "https://www.youtube.com/playlist?list=$id", page)
        PageResult(more.items.mapNotNull { it.toItem() }, if (more.hasNextPage()) more.nextPage else null)
    }

    // -------------------------------------------------------------- Hilfen
    private fun InfoItem.toItem(): Item? = when (this) {
        is StreamInfoItem -> {
            val id = idFromUrl(url)
            if (id == null) null else Item.Video(
                VideoRef(
                    id = id,
                    title = name,
                    uploader = uploaderName ?: "",
                    uploaderUrl = uploaderUrl ?: "",
                    thumbnail = pickImage(thumbnails, false),
                    durationSec = duration,
                    viewCount = viewCount,
                    uploadDate = textualUploadDate ?: "",
                    isLive = streamType == StreamType.LIVE_STREAM || streamType == StreamType.AUDIO_LIVE_STREAM,
                    isShort = isShortFormContent || url.contains("/shorts/"),
                )
            )
        }
        is ChannelInfoItem -> Item.Channel(ChannelRef(url, name, pickImage(thumbnails, true), subscriberCount))
        is PlaylistInfoItem -> {
            val pid = Regex("[?&]list=([\\w-]+)").find(url)?.groupValues?.get(1)
            if (pid == null) null else Item.Playlist(
                PlaylistRef(pid, name, pickImage(thumbnails, false), if (streamCount > 0) "$streamCount Videos" else "")
            )
        }
        else -> null
    }

    /** Passendes Vorschaubild (TV: ruhig etwas größer). */
    fun pickImage(images: List<Image>, avatar: Boolean): String {
        if (images.isEmpty()) return ""
        val known = images.filter { it.height > 0 }
        if (known.isEmpty()) return images.first().url
        val sorted = known.sortedBy { it.height }
        val target = if (avatar) 88 else 360
        return (sorted.firstOrNull { it.height >= target } ?: sorted.last()).url
    }
}
