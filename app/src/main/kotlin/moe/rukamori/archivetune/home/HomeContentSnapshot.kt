/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.home

import androidx.datastore.preferences.core.stringPreferencesKey
import moe.rukamori.archivetune.innertube.models.WatchEndpoint
import org.json.JSONArray
import org.json.JSONObject

/**
 * The Home feed's available content, before surface-specific visibility and ordering.
 *
 * Android Auto used to rebuild "Home" from its own queries — a different Quick picks query, its own
 * YouTube Music request, its own idea of which shelves exist. The result disagreed with the phone in
 * both directions: shelves the phone never drew (an empty "Your YouTube playlists") appeared in the
 * car, and shelves the phone filled came up empty there. The car now reads this snapshot instead,
 * so one feed decides what exists and what is in it, while each surface controls its own layout.
 *
 * Identity and playlist playback context only. Playback still resolves through the database and
 * InnerTube, so nothing here is treated as a cache of song data.
 */
enum class HomeSnapshotItemType {
    LOCAL_SONG,
    LOCAL_ALBUM,
    LOCAL_ARTIST,
    LOCAL_PLAYLIST,
    ONLINE_SONG,
    ONLINE_ALBUM,
    ONLINE_ARTIST,
    ONLINE_PLAYLIST,
    ;

    val isSong: Boolean get() = this == LOCAL_SONG || this == ONLINE_SONG

    companion object {
        fun from(raw: String?): HomeSnapshotItemType? = entries.firstOrNull { it.name == raw }
    }
}

data class HomeSnapshotItem(
    val type: HomeSnapshotItemType,
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val thumbnailUrl: String? = null,
    val playEndpoint: WatchEndpoint? = null,
)

data class HomeSnapshotSection(
    val key: String,
    /** Server-provided label for remote shelves; null for built-ins, which resolve from resources. */
    val title: String?,
    val items: List<HomeSnapshotItem>,
    val children: List<HomeSnapshotSection> = emptyList(),
)

/**
 * User-visible state derived from the account's feed, not a user setting.
 *
 * It is rewritten from scratch on every Home render, so it must stay on
 * `BackupArchiveRepository.NON_PORTABLE_PREFERENCE_KEYS`-style reasoning: restoring another device's
 * snapshot would only be overwritten by the next feed load.
 */
val HomeContentSnapshotKey = stringPreferencesKey("homeContentSnapshot")

fun serializeHomeContentSnapshot(sections: List<HomeSnapshotSection>): String =
    sections.toSnapshotJson().toString()

private fun List<HomeSnapshotSection>.toSnapshotJson(): JSONArray =
    JSONArray()
        .apply {
            this@toSnapshotJson.forEach { section ->
                put(
                    JSONObject()
                        .put("k", section.key)
                        .put("t", section.title ?: JSONObject.NULL)
                        .put("c", section.children.toSnapshotJson())
                        .put(
                            "i",
                            JSONArray().apply {
                                section.items.forEach { item ->
                                    put(
                                        JSONObject()
                                            .put("y", item.type.name)
                                            .put("id", item.id)
                                            .put("n", item.title)
                                            .put("s", item.subtitle ?: JSONObject.NULL)
                                            .put("a", item.thumbnailUrl ?: JSONObject.NULL)
                                            .put("playEndpoint", item.playEndpoint?.let { endpoint ->
                                                JSONObject()
                                                    .put("videoId", endpoint.videoId ?: JSONObject.NULL)
                                                    .put("playlistId", endpoint.playlistId ?: JSONObject.NULL)
                                                    .put("params", endpoint.params ?: JSONObject.NULL)
                                                    .put("index", endpoint.index ?: JSONObject.NULL)
                                                    .put("playlistSetVideoId", endpoint.playlistSetVideoId ?: JSONObject.NULL)
                                            } ?: JSONObject.NULL),
                                    )
                                }
                            },
                        ),
                )
            }
        }

fun deserializeHomeContentSnapshot(raw: String?): List<HomeSnapshotSection> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        JSONArray(raw).toSnapshotSections()
    }.getOrElse { emptyList() }
}

private fun JSONArray?.toSnapshotSections(): List<HomeSnapshotSection> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            val section = optJSONObject(index) ?: continue
            val key = section.optString("k").takeIf { it.isNotBlank() } ?: continue
            add(
                HomeSnapshotSection(
                    key = key,
                    title = section.optNullableString("t"),
                    items = section.optJSONArray("i").toSnapshotItems(),
                    children = section.optJSONArray("c").toSnapshotSections(),
                ),
            )
        }
    }
}

private fun JSONArray?.toSnapshotItems(): List<HomeSnapshotItem> {
    if (this == null) return emptyList()
    return buildList {
        for (index in 0 until length()) {
            val item = optJSONObject(index) ?: continue
            val type = HomeSnapshotItemType.from(item.optString("y")) ?: continue
            val id = item.optString("id").takeIf { it.isNotBlank() } ?: continue
            add(
                HomeSnapshotItem(
                    type = type,
                    id = id,
                    title = item.optString("n"),
                    subtitle = item.optNullableString("s"),
                    thumbnailUrl = item.optNullableString("a"),
                    playEndpoint = item.optJSONObject("playEndpoint")?.let { endpoint ->
                        WatchEndpoint(
                            videoId = endpoint.optNullableString("videoId"),
                            playlistId = endpoint.optNullableString("playlistId"),
                            params = endpoint.optNullableString("params"),
                            index = (endpoint.opt("index") as? Number)?.toInt(),
                            playlistSetVideoId = endpoint.optNullableString("playlistSetVideoId"),
                        )
                    },
                ),
            )
        }
    }
}

// `optString` turns JSON null into the literal "null", which would surface as a subtitle reading
// "null" under every row that has none.
private fun JSONObject.optNullableString(name: String): String? =
    if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
