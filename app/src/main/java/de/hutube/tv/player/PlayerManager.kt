package de.hutube.tv.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Looper
import android.util.Log
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import de.hutube.tv.account.Segment
import de.hutube.tv.account.SponsorBlock
import de.hutube.tv.account.WatchReporter
import de.hutube.tv.config.RemoteConfig
import de.hutube.tv.data.Item
import de.hutube.tv.data.Store
import de.hutube.tv.data.VideoRef
import de.hutube.tv.data.YouTubeRepo
import de.hutube.tv.net.Net
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.stream.StreamInfo

/** Infos zum laufenden Video für die Detailansicht. */
data class VideoDetails(
    val title: String,
    val descriptionHtml: String,
    val uploader: String,
    val uploaderUrl: String,
    val uploaderAvatar: String,
    val subscriberCount: Long,
    val viewCount: Long,
    val likeCount: Long,
    val uploadDate: String,
)

data class NowPlaying(
    val video: VideoRef,
    val loading: Boolean = true,
    val error: String? = null,
    val details: VideoDetails? = null,
    val streams: StreamSet? = null,
    val selection: Selection? = null,
    val heights: List<Int> = emptyList(),
    val related: List<Item> = emptyList(),
    val subtitle: Subtitle? = null,
    val translated: Boolean = false,
)

data class Progress(
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val ended: Boolean = false,
)

/** Steuert die Wiedergabe (ExoPlayer) – Warteschlange, Qualität, SponsorBlock, Verlauf. */
@OptIn(UnstableApi::class)
object PlayerManager {
    private const val TAG = "PlayerManager"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var exo: ExoPlayer
        private set
    private lateinit var appContext: Context

    private val _now = MutableStateFlow<NowPlaying?>(null)
    val now: StateFlow<NowPlaying?> = _now.asStateFlow()

    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress.asStateFlow()

    private val _queue = MutableStateFlow<List<VideoRef>>(emptyList())
    val queue: StateFlow<List<VideoRef>> = _queue.asStateFlow()
    private val _index = MutableStateFlow(0)
    val index: StateFlow<Int> = _index.asStateFlow()

    private val _cues = MutableStateFlow<List<Cue>>(emptyList())
    val cues: StateFlow<List<Cue>> = _cues.asStateFlow()

    /** Sponsor-Abschnitt, der gerade läuft (Modus "Hinweis mit Überspringen-Taste"). */
    private val _sponsorPrompt = MutableStateFlow<Segment?>(null)
    val sponsorPrompt: StateFlow<Segment?> = _sponsorPrompt.asStateFlow()

    private val _sleepAt = MutableStateFlow<Long?>(null)
    val sleepAt: StateFlow<Long?> = _sleepAt.asStateFlow()

