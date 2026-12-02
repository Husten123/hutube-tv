package de.hutube.tv.ui

import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Profiles
import de.hutube.tv.data.ChannelPage
import de.hutube.tv.data.Item
import de.hutube.tv.data.Settings
import de.hutube.tv.data.Shelf
import de.hutube.tv.data.Store
import de.hutube.tv.data.VideoRef
import de.hutube.tv.data.YouTubeRepo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

/** Gemeinsamer Bereich für das Laden der Bildschirm-Daten (bleibt erhalten, wenn der Player offen ist). */
val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

fun friendlyError(e: Throwable): String {
    val m = e.message ?: ""
    return when {
        e is de.hutube.tv.account.SignedOutException -> m
        m.contains("Unable to resolve host", true) || m.contains("timeout", true) -> "Keine Verbindung zu YouTube."
        else -> "Laden fehlgeschlagen. ${m.take(140)}"
    }
}

/** Entfernt Shorts bzw. Gesehenes – je nach Einstellung. */
fun visibleItems(items: List<Item>, s: Settings): List<Item> = items.filter { item ->
    if (item !is Item.Video) return@filter true
    val v = item.video
    if (!s.showShorts && v.isShort) return@filter false
    if (s.hideWatched) {
        val w = Store.positionFor(v.id)
        if (v.watchedPercent >= 90 || w?.finished == true) return@filter false
    }
    true
}

fun visibleShelves(shelves: List<Shelf>, s: Settings): List<Shelf> = shelves.mapNotNull { sh ->
    if (!s.showShorts && sh.title.contains("Shorts", true)) return@mapNotNull null
    val items = visibleItems(sh.items, s)
    if (items.isEmpty()) null else sh.copy(items = items)
}

// ------------------------------------------------------------------ Startseite

data class ShelvesState(
    val shelves: List<Shelf> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val continuation: String? = null,
    val loadingMore: Boolean = false,
)

object HomeModel {
    private val _state = MutableStateFlow(ShelvesState())
    val state: StateFlow<ShelvesState> = _state.asStateFlow()
    val listState = LazyListState()
    private var job: Job? = null
    private val shelfLoading = HashSet<String>()

    private fun continueWatching(): Shelf? {
        val d = Store.data.value
        val items = d.history.mapNotNull { h ->
            val w = d.watch[h.video.id] ?: return@mapNotNull null
            if (w.finished || w.positionMs < 10_000) null else Item.Video(h.video)
        }.take(20)
        return if (items.isEmpty()) null else Shelf("Weiterschauen", items)
    }

    fun load(force: Boolean = false) {
        if (!force && (_state.value.shelves.isNotEmpty() || _state.value.loading)) return
        job?.cancel()
        _state.value = ShelvesState(loading = true)
        job = uiScope.launch {
            val local = listOfNotNull(continueWatching())
            if (!Profiles.signedIn) {
                val recent = Store.data.value.history.take(30).map { Item.Video(it.video) }
                val shelves = local + if (recent.isNotEmpty()) listOf(Shelf("Zuletzt angesehen", recent)) else emptyList()
                _state.value = ShelvesState(shelves = shelves)
                return@launch
            }
            runCatching { AccountRepo.home() }
                .onSuccess { page -> _state.value = ShelvesState(shelves = local + page.shelves, continuation = page.continuation) }
                .onFailure { e ->
                    Log.w("HomeModel", "Startseite", e)
                    _state.value = ShelvesState(shelves = local, error = friendlyError(e))
                }
        }
    }

