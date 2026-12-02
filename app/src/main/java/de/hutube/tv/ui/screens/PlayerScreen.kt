package de.hutube.tv.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import de.hutube.tv.account.AccountRepo
import de.hutube.tv.account.Dislikes
import de.hutube.tv.account.LikeStatus
import de.hutube.tv.account.Profiles
import de.hutube.tv.account.Votes
import de.hutube.tv.data.ChannelRef
import de.hutube.tv.data.Item
import de.hutube.tv.data.Store
import de.hutube.tv.data.VideoRef
import de.hutube.tv.player.Captions
import de.hutube.tv.player.NowPlaying
import de.hutube.tv.player.PlayerManager
import de.hutube.tv.ui.Format
import de.hutube.tv.ui.Nav
import de.hutube.tv.ui.Screen
import de.hutube.tv.ui.Toasts
import de.hutube.tv.ui.components.Choice
import de.hutube.tv.ui.components.ChoiceDialog
import de.hutube.tv.ui.components.ItemActions
import de.hutube.tv.ui.components.TvButton
import de.hutube.tv.ui.components.TvFocusable
import de.hutube.tv.ui.components.TvIconButton
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.comments.CommentsInfo

private enum class Overlay { NONE, CONTROLS, DETAILS }

/** Konto-Status zum laufenden Video. */
private data class AccState(val like: LikeStatus = LikeStatus.NONE, val subscribed: Boolean? = null, val inWl: Boolean = false)

