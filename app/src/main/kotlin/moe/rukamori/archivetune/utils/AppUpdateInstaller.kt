/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.BuildConfig
import okhttp3.ConnectionPool
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * Downloads the latest stable release APK from GitHub (or its GitLab mirror when GitHub fails) and
 * hands it to the system package installer, so the user does not have to download and install the
 * update by hand.
 *
 * Installing requires the "install unknown apps" special access for this app
 * ([android.Manifest.permission.REQUEST_INSTALL_PACKAGES]); see [canInstallPackages] and
 * [installPermissionSettingsIntent].
 */
object AppUpdateInstaller {
    data class Progress(
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) {
        val fraction: Float?
            get() =
                totalBytes
                    .takeIf { it > 0L }
                    ?.let { downloadedBytes.toFloat() / it.toFloat() }
                    ?.coerceIn(0f, 1f)
    }

    /** Raised when the user has not allowed this app to install packages. */
    class InstallPermissionRequiredException : IllegalStateException("Permission to install updates is not granted")

    private val client by lazy {
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(30, TimeUnit.SECONDS)
                    readTimeout(60, TimeUnit.SECONDS)
                    connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
                    retryOnConnectionFailure(true)
                    followRedirects(true)
                }
            }
        }
    }

    val isSupported: Boolean
        get() = BuildConfig.UPDATER_AVAILABLE

    /** Whether the user allowed this app to install packages ("install unknown apps"). */
    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /** Opens the system screen where the user grants this app the "install unknown apps" access. */
    fun installPermissionSettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Downloads and verifies the update APK. The install permission is not needed for this step;
     * it is checked by [install], right before the APK is handed to the system installer.
     */
    suspend fun download(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): Result<File> {
        if (!isSupported) {
            return Result.failure(IllegalStateException("In-app updates are not available for this build"))
        }

        return try {
            val apkFile =
                withContext(Dispatchers.IO) {
                    downloadApkWithMirrorFallback(context.applicationContext, url, onProgress)
                        .also { verifyApk(context.applicationContext, it) }
                }
            Result.success(apkFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Hands an APK produced by [download] to the system installer. Fails with
     * [InstallPermissionRequiredException] while the user has not allowed this app to install packages.
     */
    fun install(
        context: Context,
        apkFile: File,
    ): Result<Unit> {
        if (!isSupported) {
            return Result.failure(IllegalStateException("In-app updates are not available for this build"))
        }
        if (!apkFile.isFile) {
            return Result.failure(IOException("The downloaded update is no longer available"))
        }
        if (!canInstallPackages(context)) {
            return Result.failure(InstallPermissionRequiredException())
        }

        return runCatching { installApk(context, apkFile) }
    }

    /**
     * Downloads from [url]; when that fails and [url] is a GitHub release download of MaxTune's own
     * repository, downloads the same file from the GitLab mirror instead.
     */
    private suspend fun downloadApkWithMirrorFallback(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): File =
        try {
            downloadApk(context, url, onProgress)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val mirrorUrl = RepositoryMirror.mirrorUrlOrNull(url) ?: throw error
            try {
                downloadApk(context, mirrorUrl, onProgress)
            } catch (mirrorError: CancellationException) {
                throw mirrorError
            } catch (mirrorError: Exception) {
                error.addSuppressed(mirrorError)
                throw error
            }
        }

    private suspend fun downloadApk(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): File {
        if (url.isBlank()) {
            throw IOException("Update download URL is empty")
        }

        val updateDir = File(context.cacheDir, UpdateDirectoryName)
        updateDir.mkdirs()
        updateDir.listFiles()?.forEach { file -> file.deleteRecursively() }

        val downloadedFile = File(updateDir, DownloadFileName)

        client.prepareGet(url).execute { response ->
            val responseCode = response.status.value
            if (responseCode !in 200..299) {
                throw IOException("Update download failed: HTTP $responseCode")
            }

            val totalBytes = response.contentLength() ?: -1L
            val channel = response.bodyAsChannel()
            downloadedFile.outputStream().use { output ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var downloadedBytes = 0L
                var lastUpdateMs = 0L
                while (!channel.isClosedForRead) {
                    currentCoroutineContext().ensureActive()
                    val read = channel.readAvailable(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    downloadedBytes += read.toLong()
                    val now = System.currentTimeMillis()
                    if (now - lastUpdateMs >= PROGRESS_UPDATE_INTERVAL_MS) {
                        emitProgress(downloadedBytes, totalBytes, onProgress)
                        lastUpdateMs = now
                    }
                }
                emitProgress(downloadedBytes, totalBytes, onProgress)
            }
        }

        if (!downloadedFile.containsApkManifest()) {
            downloadedFile.delete()
            throw IOException("The downloaded update is not a valid APK")
        }
        return downloadedFile.renameAsApk()
    }

    /**
     * Rejects an APK that is not an update of this app: a different package name, or a lower
     * version code than the installed build (the installer would refuse a downgrade anyway).
     */
    private fun verifyApk(
        context: Context,
        apkFile: File,
    ) {
        val archiveInfo: PackageInfo =
            context.packageManager.getPackageArchiveInfoCompat(apkFile.absolutePath)
                ?: throw IOException("The downloaded update could not be read")
        if (archiveInfo.packageName != context.packageName) {
            apkFile.delete()
            throw IOException("The downloaded update belongs to another app (${archiveInfo.packageName})")
        }
        val installedVersionCode =
            runCatching {
                PackageInfoCompat.getLongVersionCode(
                    context.packageManager.getPackageInfoCompat(context.packageName),
                )
            }.getOrNull()
        val archiveVersionCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        if (installedVersionCode != null && archiveVersionCode < installedVersionCode) {
            apkFile.delete()
            throw IOException("The downloaded update is older than the installed version")
        }
    }

    private fun PackageManager.getPackageArchiveInfoCompat(path: String): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            getPackageArchiveInfo(path, 0)
        }

    private fun PackageManager.getPackageInfoCompat(packageName: String): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            getPackageInfo(packageName, 0)
        }

    private suspend fun emitProgress(
        downloadedBytes: Long,
        totalBytes: Long,
        onProgress: (Progress) -> Unit,
    ) {
        withContext(Dispatchers.Main.immediate) {
            onProgress(Progress(downloadedBytes, totalBytes))
        }
    }

    private fun File.containsApkManifest(): Boolean =
        runCatching {
            ZipFile(this).use { zip -> zip.getEntry("AndroidManifest.xml") != null }
        }.getOrDefault(false)

    private fun File.renameAsApk(): File {
        val apkFile = File(parentFile, ApkFileName)
        if (this == apkFile) return this
        if (!renameTo(apkFile)) {
            copyTo(apkFile, overwrite = true)
            delete()
        }
        return apkFile
    }

    private fun installApk(
        context: Context,
        apkFile: File,
    ) {
        val uri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.FileProvider",
                apkFile,
            )
        val intent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, ApkMimeType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Lets the updated version reopen the app once the install finishes; see AppUpdateRestart.
        AppUpdateRestart.markPending(context)
        try {
            context.startActivity(intent)
        } catch (e: Throwable) {
            AppUpdateRestart.clearPending(context)
            throw e
        }
    }

    private const val UpdateDirectoryName = "app_update"
    private const val DownloadFileName = "archive-tune-update.download"
    private const val ApkFileName = "archive-tune-update.apk"
    private const val ApkMimeType = "application/vnd.android.package-archive"
    private const val STREAM_BUFFER_SIZE = 256 * 1024
    private const val PROGRESS_UPDATE_INTERVAL_MS = 200L
}