    /** Weitere Regale unten anhängen. */
    fun loadMore() {
        val st = _state.value
        val token = st.continuation ?: return
        if (st.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        uiScope.launch {
            runCatching { AccountRepo.moreShelves(token) }
                .onSuccess { page ->
                    _state.update { it.copy(shelves = it.shelves + page.shelves, continuation = page.continuation, loadingMore = false) }
                }
                .onFailure { _state.update { it.copy(loadingMore = false, continuation = null) } }
        }
    }

    /** Weitere Einträge in einer Reihe nachladen. */
    fun loadMoreInShelf(index: Int) {
        val shelf = _state.value.shelves.getOrNull(index) ?: return
        val token = shelf.continuation ?: return
        if (!shelfLoading.add(token)) return
        uiScope.launch {
            runCatching { AccountRepo.more(token) }.onSuccess { page ->
                _state.update { st ->
                    st.copy(shelves = st.shelves.mapIndexed { i, s ->
                        if (i == index && s.continuation == token) s.copy(items = (s.items + page.items).distinctBy { it.key }, continuation = page.continuation) else s
                    })
                }
            }
        }
    }

    fun reset() { job?.cancel(); _state.value = ShelvesState(); shelfLoading.clear() }
}

// ------------------------------------------------------------------ Listen (Abos, Verlauf, Playlists …)

data class ListState(
    val items: List<Item> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val title: String = "",
)

/** Liste mit Nachladen – egal ob über das Konto (Token) oder NewPipe (Page). */
class PagedListModel(
    private val first: suspend () -> Triple<List<Item>, Any?, String>,
    private val next: suspend (Any) -> Pair<List<Item>, Any?>,
) {
    private val _state = MutableStateFlow(ListState())
    val state: StateFlow<ListState> = _state.asStateFlow()
    val gridState = LazyGridState()
    private var cursor: Any? = null
    private var job: Job? = null

    fun load(force: Boolean = false) {
        if (!force && (_state.value.items.isNotEmpty() || _state.value.loading)) return
        job?.cancel()
        _state.update { it.copy(loading = true, error = null) }
        job = uiScope.launch {
            runCatching { first() }
                .onSuccess { (items, c, title) ->
                    cursor = c
                    _state.value = ListState(items = items, hasMore = c != null, title = title)
                }
                .onFailure { e -> _state.value = ListState(error = friendlyError(e)) }
        }
    }

    fun loadMore() {
        val c = cursor ?: return
        if (_state.value.loadingMore) return
        _state.update { it.copy(loadingMore = true) }
        uiScope.launch {
            runCatching { next(c) }
                .onSuccess { (items, nc) ->
                    cursor = nc
                    _state.update { it.copy(items = (it.items + items).distinctBy { x -> x.key }, loadingMore = false, hasMore = nc != null) }
                }
                .onFailure { cursor = null; _state.update { it.copy(loadingMore = false, hasMore = false) } }
        }
    }
}

object SubsModel {
    val feed = PagedListModel(
        first = {
            val p = AccountRepo.subscriptionsPage()
            Triple(p.items, p.continuation, "Abos")
        },
        next = { token ->
            val p = AccountRepo.more(token as String)
            p.items to p.continuation
        },
    )
}

object Lists {
    private val cache = LinkedHashMap<String, PagedListModel>()

    /** Playlist (eigene oder öffentliche). Sonder-IDs: WL = Später ansehen, LL = Mag ich, HISTORY = Verlauf. */
    fun playlist(id: String, title: String): PagedListModel = cache.getOrPut("pl:$id") {
        PagedListModel(
            first = {
                when {
                    id == "HISTORY" && !Profiles.signedIn ->
                        Triple(Store.data.value.history.map { Item.Video(it.video) }, null, title)
                    id == "HISTORY" -> AccountRepo.history().let { Triple(it.items, it.continuation, title) }
                    Profiles.signedIn -> AccountRepo.playlistVideos(id).let { Triple(it.items, it.continuation, title) }
                    else -> YouTubeRepo.playlist(id).let { (name, r) -> Triple(r.items, r.nextPage, title.ifEmpty { name }) }
                }
            },
            next = { c ->
                if (c is Page) YouTubeRepo.playlistMore(id, c).let { it.items to it.nextPage }
                else AccountRepo.more(c as String).let { it.items to it.continuation }
            },
        )
    }.also { trim() }

    fun search(query: String): PagedListModel = cache.getOrPut("q:$query") {
        PagedListModel(
            first = { YouTubeRepo.search(query).let { Triple(it.items, it.nextPage, it.suggestion ?: "") } },
            next = { c -> YouTubeRepo.searchMore(query, c as Page).let { it.items to it.nextPage } },
        )
    }.also { trim() }

    private fun trim() {
        while (cache.size > 12) cache.remove(cache.keys.first())
    }

    fun clear() = cache.clear()
}

// ------------------------------------------------------------------ Bibliothek

object LibraryModel {
    private val _state = MutableStateFlow(ShelvesState())
    val state: StateFlow<ShelvesState> = _state.asStateFlow()
    val listState = LazyListState()
    private var job: Job? = null