@Composable
fun PlayerScreen(actions: ItemActions) {
    val p = LocalPalette.current
    val now by PlayerManager.now.collectAsState()
    val progress by PlayerManager.progress.collectAsState()
    val cues by PlayerManager.cues.collectAsState()
    val sponsor by PlayerManager.sponsorPrompt.collectAsState()
    val data by Store.data.collectAsState()
    val scope = rememberCoroutineScope()

    var overlay by remember { mutableStateOf(Overlay.NONE) }
    var pendingSeek by remember { mutableStateOf<Long?>(null) }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    var lastKey by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dialog by remember { mutableStateOf<Pair<String, List<Choice>>?>(null) }
    var acc by remember { mutableStateOf(AccState()) }
    var votes by remember { mutableStateOf<Votes?>(null) }

    val root = remember { FocusRequester() }
    val controlsFirst = remember { FocusRequester() }
    val detailsFirst = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }

    val np = now ?: return
    val video = np.video

    // Konto-Status und Dislikes laden
    LaunchedEffect(video.id, Profiles.signedIn) {
        acc = AccState()
        votes = null
        votes = runCatching { Dislikes.votes(video.id) }.getOrNull()
        if (Profiles.signedIn) {
            val st = runCatching { AccountRepo.videoState(video.id, video.uploaderUrl) }.getOrNull()
            val wl = runCatching { AccountRepo.inWatchLater(video.id) }.getOrDefault(false)
            acc = AccState(st?.like ?: LikeStatus.NONE, st?.subscribed, wl)
        }
    }

    // Spulen: Ziel sammeln, kurz nach der letzten Taste wirklich springen
    fun seekStep(dir: Int, repeat: Int) {
        val d = progress.durationMs
        val step = when {
            repeat < 3 -> 10_000L
            repeat < 10 -> 20_000L
            repeat < 25 -> 45_000L
            else -> 90_000L
        }
        val base = pendingSeek ?: progress.positionMs
        val target = (base + dir * step).let { if (d > 0) it.coerceIn(0, d - 1000) else it.coerceAtLeast(0) }
        pendingSeek = target
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(750)
            PlayerManager.seekTo(target)
            delay(300)
            pendingSeek = null
        }
    }

    fun handleRootKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val repeat = e.nativeKeyEvent.repeatCount
        return when (e.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (repeat > 0) return true
                if (sponsor != null) PlayerManager.skipSponsor()
                else { PlayerManager.togglePlay(); overlay = Overlay.CONTROLS }
                true
            }
            Key.DirectionLeft -> { seekStep(-1, repeat); true }
            Key.DirectionRight -> { seekStep(1, repeat); true }
            Key.DirectionUp -> { overlay = Overlay.DETAILS; true }
            Key.DirectionDown -> { overlay = Overlay.CONTROLS; true }
            else -> false
        }
    }

    // Medientasten funktionieren immer
    fun handleMediaKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        return when (e.key) {
            Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> { PlayerManager.togglePlay(); true }
            Key.MediaFastForward -> { seekStep(1, e.nativeKeyEvent.repeatCount); true }
            Key.MediaRewind -> { seekStep(-1, e.nativeKeyEvent.repeatCount); true }
            Key.MediaNext -> { PlayerManager.next(); true }
            Key.MediaPrevious -> { PlayerManager.previous(); true }
            else -> false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent {
                lastKey = System.currentTimeMillis()
                handleMediaKey(it)
            }
    ) {
        VideoSurface(Modifier.fillMaxSize())

        // Vorschaubild, solange das Video lädt
        if (np.loading && progress.positionMs == 0L) {
            AsyncImage(model = video.thumbOrDefault, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        if (np.loading || (progress.buffering && np.error == null)) {
            CircularProgressIndicator(color = p.accent, modifier = Modifier.align(Alignment.Center).size(64.dp))
        }

        // Unsichtbares Element, das im Normalzustand die Tasten bekommt
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(root)
                .onKeyEvent { if (overlay == Overlay.NONE) handleRootKey(it) else false }
                .focusable(enabled = overlay == Overlay.NONE && np.error == null)
        )

        // Untertitel
        val captionText = Captions.at(cues, progress.positionMs)
        CaptionText(
            captionText,
            data.settings.subtitleLarge,
            Modifier.align(Alignment.BottomCenter).padding(bottom = if (overlay == Overlay.CONTROLS) 260.dp else 54.dp, start = 80.dp, end = 80.dp),
        )

        // Sponsor-Hinweis
        sponsor?.let { s ->
            Text(
                "${de.hutube.tv.account.SponsorBlock.CATEGORY_LABELS[s.category] ?: "Abschnitt"} – OK zum Überspringen",
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 120.dp)
                    .clip(RoundedCornerShape(50)).background(p.accent).padding(horizontal = 22.dp, vertical = 12.dp),
            )
        }

        // Spulen ohne Bedienleiste: nur Balken + Vorschaubild
        val seekTarget = pendingSeek
        if (seekTarget != null && overlay == Overlay.NONE) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .padding(horizontal = 64.dp, vertical = 36.dp),
            ) {
                SeekInfo(np, seekTarget, progress.durationMs, progress.bufferedMs, focused = true)
            }
        }

        // Fehler
        np.error?.let { err ->
            Column(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(22.dp)).background(p.surface.copy(alpha = 0.95f)).padding(36.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Wiedergabe nicht möglich", color = p.text, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(10.dp))
                Text(err, color = p.textSoft, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(560.dp))
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    TvButton("Erneut versuchen", primary = true, focusRequester = errorFocus) { PlayerManager.retry() }
                    if (PlayerManager.hasNext()) TvButton("Nächstes Video") { PlayerManager.next() }
                    TvButton("Zurück") { Nav.closePlayer() }
                }
            }
            LaunchedEffect(err) {
                delay(100)
                runCatching { errorFocus.requestFocus() }
            }
        }

        // Bedienleiste
        AnimatedVisibility(
            visible = overlay == Overlay.CONTROLS,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Controls(
                np = np,
                acc = acc,
                votes = votes,
                pendingSeek = pendingSeek,
                first = controlsFirst,
                onSeekKey = { dir, rep -> seekStep(dir, rep) },
                onDialog = { dialog = it },
                onAcc = { acc = it },
                onDetails = { overlay = Overlay.DETAILS },
                onChannel = {
                    Nav.closePlayer()
                    Nav.push(Screen.Channel(video.uploaderUrl, video.uploader))
                },
            )
        }

        // Details (Beschreibung, Kommentare, ähnliche Videos)
        if (overlay == Overlay.DETAILS) {
            Details(np, acc, votes, detailsFirst, actions, onAcc = { acc = it }, onClose = { overlay = Overlay.NONE })
        }
    }

    dialog?.let { (t, c) -> ChoiceDialog(t, c) { dialog = null } }

    // Fokus je nach Ansicht
    LaunchedEffect(overlay, np.error) {
        delay(80)
        if (np.error != null && overlay == Overlay.NONE) return@LaunchedEffect
        runCatching {
            when (overlay) {
                Overlay.NONE -> root.requestFocus()
                Overlay.CONTROLS -> controlsFirst.requestFocus()
                Overlay.DETAILS -> detailsFirst.requestFocus()
            }
        }
    }
    // Bedienleiste blendet sich nach ein paar Sekunden aus (wenn das Video läuft)
    LaunchedEffect(overlay, lastKey, progress.playing, dialog) {
        if (overlay == Overlay.CONTROLS && progress.playing && dialog == null) {
            delay(6000)
            if (System.currentTimeMillis() - lastKey >= 5900) overlay = Overlay.NONE
        }
    }
    // Zurück-Taste: erst Overlay schließen, dann Player
    androidx.activity.compose.BackHandler(enabled = overlay != Overlay.NONE) { overlay = Overlay.NONE }
}

