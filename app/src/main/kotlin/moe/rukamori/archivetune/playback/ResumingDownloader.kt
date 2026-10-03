package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.Downloader
import androidx.media3.exoplayer.offline.DownloaderFactory
import java.io.IOException

internal class ResumingDownloader(
    private val request: DownloadRequest,
    private val factory: DownloaderFactory,
    private val resetContent: (String) -> Unit,
) : Downloader {
    private val lock = Any()
    private var activeDownloader: Downloader? = null

    @Volatile
    private var cancelled = false

    override fun download(progressListener: Downloader.ProgressListener?) {
        val downloader = factory.createDownloader(request)
        synchronized(lock) {
            if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException()
            activeDownloader = downloader
        }
        try {
            downloader.download(progressListener)
        } catch (exception: DownloadContentChangedException) {
            if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException()
            resetContent(request.customCacheKey ?: request.id)
            progressListener?.onProgress(C.LENGTH_UNSET.toLong(), 0L, 0f)
            throw exception
        } finally {
            synchronized(lock) {
                activeDownloader = null
            }
        }
    }

    override fun cancel() {
        val downloader = synchronized(lock) {
            cancelled = true
            activeDownloader
        }
        downloader?.cancel()
    }

    override fun remove() {
        factory.createDownloader(request).remove()
        resetContent(request.customCacheKey ?: request.id)
    }
}

internal class DownloadContentChangedException : IOException("Download audio content changed")

/**
 * YouTube reports the download's video as unavailable. It is not an [IOException], so DownloadManager
 * fails the download at once instead of retrying a request whose answer cannot change.
 */
internal class DownloadContentUnavailableException(
    mediaId: String,
    cause: Throwable,
) : IllegalStateException("$mediaId is unavailable on YouTube", cause)
