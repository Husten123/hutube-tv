package de.hutube.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Profiles
import de.hutube.tv.data.Item
import de.hutube.tv.data.Store
import de.hutube.tv.ui.ChannelModel
import de.hutube.tv.ui.Format
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.Toasts
import de.hutube.tv.ui.components.ItemActions
import de.hutube.tv.ui.components.ItemGrid
import de.hutube.tv.ui.components.Loading
import de.hutube.tv.ui.components.Message
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.theme.LocalPalette
import de.hutube.tv.ui.visibleItems
import kotlinx.coroutines.launch

@Composable
fun ChannelScreen(screen: Screen.Channel, actions: ItemActions) {
    val p = LocalPalette.current
    val model = remember(screen.url) { ChannelModel.get(screen.url) }
    val state by model.state.collectAsState()
    val data by Store.data.collectAsState()
    val subscribed by AccountRepo.subscribedIds.collectAsState()
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(screen.url) { model.load() }

    val page = state.page
    if (page == null) {
        Column(Modifier.fillMaxSize()) {
            if (state.loading) Loading()
            state.error?.let { Message("Kanal konnte nicht geladen werden", it, buttonText = "Zurück", focusRequester = first) { Nav.back() } }
        }
        AutoFocus(first, state.error != null)
        return
    }

    // Shorts-Reiter nur, wenn Shorts eingeschaltet sind
    val tabs = page.tabs.withIndex().filter { data.settings.showShorts || it.value.filter != "shorts" }
    val selected = if (tabs.any { it.index == state.tab }) state.tab else tabs.firstOrNull()?.index ?: 0
    val tabModel = remember(screen.url, selected, page) { model.tabModel(selected) }
    val tabState = tabModel?.state?.collectAsState()?.value
    LaunchedEffect(tabModel) { tabModel?.load() }
    val items = tabState?.items?.let { visibleItems(it, data.settings) } ?: emptyList()
    val videos = items.filterIsInstance<Item.Video>().map { it.video }
    val channelId = AccountRepo.channelId(page.channel.url) ?: AccountRepo.channelId(screen.url)
    val isSub = channelId != null && channelId in subscribed
    val fallbackGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()

    ItemGrid(
        items = items,
        actions = actions,
        state = tabModel?.gridState ?: fallbackGrid,
        modifier = Modifier.fillMaxSize(),
        loadingMore = tabState?.loading == true || tabState?.loadingMore == true,
        onLoadMore = { tabModel?.loadMore() },
        header = {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Box(Modifier.fillMaxWidth().height(170.dp).padding(top = 16.dp).clip(RoundedCornerShape(18.dp)).background(p.surfaceHigh)) {
                        if (page.banner.isNotEmpty()) AsyncImage(
                            model = page.banner, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        )
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, p.bg.copy(alpha = 0.85f)))))
                        Row(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(
                                model = page.channel.avatar, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(84.dp).clip(CircleShape).background(p.surface),
                            )
                            Spacer(Modifier.width(18.dp))
                            Column {
                                Text(page.channel.name, color = p.text, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (page.channel.subscriberCount > 0) Text(
                                    "${Format.count(page.channel.subscriberCount)} Abonnenten", color = p.textSoft, style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (videos.isNotEmpty()) TvButton("Abspielen", icon = Icons.Filled.PlayArrow, primary = true, focusRequester = first) {
                            Nav.play(videos.first(), videos)
                        }
                        if (Profiles.signedIn && channelId != null) TvButton(
                            if (isSub) "Abonniert" else "Abonnieren",
                            icon = if (isSub) Icons.Filled.NotificationsActive else null,
                            selected = isSub,
                        ) {
                            scope.launch {
                                runCatching { AccountRepo.setSubscribed(page.channel.url, !isSub, page.channel) }
                                    .onSuccess { Toasts.show(if (isSub) "Abo beendet" else "Abonniert") }
                                    .onFailure { Toasts.show("Hat nicht geklappt: ${it.message ?: ""}") }
                            }
                        }
                        Spacer(Modifier.width(18.dp))
                        tabs.forEach { (i, t) ->
                            TvButton(t.label, selected = i == selected) { model.selectTab(i) }
                        }
                    }
                    tabState?.error?.let { Message("Konnte nicht geladen werden", it) }
                    if (tabState != null && !tabState.loading && tabState.error == null && items.isEmpty()) Message("Keine Einträge")
                }
            }
        },
    )
    AutoFocus(first, videos.isNotEmpty())
}
