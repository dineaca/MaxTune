/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.bestpart

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.db.entities.LyricsEntity
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.YouTubeClient
import moe.rukamori.archivetune.lyrics.LyricsUtils
import moe.rukamori.archivetune.modules.ModuleNetworkPolicy
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BestPartRepository
    @Inject
    constructor(
        private val database: MusicDatabase,
    ) {
        private val client by lazy {
            ModuleNetworkPolicy
                .client(streaming = false)
                .newBuilder()
                .callTimeout(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .build()
        }

        private val samplesByVideoId =
            object : LinkedHashMap<String, List<ReplaySample>>(MAX_CACHED_VIDEOS, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<ReplaySample>>): Boolean =
                    size > MAX_CACHED_VIDEOS
            }

        /** Where the best part of a song starts, or null when neither listeners nor lyrics point one out. */
        suspend fun findBestPart(
            mediaId: String,
            durationMs: Long,
        ): Long? =
            withContext(Dispatchers.Default) {
                BestPartFinder.find(
                    samples = replaySamples(mediaId),
                    lines = timedLines(mediaId),
                    durationMs = durationMs,
                )
            }

        /** Empty when YouTube has no data for the song or cannot be reached. */
        private suspend fun replaySamples(mediaId: String): List<ReplaySample> {
            if (!VIDEO_ID.matches(mediaId)) return emptyList()
            synchronized(samplesByVideoId) { samplesByVideoId[mediaId] }?.let { return it }
            return try {
                val samples = parseSamples(requestWatchPage(mediaId))
                synchronized(samplesByVideoId) { samplesByVideoId[mediaId] = samples }
                samples
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Most replayed data of %s could not be loaded", mediaId)
                emptyList()
            }
        }

        /** Sent without the account and visitor data; the answer is the same for everyone. */
        private suspend fun requestWatchPage(videoId: String): String {
            val webClient = YouTubeClient.WEB
            val body =
                buildJsonObject {
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", webClient.clientName)
                            put("clientVersion", webClient.clientVersion)
                            put("hl", YouTube.locale.hl)
                            put("gl", YouTube.locale.gl)
                        }
                    }
                    put("videoId", videoId)
                }.toString()
            val request =
                Request
                    .Builder()
                    .url(WATCH_PAGE_URL)
                    .header("User-Agent", webClient.userAgent)
                    .header("Origin", YouTubeClient.ORIGIN_YOUTUBE)
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
            return runInterruptible(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    response.body?.string().orEmpty()
                }
            }
        }

        private fun parseSamples(response: String): List<ReplaySample> {
            if (response.isBlank()) return emptyList()
            val mutations =
                Json
                    .parseToJsonElement(response)
                    .child("frameworkUpdates")
                    .child("entityBatchUpdate")
                    .child("mutations") as? JsonArray ?: return emptyList()
            val markers =
                mutations.firstNotNullOfOrNull { mutation ->
                    val markerList = mutation.child("payload").child("macroMarkersListEntity").child("markersList")
                    val isHeatmap = markerList.child("markerType").text() == HEATMAP_MARKER_TYPE
                    if (isHeatmap) markerList.child("markers") as? JsonArray else null
                } ?: return emptyList()
            return markers
                .mapNotNull { marker ->
                    ReplaySample(
                        startMs = marker.child("startMillis").text()?.toLongOrNull() ?: return@mapNotNull null,
                        durationMs = marker.child("durationMillis").text()?.toLongOrNull() ?: return@mapNotNull null,
                        intensity = marker.child("intensityScoreNormalized").text()?.toFloatOrNull() ?: 0f,
                    )
                }.sortedBy { it.startMs }
        }

        private suspend fun timedLines(mediaId: String): List<TimedLine> {
            val lyrics =
                database
                    .getLyricsById(mediaId)
                    ?.lyrics
                    ?.let(LyricsUtils::normalizeLyricsText)
                    ?.takeUnless { it.isBlank() || it == LyricsEntity.LYRICS_NOT_FOUND }
                    ?: return emptyList()
            val entries =
                try {
                    if (LyricsUtils.isTtml(lyrics)) LyricsUtils.parseTtml(lyrics) else LyricsUtils.parseLyrics(lyrics)
                } catch (error: Exception) {
                    Timber.tag(TAG).w(error, "Lyrics of %s could not be read", mediaId)
                    emptyList()
                }
            return entries.filterNot { it.isInstrumental }.map { TimedLine(startMs = it.time, text = it.text) }
        }

        private fun JsonElement?.child(name: String): JsonElement? = (this as? JsonObject)?.get(name)

        private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull

        private companion object {
            const val TAG = "BestPart"
            const val WATCH_PAGE_URL = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
            const val HEATMAP_MARKER_TYPE = "MARKER_TYPE_HEATMAP"
            const val REQUEST_TIMEOUT_SECONDS = 12L
            const val MAX_CACHED_VIDEOS = 50
            val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")
        }
    }
