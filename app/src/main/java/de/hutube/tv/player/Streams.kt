package de.hutube.tv.player

import android.media.MediaCodecList
import de.hutube.tv.data.CodecPref
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType

/** Eine Bildspur (mit oder ohne Ton). */
data class VStream(
    val url: String,
    val height: Int,
    val width: Int,
    val fps: Int,
    /** "avc", "vp9", "av1" oder "?" */
    val codec: String,
    val bitrate: Int,
    val mime: String,
    val videoOnly: Boolean,
)

data class AStream(
    val url: String,
    val kbps: Int,
    val mime: String,
    val original: Boolean,
    val language: String = "",
)

data class Subtitle(val lang: String, val name: String, val url: String, val auto: Boolean)

data class Chapter(val title: String, val startMs: Long)

/** Vorschaubilder fürs Spulen (mehrere Bilder pro Kachel-Bild). */
data class Storyboard(
    val urls: List<String>,
    val frameWidth: Int,
    val frameHeight: Int,
    val totalCount: Int,
    val durationPerFrame: Int,
    val perX: Int,
    val perY: Int,
) {
    /** [index, left, top, right, bottom] wie bei NewPipe */
    fun boundsAt(positionMs: Long): IntArray {
        if (durationPerFrame <= 0 || perX <= 0 || perY <= 0) return intArrayOf(0, 0, 0, frameWidth, frameHeight)
        val perPage = perX * perY
        val abs = minOf((positionMs.coerceAtLeast(0) / durationPerFrame).toInt(), totalCount)
        val rel = abs % perPage
        val row = rel / perX
        val col = rel % perX
        return intArrayOf(abs / perPage, col * frameWidth, row * frameHeight, col * frameWidth + frameWidth, row * frameHeight + frameHeight)
    }
}

/** Alles, was der Player für ein Video braucht – unabhängig davon, woher es kommt. */
data class StreamSet(
    val source: String,
    val videos: List<VStream>,
    val audios: List<AStream>,
    val hlsUrl: String?,
    val isLive: Boolean,
    val subtitles: List<Subtitle>,
    val chapters: List<Chapter>,
    val storyboard: Storyboard?,
)

data class Selection(val video: VStream?, val audio: AStream?, val height: Int)

/** Sucht passende Spuren aus (aus HuPlay übernommen und fürs TV angepasst). */
object StreamSelector {

    private val decoderCache = HashMap<String, Boolean>()

