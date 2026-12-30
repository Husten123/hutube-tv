package de.hutube.tv.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.Html
import android.text.Spanned
import android.text.style.URLSpan
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import de.hutube.tv.data.VideoRef
import de.hutube.tv.data.YouTubeRepo
import de.hutube.tv.net.Net
import de.hutube.tv.player.PlayerManager
import de.hutube.tv.player.Storyboard
import de.hutube.tv.ui.Format
import de.hutube.tv.ui.components.TvFocusable
import de.hutube.tv.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** Das eigentliche Videobild (ExoPlayer). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun VideoSurface(modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                player = PlayerManager.exo
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                subtitleView?.visibility = View.GONE
            }
        },
        modifier = modifier,
        onRelease = { it.player = null },
    )
}

/** Untertitel, groß und gut lesbar. */
@Composable
fun CaptionText(text: String, large: Boolean, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Text(
            text,
            color = Color.White,
            fontSize = if (large) 34.sp else 26.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            lineHeight = if (large) 42.sp else 34.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.72f))
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

// ------------------------------------------------------------------ Vorschaubilder beim Spulen

private object SpriteCache {
    private val cache = LruCache<String, Bitmap>(6)

    suspend fun get(url: String): Bitmap? {
        cache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", Net.FIREFOX_UA).build()
                Net.client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val bytes = r.body.bytes()
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }.getOrNull()?.also { cache.put(url, it) }
        }
    }
}

@Composable
fun StoryboardThumb(sb: Storyboard, positionMs: Long, width: Dp, modifier: Modifier = Modifier) {
    val b = sb.boundsAt(positionMs)
    val url = sb.urls.getOrNull(b[0]) ?: return
    var sprite by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) { sprite = SpriteCache.get(url)?.asImageBitmap() }
    val ratio = if (sb.frameWidth > 0 && sb.frameHeight > 0) sb.frameHeight.toFloat() / sb.frameWidth else 9f / 16f
    Box(modifier.width(width).height(width * ratio).clip(RoundedCornerShape(10.dp)).background(Color.Black)) {
        val img = sprite
        if (img != null) Canvas(Modifier.fillMaxSize()) {
            val l = b[1].coerceIn(0, img.width - 1)
            val t = b[2].coerceIn(0, img.height - 1)
            val w = (b[3] - b[1]).coerceIn(1, img.width - l)
            val h = (b[4] - b[2]).coerceIn(1, img.height - t)
            drawImage(
                image = img,
                srcOffset = IntOffset(l, t),
                srcSize = IntSize(w, h),
                dstOffset = IntOffset(0, 0),
                dstSize = IntSize(size.width.toInt(), size.height.toInt()),
            )
        }
    }
}

/** Fortschrittsbalken mit gepuffertem Bereich, Kapitel-Marken und Ziel beim Spulen. */
@Composable
fun ProgressBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    chapterStarts: List<Long>,
    modifier: Modifier = Modifier,
    focused: Boolean = false,
) {
    val p = LocalPalette.current
    val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val buf = if (durationMs > 0) (bufferedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val h = if (focused) 10.dp else 6.dp
    Box(modifier.fillMaxWidth().height(22.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(h).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f)))
        Box(Modifier.fillMaxWidth(buf).height(h).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.45f)))
        Box(Modifier.fillMaxWidth(frac).height(h).clip(RoundedCornerShape(50)).background(p.accent))
        Canvas(Modifier.fillMaxWidth().height(h)) {
            if (durationMs > 0) chapterStarts.forEach { c ->
                if (c > 0) {
                    val x = size.width * (c.toFloat() / durationMs)
                    drawRect(Color.Black.copy(alpha = 0.7f), topLeft = androidx.compose.ui.geometry.Offset(x - 1.5f, 0f),
                        size = androidx.compose.ui.geometry.Size(3f, size.height))
                }
            }
        }
        Box(Modifier.fillMaxWidth(frac).height(22.dp), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.size(if (focused) 22.dp else 14.dp).clip(RoundedCornerShape(50)).background(if (focused) Color.White else p.accentBright))
        }
    }
}

// ------------------------------------------------------------------ Links in der Beschreibung

/** Ziel eines Links: nur YouTube-Ziele und Zeitangaben werden angeboten. */
sealed interface DescLink {
    data class Seek(val ms: Long) : DescLink
    data class Video(val id: String, val startMs: Long?) : DescLink
    data class Channel(val url: String, val name: String) : DescLink
    data class Playlist(val id: String) : DescLink
}

data class LinkChip(val label: String, val link: DescLink)

object DescLinks {
    private val YT_HOSTS = setOf("youtube.com", "youtu.be", "music.youtube.com", "youtube-nocookie.com")
    private val PLAIN_URL = Regex("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+")
    private val TIMESTAMP = Regex("(?<![\\d:.])(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?![\\d:])")

