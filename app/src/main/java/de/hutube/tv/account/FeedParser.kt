package de.hutube.tv.account

import de.hutube.tv.data.ChannelRef
import de.hutube.tv.data.Item
import de.hutube.tv.data.PlaylistRef
import de.hutube.tv.data.Shelf
import de.hutube.tv.data.VideoRef
import de.hutube.tv.util.arr
import de.hutube.tv.util.bestThumb
import de.hutube.tv.util.findAll
import de.hutube.tv.util.findFirst
import de.hutube.tv.util.o
import de.hutube.tv.util.parseDuration
import de.hutube.tv.util.path
import de.hutube.tv.util.str
import de.hutube.tv.util.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

data class FeedPage(val items: List<Item>, val continuation: String?)

data class ShelfPage(val shelves: List<Shelf>, val continuation: String?)

/**
 * Liest Videos, Kanäle und Playlists aus YouTube-Antworten.
 * Unterstützt das TV-Layout (tileRenderer, Regale) und – aus HuPlay übernommen –
 * die Web-Layouts (videoRenderer, lockupViewModel …).
 * Werbung (adSlotRenderer usw.) wird übergangen – das ist der Werbeblocker.
 */
object FeedParser {
    private const val THUMB_W = 480

    private val ITEM_KEYS = setOf(
        "tileRenderer",
        "videoRenderer", "gridVideoRenderer", "compactVideoRenderer",
        "playlistVideoRenderer", "playlistPanelVideoRenderer", "lockupViewModel",
        "reelItemRenderer", "shortsLockupViewModel",
    )
    private val SKIP_KEYS = setOf(
        "adSlotRenderer", "promotedSparklesWebRenderer", "promotedVideoRenderer",
        "statementBannerRenderer", "bannerPromoRenderer", "brandVideoShelfRenderer",
        "brandVideoSingletonRenderer", "compactPromotedVideoRenderer", "inFeedAdLayoutRenderer",
        "mealbarPromoRenderer", "searchPyvRenderer", "movieOfferModuleRenderer",
        "adTileRenderer", "tvMastheadRenderer", "promoShelfRenderer",
        // Menüs enthalten oft Verweise, die keine eigenen Einträge sind
        "menu", "menuRenderer",
    )

    // ------------------------------------------------------------------ Feeds

    /** Alle Einträge einer Antwort als flache Liste (Verlauf, Playlists, Abos …). */
    fun parse(root: JsonElement): FeedPage {
        val items = collectItems(root)
        return FeedPage(items, continuation(root))
    }

    private fun collectItems(root: JsonElement?): List<Item> {
        val found = mutableListOf<Pair<String, JsonElement>>()
        collect(root, found)
        val seen = HashSet<String>()
        return found.mapNotNull { (k, v) -> parseItem(k, v) }.filter { seen.add(it.key) }
    }

    private fun collect(el: JsonElement?, out: MutableList<Pair<String, JsonElement>>) {
        when (el) {
            is JsonObject -> for ((k, v) in el) {
                when {
                    k in SKIP_KEYS -> {}
                    k in ITEM_KEYS -> out += k to v
                    else -> collect(v, out)
                }
            }
            is JsonArray -> el.forEach { collect(it, out) }
            else -> {}
        }
    }

    /**
     * Antwort mit Regalen (TV-Startseite): jedes "shelfRenderer" wird eine Reihe.
     * Gibt es keine Regale, kommt alles in eine Reihe ohne Titel.
     */
    fun parseShelves(root: JsonElement): ShelfPage {
        val shelves = mutableListOf<Shelf>()
        root.findAll("shelfRenderer").forEach { s ->
            val title = s.path("headerRenderer", "shelfHeaderRenderer", "title").text()
                .ifEmpty { s.o("title").text() }
                .ifEmpty { s.findFirst("shelfHeaderRenderer").o("title").text() }
            val content = s.o("content")
            val items = collectItems(content)
            if (items.isNotEmpty()) {
                val token = content.findFirst("horizontalListRenderer").o("continuations").let { firstContinuation(it) }
                shelves += Shelf(title, items, token)
            }
        }
        if (shelves.isEmpty()) {
            val items = collectItems(root)
            if (items.isNotEmpty()) shelves += Shelf("", items, null)
        }
        val token = sectionContinuation(root)
        return ShelfPage(shelves, token)
    }