@Composable
private fun SeekInfo(np: NowPlaying, positionMs: Long, durationMs: Long, bufferedMs: Long, focused: Boolean) {
    val p = LocalPalette.current
    val sb = np.streams?.storyboard
    val chapters = np.streams?.chapters ?: emptyList()
    val chapter = chapters.lastOrNull { it.startMs <= positionMs }
    Column(Modifier.fillMaxWidth()) {
        if (sb != null && durationMs > 0) {
            val frac = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
            Row(Modifier.fillMaxWidth()) {
                Spacer(Modifier.fillMaxWidth(frac * 0.82f))
                Column {
                    StoryboardThumb(sb, positionMs, 240.dp)
                    if (chapter != null) Text(chapter.title, color = Color.White, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.width(240.dp).padding(top = 4.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        ProgressBar(positionMs, durationMs, bufferedMs, chapters.map { it.startMs }, focused = focused)
        Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text(Format.durationMs(positionMs), color = p.text, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            if (np.video.isLive) Text("LIVE", color = p.accentBright, style = MaterialTheme.typography.titleMedium)
            else Text(Format.durationMs(durationMs), color = p.textSoft, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Controls(
    np: NowPlaying,
    acc: AccState,
    votes: Votes?,
    pendingSeek: Long?,
    first: FocusRequester,
    onSeekKey: (Int, Int) -> Unit,
    onDialog: (Pair<String, List<Choice>>) -> Unit,
    onAcc: (AccState) -> Unit,
    onDetails: () -> Unit,
    onChannel: () -> Unit,
) {
    val p = LocalPalette.current
    val progress by PlayerManager.progress.collectAsState()
    val speed by PlayerManager.speed.collectAsState()
    val sleepAt by PlayerManager.sleepAt.collectAsState()
    val queue by PlayerManager.queue.collectAsState()
    val qIndex by PlayerManager.index.collectAsState()
    val scope = rememberCoroutineScope()
    val video = np.video
    var barFocused by remember { mutableStateOf(false) }
    val settings = Store.settings

    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.6f), Color.Black.copy(alpha = 0.92f))))
            .padding(start = 64.dp, end = 64.dp, top = 80.dp, bottom = 30.dp),
    ) {
        Text(np.details?.title ?: video.title, color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(np.details?.uploader ?: video.uploader, Format.views(np.details?.viewCount ?: video.viewCount),
                np.streams?.source?.takeIf { it != "NewPipe" } ?: "").filter { it.isNotBlank() }.joinToString(" · "),
            color = p.textSoft, style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(16.dp))
        // Fortschrittsbalken: markieren und mit links/rechts spulen
        Box(
            Modifier
                .onFocusChanged { barFocused = it.isFocused }
                .onKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) {
                        onSeekKey(if (e.key == Key.DirectionLeft) -1 else 1, e.nativeKeyEvent.repeatCount); true
                    } else if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionCenter || e.key == Key.Enter)) {
                        PlayerManager.togglePlay(); true
                    } else false
                }
                .focusable()
        ) {
            SeekInfo(np, pendingSeek ?: progress.positionMs, progress.durationMs, progress.bufferedMs, focused = barFocused)
        }
        Spacer(Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            item {
                TvIconButton(if (progress.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (progress.playing) "Pause" else "Abspielen",
                    focusRequester = first) { PlayerManager.togglePlay() }
            }
            item { TvIconButton(Icons.Filled.SkipPrevious, "Zurück") { PlayerManager.previous() } }
            item { TvIconButton(Icons.Filled.SkipNext, "Weiter") { PlayerManager.next() } }
            item {
                TvIconButton(Icons.Filled.HighQuality, np.selection?.height?.takeIf { it > 0 }?.let { "${it}p" } ?: "Qualität") {
                    onDialog("Qualität" to np.heights.sortedDescending().map { h ->
                        Choice("${h}p", selected = h == np.selection?.height) { PlayerManager.setQuality(h) }
                    })
                }
            }
            item {
                TvIconButton(Icons.Filled.ClosedCaption, if (np.subtitle != null) "Untertitel an" else "Untertitel", active = np.subtitle != null) {
                    val subs = np.streams?.subtitles ?: emptyList()
                    val choices = mutableListOf(Choice("Aus", selected = np.subtitle == null) { PlayerManager.setSubtitle(null) })
                    subs.sortedBy { it.auto }.forEach { s ->
                        choices += Choice(s.name + if (s.auto) " (automatisch)" else "", selected = np.subtitle == s && !np.translated) {
                            PlayerManager.setSubtitle(s)
                        }
                    }
                    val base = subs.firstOrNull { !it.auto } ?: subs.firstOrNull()
                    if (base != null && subs.none { it.lang.startsWith("de") }) {
                        choices += Choice("Deutsch (automatisch übersetzt)", selected = np.translated) { PlayerManager.setSubtitle(base, translate = true) }
                    }
                    onDialog("Untertitel" to choices)
                }
            }
            item {
                TvIconButton(Icons.Filled.Speed, if (speed == 1f) "Tempo" else "${speed}x", active = speed != 1f) {
                    onDialog("Wiedergabegeschwindigkeit" to listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f).map { s ->
                        Choice(if (s == 1f) "Normal" else "${s}x", selected = s == speed) { PlayerManager.setSpeed(s) }
                    })
                }
            }
            val chapters = np.streams?.chapters ?: emptyList()
            if (chapters.isNotEmpty()) item {
                TvIconButton(Icons.Filled.FormatListBulleted, "Kapitel") {
                    val cur = chapters.lastOrNull { it.startMs <= progress.positionMs }
                    onDialog("Kapitel" to chapters.map { c ->
                        Choice(c.title.ifBlank { "Kapitel" }, selected = c == cur, detail = Format.durationMs(c.startMs)) { PlayerManager.seekTo(c.startMs) }
                    })
                }
            }
            item {
                TvIconButton(Icons.Filled.Bedtime, sleepAt?.let { "${((it - System.currentTimeMillis()) / 60_000) + 1} Min." } ?: "Sleep-Timer",
                    active = sleepAt != null) {
                    onDialog("Sleep-Timer" to listOf(0, 15, 30, 45, 60, 90, 120).map { m ->
                        Choice(if (m == 0) "Aus" else "$m Minuten", selected = (m == 0 && sleepAt == null)) { PlayerManager.setSleep(m) }
                    })
                }
            }
            if (queue.size > 1) item {
                TvIconButton(Icons.Filled.PlaylistPlay, "Warteschlange") {
                    onDialog("Warteschlange" to queue.mapIndexed { i, v ->
                        Choice(v.title.ifBlank { v.id }, selected = i == qIndex, detail = v.uploader) { PlayerManager.playAt(i) }
                    })
                }
            }
            if (Profiles.signedIn) {
                item {
                    TvIconButton(
                        if (acc.like == LikeStatus.LIKE) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                        votes?.likes?.takeIf { it >= 0 }?.let { Format.count(it) } ?: "Mag ich",
                        active = acc.like == LikeStatus.LIKE,
                    ) { rate(scope, video.id, acc, LikeStatus.LIKE, onAcc) }
                }
                item {
                    TvIconButton(
                        if (acc.like == LikeStatus.DISLIKE) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown,
                        if (settings.showDislikes) votes?.dislikes?.let { Format.count(it) } ?: "Mag ich nicht" else "Mag ich nicht",
                        active = acc.like == LikeStatus.DISLIKE,
                    ) { rate(scope, video.id, acc, LikeStatus.DISLIKE, onAcc) }
                }
                item {
                    TvIconButton(if (acc.inWl) Icons.Filled.WatchLater else Icons.Outlined.WatchLater, "Später ansehen", active = acc.inWl) {
                        toggleWl(scope, video.id, acc, onAcc)
                    }
                }
                if (video.uploaderUrl.isNotEmpty()) item {
                    TvIconButton(
                        if (acc.subscribed == true) Icons.Filled.NotificationsActive else Icons.Filled.Subscriptions,
                        if (acc.subscribed == true) "Abonniert" else "Abonnieren",
                        active = acc.subscribed == true,
                    ) {
                        toggleSub(scope, video, np.details?.uploaderAvatar ?: "", acc, onAcc)
                    }
                }
            } else if (settings.showDislikes && votes != null) {
                item { TvIconButton(Icons.Outlined.ThumbUp, Format.count(votes.likes)) {} }
                item { TvIconButton(Icons.Outlined.ThumbDown, Format.count(votes.dislikes)) {} }
            }
            if (video.uploaderUrl.isNotEmpty()) item { TvIconButton(Icons.Filled.AccountCircle, "Kanal") { onChannel() } }
            item { TvIconButton(Icons.Filled.Info, "Details") { onDetails() } }
        }
    }
}

