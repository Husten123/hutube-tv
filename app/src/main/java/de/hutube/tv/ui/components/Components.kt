package de.hutube.tv.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.hutube.tv.data.ChannelRef
import de.hutube.tv.data.Item
import de.hutube.tv.data.PlaylistRef
import de.hutube.tv.data.Shelf
import de.hutube.tv.data.Store
import de.hutube.tv.data.VideoRef
import de.hutube.tv.ui.Format
import de.hutube.tv.ui.theme.LocalPalette

/**
 * Grundbaustein fürs TV: ein Element, das mit der Fernbedienung angesteuert wird.
 * Markiert = etwas größer, roter Rand (bei Neon mit Glühen).
 * OK = [onClick], OK lange drücken oder Menü-Taste = [onLongClick].
 */
@Composable
fun TvFocusable(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    scale: Float = 1.06f,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val p = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, label = "focusScale")
    val interaction = remember { MutableInteractionSource() }
    val glowMod = if (focused && p.glow) Modifier.shadow(16.dp, shape, clip = false, ambientColor = p.accent, spotColor = p.accent) else Modifier
    val borderMod = if (focused) Modifier.border(3.dp, p.accent, shape) else Modifier
    Box(
        modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged {
                if (focused != it.isFocused) {
                    focused = it.isFocused
                    onFocusChange?.invoke(it.isFocused)
                    if (it.isFocused) onFocused?.invoke()
                }
            }
            .onKeyEvent {
                if (onLongClick != null && it.type == KeyEventType.KeyUp && it.key == Key.Menu) {
                    onLongClick(); true
                } else false
            }
            .graphicsLayer { scaleX = s; scaleY = s }
            .then(glowMod)
            .clip(shape)
            .then(borderMod)
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
    ) { content(focused) }
}

