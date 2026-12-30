package de.hutube.tv.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Profiles
import de.hutube.tv.config.Updater
import de.hutube.tv.data.ChannelRef
import de.hutube.tv.data.PlaylistRef
import de.hutube.tv.data.Store
import de.hutube.tv.data.VideoRef
import de.hutube.tv.data.YouTubeRepo
import de.hutube.tv.player.PlayerManager
import de.hutube.tv.ui.components.Choice
import de.hutube.tv.ui.components.ChoiceDialog
import de.hutube.tv.ui.components.ItemActions
import de.hutube.tv.ui.components.Toast
import de.hutube.tv.ui.screens.ChannelScreen
import de.hutube.tv.ui.screens.HomeScreen
import de.hutube.tv.ui.screens.LibraryScreen
import de.hutube.tv.ui.screens.LoginScreen
import de.hutube.tv.ui.screens.PlayerScreen
import de.hutube.tv.ui.screens.PlaylistScreen
import de.hutube.tv.ui.screens.ProfilePickerScreen
import de.hutube.tv.ui.screens.SearchScreen
import de.hutube.tv.ui.screens.SettingsScreen
import de.hutube.tv.ui.screens.ShortsScreen
import de.hutube.tv.ui.screens.SideMenu
import de.hutube.tv.ui.screens.SubscriptionsScreen
import de.hutube.tv.ui.screens.UpdateDialog
import de.hutube.tv.ui.theme.HuPlayTheme
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** Kurze Hinweise für die Oberfläche (z. B. "Zu Später ansehen hinzugefügt"). */
object Toasts {
    val flow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    fun show(text: String) { flow.tryEmit(text) }
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Mehrere Profile → beim Start fragen, wer schaut
        if (savedInstanceState == null && Profiles.profiles.value.size > 1 && Profiles.askOnStart) {
            Nav.switchTo(Screen.ProfilePicker, focusContent = true)
        }
        handleIntent(intent)
        setContent { Root() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Auch wenn die App lange im Hintergrund war: regelmäßig nach Updates schauen
        if (Store.settings.autoUpdateCheck) lifecycleScope.launch { runCatching { Updater.checkIfDue() } }
    }

    override fun onStop() {
        super.onStop()
        // Fernseher aus / andere App: anhalten und Position merken
        PlayerManager.pause()
        PlayerManager.saveCurrentPosition()
        Store.flushNow()
    }

    /** YouTube-Links aus anderen Apps (Teilen, Link öffnen). */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val text = when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return
        val url = Regex("https?://\\S+").find(text)?.value ?: return
        openYoutubeUrl(url)
    }

    private fun openYoutubeUrl(url: String) {
        val id = YouTubeRepo.idFromUrl(url)
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        if (id != null) {
            val t = uri?.getQueryParameter("t")?.removeSuffix("s")?.toLongOrNull()
            Nav.play(VideoRef(id, ""), startMs = t?.let { it * 1000 })
            return
        }
        uri?.getQueryParameter("list")?.let { Nav.push(Screen.Playlist(it, "")); return }
        val path = uri?.path ?: return
        if (path.startsWith("/@") || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/")) {
            Nav.push(Screen.Channel("https://www.youtube.com$path", ""))
        }
    }

    @Composable
    private fun Root() {
        val settings by Store.data.collectAsState()
        HuPlayTheme(settings.settings.theme) {
            val p = LocalPalette.current
            var menuFor by remember { mutableStateOf<VideoRef?>(null) }
            val actions = remember {
                object : ItemActions {
                    override fun onVideo(video: VideoRef, queue: List<VideoRef>) = Nav.play(video, queue.ifEmpty { listOf(video) })
                    override fun onVideoMenu(video: VideoRef) { menuFor = video }
                    override fun onChannel(channel: ChannelRef) = Nav.push(Screen.Channel(channel.url, channel.name))
                    override fun onPlaylist(playlist: PlaylistRef) = Nav.push(Screen.Playlist(playlist.id, playlist.title))
                }
            }

            BackHandler {
                if (!Nav.back()) finish()
            }

            Box(Modifier.fillMaxSize().background(p.bg)) {
                if (Nav.playerOpen) {
                    PlayerScreen(actions)
                } else {
                    val screen = Nav.current
                    val fullScreen = screen == Screen.Login || screen == Screen.ProfilePicker || screen == Screen.Shorts
                    Row(Modifier.fillMaxSize()) {
                        if (!fullScreen) SideMenu(Modifier.fillMaxHeight())
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            when (screen) {
                                Screen.Home -> HomeScreen(actions)
                                Screen.Subs -> SubscriptionsScreen(actions)
                                Screen.Search -> SearchScreen(actions)
                                Screen.Shorts -> ShortsScreen()
                                Screen.Library -> LibraryScreen(actions)
                                Screen.Settings -> SettingsScreen()
                                Screen.Login -> LoginScreen()
                                Screen.ProfilePicker -> ProfilePickerScreen()
                                is Screen.Channel -> ChannelScreen(screen, actions)
                                is Screen.Playlist -> PlaylistScreen(screen, actions)
                            }
                        }
                    }
                }

                ToastHost(Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
                UpdateDialog()
            }

            menuFor?.let { v -> VideoMenu(v, onDismiss = { menuFor = null }) }
        }
    }

    @Composable
    private fun ToastHost(modifier: Modifier) {
        var text by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(Unit) {
            launch { PlayerManager.events.collect { text = it } }
            Toasts.flow.collect { text = it }
        }
        LaunchedEffect(text) {
            if (text != null) { delay(3200); text = null }
        }
        AnimatedVisibility(visible = text != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
            Toast(text ?: "")
        }
    }

    /** Menü zu einem Video (OK lange drücken oder Menü-Taste). */
    @Composable
    private fun VideoMenu(video: VideoRef, onDismiss: () -> Unit) {
        val choices = buildList {
            add(Choice("Abspielen", icon = Icons.Filled.PlayArrow) { Nav.play(video) })
            if (Profiles.signedIn) add(Choice("Später ansehen", icon = Icons.Filled.WatchLater) {
                lifecycleScope.launch {
                    runCatching { AccountRepo.addToPlaylist("WL", video.id) }
                        .onSuccess { Toasts.show("Zu „Später ansehen“ hinzugefügt") }
                        .onFailure { Toasts.show("Konnte nicht hinzugefügt werden") }
                }
            })
            if (video.uploaderUrl.isNotEmpty()) add(Choice("Kanal öffnen: ${video.uploader}", icon = Icons.Filled.AccountCircle) {
                Nav.push(Screen.Channel(video.uploaderUrl, video.uploader))
            })
        }
        ChoiceDialog(video.title, choices, onDismiss)
    }
}
