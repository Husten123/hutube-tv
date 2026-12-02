package de.hutube.tv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Profiles
import de.hutube.tv.data.Item
import de.hutube.tv.data.Store
import de.hutube.tv.ui.LibraryModel
import de.hutube.tv.ui.Lists
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.PagedListModel
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.SubsModel
import de.hutube.tv.ui.Toasts
import de.hutube.tv.ui.components.ChannelCard
import de.hutube.tv.ui.components.ItemActions
import de.hutube.tv.ui.components.ItemGrid
import de.hutube.tv.ui.components.Loading
import de.hutube.tv.ui.components.Message
import de.hutube.tv.ui.components.ScreenTitle
import de.hutube.tv.ui.components.ShelfRow
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.subsNeedsReload
import de.hutube.tv.ui.theme.LocalPalette
import de.hutube.tv.ui.visibleItems
import de.hutube.tv.ui.visibleShelves
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Fokus auf den Inhalt setzen, sobald etwas zum Markieren da ist. */
@Composable
fun AutoFocus(requester: FocusRequester, ready: Boolean) {
    LaunchedEffect(ready) {
        if (ready && Nav.wantContentFocus) {
            delay(120)
            if (runCatching { requester.requestFocus() }.isSuccess) Nav.wantContentFocus = false
        }
    }
}

// ------------------------------------------------------------------ Abos

@Composable
fun SubscriptionsScreen(actions: ItemActions) {
    val profile by Profiles.active.collectAsState()
    val first = remember { FocusRequester() }
    if (profile == null) {
        Column {
            ScreenTitle("Abos")
            Message("Nicht angemeldet", "Melde dich an, um die Videos deiner Abos zu sehen.", buttonText = "Anmelden", focusRequester = first) {
                Nav.switchTo(Screen.Login, focusContent = true)
            }
        }
        AutoFocus(first, true)
        return
    }
    val model = SubsModel.feed
    val state by model.state.collectAsState()
    val channels by AccountRepo.subChannels.collectAsState()
    val data by Store.data.collectAsState()
    LaunchedEffect(profile?.id) {
        model.load(force = subsNeedsReload)
        subsNeedsReload = false
    }
    val items = visibleItems(state.items, data.settings)
    val p = LocalPalette.current

    ItemGrid(
        items = items,
        actions = actions,
        state = model.gridState,
        modifier = Modifier.fillMaxSize(),
        firstFocus = first,
        loadingMore = state.loadingMore || state.loading,
        onLoadMore = { model.loadMore() },
        header = {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("Abos", color = p.text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp))
                    if (channels.isNotEmpty()) LazyRow(
                        contentPadding = PaddingValues(vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(channels, key = { it.channel.url }) { c ->
                            ChannelCard(c.channel, size = 92.dp, badge = c.hasNew) { actions.onChannel(c.channel) }
                        }
                    }
                    state.error?.let { Message("Abos konnten nicht geladen werden", it, buttonText = "Erneut versuchen") { model.load(force = true) } }
                    if (!state.loading && state.error == null && items.isEmpty()) Message("Keine neuen Videos", "")
                }
            }
        },
    )
    AutoFocus(first, items.isNotEmpty())
}

// ------------------------------------------------------------------ Bibliothek

@Composable
fun LibraryScreen(actions: ItemActions) {
    val state by LibraryModel.state.collectAsState()
    val profile by Profiles.active.collectAsState()
    val data by Store.data.collectAsState()
    val first = remember { FocusRequester() }
    LaunchedEffect(profile?.id) { LibraryModel.load() }
    val shelves = visibleShelves(state.shelves, data.settings)

    LazyColumn(state = LibraryModel.listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
        item {
            Column {
                ScreenTitle("Bibliothek")
                Row(Modifier.padding(start = 48.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TvButton("Verlauf", focusRequester = if (shelves.isEmpty()) first else null) { Nav.push(Screen.Playlist("HISTORY", "Verlauf")) }
                    if (profile != null) {
                        TvButton("Später ansehen") { Nav.push(Screen.Playlist("WL", "Später ansehen")) }
                        TvButton("Videos, die ich mag") { Nav.push(Screen.Playlist("LL", "Videos, die ich mag")) }
                    }
                }
            }
        }
        itemsIndexed(shelves, key = { i, s -> "$i:${s.title}" }) { i, shelf ->
            ShelfRow(shelf, actions, firstFocus = if (i == 0) first else null)
        }
        if (state.loading) item { Loading() }
        state.error?.let { item { Message(it) } }
        if (profile == null && !state.loading) item {
            Message("Nicht angemeldet", "Mit Anmeldung siehst du hier auch deinen YouTube-Verlauf, „Später ansehen“ und deine Playlists.",
                buttonText = "Anmelden") { Nav.switchTo(Screen.Login, focusContent = true) }
        }
    }
    AutoFocus(first, !state.loading)
}

// ------------------------------------------------------------------ Playlist / Verlauf / Später ansehen

@Composable
fun PlaylistScreen(screen: Screen.Playlist, actions: ItemActions) {
    val model: PagedListModel = remember(screen.id) { Lists.playlist(screen.id, screen.title) }
    val state by model.state.collectAsState()
    val data by Store.data.collectAsState()
    val first = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val p = LocalPalette.current
    LaunchedEffect(screen.id) { model.load() }
    val items = visibleItems(state.items, data.settings)
    val videos = items.filterIsInstance<Item.Video>().map { it.video }

    ItemGrid(
        items = items,
        actions = actions,
        state = model.gridState,
        modifier = Modifier.fillMaxSize(),
        loadingMore = state.loadingMore || state.loading,
        onLoadMore = { model.loadMore() },
        header = {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(state.title.ifEmpty { screen.title.ifEmpty { "Playlist" } }, color = p.text,
                        style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 16.dp))
                    Spacer(Modifier.height(14.dp))
                    if (videos.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TvButton("Alle abspielen", icon = Icons.Filled.PlayArrow, primary = true, focusRequester = first) {
                            Nav.play(videos.first(), videos)
                        }
                        TvButton("Zufällig", icon = Icons.Filled.Shuffle) {
                            val s = videos.shuffled()
                            Nav.play(s.first(), s)
                        }
                        if (screen.id == "WL" && Profiles.signedIn) TvButton("Gesehene entfernen") {
                            scope.launch {
                                val watched = videos.filter { it.watchedPercent >= 90 || Store.positionFor(it.id)?.finished == true }
                                watched.forEach { v -> runCatching { AccountRepo.removeFromPlaylist("WL", v.id) } }
                                Toasts.show("${watched.size} Videos entfernt")
                                model.load(force = true)
                            }
                        }
                    }
                    state.error?.let { Message("Konnte nicht geladen werden", it, buttonText = "Erneut versuchen") { model.load(force = true) } }
                    if (!state.loading && state.error == null && items.isEmpty()) Message("Hier ist noch nichts.")
                }
            }
        },
    )
    AutoFocus(first, videos.isNotEmpty())
}