/** Knopf mit Text und optionalem Symbol. */
@Composable
fun TvButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    TvFocusable(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        scale = 1.08f,
        focusRequester = focusRequester,
        onFocused = onFocused,
        onClick = onClick,
    ) { focused ->
        val bg = when {
            focused -> p.accent
            primary || selected -> p.accent.copy(alpha = 0.35f)
            else -> p.surfaceHigh
        }
        Row(
            Modifier.background(bg).padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = if (focused) Color.White else p.text, modifier = Modifier.size(22.dp))
                if (text.isNotEmpty()) Spacer(Modifier.width(8.dp))
            }
            if (text.isNotEmpty()) Text(
                text,
                color = if (focused) Color.White else p.text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

/** Runder Knopf nur mit Symbol (z. B. im Player). */
@Composable
fun TvIconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier.width(84.dp)) {
        var focused by remember { mutableStateOf(false) }
        TvFocusable(
            shape = CircleShape,
            scale = 1.12f,
            focusRequester = focusRequester,
            onFocused = onFocused,
            onFocusChange = { focused = it },
            onClick = onClick,
        ) { f ->
            Box(
                Modifier.size(56.dp).background(if (f) p.accent else if (active) p.accent.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, label, tint = Color.White, modifier = Modifier.size(28.dp)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            color = if (focused) p.text else p.textSoft,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ------------------------------------------------------------------ Karten

private val CARD_W = 300.dp

@Composable
fun VideoCard(
    video: VideoRef,
    modifier: Modifier = Modifier,
    width: Dp = CARD_W,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val local = remember(video.id) { Store.positionFor(video.id) }
    val progress = when {
        local != null && !local.finished && local.positionMs > 0 -> local.progress
        local?.finished == true -> 1f
        video.watchedPercent > 0 -> video.watchedPercent / 100f
        else -> 0f
    }
    var focused by remember { mutableStateOf(false) }
    Column(modifier.width(width)) {
        TvFocusable(
            focusRequester = focusRequester,
            onFocused = onFocused,
            onFocusChange = { focused = it },
            onLongClick = onLongClick,
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
        ) {
            Box(Modifier.fillMaxSize().background(p.surfaceHigh)) {
                AsyncImage(
                    model = video.thumbOrDefault,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                val badge = when {
                    video.isLive -> "LIVE"
                    video.isShort -> "SHORT"
                    else -> Format.duration(video.durationSec)
                }
                if (badge.isNotEmpty()) {
                    Text(
                        badge,
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (video.isLive) p.accent else Color.Black.copy(alpha = 0.75f))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                if (progress > 0f) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.White.copy(alpha = 0.3f))) {
                        Box(Modifier.fillMaxWidth(progress).height(5.dp).background(p.accent))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            video.title,
            color = if (focused) p.text else p.text.copy(alpha = 0.9f),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = Format.subtitle(video.uploader, video.viewCount, video.uploadDate)
        if (sub.isNotEmpty()) Text(
            sub,
            color = p.textSoft,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ChannelCard(
    channel: ChannelRef,
    modifier: Modifier = Modifier,
    size: Dp = 150.dp,
    badge: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Column(modifier.width(size + 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            TvFocusable(
                shape = CircleShape,
                scale = 1.1f,
                focusRequester = focusRequester,
                onFocused = onFocused,
                onClick = onClick,
                modifier = Modifier.size(size),
            ) {
                Box(Modifier.fillMaxSize().background(p.surfaceHigh), contentAlignment = Alignment.Center) {
                    if (channel.avatar.isNotEmpty()) AsyncImage(
                        model = channel.avatar,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    ) else Text(channel.name.take(1).uppercase(), color = p.text, style = MaterialTheme.typography.headlineMedium)
                }
            }
            if (badge) Box(
                Modifier.align(Alignment.TopEnd).offset((-6).dp, 6.dp).size(16.dp).clip(CircleShape).background(Color(0xFF3EA6FF))
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            channel.name,
            color = p.text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (channel.subscriberCount > 0) Text(
            "${Format.count(channel.subscriberCount)} Abos",
            color = p.textSoft,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
fun PlaylistCard(
    playlist: PlaylistRef,
    modifier: Modifier = Modifier,
    width: Dp = CARD_W,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Column(modifier.width(width)) {
        Box {
            // Stapel-Effekt wie in HuTube
            Box(
                Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(8.dp)
                    .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                    .background(p.line)
            )
            TvFocusable(
                focusRequester = focusRequester,
                onFocused = onFocused,
                onClick = onClick,
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().aspectRatio(16f / 9f),
            ) {
                Box(Modifier.fillMaxSize().background(p.surfaceHigh)) {
                    if (playlist.thumbnail.isNotEmpty()) AsyncImage(
                        model = playlist.thumbnail,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Row(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.PlaylistPlay, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        if (playlist.count.isNotEmpty()) {
                            Spacer(Modifier.width(4.dp))
                            Text(playlist.count, color = Color.White, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(playlist.title, color = p.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Passende Karte für einen Eintrag. */
@Composable
fun ItemCard(
    item: Item,
    actions: ItemActions,
    modifier: Modifier = Modifier,
    width: Dp = CARD_W,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    queue: List<VideoRef> = emptyList(),
) {
    when (item) {
        is Item.Video -> VideoCard(
            item.video, modifier, width, focusRequester, onFocused,
            onLongClick = { actions.onVideoMenu(item.video) },
            onClick = { actions.onVideo(item.video, queue) },
        )
        is Item.Channel -> ChannelCard(
            item.channel, modifier, size = (width * 0.5f).coerceAtMost(150.dp),
            focusRequester = focusRequester, onFocused = onFocused,
            onClick = { actions.onChannel(item.channel) },
        )
        is Item.Playlist -> PlaylistCard(
            item.playlist, modifier, width, focusRequester, onFocused,
            onClick = { actions.onPlaylist(item.playlist) },
        )
    }
}

/** Was beim Auswählen eines Eintrags passiert (kommt aus der Hauptansicht). */
interface ItemActions {
    fun onVideo(video: VideoRef, queue: List<VideoRef>)
    fun onVideoMenu(video: VideoRef)
    fun onChannel(channel: ChannelRef)
    fun onPlaylist(playlist: PlaylistRef)
}

/** Eine waagerechte Reihe mit Titel. */
@Composable
fun ShelfRow(
    shelf: Shelf,
    actions: ItemActions,
    modifier: Modifier = Modifier,
    firstFocus: FocusRequester? = null,
    onLoadMore: (() -> Unit)? = null,
    onItemFocused: ((Item) -> Unit)? = null,
) {
    val p = LocalPalette.current
    val state = rememberLazyListState()
    val queue = remember(shelf.items) { shelf.items.filterIsInstance<Item.Video>().map { it.video } }
    Column(modifier) {
        if (shelf.title.isNotEmpty()) Text(
            shelf.title,
            color = p.text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 48.dp, bottom = 12.dp),
        )
        LazyRow(
            state = state,
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            itemsIndexed(shelf.items, key = { _, it -> it.key }) { i, item ->
                ItemCard(
                    item = item,
                    actions = actions,
                    focusRequester = if (i == 0) firstFocus else null,
                    queue = queue,
                    onFocused = {
                        onItemFocused?.invoke(item)
                        if (onLoadMore != null && i >= shelf.items.size - 4) onLoadMore()
                    },
                )
            }
        }
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = LocalPalette.current.accent)
    }
}

@Composable
fun Message(
    title: String,
    text: String = "",
    modifier: Modifier = Modifier,
    buttonText: String? = null,
    focusRequester: FocusRequester? = null,
    onButton: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = p.text, style = MaterialTheme.typography.headlineSmall)
        if (text.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(text, color = p.textSoft, style = MaterialTheme.typography.bodyLarge)
        }
        if (buttonText != null && onButton != null) {
            Spacer(Modifier.height(20.dp))
            TvButton(buttonText, focusRequester = focusRequester, primary = true, onClick = onButton)
        }
    }
}

/** Überschrift einer Seite. */
@Composable
fun ScreenTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        color = LocalPalette.current.text,
        style = MaterialTheme.typography.headlineMedium,
        modifier = modifier.padding(start = 48.dp, top = 32.dp, bottom = 12.dp),
    )
}
