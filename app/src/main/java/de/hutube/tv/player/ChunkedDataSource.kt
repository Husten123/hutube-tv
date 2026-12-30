package de.hutube.tv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import okhttp3.Response
import java.io.InputStream

/**
 * ExoPlayer-Datenquelle, die eine Stream-Datei in Stücken (je 2 MB) lädt.
 * YouTube-Server liefern große Bereiche nur gedrosselt; viele kleine Anfragen
 * sind deutlich schneller (gleiches Prinzip wie in HuPlay und NewPipe).
 */
@OptIn(UnstableApi::class)
class ChunkedDataSource : BaseDataSource(/* isNetwork = */ true) {

    private var uri: Uri? = null
    private var url = ""
    private var position = 0L
    /** Ende (exklusiv), -1 = unbekannt */
    private var end = -1L
    private var response: Response? = null
    private var input: InputStream? = null
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        url = dataSpec.uri.toString()
        transferInitializing(dataSpec)
        position = dataSpec.position
        var total = YtHttp.clenFromUrl(url)
        if (total <= 0) {
            // Größe unbekannt: offene Anfrage, Größe aus der Antwort lesen
            val r = YtHttp.open(url, position, -1)
            val fromRange = YtHttp.totalFromContentRange(r)
            val len = r.body.contentLength()
            total = when {
                fromRange > 0 -> fromRange
                len > 0 -> position + len
                else -> -1
            }
            response = r
            input = r.body.byteStream()
        }
        end = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> position + dataSpec.length
            else -> total
        }
        opened = true
        transferStarted(dataSpec)
        return if (end > 0) end - position else C.LENGTH_UNSET.toLong()
    }

    private fun openChunk() {
        closeResponse()
        val chunkEnd = if (end > 0) minOf(position + CHUNK, end) - 1 else -1L
        val r = YtHttp.open(url, position, chunkEnd)
        response = r
        input = r.body.byteStream()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (end > 0 && position >= end) return C.RESULT_END_OF_INPUT
        while (true) {
            if (input == null) openChunk()
            val want = if (end > 0) minOf(length.toLong(), end - position).toInt() else length
            val n = input!!.read(buffer, offset, want)
            if (n < 0) {
                closeResponse()
                if (end < 0 || position >= end) return C.RESULT_END_OF_INPUT
                continue // nächstes Stück
            }
            if (n == 0) continue
            position += n
            bytesTransferred(n)
            return n
        }
    }

    override fun getUri(): Uri? = uri

    private fun closeResponse() {
        runCatching { input?.close() }
        runCatching { response?.close() }
        input = null
        response = null
    }

    override fun close() {
        closeResponse()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource()
    }

    companion object {
        private const val CHUNK = 2L * 1024L * 1024L
    }
}
