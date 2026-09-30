/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.backup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.PlaylistEntity
import moe.rukamori.archivetune.db.entities.PlaylistSongMap
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.utils.reportException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.time.LocalDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Portable snapshot of every playlist, written next to the database copy of a library backup.
 *
 * Nothing is fetched from YouTube while backing up: each playlist is stored with its link
 * (YouTube browse id / URL) and metadata, and its songs are stored as links (video id / URL) plus
 * the metadata already in the database (title, artists, album, duration, artwork). Playlists that
 * only mirror a YouTube playlist, and hold no songs locally, are therefore saved as a link and are
 * loaded online again after a restore. Restored songs are rows keyed by their video id only; their
 * audio is not part of the backup. On play, MusicService serves a song from the download cache when
 * it is fully downloaded, otherwise from the player cache, and otherwise resolves and streams it
 * from YouTube by that id (filling any missing duration at the same time), so nothing needs to be
 * fetched up front. On restore the manifest is parked in [pendingFile] and
 * applied on the next app start, recreating any playlist that is missing and filling any that has
 * no songs.
 */
@Singleton
class PlaylistBackupRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val database: MusicDatabase,
    ) {
        /** Writes the manifest to [output] without closing it. Reads the local database only. */
        suspend fun writeManifest(output: OutputStream) =
            withContext(Dispatchers.IO) {
                val playlists = JSONArray()
                database.allPlaylistsForBackup().forEach { playlist ->
                    currentCoroutineContext().ensureActive()
                    val entity = playlist.playlist
                    // Only what is already stored locally; online-only playlists end up with an empty
                    // list and are restored as a link to the YouTube playlist.
                    val songs =
                        database
                            .playlistSongs(entity.id)
                            .first()
                            .map { entry ->
                                entry.song.toMediaMetadata().copy(setVideoId = entry.map.setVideoId)
                                    .toJson(isLocal = entry.song.song.isLocal)
                            }

                    playlists.put(
                        JSONObject()
                            .put(KEY_ID, entity.id)
                            .put(KEY_NAME, entity.name)
                            .putOpt(KEY_BROWSE_ID, entity.browseId)
                            .putOpt(KEY_URL, entity.shareLink)
                            .putOpt(KEY_PLAY_PARAMS, entity.playEndpointParams)
                            .putOpt(KEY_SHUFFLE_PARAMS, entity.shuffleEndpointParams)
                            .putOpt(KEY_RADIO_PARAMS, entity.radioEndpointParams)
                            .putOpt(KEY_THUMBNAIL, entity.thumbnailUrl)
                            .put(KEY_EDITABLE, entity.isEditable)
                            .put(KEY_LOCAL, entity.isLocal)
                            .putOpt(KEY_BOOKMARKED_AT, entity.bookmarkedAt?.toString())
                            .putOpt(KEY_CREATED_AT, entity.createdAt?.toString())
                            .putOpt(KEY_REMOTE_SONG_COUNT, entity.remoteSongCount)
                            .put(KEY_SONGS, JSONArray().apply { songs.forEach(::put) }),
                    )
                }
                val writer = output.bufferedWriter(Charsets.UTF_8)
                writer.write(
                    JSONObject()
                        .put(KEY_VERSION, MANIFEST_VERSION)
                        .put(KEY_PLAYLISTS, playlists)
                        .toString(),
                )
                writer.flush()
            }

        /**
         * Applies a manifest parked by a restore. Playlists that are missing are recreated, and
         * playlists without songs get the backed-up songs; playlists that already hold songs are
         * left untouched because the restored database is authoritative for them.
         */
        suspend fun applyPendingRestore() =
            withContext(Dispatchers.IO) {
                val file = pendingFile(context)
                if (!file.exists()) return@withContext
                try {
                    val root = JSONObject(file.readText(Charsets.UTF_8))
                    val playlists = root.optJSONArray(KEY_PLAYLISTS) ?: JSONArray()
                    for (index in 0 until playlists.length()) {
                        val json = playlists.optJSONObject(index) ?: continue
                        runCatching { restorePlaylist(json) }.onFailure(::reportException)
                    }
                } catch (e: Exception) {
                    reportException(e)
                } finally {
                    file.delete()
                }
            }

        private suspend fun restorePlaylist(json: JSONObject) {
            val id = json.optString(KEY_ID).takeIf { it.isNotBlank() } ?: return
            val browseId = json.optNullableString(KEY_BROWSE_ID)
            val songArray = json.optJSONArray(KEY_SONGS)
            val songs = songArray?.let(::parseSongs).orEmpty()
            val localSongIds =
                (0 until (songArray?.length() ?: 0))
                    .mapNotNull { songArray?.optJSONObject(it) }
                    .filter { it.optBoolean(KEY_LOCAL, false) }
                    .mapTo(hashSetOf()) { it.optString(KEY_ID) }

            val existing =
                database.getPlaylistById(id)
                    ?: browseId?.let { database.playlistByBrowseId(it).first() }
            if (existing != null && (existing.songCount > 0 || songs.isEmpty())) return

            database.withTransaction {
                val playlistId =
                    existing?.playlist?.id ?: run {
                        val entity =
                            PlaylistEntity(
                                id = id,
                                name = json.optString(KEY_NAME).ifBlank { id },
                                browseId = browseId,
                                thumbnailUrl = json.optNullableString(KEY_THUMBNAIL),
                                isEditable = json.optBoolean(KEY_EDITABLE, true),
                                isLocal = json.optBoolean(KEY_LOCAL, false),
                                bookmarkedAt = json.optDateTime(KEY_BOOKMARKED_AT),
                                createdAt = json.optDateTime(KEY_CREATED_AT) ?: LocalDateTime.now(),
                                remoteSongCount =
                                    if (json.has(KEY_REMOTE_SONG_COUNT)) json.optInt(KEY_REMOTE_SONG_COUNT) else null,
                                playEndpointParams = json.optNullableString(KEY_PLAY_PARAMS),
                                shuffleEndpointParams = json.optNullableString(KEY_SHUFFLE_PARAMS),
                                radioEndpointParams = json.optNullableString(KEY_RADIO_PARAMS),
                            )
                        insert(entity)
                        entity.id
                    }
                songs.forEachIndexed { position, song ->
                    insert(song) { it.copy(isLocal = song.id in localSongIds) }
                    insert(
                        PlaylistSongMap(
                            playlistId = playlistId,
                            songId = song.id,
                            position = position,
                            setVideoId = song.setVideoId,
                        ),
                    )
                }
            }
        }

        /** A song as its link (video id, plus the YouTube Music URL for online songs) and metadata. */
        private fun MediaMetadata.toJson(isLocal: Boolean): JSONObject =
            JSONObject()
                .put(KEY_ID, id)
                .putOpt(KEY_URL, if (isLocal) null else "https://music.youtube.com/watch?v=$id")
                .put(KEY_LOCAL, isLocal)
                .put(KEY_TITLE, title)
                .put(KEY_DURATION, duration)
                .putOpt(KEY_THUMBNAIL, thumbnailUrl)
                .putOpt(KEY_SET_VIDEO_ID, setVideoId)
                .put(KEY_EXPLICIT, explicit)
                .put(KEY_MUSIC_VIDEO, isMusicVideo)
                .put(KEY_PODCAST, isPodcast)
                .putOpt(
                    KEY_ALBUM,
                    album?.let { JSONObject().put(KEY_ID, it.id).put(KEY_TITLE, it.title) },
                ).put(
                    KEY_ARTISTS,
                    JSONArray().apply {
                        artists.forEach { artist ->
                            put(
                                JSONObject()
                                    .putOpt(KEY_ID, artist.id)
                                    .put(KEY_NAME, artist.name)
                                    .putOpt(KEY_THUMBNAIL, artist.thumbnailUrl),
                            )
                        }
                    },
                )

        private fun parseSongs(array: JSONArray): List<MediaMetadata> =
            (0 until array.length()).mapNotNull { index ->
                val json = array.optJSONObject(index) ?: return@mapNotNull null
                val id = json.optString(KEY_ID).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val artists = json.optJSONArray(KEY_ARTISTS)
                MediaMetadata(
                    id = id,
                    title = json.optString(KEY_TITLE),
                    duration = json.optInt(KEY_DURATION, -1),
                    thumbnailUrl = json.optNullableString(KEY_THUMBNAIL),
                    setVideoId = json.optNullableString(KEY_SET_VIDEO_ID),
                    explicit = json.optBoolean(KEY_EXPLICIT, false),
                    isMusicVideo = json.optBoolean(KEY_MUSIC_VIDEO, false),
                    isPodcast = json.optBoolean(KEY_PODCAST, false),
                    album =
                        json.optJSONObject(KEY_ALBUM)?.let { album ->
                            album.optString(KEY_ID).takeIf { it.isNotBlank() }?.let { albumId ->
                                MediaMetadata.Album(id = albumId, title = album.optString(KEY_TITLE))
                            }
                        },
                    artists =
                        (0 until (artists?.length() ?: 0)).mapNotNull { artistIndex ->
                            val artist = artists?.optJSONObject(artistIndex) ?: return@mapNotNull null
                            MediaMetadata.Artist(
                                id = artist.optNullableString(KEY_ID),
                                name = artist.optString(KEY_NAME),
                                thumbnailUrl = artist.optNullableString(KEY_THUMBNAIL),
                            )
                        },
                )
            }

        // JSONObject.optString turns JSON null into the literal "null", so absent values are checked first.
        private fun JSONObject.optNullableString(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

        private fun JSONObject.optDateTime(key: String): LocalDateTime? =
            optNullableString(key)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

        companion object {
            const val BACKUP_ENTRY = "playlists.json"
            private const val PENDING_FILE_NAME = "pending_playlists_restore.json"
            private const val MANIFEST_VERSION = 1

            private const val KEY_VERSION = "version"
            private const val KEY_PLAYLISTS = "playlists"
            private const val KEY_ID = "id"
            private const val KEY_NAME = "name"
            private const val KEY_TITLE = "title"
            private const val KEY_BROWSE_ID = "browseId"
            private const val KEY_URL = "url"
            private const val KEY_PLAY_PARAMS = "playEndpointParams"
            private const val KEY_SHUFFLE_PARAMS = "shuffleEndpointParams"
            private const val KEY_RADIO_PARAMS = "radioEndpointParams"
            private const val KEY_THUMBNAIL = "thumbnailUrl"
            private const val KEY_EDITABLE = "isEditable"
            private const val KEY_LOCAL = "isLocal"
            private const val KEY_BOOKMARKED_AT = "bookmarkedAt"
            private const val KEY_CREATED_AT = "createdAt"
            private const val KEY_REMOTE_SONG_COUNT = "remoteSongCount"
            private const val KEY_SONGS = "songs"
            private const val KEY_DURATION = "duration"
            private const val KEY_SET_VIDEO_ID = "setVideoId"
            private const val KEY_EXPLICIT = "explicit"
            private const val KEY_MUSIC_VIDEO = "isMusicVideo"
            private const val KEY_PODCAST = "isPodcast"
            private const val KEY_ALBUM = "album"
            private const val KEY_ARTISTS = "artists"

            /** Where a restore parks the manifest until the restarted app applies it. */
            fun pendingFile(context: Context): File = File(context.filesDir, PENDING_FILE_NAME)
        }
    }
