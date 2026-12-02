package de.hutube.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.hutube.tv.data.VideoRef
import de.hutube.tv.player.PlayerManager

sealed interface Screen {
    data object Home : Screen
    data object Subs : Screen
    data object Search : Screen
    data object Shorts : Screen
    data object Library : Screen
    data object Settings : Screen
    data object Login : Screen
    data object ProfilePicker : Screen
    data class Channel(val url: String, val name: String) : Screen
    data class Playlist(val id: String, val title: String) : Screen
}

/** Einfache Navigation: ein Stapel von Bildschirmen + der Player darüber. */
object Nav {
    val stack = mutableStateListOf<Screen>(Screen.Home)
    var playerOpen by mutableStateOf(false)
        private set

    /** Nach dem Öffnen einer Seite den Fokus auf den Inhalt setzen. */
    var wantContentFocus by mutableStateOf(true)

    val current: Screen get() = stack.last()

    val topLevel = listOf(Screen.Search, Screen.Home, Screen.Subs, Screen.Shorts, Screen.Library, Screen.Settings)

    fun isTopLevel(s: Screen) = s in topLevel

    /** Hauptbereich wechseln (Menü links). */
    fun switchTo(s: Screen, focusContent: Boolean = false) {
        stack.clear()
        stack.add(s)
        wantContentFocus = focusContent
    }

    fun push(s: Screen) {
        if (stack.lastOrNull() == s) return
        stack.add(s)
        wantContentFocus = true
    }

    /** true, wenn etwas geschlossen wurde. */
    fun back(): Boolean {
        if (playerOpen) { closePlayer(); return true }
        if (stack.size > 1) { stack.removeAt(stack.size - 1); wantContentFocus = true; return true }
        if (stack.last() != Screen.Home) { switchTo(Screen.Home, focusContent = true); return true }
        return false
    }

    fun play(video: VideoRef, queue: List<VideoRef> = listOf(video), startMs: Long? = null) {
        PlayerManager.play(video, queue, queue.indexOfFirst { it.id == video.id }, startMs)
        playerOpen = true
    }

    fun closePlayer() {
        PlayerManager.stop()
        playerOpen = false
        wantContentFocus = true
    }
}