    /** Aus HuPlay übernommen: Link → Ziel. Andere Webseiten → null (werden ignoriert). */
    fun resolve(rawUrl: String, text: String, currentId: String?): DescLink? {
        var url = rawUrl.trim()
        if (url.startsWith("//")) url = "https:$url"
        if (url.startsWith("/")) url = "https://www.youtube.com$url"
        if (!url.startsWith("http", ignoreCase = true)) url = "https://$url"
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return null
        val host = (uri.host ?: "").lowercase().removePrefix("www.").removePrefix("m.")
        if (host == "youtube.com" && uri.path == "/redirect") {
            uri.getQueryParameter("q")?.let { return resolve(it, text, currentId) }
        }
        if (host !in YT_HOSTS) return null
        val t = parseTime(uri.getQueryParameter("t") ?: uri.getQueryParameter("start") ?: uri.fragment?.removePrefix("t="))
        val id = YouTubeRepo.idFromUrl(url)
        if (id != null) return if (id == currentId && t != null) DescLink.Seek(t) else DescLink.Video(id, t)
        uri.getQueryParameter("list")?.let { return DescLink.Playlist(it) }
        val path = uri.path ?: ""
        if (path.startsWith("/@") || path.startsWith("/channel/") || path.startsWith("/c/") || path.startsWith("/user/")) {
            val name = text.takeIf { it.isNotBlank() && !it.startsWith("http") }
                ?: path.split('/').getOrNull(1)?.removePrefix("@") ?: "Kanal"
            val base = "https://www.youtube.com/" + path.split('/').filter { it.isNotEmpty() }.let {
                if (it.firstOrNull()?.startsWith("@") == true) it.take(1) else it.take(2)
            }.joinToString("/")
            return DescLink.Channel(base, name)
        }
        return null
    }

    fun parseTime(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        s.toLongOrNull()?.let { return it * 1000 }
        val m = Regex("^(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s)?$").find(s) ?: return null
        val (h, mi, se) = m.destructured
        if (h.isEmpty() && mi.isEmpty() && se.isEmpty()) return null
        return ((h.toLongOrNull() ?: 0) * 3600 + (mi.toLongOrNull() ?: 0) * 60 + (se.toLongOrNull() ?: 0)) * 1000
    }

    /** Beschreibung als lesbarer Text. */
    fun plain(html: String): String {
        val source = if (html.contains("<br", ignoreCase = true)) html else html.replace("\n", "<br>")
        return Html.fromHtml(source, Html.FROM_HTML_MODE_LEGACY).toString().trimEnd()
    }

    /** Alle YouTube-Links und Zeitangaben aus der Beschreibung (andere Weblinks werden ignoriert). */
    fun chips(html: String, currentId: String?, durationMs: Long): List<LinkChip> {
        val source = if (html.contains("<br", ignoreCase = true)) html else html.replace("\n", "<br>")
        val spanned: Spanned = Html.fromHtml(source, Html.FROM_HTML_MODE_LEGACY)
        val text = spanned.toString()
        val out = mutableListOf<LinkChip>()
        spanned.getSpans(0, spanned.length, URLSpan::class.java).forEach { s ->
            val st = spanned.getSpanStart(s)
            val en = minOf(spanned.getSpanEnd(s), text.length)
            val label = if (st in 0 until en) text.substring(st, en) else s.url
            resolve(s.url, label, currentId)?.let { out += LinkChip(label.trim(), it) }
        }
        PLAIN_URL.findAll(text).forEach { m ->
            val u = m.value.trimEnd('.', ',', ')', '!', '?', ':', ';')
            resolve(u, u, currentId)?.let { out += LinkChip(u, it) }
        }
        TIMESTAMP.findAll(text).forEach { m ->
            val (h, mi, se) = m.destructured
            val ms = ((h.toLongOrNull() ?: 0) * 3600 + mi.toLong() * 60 + se.toLong()) * 1000
            if (se.toInt() < 60 && (durationMs <= 0 || ms <= durationMs)) {
                // Text der Zeile als Beschriftung (z. B. "3:15 Testfahrt")
                val lineStart = text.lastIndexOf('\n', m.range.first).let { if (it < 0) 0 else it + 1 }
                val lineEnd = text.indexOf('\n', m.range.last).let { if (it < 0) text.length else it }
                val line = text.substring(lineStart, lineEnd).trim().take(60)
                out += LinkChip(line.ifEmpty { m.value }, DescLink.Seek(ms))
            }
        }
        return out.distinctBy { it.link }
    }
}

// ------------------------------------------------------------------ Kompakte Zeile (ähnliche Videos, Warteschlange)

@Composable
fun CompactVideoRow(
    video: VideoRef,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    TvFocusable(modifier = modifier.fillMaxWidth(), scale = 1.03f, onClick = onClick) { focused ->
        Row(
            Modifier.fillMaxWidth().background(if (focused) p.surfaceHigh else if (current) p.accent.copy(alpha = 0.2f) else Color.Transparent).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(176.dp).height(99.dp).clip(RoundedCornerShape(10.dp)).background(p.surfaceHigh)) {
                AsyncImage(model = video.thumbOrDefault, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                val d = if (video.isLive) "LIVE" else Format.duration(video.durationSec)
                if (d.isNotEmpty()) Text(
                    d, color = Color.White, style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(video.title, color = p.text, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(Format.subtitle(video.uploader, video.viewCount, video.uploadDate), color = p.textSoft,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