private fun rate(scope: kotlinx.coroutines.CoroutineScope, id: String, acc: AccState, target: LikeStatus, onAcc: (AccState) -> Unit) {
    val new = if (acc.like == target) LikeStatus.NONE else target
    val old = acc.like
    onAcc(acc.copy(like = new))
    scope.launch {
        runCatching {
            if (old != LikeStatus.NONE && new != LikeStatus.NONE) AccountRepo.rate(id, LikeStatus.NONE, old)
            AccountRepo.rate(id, new, old)
        }.onFailure {
            onAcc(acc.copy(like = old))
            Toasts.show("Bewertung fehlgeschlagen")
        }
    }
}

private fun toggleWl(scope: kotlinx.coroutines.CoroutineScope, id: String, acc: AccState, onAcc: (AccState) -> Unit) {
    val add = !acc.inWl
    onAcc(acc.copy(inWl = add))
    scope.launch {
        runCatching { if (add) AccountRepo.addToPlaylist("WL", id) else AccountRepo.removeFromPlaylist("WL", id) }
            .onSuccess { Toasts.show(if (add) "Zu „Später ansehen“ hinzugefügt" else "Aus „Später ansehen“ entfernt") }
            .onFailure { onAcc(acc); Toasts.show("Hat nicht geklappt") }
    }
}

