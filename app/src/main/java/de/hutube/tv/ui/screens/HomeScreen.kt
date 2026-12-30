package de.hutube.tv.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import de.hutube.tv.account.Profiles
import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.data.Store
import de.hutube.tv.ui.HomeModel
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.components.ItemActions
import de.hutube.tv.ui.components.Loading
import de.hutube.tv.ui.components.Message
import de.hutube.tv.ui.components.ScreenTitle
import de.hutube.tv.ui.components.ShelfRow
import de.hutube.tv.ui.visibleShelves
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(actions: ItemActions) {
    val state by HomeModel.state.collectAsState()
    val data by Store.data.collectAsState()
    val profile by Profiles.active.collectAsState()
    val cfg by RemoteConfig.value.collectAsState()
    val first = remember { FocusRequester() }

    LaunchedEffect(profile?.id) { HomeModel.load() }

    val shelves = visibleShelves(state.shelves, data.settings)

    LazyColumn(
        state = HomeModel.listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 60.dp),
    ) {
        item {
            Column {
                ScreenTitle(if (profile != null) "Startseite" else "Willkommen bei HuPlay TV")
                if (cfg.message.isNotBlank()) Message(cfg.message)
            }
        }
        if (profile == null) item {
            Message(
                "Melde dich an",
                "Mit deinem Google-Konto siehst du hier deine persönlichen Empfehlungen, Abos und Playlists.",
                buttonText = "Mit Google anmelden",
                focusRequester = if (shelves.isEmpty()) first else null,
            ) { Nav.switchTo(Screen.Login, focusContent = true) }
        }
        itemsIndexed(shelves, key = { i, s -> "$i:${s.title}" }) { i, shelf ->
            ShelfRow(
                shelf = shelf,
                actions = actions,
                firstFocus = if (i == 0) first else null,
                onLoadMore = {
                    val realIndex = state.shelves.indexOfFirst { it.title == shelf.title && it.continuation == shelf.continuation }
                    if (realIndex >= 0) HomeModel.loadMoreInShelf(realIndex)
                },
                onItemFocused = { if (i >= shelves.size - 2) HomeModel.loadMore() },
            )
        }
        if (state.loading || state.loadingMore) item { Loading() }
        state.error?.let { err ->
            item {
                Message("Startseite konnte nicht geladen werden", err, buttonText = "Erneut versuchen",
                    focusRequester = if (shelves.isEmpty()) first else null) { HomeModel.load(force = true) }
            }
        }
    }

    LaunchedEffect(shelves.isNotEmpty(), state.error, profile) {
        if (Nav.wantContentFocus && (shelves.isNotEmpty() || state.error != null || profile == null)) {
            delay(120)
            if (runCatching { first.requestFocus() }.isSuccess) Nav.wantContentFocus = false
        }
    }
}