    private fun firstContinuation(list: JsonElement?): String? =
        list.arr().firstNotNullOfOrNull { c ->
            c.path("nextContinuationData", "continuation").str()
                ?: c.path("reloadContinuationData", "continuation").str()
        }

    /** Kennung, um weitere Regale der Startseite zu laden. */
    private fun sectionContinuation(root: JsonElement): String? {
        root.findFirst("sectionListContinuation")?.let { return firstContinuation(it.o("continuations")) }
        root.findFirst("sectionListRenderer")?.let { s -> firstContinuation(s.o("continuations"))?.let { return it } }
        return null
    }

    /** Kennung für die nächste Seite einer Liste (TV-Gitter, Web-Feeds). */
    fun continuation(root: JsonElement): String? {
        // TV: Gitter / Liste
        root.findFirst("gridContinuation")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        root.findFirst("gridRenderer")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        root.findFirst("playlistVideoListContinuation")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        root.findFirst("playlistVideoListRenderer")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        root.findFirst("sectionListContinuation")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        root.findFirst("sectionListRenderer")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        root.findFirst("horizontalListContinuation")?.let { firstContinuation(it.o("continuations"))?.let { t -> return t } }
        // Web
        return root.findAll("continuationItemRenderer").mapNotNull { c ->
            c.findFirst("continuationCommand").o("token").str() ?: c.findFirst("token").str()
        }.lastOrNull()
            ?: root.findAll("nextContinuationData").firstNotNullOfOrNull { it.o("continuation").str() }
    }

    // ------------------------------------------------------------------ Einträge

    private fun channelUrl(id: String?) = if (id.isNullOrEmpty()) "" else "https://www.youtube.com/channel/$id"

    private fun parseItem(kind: String, v: JsonElement): Item? = when (kind) {
        "tileRenderer" -> parseTile(v)
        "lockupViewModel" -> parseLockup(v)
        "reelItemRenderer" -> {
            val id = v.o("videoId").str()
            if (id == null) null else Item.Video(
                VideoRef(id = id, title = v.o("headline").text(), thumbnail = v.o("thumbnail").bestThumb(THUMB_W), isShort = true)
            )
        }
        "shortsLockupViewModel" -> {
            val id = v.findFirst("reelWatchEndpoint").o("videoId").str()
                ?: v.o("entityId").str()?.removePrefix("shorts-shelf-item-")
            if (id == null) null else Item.Video(
                VideoRef(
                    id = id,
                    title = v.path("overlayMetadata", "primaryText").text(),
                    thumbnail = v.path("thumbnail").bestThumb(THUMB_W),
                    isShort = true,
                )
            )
        }
        else -> parseRenderer(v)
    }