private fun toggleSub(scope: kotlinx.coroutines.CoroutineScope, video: VideoRef, avatar: String, acc: AccState, onAcc: (AccState) -> Unit) {
    val sub = acc.subscribed != true
    onAcc(acc.copy(subscribed = sub))
    scope.launch {
        runCatching { AccountRepo.setSubscribed(video.uploaderUrl, sub, ChannelRef(video.uploaderUrl, video.uploader, avatar)) }
            .onSuccess { Toasts.show(if (sub) "Abonniert" else "Abo beendet") }
            .onFailure { onAcc(acc); Toasts.show("Hat nicht geklappt") }
    }
}

// ------------------------------------------------------------------ Details

private data class CommentUi(val author: String, val avatar: String, val text: String, val likes: Int, val date: String, val replies: Int)

@Composable
private fun Details(
    np: NowPlaying,
    acc: AccState,
    votes: Votes?,
    first: FocusRequester,
    actions: ItemActions,
    onAcc: (AccState) -> Unit,
    onClose: () -> Unit,
) {
    val p = LocalPalette.current
    val video = np.video
    val d = np.details
    val scope = rememberCoroutineScope()
    val progress by PlayerManager.progress.collectAsState()
    var comments by remember(video.id) { mutableStateOf<List<CommentUi>?>(null) }
    var commentsPage by remember(video.id) { mutableStateOf<org.schabi.newpipe.extractor.Page?>(null) }
    var commentsLoading by remember(video.id) { mutableStateOf(false) }
    var commentsError by remember(video.id) { mutableStateOf<String?>(null) }
    val settings = Store.settings

    fun mapComment(c: org.schabi.newpipe.extractor.comments.CommentsInfoItem) = CommentUi(
        author = c.uploaderName ?: "",
        avatar = de.hutube.tv.data.YouTubeRepo.pickImage(c.uploaderAvatars, true),
        text = DescLinks.plain(c.commentText?.content ?: ""),
        likes = c.likeCount,
        date = Format.relativeDe(c.textualUploadDate ?: ""),
        replies = c.replyCount,
    )

    fun loadComments() {
        if (commentsLoading) return
        commentsLoading = true
        commentsError = null
        scope.launch {
            runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val page = commentsPage
                    if (page == null) {
                        val info = CommentsInfo.getInfo(ServiceList.YouTube, video.url)
                        Pair(info.relatedItems.map { mapComment(it) }, if (info.hasNextPage()) info.nextPage else null)
                    } else {
                        val more = CommentsInfo.getMoreItems(ServiceList.YouTube, video.url, page)
                        Pair(more.items.map { mapComment(it) }, if (more.hasNextPage()) more.nextPage else null)
                    }
                }
            }.onSuccess { (list, next) ->
                comments = (comments ?: emptyList()) + list
                commentsPage = next
            }.onFailure { commentsError = "Kommentare konnten nicht geladen werden." }
            commentsLoading = false
        }
    }

    val chips = remember(video.id, d?.descriptionHtml) { DescLinks.chips(d?.descriptionHtml ?: "", video.id, progress.durationMs) }
    val paragraphs = remember(video.id, d?.descriptionHtml) {
        DescLinks.plain(d?.descriptionHtml ?: "").split(Regex("\n\\s*\n")).map { it.trim() }.filter { it.isNotEmpty() }
    }
    val related = np.related.filterIsInstance<Item.Video>().map { it.video }.filter { settings.showShorts || !it.isShort }

    Row(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.9f)).padding(start = 56.dp, end = 40.dp, top = 36.dp)) {
        LazyColumn(Modifier.weight(1.35f), contentPadding = PaddingValues(bottom = 48.dp, end = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(d?.title ?: video.title, color = p.text, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(6.dp))
                Text(
                    listOf(
                        Format.views(d?.viewCount ?: video.viewCount),
                        Format.date(d?.uploadDate ?: video.uploadDate),
                        d?.likeCount?.takeIf { it >= 0 }?.let { "${Format.count(it)} Mag ich" } ?: "",
                        if (settings.showDislikes) votes?.dislikes?.let { "${Format.count(it)} Mag ich nicht" } ?: "" else "",
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    color = p.textSoft, style = MaterialTheme.typography.bodyLarge,
                )
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton("Zurück zum Video", icon = Icons.Filled.PlayArrow, primary = true, focusRequester = first) { onClose() }
                    if ((d?.uploaderUrl ?: video.uploaderUrl).isNotEmpty()) TvFocusable(
                        shape = RoundedCornerShape(50),
                        onClick = {
                            val url = d?.uploaderUrl ?: video.uploaderUrl
                            Nav.closePlayer()
                            Nav.push(Screen.Channel(url, d?.uploader ?: video.uploader))
                        },
                    ) { focused ->
                        Row(Modifier.background(if (focused) p.accent else p.surfaceHigh).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(model = d?.uploaderAvatar, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(32.dp).clip(CircleShape).background(p.surface))
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(d?.uploader ?: video.uploader, color = if (focused) Color.White else p.text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                if ((d?.subscriberCount ?: -1) > 0) Text("${Format.count(d!!.subscriberCount)} Abos",
                                    color = if (focused) Color.White else p.textSoft, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    if (Profiles.signedIn && video.uploaderUrl.isNotEmpty()) TvButton(
                        if (acc.subscribed == true) "Abonniert" else "Abonnieren", selected = acc.subscribed == true,
                    ) { toggleSub(scope, video, d?.uploaderAvatar ?: "", acc, onAcc) }
                }
            }
            if (chips.isNotEmpty()) {
                item { Text("Zeitmarken & YouTube-Links", color = p.accentBright, style = MaterialTheme.typography.titleMedium) }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                        items(chips) { c ->
                            TvButton(c.label.take(50)) {
                                when (val l = c.link) {
                                    is DescLink.Seek -> { PlayerManager.seekTo(l.ms); onClose() }
                                    is DescLink.Video -> PlayerManager.play(VideoRef(l.id, ""), startMs = l.startMs)
                                    is DescLink.Channel -> { Nav.closePlayer(); Nav.push(Screen.Channel(l.url, l.name)) }
                                    is DescLink.Playlist -> { Nav.closePlayer(); Nav.push(Screen.Playlist(l.id, "")) }
                                }
                            }
                        }
                    }
                }
            }
            val chapters = np.streams?.chapters ?: emptyList()
            if (chapters.isNotEmpty()) {
                item { Text("Kapitel", color = p.accentBright, style = MaterialTheme.typography.titleMedium) }
                items(chapters) { c ->
                    TextBlock("${Format.durationMs(c.startMs)}   ${c.title}") { PlayerManager.seekTo(c.startMs); onClose() }
                }
            }
            if (paragraphs.isNotEmpty()) {
                item { Text("Beschreibung", color = p.accentBright, style = MaterialTheme.typography.titleMedium) }
                items(paragraphs) { para -> TextBlock(para) {} }
            }
            item { Text("Kommentare", color = p.accentBright, style = MaterialTheme.typography.titleMedium) }
            val list = comments
            if (list == null) item {
                if (commentsLoading) CircularProgressIndicator(color = p.accent)
                else TvButton("Kommentare laden") { loadComments() }
            } else {
                items(list) { c -> CommentBlock(c) }
                if (commentsPage != null) item {
                    if (commentsLoading) CircularProgressIndicator(color = p.accent) else TvButton("Weitere Kommentare") { loadComments() }
                }
                if (list.isEmpty()) item { Text("Keine Kommentare.", color = p.textSoft) }
            }
            commentsError?.let { e -> item { Text(e, color = p.textSoft) } }
        }
        Spacer(Modifier.width(24.dp))
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val queue = PlayerManager.queue.value
            if (queue.size > 1) {
                item { Text("Warteschlange", color = p.accentBright, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 6.dp)) }
                itemsIndexed(queue) { i, v ->
                    CompactVideoRow(v, current = i == PlayerManager.index.value) { PlayerManager.playAt(i); onClose() }
                }
            }
            if (related.isNotEmpty()) {
                item { Text("Ähnliche Videos", color = p.accentBright, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(vertical = 6.dp)) }
                items(related, key = { it.id }) { v ->
                    CompactVideoRow(v) { PlayerManager.play(v, listOf(v)); onClose() }
                }
            }
        }
    }
}