    private fun hasDecoder(mime: String, hardwareOnly: Boolean): Boolean = synchronized(decoderCache) {
        decoderCache.getOrPut("$mime/$hardwareOnly") {
            runCatching {
                MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                    !info.isEncoder && info.supportedTypes.any { it.equals(mime, true) } &&
                        (!hardwareOnly || isHardware(info))
                }
            }.getOrDefault(false)
        }
    }

    private fun isHardware(info: android.media.MediaCodecInfo): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 29) return info.isHardwareAccelerated
        val n = info.name.lowercase()
        return !n.startsWith("omx.google.") && !n.startsWith("c2.android.") && !n.contains("sw")
    }

    fun codecFamily(codec: String?): String {
        val c = codec?.lowercase() ?: return "?"
        return when {
            c.startsWith("avc") || c.contains("h264") -> "avc"
            c.startsWith("vp9") || c.startsWith("vp09") -> "vp9"
            c.startsWith("av01") || c.contains("av1") -> "av1"
            else -> "?"
        }
    }

    /** Kann das Gerät diese Spur flüssig abspielen? Auf Sticks nur mit Hardware-Decoder. */
    private fun playable(s: VStream, pref: CodecPref): Boolean = when (s.codec) {
        "avc" -> true
        "vp9" -> pref == CodecPref.AUTO && hasDecoder("video/x-vnd.on2.vp9", true)
        "av1" -> pref == CodecPref.AUTO && hasDecoder("video/av01", true)
        else -> pref == CodecPref.AUTO && s.mime.contains("mp4")
    }

    fun availableHeights(set: StreamSet, pref: CodecPref): List<Int> {
        val adaptive = set.videos.filter { it.videoOnly && playable(it, pref) }.map { it.height }
        val muxed = set.videos.filter { !it.videoOnly }.map { it.height }
        return (adaptive + muxed).filter { it > 0 }.distinct().sorted()
    }

    private fun nearest(heights: List<Int>, target: Int): Int =
        heights.filter { it <= target }.maxOrNull() ?: heights.minOrNull() ?: 0

    fun pickAudio(set: StreamSet): AStream? {
        val pool = set.audios.filter { it.original }.ifEmpty { set.audios }
        if (pool.isEmpty()) return null
        // Fernseher: gute Tonqualität, AAC bevorzugt (läuft überall)
        return pool.sortedWith(compareBy<AStream>({ !it.mime.contains("mp4") }, { -it.kbps })).first()
    }

    fun forPlayback(set: StreamSet, targetHeight: Int, pref: CodecPref, maxHeight: Int): Selection {
        val audio = pickAudio(set)
        val target = minOf(targetHeight, maxHeight)
        val adaptive = set.videos.filter { it.videoOnly && playable(it, pref) }
        if (adaptive.isNotEmpty() && audio != null) {
            val h = nearest(adaptive.map { it.height }.distinct(), target)
            val atH = adaptive.filter { it.height == h }
            // Beste Qualität bei dieser Höhe: effizientere Codecs zuerst, dann höchste Bitrate
            val order = mapOf("av1" to 0, "vp9" to 1, "avc" to 2, "?" to 3)
            val best = atH.sortedWith(
                compareBy<VStream>({ if (pref == CodecPref.COMPATIBLE) (if (it.codec == "avc") 0 else 1) else order[it.codec] ?: 3 }, { -it.bitrate })
            ).first()
            return Selection(best, audio, h)
        }
        val muxed = set.videos.filter { !it.videoOnly }
        if (muxed.isNotEmpty()) {
            val h = nearest(muxed.map { it.height }.distinct(), target)
            return Selection(muxed.filter { it.height == h }.maxByOrNull { it.bitrate }, null, h)
        }
        return Selection(null, audio, 0)
    }

    // ------------------------------------------------------------ NewPipe → StreamSet

    fun fromNewPipe(info: StreamInfo): StreamSet {
        fun usable(isUrl: Boolean, dm: DeliveryMethod) = isUrl && dm == DeliveryMethod.PROGRESSIVE_HTTP
        fun h(height: Int, res: String?) = if (height > 0) height else Regex("(\\d+)p").find(res ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: 0

        val videos = info.videoOnlyStreams.filter { usable(it.isUrl, it.deliveryMethod) }.map {
            VStream(it.content, h(it.height, it.resolution), it.width, it.fps, codecFamily(it.codec), it.bitrate,
                it.format?.mimeType ?: "video/mp4", true)
        } + info.videoStreams.filter { usable(it.isUrl, it.deliveryMethod) }.map {
            VStream(it.content, h(it.height, it.resolution), it.width, it.fps, codecFamily(it.codec), it.bitrate,
                it.format?.mimeType ?: "video/mp4", false)
        }
        val audios = info.audioStreams.filter { usable(it.isUrl, it.deliveryMethod) }.map {
            AStream(
                it.content,
                if (it.averageBitrate > 0) it.averageBitrate else it.bitrate / 1000,
                it.format?.mimeType ?: "audio/mp4",
                it.audioTrackType == null || it.audioTrackType == AudioTrackType.ORIGINAL,
                it.audioLocale?.language ?: "",
            )
        }
        val subs = info.subtitles.filter { it.format == MediaFormat.VTT && it.isUrl }.map {
            Subtitle(it.languageTag ?: "", it.displayLanguageName ?: it.languageTag ?: "", it.content, it.isAutoGenerated)
        }
        val chapters = info.streamSegments.map { Chapter(it.title ?: "", it.startTimeSeconds * 1000L) }
        val fs = info.previewFrames.maxByOrNull { it.frameWidth }
        val sb = fs?.let { Storyboard(it.urls, it.frameWidth, it.frameHeight, it.totalCount, it.durationPerFrame, it.framesPerPageX, it.framesPerPageY) }
        val live = info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM
        return StreamSet(
            source = "NewPipe",
            videos = videos,
            audios = audios,
            hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() },
            isLive = live,
            subtitles = subs,
            chapters = chapters,
            storyboard = sb,
        )
    }
}
