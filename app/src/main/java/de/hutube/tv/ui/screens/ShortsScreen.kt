package de.hutube.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.hutube.tv.data.Store
import de.hutube.tv.player.Captions
import de.hutube.tv.player.PlayerManager
import de.hutube.tv.ui.Format
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.ShortsModel
import de.hutube.tv.ui.components.Message
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.delay

/** Shorts: hochkant, mit Hoch/Runter zum nächsten Short, läuft in Schleife. */
@Composable
fun ShortsScreen() {
    val p = LocalPalette.current
    val items by ShortsModel.items.collectAsState()
    val loading by ShortsModel.loading.collectAsState()
    val now by PlayerManager.now.collectAsState()
    val index by PlayerManager.index.collectAsState()
    val progress by PlayerManager.progress.collectAsState()
    val cues by PlayerManager.cues.collectAsState()
    val data by Store.data.collectAsState()
    val root = remember { FocusRequester() }

    LaunchedEffect(Unit) { ShortsModel.load() }
    LaunchedEffect(items) {
        if (items.isNotEmpty() && now == null) {
            PlayerManager.setLoop(true)
            PlayerManager.play(items.first(), items, 0)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            PlayerManager.setLoop(false)
            PlayerManager.stop()
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(root)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionDown, Key.MediaNext, Key.ChannelDown -> {
                        if (index < items.size - 1) PlayerManager.playAt(index + 1); true
                    }
                    Key.DirectionUp, Key.MediaPrevious, Key.ChannelUp -> {
                        if (index > 0) PlayerManager.playAt(index - 1); true
                    }
                    Key.DirectionCenter, Key.Enter, Key.MediaPlayPause -> { PlayerManager.togglePlay(); true }
                    Key.DirectionLeft -> { Nav.switchTo(Screen.Home, focusContent = true); true }
                    Key.DirectionRight -> {
                        val v = now?.video
                        if (v != null && v.uploaderUrl.isNotEmpty()) Nav.push(Screen.Channel(v.uploaderUrl, v.uploader))
                        true
                    }
                    else -> false
                }
            }
            .focusable()
    ) {
        if (items.isEmpty()) {
            if (loading) CircularProgressIndicator(color = p.accent, modifier = Modifier.align(Alignment.Center))
            else Message("Keine Shorts gefunden", "Zurück-Taste, um zur Startseite zu gehen.", Modifier.align(Alignment.Center))
        } else {
        VideoSurface(Modifier.fillMaxSize())
        CaptionText(Captions.at(cues, progress.positionMs), data.settings.subtitleLarge, Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp))
        if (now?.loading == true || progress.buffering) CircularProgressIndicator(color = p.accent, modifier = Modifier.align(Alignment.Center))

        now?.let { np ->
            Column(Modifier.align(Alignment.BottomStart).padding(48.dp).width(420.dp)) {
                Text(np.details?.title ?: np.video.title, color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                Text(np.details?.uploader ?: np.video.uploader, color = p.textSoft, style = MaterialTheme.typography.titleMedium)
                np.details?.likeCount?.takeIf { it >= 0 }?.let {
                    Text("👍 ${Format.count(it)}", color = p.textSoft, style = MaterialTheme.typography.bodyMedium)
                }
                np.error?.let { Text(it, color = Color(0xFFFF6B6B), style = MaterialTheme.typography.bodyMedium) }
            }
        }
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.KeyboardArrowUp, null, tint = Color.White.copy(alpha = if (index > 0) 0.8f else 0.25f), modifier = Modifier.size(48.dp))
            Text("${index + 1} / ${items.size}", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(12.dp))
            Text("→ Kanal\n← Startseite", color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.labelSmall)
        }
        }
    }
    LaunchedEffect(Unit) {
        delay(120)
        runCatching { root.requestFocus() }
    }
}