    /** TV-Kachel: Video, Short, Kanal oder Playlist. */
    private fun parseTile(v: JsonElement): Item? {
        val type = v.o("contentType").str() ?: ""
        val cmd = v.o("onSelectCommand")
        val meta = v.path("metadata", "tileMetadataRenderer")
        val header = v.path("header", "tileHeaderRenderer")
        val title = meta.o("title").text()
        val thumb = header.o("thumbnail").bestThumb(THUMB_W)
        val overlays = header.o("thumbnailOverlays")

        val lines = meta.o("lines").arr().map { line ->
            line.path("lineRenderer", "items").arr()
                .map { it.path("lineItemRenderer", "text").text() }
                .filter { it.isNotBlank() && it != "•" && it.trim() != "·" }
        }

        val videoId = cmd.findFirst("watchEndpoint").o("videoId").str()
            ?: cmd.findFirst("reelWatchEndpoint").o("videoId").str()
        val browseId = cmd.findFirst("browseEndpoint").o("browseId").str()

        if (type.contains("CHANNEL") || (videoId == null && browseId?.startsWith("UC") == true)) {
            val id = browseId ?: return null
            return Item.Channel(ChannelRef(channelUrl(id), title, thumb))
        }
        if (type.contains("PLAYLIST") || (videoId == null && browseId?.startsWith("VL") == true)) {
            val pid = browseId?.removePrefix("VL")
                ?: cmd.findFirst("watchEndpoint").o("playlistId").str()
                ?: v.o("contentId").str()
                ?: return null
            val count = overlays.findFirst("thumbnailOverlayTimeStatusRenderer").o("text").text()
                .ifEmpty { lines.flatten().firstOrNull { it.any(Char::isDigit) } ?: "" }
            return Item.Playlist(PlaylistRef(pid, title, thumb, count))
        }
        val id = videoId ?: v.o("contentId").str()?.takeIf { it.length == 11 } ?: return null

        val timeStatus = overlays.findAll("thumbnailOverlayTimeStatusRenderer").firstOrNull()
        val style = timeStatus.o("style").str() ?: ""
        val badgeText = timeStatus.o("text").text()
        val isLive = style.contains("LIVE") || lines.flatten().any { it.equals("LIVE", true) || it.contains("zuschauer", true) }
        val isShort = style.contains("SHORTS") || type.contains("SHORTS") || cmd.findFirst("reelWatchEndpoint") != null
        val percent = overlays.findFirst("thumbnailOverlayResumePlaybackRenderer").o("percentDurationWatched").str()?.toIntOrNull() ?: -1
        val channelId = v.findAll("browseId").mapNotNull { it.str() }.firstOrNull { it.startsWith("UC") }
        val first = lines.getOrNull(0) ?: emptyList()
        val second = lines.getOrNull(1) ?: emptyList()
        val rest = (first.drop(1) + second)
        val uploader = first.firstOrNull { !it.contains("Aufruf", true) && !it.contains("view", true) } ?: ""
        return Item.Video(
            VideoRef(
                id = id,
                title = title,
                uploader = uploader,
                uploaderUrl = channelUrl(channelId),
                thumbnail = thumb.ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
                durationSec = parseDuration(badgeText),
                viewCount = parseViews(rest.firstOrNull { it.contains("Aufruf", true) || it.contains("view", true) } ?: ""),
                uploadDate = rest.firstOrNull { it.contains("vor ", true) || it.contains("ago", true) } ?: "",
                isLive = isLive,
                isShort = isShort,
                watchedPercent = percent,
            )
        )
    }

    /** Klassische *VideoRenderer (Web). */
    private fun parseRenderer(v: JsonElement): Item? {
        val id = v.o("videoId").str() ?: return null
        val title = v.o("title").text().ifEmpty { v.o("headline").text() }
        val owner = v.o("ownerText") ?: v.o("shortBylineText") ?: v.o("longBylineText")
        val channelId = owner.findFirst("browseId").str()
        val lengthText = v.o("lengthText").text().ifEmpty {
            v.o("thumbnailOverlays").findFirst("thumbnailOverlayTimeStatusRenderer").o("text").text()
        }
        val seconds = v.o("lengthSeconds").str()?.toLongOrNull() ?: parseDuration(lengthText)
        val isLive = v.o("badges").toString().contains("LIVE")
        val isShort = v.findFirst("reelWatchEndpoint") != null
        val percent = v.findFirst("thumbnailOverlayResumePlaybackRenderer").o("percentDurationWatched").str()?.toIntOrNull() ?: -1
        val views = v.o("viewCountText").text().ifEmpty { v.o("shortViewCountText").text() }
        return Item.Video(
            VideoRef(
                id = id,
                title = title,
                uploader = owner.text(),
                uploaderUrl = channelUrl(channelId),
                thumbnail = v.o("thumbnail").bestThumb(THUMB_W),
                durationSec = seconds,
                viewCount = parseViews(views),
                uploadDate = v.o("publishedTimeText").text(),
                isLive = isLive,
                isShort = isShort,
                watchedPercent = percent,
            )
        )
    }