    private val _speed = MutableStateFlow(1f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events

    private var loadJob: Job? = null
    private var manualHeight: Int? = null
    private var maxDisplayHeight = 1080
    private var segments: List<Segment> = emptyList()
    private val skipped = HashSet<String>()
    private var reportedStartFor: String? = null
    private var tick = 0

    /** Welche Quelle (Index in der Liste aus der Einstellungsdatei) gerade genutzt wird. */
    private var sourceIndex = 0
    private var freshRetryDone = false

    fun init(context: Context) {
        if (::exo.isInitialized) return
        appContext = context.applicationContext
        maxDisplayHeight = detectDisplayHeight(appContext)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(20_000, 60_000, 1_500, 3_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        exo = ExoPlayer.Builder(appContext)
            .setLooper(Looper.getMainLooper())
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) onReady()
                if (state == Player.STATE_ENDED) onEnded()
                updateProgress()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    saveCurrentPosition()
                    report(playing = false)
                }
                updateProgress()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.e(TAG, "Wiedergabefehler", error)
                onStreamError(error)
            }
        })

        scope.launch {
            while (isActive) {
                delay(250)
                tick++
                updateProgress()
                checkSponsor()
                checkSleep()
                if (tick % 20 == 0) saveCurrentPosition()
                if (tick % 120 == 0 && exo.isPlaying) report(playing = true)
            }
        }
    }

    private fun detectDisplayHeight(context: Context): Int = runCatching {
        val dm = context.getSystemService(DisplayManager::class.java)
        val d = dm.getDisplay(Display.DEFAULT_DISPLAY)
        val modes = d.supportedModes.map { minOf(it.physicalWidth, it.physicalHeight) }
        (modes.maxOrNull() ?: 1080).coerceAtLeast(720)
    }.getOrDefault(1080)

    // ------------------------------------------------------------------ Steuerung

    fun play(video: VideoRef, queue: List<VideoRef> = listOf(video), index: Int = -1, startMs: Long? = null) {
        saveCurrentPosition()
        val q = if (queue.isEmpty()) listOf(video) else queue
        _queue.value = q
        _index.value = (if (index >= 0) index else q.indexOfFirst { it.id == video.id }).coerceIn(0, q.size - 1)
        manualHeight = null
        load(startMs)
    }

    fun hasNext() = _index.value < _queue.value.size - 1

    fun next() {
        if (hasNext()) {
            saveCurrentPosition()
            _index.value += 1
            load(null)
        } else {
            playRelatedNext()
        }
    }

    fun previous() {
        if (exo.currentPosition > 5_000 || _index.value == 0) { exo.seekTo(0); return }
        saveCurrentPosition()
        _index.value -= 1
        load(null)
    }

    fun playAt(i: Int) {
        if (i !in _queue.value.indices) return
        saveCurrentPosition()
        _index.value = i
        load(null)
    }

    fun togglePlay() {
        if (exo.playbackState == Player.STATE_ENDED) exo.seekTo(0)
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        exo.playWhenReady = !exo.playWhenReady
    }

    fun pause() { exo.playWhenReady = false }

    /** Endlosschleife (für Shorts). */
    fun setLoop(on: Boolean) {
        exo.repeatMode = if (on) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    fun seekTo(ms: Long) {
        val d = exo.duration
        exo.seekTo(if (d > 0) ms.coerceIn(0, d - 500) else ms.coerceAtLeast(0))
        updateProgress()
    }

    fun seekBy(ms: Long) = seekTo(exo.currentPosition + ms)

    fun retry() {
        val pos = exo.currentPosition
        sourceIndex = 0
        freshRetryDone = false
        load(pos)
    }

    fun stop() {
        saveCurrentPosition()
        report(playing = false)
        WatchReporter.stop()
        loadJob?.cancel()
        exo.stop()
        exo.clearMediaItems()
        _now.value = null
        _queue.value = emptyList()
        _cues.value = emptyList()
        _sponsorPrompt.value = null
        _progress.value = Progress()
    }

    fun setQuality(height: Int) {
        manualHeight = height
        val np = _now.value ?: return
        val set = np.streams ?: return
        if (set.isLive) return
        runCatching { startStreams(np.video, set, exo.currentPosition, keepPlaying = true) }
            .onFailure { _events.tryEmit("Qualität konnte nicht gewechselt werden") }
    }

    fun setSpeed(s: Float) {
        _speed.value = s
        exo.playbackParameters = PlaybackParameters(s)
    }

    /** Untertitel wählen (null = aus). [translate] = automatisch ins Deutsche übersetzen. */
    fun setSubtitle(sub: Subtitle?, translate: Boolean = false) {
        _now.update { it?.copy(subtitle = sub, translated = translate) }
        _cues.value = emptyList()
        if (sub == null) return
        val url = if (translate) {
            val base = if (sub.url.contains("fmt=")) sub.url else sub.url + (if (sub.url.contains('?')) "&" else "?") + "fmt=vtt"
            "$base&tlang=de"
        } else sub.url
        scope.launch {
            runCatching { Captions.load(url) }
                .onSuccess { _cues.value = it }
                .onFailure { _events.tryEmit("Untertitel konnten nicht geladen werden") }
        }
    }

    /** Sleep-Timer: nach [minutes] Minuten anhalten (0 = aus). */
    fun setSleep(minutes: Int) {
        _sleepAt.value = if (minutes <= 0) null else System.currentTimeMillis() + minutes * 60_000L
    }

    fun skipSponsor() {
        val s = _sponsorPrompt.value ?: return
        skipped += s.uuid
        _sponsorPrompt.value = null
        seekTo((s.end * 1000).toLong())
    }

    // ------------------------------------------------------------------ Laden

    private fun load(startMs: Long?) {
        loadJob?.cancel()
        val video = _queue.value.getOrNull(_index.value) ?: return
        sourceIndex = 0
        freshRetryDone = false
        segments = emptyList()
        skipped.clear()
        reportedStartFor = null
        _cues.value = emptyList()
        _sponsorPrompt.value = null
        WatchReporter.stop()
        exo.stop()
        exo.clearMediaItems()
        _now.value = NowPlaying(video = video, loading = true)
        Store.addHistory(video)
        scope.launch { segments = runCatching { SponsorBlock.segments(video.id) }.getOrDefault(emptyList()) }
        val resume = startMs ?: resumePosition(video.id)
        loadJob = scope.launch { loadFromSources(video, resume, forceFresh = false) }
    }

    private suspend fun loadFromSources(video: VideoRef, startMs: Long, forceFresh: Boolean) {
        val sources = RemoteConfig.current.sources.ifEmpty { listOf("newpipe") }
        var lastError: Throwable? = null
        while (sourceIndex < sources.size) {
            val src = sources[sourceIndex]
            try {
                val set: StreamSet
                var info: StreamInfo? = null
                if (src == "newpipe") {
                    info = YouTubeRepo.streamInfo(video.id, force = forceFresh || freshRetryDone)
                    set = StreamSelector.fromNewPipe(info)
                } else {
                    set = AltSources.load(src, video.id)
                }
                if (set.videos.isEmpty() && set.hlsUrl == null) throw IllegalStateException("Keine abspielbaren Streams")
                applyDetails(video, info, set)
                startStreams(video, set, startMs, keepPlaying = true)
                if (sourceIndex > 0) _events.tryEmit("Läuft über Ausweichweg: ${set.source}")
                return
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Quelle $src fehlgeschlagen", e)
                lastError = e
                sourceIndex++
            }
        }
        _now.update { it?.copy(loading = false, error = friendly(lastError)) }
        // Details trotzdem anzeigen, falls möglich
        if (_now.value?.details == null) {
            runCatching { YouTubeRepo.cachedInfo(video.id) }.getOrNull()?.let { applyDetails(video, it, null) }
        }
    }

    private fun applyDetails(video: VideoRef, info: StreamInfo?, set: StreamSet?) {
        val details = if (info != null) VideoDetails(
            title = info.name,
            descriptionHtml = info.description?.content ?: "",
            uploader = info.uploaderName ?: video.uploader,
            uploaderUrl = info.uploaderUrl ?: video.uploaderUrl,
            uploaderAvatar = YouTubeRepo.pickImage(info.uploaderAvatars, true),
            subscriberCount = info.uploaderSubscriberCount,
            viewCount = info.viewCount,
            likeCount = info.likeCount,
            uploadDate = info.textualUploadDate ?: "",
        ) else VideoDetails(video.title, "", video.uploader, video.uploaderUrl, "", -1, video.viewCount, -1, video.uploadDate)
        val related = if (info != null) YouTubeRepo.related(info) else emptyList()
        val refreshed = if (info != null) YouTubeRepo.refFromInfo(info).copy(thumbnail = video.thumbnail.ifEmpty { YouTubeRepo.refFromInfo(info).thumbnail })
        else video
        _now.update {
            it?.copy(
                video = refreshed,
                details = details,
                streams = set ?: it.streams,
                related = related.ifEmpty { it.related },
                heights = if (set != null) StreamSelector.availableHeights(set, Store.settings.codec) else it.heights,
            )
        }
        // Wenn der Titel in der Warteschlange fehlt (z. B. Link aus Beschreibung), nachtragen
        _queue.update { q -> q.map { v -> if (v.id == refreshed.id && v.title.isBlank()) refreshed else v } }
        // Bevorzugte Untertitel automatisch einschalten
        val pref = Store.settings.subtitleLang
        if (set != null && pref.isNotEmpty() && _now.value?.subtitle == null) {
            val manual = set.subtitles.filter { !it.auto }
            val pick = manual.firstOrNull { it.lang.startsWith(pref) } ?: set.subtitles.firstOrNull { it.lang.startsWith(pref) }
            if (pick != null) setSubtitle(pick)
        }
    }

    private fun startStreams(video: VideoRef, set: StreamSet, startMs: Long, keepPlaying: Boolean) {
        val settings = Store.settings
        val ds = ChunkedDataSource.Factory()
        val source: MediaSource
        var selection: Selection? = null
        if (set.isLive && set.hlsUrl != null) {
            val f = HlsMediaSource.Factory(DefaultHttpDataSource.Factory().setUserAgent(Net.FIREFOX_UA))
            source = f.createMediaSource(MediaItem.Builder().setUri(set.hlsUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
        } else {
            val target = manualHeight ?: settings.quality
            val sel = StreamSelector.forPlayback(set, target, settings.codec, maxDisplayHeight)
            selection = sel
            val factory = ProgressiveMediaSource.Factory(ds)
            val parts = listOfNotNull(sel.video?.url, sel.audio?.url).map { url ->
                factory.createMediaSource(MediaItem.Builder().setUri(url).setMediaId(video.id).build())
            }
            if (parts.isEmpty()) {
                if (set.hlsUrl != null) {
                    val f = HlsMediaSource.Factory(DefaultHttpDataSource.Factory().setUserAgent(Net.FIREFOX_UA))
                    source = f.createMediaSource(MediaItem.Builder().setUri(set.hlsUrl).setMimeType(MimeTypes.APPLICATION_M3U8).build())
                } else throw IllegalStateException("Keine passende Spur gefunden")
            } else {
                source = if (parts.size == 1) parts[0] else MergingMediaSource(true, true, *parts.toTypedArray())
            }
        }
        exo.setMediaSource(source, if (set.isLive) C.TIME_UNSET else startMs)
        exo.playbackParameters = PlaybackParameters(_speed.value)
        exo.prepare()
        exo.playWhenReady = keepPlaying
        _now.update { it?.copy(loading = false, error = null, streams = set, selection = selection) }
    }

    /** Stream-Fehler: erst frisch laden, dann den nächsten Weg probieren. */
    private fun onStreamError(error: PlaybackException) {
        val np = _now.value ?: return
        val pos = exo.currentPosition
        val sources = RemoteConfig.current.sources.ifEmpty { listOf("newpipe") }
        val src = sources.getOrNull(sourceIndex)
        loadJob?.cancel()
        loadJob = scope.launch {
            if (src == "newpipe" && !freshRetryDone) {
                freshRetryDone = true
                YouTubeRepo.dropCached(np.video.id)
            } else {
                sourceIndex++
                freshRetryDone = false
            }
            if (sourceIndex >= sources.size) {
                _now.update { it?.copy(loading = false, error = friendlyPlayback(error)) }
                return@launch
            }
            _now.update { it?.copy(loading = true) }
            loadFromSources(np.video, pos, forceFresh = freshRetryDone)
        }
    }

    // ------------------------------------------------------------------ Ereignisse

    private fun onReady() {
        val v = _now.value?.video ?: return
        if (reportedStartFor != v.id) {
            reportedStartFor = v.id
            WatchReporter.start(v.id, exo.currentPosition / 1000.0)
        }
    }

    private fun onEnded() {
        saveCurrentPosition()
        report(playing = false)
        if (hasNext()) next()
        else if (Store.settings.autoplayNext) playRelatedNext()
    }

    /** Nächstes Video aus "Ähnliche Videos" (nur echte Videos, keine Shorts). */
    private fun playRelatedNext() {
        val np = _now.value ?: return
        val played = _queue.value.map { it.id }.toSet()
        val nextVideo = np.related.filterIsInstance<Item.Video>().map { it.video }
            .firstOrNull { !it.isShort && !it.isLive && it.id !in played } ?: return
        _queue.value = _queue.value + nextVideo
        _index.value = _queue.value.size - 1
        load(null)
    }

    private fun checkSponsor() {
        if (!exo.isPlaying || segments.isEmpty()) {
            if (_sponsorPrompt.value != null && segments.isEmpty()) _sponsorPrompt.value = null
            return
        }
        val pos = exo.currentPosition / 1000.0
        val current = segments.firstOrNull { pos >= it.start && pos < it.end - 0.5 && it.uuid !in skipped }
        if (current == null) {
            _sponsorPrompt.value = null
            return
        }
        if (Store.settings.sponsorMode == de.hutube.tv.data.SponsorMode.AUTO) {
            skipped += current.uuid
            seekTo((current.end * 1000).toLong())
            _events.tryEmit("${SponsorBlock.CATEGORY_LABELS[current.category] ?: "Abschnitt"} übersprungen")
        } else {
            _sponsorPrompt.value = current
        }
    }

    private fun checkSleep() {
        val at = _sleepAt.value ?: return
        if (System.currentTimeMillis() >= at) {
            _sleepAt.value = null
            exo.playWhenReady = false
            _events.tryEmit("Sleep-Timer: Wiedergabe angehalten")
        }
    }

    private fun report(playing: Boolean) {
        val v = _now.value?.video ?: return
        val d = exo.duration
        if (d <= 0) return
        WatchReporter.progress(v.id, exo.currentPosition / 1000.0, d / 1000.0, playing)
    }

    private fun resumePosition(videoId: String): Long {
        if (!Store.settings.resumePlayback) return 0
        val w = Store.positionFor(videoId) ?: return 0
        return if (!w.finished && w.positionMs > 10_000) w.positionMs else 0
    }

    fun saveCurrentPosition() {
        if (!::exo.isInitialized) return
        val v = _now.value?.video ?: return
        if (v.isLive) return
        val d = exo.duration
        if (d > 0) Store.savePosition(v.id, exo.currentPosition, d)
    }

    private fun updateProgress() {
        if (!::exo.isInitialized) return
        _progress.value = Progress(
            positionMs = exo.currentPosition.coerceAtLeast(0),
            durationMs = exo.duration.coerceAtLeast(0),
            bufferedMs = exo.bufferedPosition.coerceAtLeast(0),
            playing = exo.isPlaying,
            buffering = exo.playbackState == Player.STATE_BUFFERING,
            ended = exo.playbackState == Player.STATE_ENDED,
        )
    }

    private fun friendly(e: Throwable?): String {
        val m = e?.message ?: ""
        return when {
            !Net.online.value -> "Keine Internetverbindung."
            m.contains("age", true) && m.contains("restrict", true) -> "Dieses Video ist altersbeschränkt."
            m.contains("private", true) -> "Dieses Video ist privat."
            m.contains("not available", true) || m.contains("unavailable", true) -> "Dieses Video ist nicht verfügbar."
            m.contains("sign in", true) || m.contains("bot", true) ->
                "YouTube blockiert den Zugriff gerade. Bitte später erneut versuchen oder in den Einstellungen einen Proxy eintragen."
            else -> "Video konnte nicht geladen werden. ${m.take(120)}"
        }
    }

    private fun friendlyPlayback(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Verbindung unterbrochen."
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "Dieses Gerät kann das Videoformat nicht abspielen. Tipp: Einstellungen → Videoformat → Kompatibel."
        else -> "Wiedergabe fehlgeschlagen (${e.errorCodeName})."
    }
}
