/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.backup

import android.content.Context
import android.net.Uri
import androidx.media3.database.DatabaseProvider
import androidx.media3.exoplayer.offline.DefaultDownloadIndex
import androidx.media3.exoplayer.offline.Download
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.AiProvider
import moe.rukamori.archivetune.constants.UpdateStatePreferenceKeyNames
import moe.rukamori.archivetune.db.InternalDatabase
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.downloads.FrequentlyPlayedDownloads
import moe.rukamori.archivetune.downloads.RestoredDownloadDates
import moe.rukamori.archivetune.downloads.RestoredDownloadsRepository
import moe.rukamori.archivetune.errorlog.ErrorLogArchiveRepository
import moe.rukamori.archivetune.extensions.zipOutputStream
import moe.rukamori.archivetune.modules.ModuleRepository
import moe.rukamori.archivetune.utils.dataStore
import moe.rukamori.archivetune.utils.reportException
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class BackupArchiveStep {
    EXPORT_SETTINGS,
    CHECKPOINT_DATABASE,
    COPY_DATABASE_FILE,
}

data class BackupArchiveProgress(
    val step: BackupArchiveStep,
    val fileName: String? = null,
    val percent: Int,
    val indeterminate: Boolean,
)

@Singleton
class BackupArchiveRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
        private val operationCoordinator: BackupOperationCoordinator,
        private val downloadDatabaseProvider: DatabaseProvider,
        private val playlistBackupRepository: PlaylistBackupRepository,
        private val modules: ModuleRepository,
    ) {
        suspend fun createBackup(
            uri: Uri,
            categories: Set<BackupArchiveCategory>,
            onProgress: (BackupArchiveProgress) -> Unit = {},
        ) = withContext(Dispatchers.IO) {
            operationCoordinator.withLock {
                require(categories.isNotEmpty()) { "At least one backup category is required" }

                val includeSettings = BackupArchiveCategory.SETTINGS in categories
                val includeAccount = BackupArchiveCategory.ACCOUNT in categories
                val includeLibrary = BackupArchiveCategory.LIBRARY in categories
                val includeDownloads = BackupArchiveCategory.DOWNLOADS in categories
                val includeHome = BackupArchiveCategory.HOME in categories
                // Home screen items travel in their own entry, so they are only in the archive when
                // that category is picked, independently of the app settings.
                val settingsExcludedKeys =
                    (if (includeAccount) emptySet() else ACCOUNT_PREFERENCE_KEYS) + HOME_PREFERENCE_KEYS
                val dbFile = context.getDatabasePath(InternalDatabase.DB_NAME)
                val dbFiles =
                    if (includeLibrary) {
                        listOf(
                            dbFile,
                            dbFile.resolveSibling("${InternalDatabase.DB_NAME}-wal"),
                        ).filter { it.exists() }
                    } else {
                        emptyList()
                    }

                val totalUnits =
                    (if (includeSettings) 1 else 0) +
                        (if (includeHome) 1 else 0) +
                        (if (includeDownloads) 1 else 0) +
                        (if (includeLibrary) 1 else 0) +
                        dbFiles.size
                val unitSpan = 100f / totalUnits.coerceAtLeast(1)
                var completedUnits = 0
                var lastProgress: BackupArchiveProgress? = null

                fun emit(
                    step: BackupArchiveStep,
                    fileName: String? = null,
                    unitFraction: Float = 0f,
                    indeterminate: Boolean = false,
                ) {
                    val progress =
                        BackupArchiveProgress(
                            step = step,
                            fileName = fileName,
                            percent =
                                ((completedUnits + unitFraction.coerceIn(0f, 1f)) * unitSpan)
                                    .roundToInt()
                                    .coerceIn(0, 100),
                            indeterminate = indeterminate,
                        )
                    if (progress != lastProgress) {
                        lastProgress = progress
                        onProgress(progress)
                    }
                }

                val output =
                    context.contentResolver.openOutputStream(uri, "wt")
                        ?: throw IllegalStateException("Failed to open backup destination")
                output.buffered().zipOutputStream().use { zipStream ->
                    if (includeSettings) {
                        emit(BackupArchiveStep.EXPORT_SETTINGS, indeterminate = true)
                        zipStream.putNextEntry(ZipEntry(SETTINGS_XML_FILENAME))
                        // "Enable scheduled backup" goes along, under a MaxTune-only name, so a
                        // restore can tell whether the schedule was on; it is never applied as is.
                        writeSettingsToXml(
                            outputStream = zipStream,
                            renamedDeviceBoundKeys =
                                mapOf(
                                    ScheduledBackupRepository.ENABLED_PREFERENCE_KEY_NAME to
                                        ScheduledBackupRepository.BACKUP_ENABLED_ENTRY_NAME,
                                ),
                        ) { name -> name !in settingsExcludedKeys }
                        zipStream.closeEntry()
                        zipStream.putNextEntry(ZipEntry(ModuleRepository.BACKUP_ENTRY))
                        zipStream.write(modules.exportPortable())
                        zipStream.closeEntry()
                        completedUnits++
                    }

                    if (includeHome) {
                        // The Home feed as last drawn (shelves with their playlists and items), the
                        // catalogue of shelves it offered and the Speed dial pins.
                        emit(BackupArchiveStep.EXPORT_SETTINGS, HOME_XML_FILENAME, indeterminate = true)
                        zipStream.putNextEntry(ZipEntry(HOME_XML_FILENAME))
                        writeSettingsToXml(zipStream) { name -> name in HOME_PREFERENCE_KEYS }
                        zipStream.closeEntry()
                        completedUnits++
                    }

                    if (includeDownloads) {
                        // Records which songs are downloaded, so a restore offers to download exactly those.
                        emit(
                            BackupArchiveStep.COPY_DATABASE_FILE,
                            RestoredDownloadsRepository.DOWNLOADED_SONGS_BACKUP_ENTRY,
                            indeterminate = true,
                        )
                        // Without the list a restore falls back to its older guess, so a failed read only
                        // leaves the entry out instead of failing the whole backup.
                        val indexed =
                            try {
                                indexedDownloads()
                            } catch (e: IOException) {
                                reportException(e)
                                null
                            }
                        if (indexed != null) {
                            // Songs of a restored backup that are not downloaded again yet are still
                            // the user's downloads; without them a backup made soon after a restore
                            // would offer nothing to download.
                            val waiting =
                                try {
                                    RestoredDownloadsRepository.queuedSongs(context)
                                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                                    throw cancellation
                                } catch (e: Exception) {
                                    reportException(e)
                                    emptyList()
                                }
                            val backedUp =
                                (indexed + waiting.map { song -> BackedUpDownload(song = song, startTimeMs = 0L) })
                                    .distinctBy { download -> download.song.id }
                            val downloadedSongs = backedUp.map(BackedUpDownload::song)
                            // Their download date, date added, listening time and play counts, so a
                            // restore keeps them even without the library database. A failed read only
                            // leaves them out.
                            val histories =
                                try {
                                    songHistories(backedUp)
                                } catch (cancellation: kotlinx.coroutines.CancellationException) {
                                    throw cancellation
                                } catch (e: Exception) {
                                    reportException(e)
                                    emptyList()
                                }
                            zipStream.putNextEntry(ZipEntry(RestoredDownloadsRepository.DOWNLOADED_SONGS_BACKUP_ENTRY))
                            RestoredDownloadsRepository.writeManifest(zipStream, downloadedSongs, histories)
                            zipStream.closeEntry()
                        }
                        completedUnits++
                    }

                    if (includeLibrary) {
                        // Portable copy of every playlist (as its YouTube link plus metadata) and its songs
                        // (as links plus metadata), read from the local database only; nothing is fetched
                        // online. A failure only leaves the entry out; the database copy below still
                        // carries the playlists.
                        emit(
                            BackupArchiveStep.COPY_DATABASE_FILE,
                            PlaylistBackupRepository.BACKUP_ENTRY,
                            indeterminate = true,
                        )
                        try {
                            val manifest = java.io.ByteArrayOutputStream()
                            playlistBackupRepository.writeManifest(manifest)
                            zipStream.putNextEntry(ZipEntry(PlaylistBackupRepository.BACKUP_ENTRY))
                            manifest.writeTo(zipStream)
                            zipStream.closeEntry()
                        } catch (cancellation: kotlinx.coroutines.CancellationException) {
                            throw cancellation
                        } catch (e: Exception) {
                            reportException(e)
                        }

                        emit(BackupArchiveStep.CHECKPOINT_DATABASE, indeterminate = true)
                        database.awaitIdle()
                        database.checkpoint()
                        completedUnits++

                        val buffer = ByteArray(BUFFER_SIZE)
                        val connection = database.openHelper.writableDatabase
                        connection.beginTransactionNonExclusive()
                        try {
                            listOf(dbFile, dbFile.resolveSibling("${InternalDatabase.DB_NAME}-wal"))
                                .filter { it.exists() }
                                .forEach { file ->
                                    val fileSize = file.length().coerceAtLeast(1L)
                                    var bytesCopied = 0L
                                    emit(BackupArchiveStep.COPY_DATABASE_FILE, file.name)
                                    zipStream.putNextEntry(ZipEntry(file.name))
                                    FileInputStream(file).use { input ->
                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val read = input.read(buffer)
                                            if (read <= 0) break
                                            zipStream.write(buffer, 0, read)
                                            bytesCopied += read
                                            emit(
                                                step = BackupArchiveStep.COPY_DATABASE_FILE,
                                                fileName = file.name,
                                                unitFraction = bytesCopied.toFloat() / fileSize.toFloat(),
                                            )
                                        }
                                    }
                                    zipStream.closeEntry()
                                    completedUnits++
                                }
                        } finally {
                            connection.endTransaction()
                        }
                    }
                }
            }
        }

        /**
         * The songs in the download index, read straight from it, each marked when "Auto download
         * frequently played" downloaded it. Downloads that are queued, paused, still running or
         * failed are the user's downloads as much as finished ones: leaving them out lost them for
         * good once such a backup was restored. Only downloads being removed are left out.
         */
        private fun indexedDownloads(): List<BackedUpDownload> {
            val frequentlyPlayedIds = FrequentlyPlayedDownloads.songIds(context)
            return buildList {
                DefaultDownloadIndex(downloadDatabaseProvider).getDownloads().use { cursor ->
                    while (cursor.moveToNext()) {
                        val download = cursor.download
                        if (download.state == Download.STATE_REMOVING) continue
                        val request = download.request
                        add(
                            BackedUpDownload(
                                song =
                                    RestoredDownloadsRepository.RestoredSong(
                                        id = request.id,
                                        title = request.data.toString(Charsets.UTF_8),
                                        frequentlyPlayed = request.id in frequentlyPlayedIds,
                                    ),
                                startTimeMs = download.startTimeMs,
                            ),
                        )
                    }
                }
            }
        }

        /**
         * The download date, date added, listening time and monthly play counts of [downloads]. The
         * download date is the one a restore brought back when it is earlier than the download's own.
         */
        private fun songHistories(downloads: List<BackedUpDownload>): List<RestoredDownloadsRepository.SongHistory> {
            val restoredDates = RestoredDownloadDates.dates(context)
            return downloads.distinctBy { download -> download.song.id }.chunked(SONG_QUERY_CHUNK_SIZE).flatMap { chunk ->
                val ids = chunk.map { download -> download.song.id }
                val playCounts = database.playCountsOfSongs(ids).groupBy { playCount -> playCount.song }
                val songs = database.songEntitiesByIds(ids).associateBy { song -> song.id }
                chunk.map { download ->
                    val songId = download.song.id
                    val song = songs[songId]
                    RestoredDownloadsRepository.SongHistory(
                        id = songId,
                        dateDownload = song?.dateDownload,
                        inLibrary = song?.inLibrary,
                        totalPlayTime = song?.totalPlayTime ?: 0L,
                        playCounts =
                            playCounts[songId]
                                .orEmpty()
                                .filter { playCount -> playCount.count > 0 }
                                .map { playCount ->
                                    RestoredDownloadsRepository.MonthlyPlayCount(
                                        year = playCount.year,
                                        month = playCount.month,
                                        count = playCount.count,
                                    )
                                },
                        downloadedAtMs =
                            listOfNotNull(
                                restoredDates[songId],
                                download.startTimeMs.takeIf { it > 0L },
                            ).minOrNull(),
                    )
                }
            }
        }

        /**
         * A song the backup lists as downloaded: its song and when its download was first started, in
         * epoch milliseconds, or 0 for a restored song that is not downloaded again yet.
         */
        private data class BackedUpDownload(
            val song: RestoredDownloadsRepository.RestoredSong,
            val startTimeMs: Long,
        )

        /**
         * Writes the preferences accepted by [includeKey]. Device-bound preferences are left out,
         * except the keys of [renamedDeviceBoundKeys], which are written under the mapped name: a
         * restore only reads those names and never applies them, and apps that restore every key
         * they find (ArchiveTune) do not know them.
         */
        private suspend fun writeSettingsToXml(
            outputStream: OutputStream,
            renamedDeviceBoundKeys: Map<String, String> = emptyMap(),
            includeKey: (String) -> Boolean,
        ) {
            val preferences =
                context.dataStore.data
                    .first()
                    .asMap()
            val serializer = android.util.Xml.newSerializer()
            serializer.setOutput(outputStream, Charsets.UTF_8.name())
            serializer.startDocument(Charsets.UTF_8.name(), true)
            serializer.startTag(null, "ArchiveTuneBackup")
            serializer.startTag(null, "Settings")

            preferences.forEach { (key, value) ->
                if (!includeKey(key.name)) return@forEach
                val renamed = renamedDeviceBoundKeys[key.name]
                when {
                    renamed != null -> serializer.writePreference(renamed, value)
                    isPortablePreferenceKey(key.name) -> serializer.writePreference(key.name, value)
                }
            }

            serializer.endTag(null, "Settings")
            serializer.endTag(null, "ArchiveTuneBackup")
            serializer.endDocument()
            serializer.flush()
        }

        private fun org.xmlpull.v1.XmlSerializer.writePreference(
            name: String,
            value: Any,
        ) {
            val tagName =
                when (value) {
                    is Boolean -> "boolean"
                    is Int -> "int"
                    is Long -> "long"
                    is Float -> "float"
                    is String -> "string"
                    is Set<*> -> "string-set"
                    else -> return
                }
            startTag(null, tagName)
            attribute(null, "name", name)
            if (value is Set<*>) {
                value.forEach { item ->
                    startTag(null, "item")
                    text(item.toString())
                    endTag(null, "item")
                }
            } else {
                attribute(null, "value", value.toString())
            }
            endTag(null, tagName)
        }

        companion object {
            const val SETTINGS_XML_FILENAME = "settings.xml"
            const val HOME_XML_FILENAME = "home.xml"
            private const val BUFFER_SIZE = 64 * 1024

            // Songs read per query, below SQLite's limit of 999 bound variables.
            private const val SONG_QUERY_CHUNK_SIZE = 500

            /**
             * Whether the preference [name] may travel in a backup. Device-bound values (the scheduled
             * backup folder and its run state, the selected error log folder) and the update state of
             * this installation never do. A restore relies on the same rule to leave them untouched,
             * also when an older backup still carries them, so a new device-bound key belongs here only.
             */
            fun isPortablePreferenceKey(name: String): Boolean =
                name !in ScheduledBackupRepository.NON_PORTABLE_PREFERENCE_KEYS &&
                    name !in ErrorLogArchiveRepository.NON_PORTABLE_PREFERENCE_KEYS &&
                    name !in UpdateStatePreferenceKeyNames

            /**
             * Preferences holding the Home screen items: the feed snapshot (every shelf with its
             * playlists and items), the catalogue of shelves it offered, and the Speed dial pins.
             */
            val HOME_PREFERENCE_KEYS: Set<String> =
                setOf(
                    "homeContentSnapshot",
                    "homeSectionCatalog",
                    "speedDialSongIds",
                )

            val ACCOUNT_PREFERENCE_KEYS: Set<String> =
                setOf(
                    "innerTubeCookie",
                    "visitorData",
                    "dataSyncId",
                    "poToken",
                    "poTokenGvs",
                    "poTokenPlayer",
                    "poTokenSourceUrl",
                    "webClientPoTokenEnabled",
                    "accountName",
                    "accountEmail",
                    "accountChannelHandle",
                    "useLoginForBrowse",
                    "lastfmSession",
                    "lastfmUsername",
                    "lastfmProvider",
                    "lastfmCustomEndpoint",
                    "lastfmApiKeyOverride",
                    "lastfmSecretOverride",
                    "paxsenixApiKey",
                    "listenbrainz_token",
                    "discordToken",
                    "discordUsername",
                    "discordName",
                    "proxyUsername",
                    "proxyPassword",
                    "spotify_sp_dc",
                    "spotify_sp_key",
                    "spotify_access_token",
                    "spotify_access_token_expires_at",
                    "spotify_account_name",
                    "spotify_account_avatar_url",
                    // The active AI provider's API key; the copies remembered for every provider
                    // (AiIntegrationSettingsRepository.providerApiKeyKey) are added below.
                    "ai_api_key",
                ) + AiProvider.entries.map { provider -> "ai_api_key_${provider.name}" }
        }
    }

enum class BackupArchiveCategory {
    LIBRARY,
    ACCOUNT,
    SETTINGS,
    DOWNLOADS,
    HOME,
}
