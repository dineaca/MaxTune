/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.db.entities

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDateTime

@Immutable
@Entity(
    tableName = "song",
    indices = [
        Index(
            value = ["albumId"],
        ),
    ],
)
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(defaultValue = "0")
    val titleOverride: Boolean = false,
    val duration: Int = -1, // in seconds
    val thumbnailUrl: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    @ColumnInfo(defaultValue = "0")
    val explicit: Boolean = false,
    val year: Int? = null,
    val date: LocalDateTime? = null, // ID3 tag property
    val dateModified: LocalDateTime? = null, // file property
    val liked: Boolean = false,
    val likedDate: LocalDateTime? = null,
    @ColumnInfo(defaultValue = "0")
    val likedMore: Boolean = false,
    val likedMoreDate: LocalDateTime? = null,
    val totalPlayTime: Long = 0, // in milliseconds
    val inLibrary: LocalDateTime? = null,
    val dateDownload: LocalDateTime? = LocalDateTime.now(),
    @ColumnInfo(name = "isMusicVideo", defaultValue = "0")
    val isMusicVideo: Boolean = false,
    @ColumnInfo(name = "isPodcast", defaultValue = "0")
    val isPodcast: Boolean = false,
    @ColumnInfo(name = "isLocal", defaultValue = "0")
    val isLocal: Boolean = false,
) {
    fun localToggleLike() =
        copy(
            liked = !liked,
            likedDate = if (!liked) LocalDateTime.now() else null,
            // Un-liking always drops the "liked more" state so likedMore stays a subset of liked.
            likedMore = if (!liked) likedMore else false,
            likedMoreDate = if (!liked) likedMoreDate else null,
        )

    fun toggleLike() =
        if (isLocal) {
            localToggleLike()
        } else {
            copy(
                liked = !liked,
                likedDate = if (!liked) LocalDateTime.now() else null,
                inLibrary = if (!liked) inLibrary ?: LocalDateTime.now() else inLibrary,
                likedMore = if (!liked) likedMore else false,
                likedMoreDate = if (!liked) likedMoreDate else null,
            )
        }

    /**
     * Three-state like cycle used when the "Liked more songs" option is enabled:
     * empty -> liked -> liked+more -> empty. "Liked more" is cumulative, so a
     * liked+more song is a member of both the liked and liked-more playlists.
     */
    fun cycleLikeMore(): SongEntity {
        val now = LocalDateTime.now()
        return when {
            // empty -> liked
            !liked ->
                copy(
                    liked = true,
                    likedDate = now,
                    likedMore = false,
                    likedMoreDate = null,
                    inLibrary = if (isLocal) inLibrary else inLibrary ?: now,
                )
            // liked -> liked + more
            !likedMore ->
                copy(
                    likedMore = true,
                    likedMoreDate = now,
                    inLibrary = if (isLocal) inLibrary else inLibrary ?: now,
                )
            // liked + more -> empty
            else ->
                copy(
                    liked = false,
                    likedDate = null,
                    likedMore = false,
                    likedMoreDate = null,
                )
        }
    }

    fun toggleLibrary() =
        copy(
            liked = if (inLibrary == null) liked else false,
            inLibrary = if (inLibrary == null) LocalDateTime.now() else null,
            likedDate = if (inLibrary == null) likedDate else null,
            likedMore = if (inLibrary == null) likedMore else false,
            likedMoreDate = if (inLibrary == null) likedMoreDate else null,
        )
}

data class LikedSongDate(
    val id: String,
    val likedDate: LocalDateTime?,
)