    fun load(force: Boolean = false) {
        if (!force && (_state.value.shelves.isNotEmpty() || _state.value.loading)) return
        job?.cancel()
        _state.value = ShelvesState(loading = true)
        job = uiScope.launch {
            if (!Profiles.signedIn) {
                val recent = Store.data.value.history.map { Item.Video(it.video) }
                _state.value = ShelvesState(shelves = if (recent.isEmpty()) emptyList() else listOf(Shelf("Verlauf (nur auf diesem Gerät)", recent)))
                return@launch
            }
            val history = async { runCatching { AccountRepo.history().items }.getOrDefault(emptyList()) }
            val wl = async { runCatching { AccountRepo.playlistVideos("WL").items }.getOrDefault(emptyList()) }
            val liked = async { runCatching { AccountRepo.playlistVideos("LL").items }.getOrDefault(emptyList()) }
            val pls = async { runCatching { AccountRepo.playlists() }.getOrDefault(emptyList()) }
            val shelves = listOfNotNull(
                history.await().takeIf { it.isNotEmpty() }?.let { Shelf("Verlauf", it.take(30)) },
                wl.await().takeIf { it.isNotEmpty() }?.let { Shelf("Später ansehen", it.take(30)) },
                liked.await().takeIf { it.isNotEmpty() }?.let { Shelf("Videos, die ich mag", it.take(30)) },
                pls.await().takeIf { it.isNotEmpty() }?.let { list -> Shelf("Playlists", list.map { Item.Playlist(it) }) },
            )
            _state.value = ShelvesState(shelves = shelves, error = if (shelves.isEmpty()) "Noch nichts in deiner Bibliothek." else null)
        }
    }

    fun reset() { job?.cancel(); _state.value = ShelvesState() }
}

// ------------------------------------------------------------------ Kanal

data class ChannelState(
    val page: ChannelPage? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val tab: Int = 0,
)

class ChannelModel(val url: String) {
    private val _state = MutableStateFlow(ChannelState())
    val state: StateFlow<ChannelState> = _state.asStateFlow()
    private val tabModels = HashMap<Int, PagedListModel>()

    fun load() {
        if (_state.value.page != null || _state.value.loading) return
        _state.value = ChannelState(loading = true)
        uiScope.launch {
            runCatching { YouTubeRepo.channel(url) }
                .onSuccess { p -> _state.value = ChannelState(page = p) }
                .onFailure { e -> _state.value = ChannelState(error = friendlyError(e)) }
        }
    }

    fun selectTab(i: Int) = _state.update { it.copy(tab = i) }

    fun tabModel(i: Int): PagedListModel? {
        val tab = _state.value.page?.tabs?.getOrNull(i) ?: return null
        return tabModels.getOrPut(i) {
            PagedListModel(
                first = { YouTubeRepo.channelTab(tab.handler).let { Triple(it.items, it.nextPage, tab.label) } },
                next = { c -> YouTubeRepo.channelMore(tab.handler, c as Page).let { it.items to it.nextPage } },
            )
        }
    }

    companion object {
        private val cache = LinkedHashMap<String, ChannelModel>()
        fun get(url: String): ChannelModel = cache.getOrPut(url) { ChannelModel(url) }.also {
            while (cache.size > 8) cache.remove(cache.keys.first())
        }
        fun clear() = cache.clear()
    }
}

// ------------------------------------------------------------------ Shorts

object ShortsModel {
    private val _items = MutableStateFlow<List<VideoRef>>(emptyList())
    val items: StateFlow<List<VideoRef>> = _items.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()

    fun load(force: Boolean = false) {
        if (!force && (_items.value.isNotEmpty() || _loading.value)) return
        _loading.value = true
        uiScope.launch {
            val found = mutableListOf<VideoRef>()
            // Shorts aus Startseite und Abos
            HomeModel.state.value.shelves.forEach { s -> s.items.filterIsInstance<Item.Video>().filter { it.video.isShort }.forEach { found += it.video } }
            SubsModel.feed.state.value.items.filterIsInstance<Item.Video>().filter { it.video.isShort }.forEach { found += it.video }
            if (found.size < 10) runCatching {
                YouTubeRepo.search("#shorts").items.filterIsInstance<Item.Video>().map { it.video }.filter { it.isShort }
            }.onSuccess { found += it }
            _items.value = found.distinctBy { it.id }.shuffled()
            _loading.value = false
        }
    }

    fun reset() { _items.value = emptyList() }
}

/** Nach Profilwechsel / Abmelden: alles neu laden. */
fun resetAllModels() {
    HomeModel.reset()
    LibraryModel.reset()
    ShortsModel.reset()
    Lists.clear()
    ChannelModel.clear()
    subsNeedsReload = true
}

/** Abo-Feed beim nächsten Öffnen neu laden. */
@Volatile var subsNeedsReload = false