/** Text, der mit der Fernbedienung durchgeblättert werden kann. */
@Composable
private fun TextBlock(text: String, onClick: () -> Unit) {
    val p = LocalPalette.current
    TvFocusable(modifier = Modifier.fillMaxWidth(), scale = 1.01f, onClick = onClick) { focused ->
        Text(
            text, color = p.text, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().background(if (focused) p.surfaceHigh else Color.Transparent).padding(12.dp),
        )
    }
}

@Composable
private fun CommentBlock(c: CommentUi) {
    val p = LocalPalette.current
    TvFocusable(modifier = Modifier.fillMaxWidth(), scale = 1.01f, onClick = {}) { focused ->
        Row(Modifier.fillMaxWidth().background(if (focused) p.surfaceHigh else p.surface).padding(14.dp)) {
            AsyncImage(model = c.avatar, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(40.dp).clip(CircleShape).background(p.surfaceHigh))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(listOf(c.author, c.date).filter { it.isNotBlank() }.joinToString(" · "), color = p.textSoft, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(4.dp))
                Text(c.text, color = p.text, style = MaterialTheme.typography.bodyMedium)
                val meta = listOfNotNull(
                    c.likes.takeIf { it > 0 }?.let { "👍 ${Format.count(it.toLong())}" },
                    c.replies.takeIf { it > 0 }?.let { "$it Antworten" },
                ).joinToString("   ")
                if (meta.isNotEmpty()) Text(meta, color = p.textSoft, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}
