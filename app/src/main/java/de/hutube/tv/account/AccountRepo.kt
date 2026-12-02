package de.hutube.tv.account

import android.util.Log
import de.hutube.tv.data.ChannelRef
import de.hutube.tv.data.Item
import de.hutube.tv.data.PlaylistRef
import de.hutube.tv.data.VideoRef
import de.hutube.tv.util.arr
import de.hutube.tv.util.bestThumb
import de.hutube.tv.util.bool
import de.hutube.tv.util.findAll
import de.hutube.tv.util.findFirst
import de.hutube.tv.util.o
import de.hutube.tv.util.path
import de.hutube.tv.util.str
import de.hutube.tv.util.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

enum class LikeStatus { LIKE, DISLIKE, NONE }

/** Abonnierter Kanal aus der Abo-Leiste, inkl. "hat neue Videos". */
data class SubChannel(val channel: ChannelRef, val hasNew: Boolean)

data class VideoAccountState(val like: LikeStatus, val subscribed: Boolean?)

data class AccountInfo(val name: String, val handle: String, val avatar: String, val email: String)

/** Alles, was ein angemeldetes Konto bei YouTube lesen und ändern kann (TV-Schnittstelle). */
object AccountRepo {
    private const val TAG = "AccountRepo"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _subChannels = MutableStateFlow<List<SubChannel>>(emptyList())
    val subChannels: StateFlow<List<SubChannel>> = _subChannels.asStateFlow()

    private val _subscribedIds = MutableStateFlow<Set<String>>(emptySet())
    val subscribedIds: StateFlow<Set<String>> = _subscribedIds.asStateFlow()

    fun channelId(url: String): String? = Regex("channel/(UC[\\w-]{10,})").find(url)?.groupValues?.get(1)

    /** Nach Start/Anmeldung/Profilwechsel: Kontoinfo und Abos laden. */
    fun refreshInBackground() {
        clear()
        val p = Profiles.active.value ?: return
        scope.launch {
            runCatching {
                val info = accountInfo()
                if (info != null) Profiles.updateInfo(p.id, info.name, info.handle, info.avatar, info.email)
            }.onFailure { Log.w(TAG, "Kontoinfo", it) }
            runCatching { subscriptionsPage() }.onFailure { Log.w(TAG, "Abos", it) }
        }
    }

    /** Name, Kanal-Handle und Bild des angemeldeten Kontos. */
    suspend fun accountInfo(): AccountInfo? {
        val r = InnerTube.post("account/accounts_list") {
            putJsonObject("accountReadMask") {
                put("returnOwner", true)
                put("returnBrandAccounts", true)
                put("returnPersonaAccounts", false)
            }
        }
        val accounts = r.findAll("accountItem") + r.findAll("accountItemRenderer")
        val a = accounts.firstOrNull { it.o("isSelected").bool() == true } ?: accounts.firstOrNull() ?: return null
        return AccountInfo(
            name = a.o("accountName").text(),
            handle = a.o("channelHandle").text(),
            avatar = a.o("accountPhoto").bestThumb(176),
            email = a.o("accountByline").text(),
        )
    }

    // ------------------------------------------------------------ Feeds

    /** Persönliche Startseite (Regale wie in der YouTube-TV-App). */
    suspend fun home(): ShelfPage = FeedParser.parseShelves(InnerTube.post("browse") { put("browseId", "default") })

    /** Weitere Regale bzw. weitere Einträge eines Regals. */
    suspend fun moreShelves(token: String): ShelfPage = FeedParser.parseShelves(InnerTube.post("browse") { put("continuation", token) })

    /** Nächste Seite einer Liste. */
    suspend fun more(token: String): FeedPage = FeedParser.parse(InnerTube.post("browse") { put("continuation", token) })

    /** Abo-Feed + die Leiste der abonnierten Kanäle. */
    suspend fun subscriptionsPage(): FeedPage {
        val r = InnerTube.post("browse") { put("browseId", "FEsubscriptions") }
        val subs = mutableListOf<SubChannel>()
        r.findAll("tabRenderer").forEach { t ->
            val id = t.o("endpoint").findFirst("browseId").str() ?: return@forEach
            if (!id.startsWith("UC")) return@forEach
            val raw = t.toString()
            subs += SubChannel(
                ChannelRef("https://www.youtube.com/channel/$id", t.o("title").text(), t.o("thumbnail").bestThumb(176)),
                hasNew = raw.contains("NEW_CONTENT") || raw.contains("UNSEEN"),
            )
        }
        if (subs.isNotEmpty()) {
            val list = subs.distinctBy { it.channel.url }
            _subChannels.value = list
            _subscribedIds.value = list.mapNotNull { channelId(it.channel.url) }.toSet()
        }
        // Inhalt: nur der Bereich ohne die Kanal-Leiste
        val feedRoot = r.findFirst("tvSurfaceContentRenderer") ?: r
        return FeedParser.parse(feedRoot).let { it.copy(continuation = it.continuation ?: FeedParser.continuation(r)) }
    }

    suspend fun history(): FeedPage = FeedParser.parse(InnerTube.post("browse") { put("browseId", "FEhistory") })

    suspend fun playlistVideos(playlistId: String): FeedPage =
        FeedParser.parse(InnerTube.post("browse") { put("browseId", "VL$playlistId") })