    /** Neues Web-Layout: lockupViewModel. */
    private fun parseLockup(v: JsonElement): Item? {
        val type = v.o("contentType").str() ?: ""
        val id = v.o("contentId").str() ?: return null
        val meta = v.path("metadata", "lockupMetadataViewModel")
        val title = meta.o("title").text()
        val image = v.path("contentImage", "thumbnailViewModel")
        if (type == "LOCKUP_CONTENT_TYPE_PLAYLIST") {
            val img = v.o("contentImage")
            val badge = img.findAll("thumbnailBadgeViewModel").mapNotNull { it.o("text").str() }.firstOrNull() ?: ""
            return Item.Playlist(PlaylistRef(id, title, img.findFirst("image").bestThumb(THUMB_W), badge))
        }
        if (type.isNotEmpty() && type != "LOCKUP_CONTENT_TYPE_VIDEO") return null
        val rows = meta.path("metadata", "contentMetadataViewModel", "metadataRows").arr()
        val parts = rows.map { r -> r.o("metadataParts").arr().map { it.o("text").text() }.filter { it.isNotBlank() } }
        val channel = parts.getOrNull(0)?.firstOrNull() ?: ""
        val second = parts.getOrNull(1) ?: emptyList()
        val channelId = rows.firstOrNull().findAll("browseId").firstNotNullOfOrNull { it.str() }
            ?: meta.o("image").findFirst("browseId").str()
        val badges = image.findAll("thumbnailBadgeViewModel").map { it.o("text").str() ?: "" } +
            image.findAll("thumbnailOverlayBadgeViewModel").flatMap { it.findAll("text").mapNotNull { t -> t.str() } }
        val duration = badges.firstOrNull { it.matches(Regex("\\d+(:\\d+)+")) } ?: ""
        val live = badges.any { it.equals("LIVE", true) || it.equals("LIVESTREAM", true) }
        val percent = image.findFirst("thumbnailOverlayProgressBarViewModel").o("startPercent").str()?.toIntOrNull() ?: -1
        return Item.Video(
            VideoRef(
                id = id,
                title = title,
                uploader = channel,
                uploaderUrl = channelUrl(channelId),
                thumbnail = image.o("image").bestThumb(THUMB_W).ifEmpty { "https://i.ytimg.com/vi/$id/hqdefault.jpg" },
                durationSec = parseDuration(duration),
                viewCount = parseViews(second.firstOrNull { it.contains("Aufruf", true) || it.contains("view", true) } ?: ""),
                uploadDate = second.firstOrNull { it.contains("vor ", true) || it.contains("ago", true) } ?: second.lastOrNull() ?: "",
                isLive = live,
                isShort = v.findFirst("reelWatchEndpoint") != null,
                watchedPercent = percent,
            )
        )
    }

    /** "1,2 Mio. Aufrufe" / "12.345 Aufrufe" / "3.4K views" → Zahl (ungefähr). */
    fun parseViews(s: String): Long {
        if (s.isBlank()) return -1
        val t = s.lowercase().replace(' ', ' ')
        val num = Regex("([\\d.,]+)").find(t)?.groupValues?.get(1) ?: return -1
        val mult = when {
            t.contains("mrd") || Regex("\\db\\b").containsMatchIn(t) -> 1_000_000_000.0
            t.contains("mio") || Regex("\\dm\\b").containsMatchIn(t) -> 1_000_000.0
            t.contains("tsd") || Regex("\\dk\\b").containsMatchIn(t) -> 1_000.0
            else -> 1.0
        }
        val value = if (mult == 1.0) num.replace(".", "").replace(",", "").toDoubleOrNull()
        else num.replace(",", ".").toDoubleOrNull()
        return ((value ?: return -1) * mult).toLong()
    }
}
