/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback.video

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.EOFException

/**
 * Reads a googlevideo stream in requests of [CHUNK_BYTES]: a request for the whole file is slowed down
 * to little more than the bitrate of the video, short ranges are not.
 */
@OptIn(UnstableApi::class)
internal class ChunkedDataSource(
    private val upstream: DataSource,
) : DataSource {
    private var dataSpec: DataSpec? = null
    private var position = 0L
    private var remaining = 0L
    private var remainingInChunk = 0L

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        this.dataSpec = dataSpec
        position = dataSpec.position
        remaining =
            if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                val fileLength = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
                if (fileLength == null) {
                    remainingInChunk = Long.MAX_VALUE
                    return upstream.open(dataSpec).also { length ->
                        remaining = if (length == C.LENGTH_UNSET.toLong()) Long.MAX_VALUE else length
                    }
                }
                fileLength - position
            }
        if (remaining < 0L) {
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        if (remaining > 0L) openChunk()
        return remaining
    }

    private fun openChunk() {
        val spec = checkNotNull(dataSpec)
        val length = minOf(CHUNK_BYTES, remaining)
        upstream.open(
            spec
                .buildUpon()
                .setPosition(position)
                .setLength(length)
                .build(),
        )
        remainingInChunk = length
    }

    override fun read(
        buffer: ByteArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (remainingInChunk == 0L) {
            upstream.close()
            openChunk()
        }
        val count = upstream.read(buffer, offset, minOf(length.toLong(), remainingInChunk).toInt())
        if (count == C.RESULT_END_OF_INPUT) {
            if (remaining == Long.MAX_VALUE) return C.RESULT_END_OF_INPUT
            throw EOFException("The stream ended $remaining bytes early")
        }
        position += count
        if (remaining != Long.MAX_VALUE) remaining -= count
        if (remainingInChunk != Long.MAX_VALUE) remainingInChunk -= count
        return count
    }

    override fun getUri(): Uri? = upstream.uri ?: dataSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        dataSpec = null
        upstream.close()
    }

    class Factory(
        private val upstreamFactory: DataSource.Factory,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstreamFactory.createDataSource())
    }

    private companion object {
        const val CHUNK_BYTES = 1024L * 1024L
    }
}