    /** Ganze Playlist (bis [max] Videos) zum Abspielen. */
    suspend fun allPlaylistVideos(playlistId: String, max: Int = 300): List<VideoRef> {
        var page = playlistVideos(playlistId)
        val out = page.items.filterIsInstance<Item.Video>().map { it.video }.toMutableList()
        var token = page.continuation
        var guard = 0
        while (token != null && out.size < max && guard++ < 20) {
            page = more(token)
            val vids = page.items.filterIsInstance<Item.Video>().map { it.video }
            if (vids.isEmpty()) break
            out += vids
            token = page.continuation
        }
        return out.distinctBy { it.id }.take(max)
    }

    /** Deine Playlists (aus der Bibliothek), ohne "Später ansehen"/"Mag ich" – die gibt es extra. */
    suspend fun playlists(): List<PlaylistRef> {
        val out = mutableListOf<PlaylistRef>()
        runCatching {
            val r = InnerTube.post("browse") { put("browseId", "FEmy_youtube") }
            FeedParser.parse(r).items.filterIsInstance<Item.Playlist>().forEach { out += it.playlist }
        }.onFailure { Log.w(TAG, "Bibliothek", it) }
        if (out.isEmpty()) runCatching {
            val r = InnerTube.post("playlist/get_add_to_playlist") {
                putJsonArray("videoIds") { add("dQw4w9WgXcQ") }
                put("excludeWatchLater", true)
            }
            r.findAll("playlistAddToOptionRenderer").forEach { p ->
                val id = p.o("playlistId").str() ?: return@forEach
                out += PlaylistRef(id, p.o("title").text())
            }
        }.onFailure { Log.w(TAG, "Playlists", it) }
        return out.filter { it.id != "WL" && it.id != "LL" }.distinctBy { it.id }
    }

    // ------------------------------------------------------------ Bewertungen & Abos

    /** Like-Status und Abo-Status eines Videos. */
    suspend fun videoState(videoId: String, channelUrl: String): VideoAccountState {
        val r = InnerTube.post("next") { put("videoId", videoId) }
        var like = when (r.findFirst("likeStatus").str()) {
            "LIKE" -> LikeStatus.LIKE
            "DISLIKE" -> LikeStatus.DISLIKE
            "INDIFFERENT" -> LikeStatus.NONE
            else -> null
        }
        if (like == null) {
            // TV-Layout: Umschalt-Knöpfe "Mag ich"/"Mag ich nicht"
            like = LikeStatus.NONE
            r.findAll("toggleButtonRenderer").forEach { b ->
                val icon = b.path("defaultIcon", "iconType").str() ?: ""
                if (b.o("isToggled").bool() == true) {
                    if (icon.contains("DISLIKE")) like = LikeStatus.DISLIKE
                    else if (icon.contains("LIKE")) like = LikeStatus.LIKE
                }
            }
        }
        val sub = (r.findFirst("subscribeButtonRenderer").o("subscribed")
            ?: r.findFirst("subscriptionStateEntity").o("subscribed")).bool()
            ?: channelId(channelUrl)?.let { it in _subscribedIds.value }
        return VideoAccountState(like ?: LikeStatus.NONE, sub)
    }

    suspend fun rate(videoId: String, status: LikeStatus, previous: LikeStatus) {
        val endpoint = when (status) {
            LikeStatus.LIKE -> "like/like"
            LikeStatus.DISLIKE -> "like/dislike"
            LikeStatus.NONE -> if (previous == LikeStatus.DISLIKE) "like/removedislike" else "like/removelike"
        }
        InnerTube.post(endpoint) { putJsonObject("target") { put("videoId", videoId) } }
    }

    suspend fun setSubscribed(channelUrl: String, subscribe: Boolean, channel: ChannelRef? = null) {
        val id = channelId(channelUrl) ?: throw IllegalArgumentException("Kanal-ID unbekannt")
        InnerTube.post(if (subscribe) "subscription/subscribe" else "subscription/unsubscribe") {
            putJsonArray("channelIds") { add(JsonPrimitive(id)) }
            put("params", if (subscribe) "EgIIAhgA" else "CgIIAhgA")
        }
        _subscribedIds.value = if (subscribe) _subscribedIds.value + id else _subscribedIds.value - id
        if (subscribe && channel != null) _subChannels.value = (_subChannels.value + SubChannel(channel, false)).distinctBy { it.channel.url }
        if (!subscribe) _subChannels.value = _subChannels.value.filter { channelId(it.channel.url) != id }
    }

    suspend fun addToPlaylist(playlistId: String, videoId: String) {
        InnerTube.post("browse/edit_playlist") {
            put("playlistId", playlistId)
            putJsonArray("actions") {
                addJsonObject {
                    put("action", "ACTION_ADD_VIDEO")
                    put("addedVideoId", videoId)
                }
            }
        }
    }

    suspend fun removeFromPlaylist(playlistId: String, videoId: String) {
        InnerTube.post("browse/edit_playlist") {
            put("playlistId", playlistId)
            putJsonArray("actions") {
                addJsonObject {
                    put("action", "ACTION_REMOVE_VIDEO_BY_VIDEO_ID")
                    put("removedVideoId", videoId)
                }
            }
        }
    }

    /** Ob ein Video schon in "Später ansehen" ist. */
    suspend fun inWatchLater(videoId: String): Boolean {
        val r = InnerTube.post("playlist/get_add_to_playlist") {
            putJsonArray("videoIds") { add(videoId) }
            put("excludeWatchLater", false)
        }
        val wl = r.findAll("playlistAddToOptionRenderer").firstOrNull { it.o("playlistId").str() == "WL" }
        return wl.o("containsSelectedVideos").str() == "ALL"
    }

    fun clear() {
        _subChannels.value = emptyList()
        _subscribedIds.value = emptySet()
    }
}
