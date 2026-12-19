/*
 * Adapted from BitChord (https://github.com/kushagrasinghx/BitChord),
 * data/sources/addon/AddonClient.kt, AddonModels.kt and SourceFormats.kt,
 * Copyright (C) 2026 BitChord Project, licensed under the GNU General Public License v3.0.
 *
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.modules

import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** An installed HTTP addon: the base its endpoints hang off and the manifest it published. */
class HttpAddonDescriptor(val baseUrl: String, val manifest: JSONObject) {
    /** `allowDownloads: 0` keeps the addon to playback; absent means downloads are allowed. */
    val allowDownloads: Boolean get() = HttpAddon.flag(manifest.opt("allowDownloads")) ?: true

    /** `checkValidLossless: 1` asks for the addon to be used only on an output that carries lossless audio. */
    val requiresLosslessOutput: Boolean get() = HttpAddon.flag(manifest.opt("checkValidLossless")) ?: false
}

/**
 * The HTTP addon protocol: `{base}/manifest.json`, `{base}/search?q=` and `{base}/stream/{id}`, with the
 * addon's settings sent as query parameters on every request. Addons that require app attestation
 * (`bitchordAuth`) are not supported.
 */
object HttpAddon {
    const val FORMAT = "maxtune.http-addon"
    const val TYPE = "http_addon"
    const val QUALITY_KEY = "quality"
    private const val PREFIX = "{\"format\":\"$FORMAT\""
    private const val MAX_MANIFEST_CHARS = 256 * 1024
    private val descriptors = ConcurrentHashMap<String, HttpAddonDescriptor>()

    fun isSource(source: String): Boolean = source.startsWith(PREFIX)

    fun source(descriptor: HttpAddonDescriptor): String = JSONObject().put("format", FORMAT).put("formatVersion", 1)
        .put("baseUrl", descriptor.baseUrl).put("manifest", descriptor.manifest).toString()

    fun descriptor(source: String): HttpAddonDescriptor = descriptors[source] ?: run {
        if (!isSource(source)) throw invalid("ADDON_SOURCE")
        val root = try { JSONObject(source) } catch (error: org.json.JSONException) { throw ModuleException(ModuleFailure.INVALID_DOCUMENT, error, ModuleLoadStage.DECODE, "ADDON_SOURCE") }
        if (root.optInt("formatVersion") != 1) throw invalid("ADDON_SOURCE")
        val manifest = root.optJSONObject("manifest") ?: throw invalid("ADDON_SOURCE")
        HttpAddonDescriptor(normalizeBase(root.optString("baseUrl")), manifest).also {
            if (descriptors.size >= 64) descriptors.clear()
            descriptors[source] = it
        }
    }

    /** A base URL from what was pasted: `https://host/`, `https://host/manifest.json`, or any other `.json` document name. */
    fun normalizeBase(raw: String): String {
        val parsed = raw.trim().toHttpUrlOrNull() ?: throw invalid("ADDON_URL")
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) throw invalid("ADDON_URL")
        if (parsed.scheme != "https") throw ModuleException(ModuleFailure.UNSUPPORTED, stage = ModuleLoadStage.DOWNLOAD, diagnosticCode = "ADDON_HTTPS")
        val segments = parsed.pathSegments.filter(String::isNotEmpty).toMutableList()
        if (segments.lastOrNull()?.endsWith(".json", ignoreCase = true) == true) segments.removeAt(segments.lastIndex)
        val builder = parsed.newBuilder().fragment(null).encodedPath("/")
        segments.forEach(builder::addPathSegment)
        return builder.build().toString()
    }

    fun endpoint(base: String, segments: List<String>, parameters: Map<String, String> = emptyMap()): String {
        val builder = base.toHttpUrl().newBuilder()
        segments.forEach(builder::addPathSegment)
        parameters.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        return builder.build().toString()
    }

    /** Recognised by `resources`, or failing that by the id/name/version trio every manifest carries. */
    fun looksLikeManifest(value: JSONObject, strict: Boolean = false): Boolean = value.opt("resources") is JSONArray ||
        (!strict && value.opt("id") is String && (value.has("name") || value.has("version")))

    fun requireUsable(manifest: JSONObject) {
        if (manifest.toString().length > MAX_MANIFEST_CHARS) throw invalid("ADDON_MANIFEST")
        val resources = manifest.optJSONArray("resources").strings()
        if (resources.isNotEmpty() && resources.none { it.equals("search", ignoreCase = true) }) {
            throw ModuleException(ModuleFailure.UNSUPPORTED, stage = ModuleLoadStage.MANIFEST, diagnosticCode = "ADDON_NO_SEARCH")
        }
        if (flag(manifest.opt("bitchordAuth")) == true) {
            throw ModuleException(ModuleFailure.UNSUPPORTED, stage = ModuleLoadStage.MANIFEST, diagnosticCode = "ADDON_ATTESTATION")
        }
    }

    fun synthesized(base: String): JSONObject {
        val host = base.toHttpUrl().host
        return JSONObject().put("id", host).put("name", host).put("resources", JSONArray(listOf("search", "stream")))
    }

    /** The module manifest an addon is listed, configured and resolved with. */
    fun manifest(descriptor: HttpAddonDescriptor): ModuleManifest {
        val addon = descriptor.manifest
        val host = descriptor.baseUrl.toHttpUrl().host
        val rawId = addon.optString("id").ifBlank { host }
        val id = "addon." + rawId.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9._-]+"), "-").trim('-', '.', '_').ifBlank { host }.take(120)
        val settings = JSONObject()
        val declared = addon.optJSONArray("settings") ?: JSONArray()
        for (index in 0 until minOf(declared.length(), 128)) {
            val setting = declared.optJSONObject(index) ?: continue
            val key = setting.optString("key").trim()
            if (key.isBlank() || key.length > 128 || settings.has(key)) continue
            val options = JSONArray()
            val raw = setting.optJSONArray("options") ?: JSONArray()
            for (position in 0 until minOf(raw.length(), 256)) {
                val option = raw.opt(position)
                val value = (if (option is JSONObject) option.opt("value") else option)?.takeIf(::scalar) ?: continue
                val label = ((option as? JSONObject)?.opt("label")?.takeIf(::scalar) ?: value).toString().take(256)
                options.put(JSONObject().put("label", label).put("value", value))
            }
            val default = setting.opt("default")?.takeIf(::scalar)
            val type = setting.optString("type").lowercase(Locale.ROOT)
            val field = JSONObject().put("label", (setting.opt("label")?.takeIf(::scalar)?.toString() ?: key).take(256))
                .put("description", setting.optString("description").take(2048))
            when {
                options.length() > 0 -> {
                    val values = (0 until options.length()).map { options.getJSONObject(it).get("value") }
                    field.put("type", "select").put("options", options)
                        .put("defaultValue", values.firstOrNull { default != null && equivalentJsonValue(jsonValue(it), jsonValue(default)) } ?: values.first())
                }
                default is Boolean || type in listOf("boolean", "switch", "toggle", "checkbox") -> field.put("type", "boolean").put("defaultValue", default as? Boolean ?: false)
                default is Number || type == "number" -> field.put("type", "number").put("defaultValue", (default as? Number)?.takeIf { it.toDouble().isFinite() } ?: JSONObject.NULL)
                else -> field.put("type", if (type == "password" || setting.optBoolean("secret")) "password" else "text")
                    .put("defaultValue", default?.toString() ?: JSONObject.NULL)
            }
            settings.put(key, field)
        }
        return ModuleManifest.parse(JSONObject()
            .put("id", id)
            .put("name", addon.optString("name").ifBlank { rawId }.take(256))
            .put("version", addon.optString("version").take(128))
            .put("author", addon.optString("author").ifBlank { host }.take(256))
            .put("description", addon.optString("description").take(8192))
            .put("type", JSONArray(listOf(TYPE)))
            .put("capabilities", JSONArray(listOf(ModuleCapabilities.SEARCH, ModuleCapabilities.STREAM)))
            .put("settings", settings))
    }

    /** A manifest switch however it was written: `1`/`0`, `true`/`false`, or either as a string. */
    fun flag(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Number -> value.toDouble() != 0.0
        is String -> when (value.trim().lowercase(Locale.ROOT)) {
            "1", "true", "yes", "on" -> true
            "0", "false", "no", "off" -> false
            else -> value.trim().toDoubleOrNull()?.let { it != 0.0 }
        }
        else -> null
    }

    /** A setting's JSON value as the literal a query parameter carries, or null for null and composite values. */
    fun queryValue(json: String): String? = when (val value = try { parseJsonValue(json) } catch (_: org.json.JSONException) { null }) {
        null, JSONObject.NULL, is JSONObject, is JSONArray -> null
        else -> value.toString()
    }

    private fun scalar(value: Any?): Boolean = value is String || value is Number || value is Boolean

    private fun invalid(code: String) = ModuleException(ModuleFailure.INVALID_DOCUMENT, stage = ModuleLoadStage.MANIFEST, diagnosticCode = code)
}

class HttpAddonClient(private val http: ModuleHttpClient) {
    private class Reply(val status: Int, val text: String, val headers: JSONObject)

    private val rowStreams = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 512
    }

    /** The addon at [url], from its manifest, or from a `/search` that answers when it published none. Null when nothing addon-shaped answered. */
    suspend fun identify(url: String): HttpAddonDescriptor? {
        val base = HttpAddon.normalizeBase(url)
        val manifest = try {
            val reply = get(HttpAddon.endpoint(base, listOf("manifest.json")))
            if (reply.status in 200..299) JSONObject(reply.text.trim()).takeIf { HttpAddon.looksLikeManifest(it) } else null
        } catch (error: org.json.JSONException) { null }
        if (manifest != null) {
            HttpAddon.requireUsable(manifest)
            return HttpAddonDescriptor(base, manifest)
        }
        return if (probe(base)) HttpAddonDescriptor(base, HttpAddon.synthesized(base)) else null
    }

    /** Whether the addon still answers: its manifest, or failing that its search endpoint. */
    suspend fun check(descriptor: HttpAddonDescriptor) {
        val reply = get(HttpAddon.endpoint(descriptor.baseUrl, listOf("manifest.json")))
        if (reply.status in 200..299) return
        if (!probe(descriptor.baseUrl)) throw failure(reply.status, "ADDON_MANIFEST")
    }

    suspend fun search(descriptor: HttpAddonDescriptor, query: String, settings: Map<String, String>, song: ModuleSong?): List<ModuleTrack> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val parameters = parameters(settings) + listOfNotNull(
            song?.title?.trim()?.takeIf(String::isNotEmpty)?.let { "title" to it },
            song?.artists?.firstOrNull()?.name?.trim()?.takeIf(String::isNotEmpty)?.let { "artist" to it },
        ) + ("q" to trimmed)
        val reply = get(HttpAddon.endpoint(descriptor.baseUrl, listOf("search"), parameters))
        if (reply.status !in 200..299) throw failure(reply.status, "ADDON_SEARCH")
        val tracks = try {
            when (val root = org.json.JSONTokener(reply.text.trim()).nextValue()) {
                is JSONObject -> root.optJSONArray("tracks") ?: JSONArray()
                is JSONArray -> root
                else -> throw invalidResponse("ADDON_SEARCH_RESULT")
            }
        } catch (error: org.json.JSONException) { throw invalidResponse("ADDON_SEARCH_RESULT", error) }
        return (0 until minOf(tracks.length(), 100)).mapNotNull { index ->
            val track = tracks.optJSONObject(index) ?: return@mapNotNull null
            val id = text(track, "id").takeIf(String::isNotBlank) ?: return@mapNotNull null
            text(track, "streamURL").takeIf(String::isNotBlank)?.let { synchronized(rowStreams) { rowStreams[rowKey(descriptor, id)] = it } }
            ModuleTrack(id, text(track, "title"), listOfNotNull(text(track, "artist").takeIf(String::isNotBlank)),
                text(track, "album").takeIf(String::isNotBlank),
                track.optDouble("duration").takeIf { it.isFinite() && it > 0 }?.toInt(),
                if (track.opt("explicit") is Boolean) track.getBoolean("explicit") else null,
                text(track, "isrc").takeIf(String::isNotBlank))
        }
    }

    suspend fun stream(descriptor: HttpAddonDescriptor, trackId: String, settings: Map<String, String>): ModuleStream {
        val reply = get(HttpAddon.endpoint(descriptor.baseUrl, listOf("stream", trackId), parameters(settings)))
        val row = synchronized(rowStreams) { rowStreams[rowKey(descriptor, trackId)] }
        if (reply.status == 404 && row != null) return stream(JSONObject().put("url", row), trackId)
        if (reply.status == 404) throw ModuleException(ModuleFailure.EXECUTION, stage = ModuleLoadStage.PROVIDER, diagnosticCode = "ADDON_STREAM_MISSING")
        if (reply.status !in 200..299) throw failure(reply.status, "ADDON_STREAM")
        val value = try { JSONObject(reply.text.trim()) } catch (error: org.json.JSONException) { throw invalidResponse("ADDON_STREAM_RESULT", error) }
        if (text(value, "url").isBlank() && row != null) value.put("url", row)
        return stream(value, trackId)
    }

    private fun stream(value: JSONObject, trackId: String): ModuleStream {
        if (text(value, "error").isNotBlank() && text(value, "url").isBlank()) {
            throw ModuleException(ModuleFailure.EXECUTION, stage = ModuleLoadStage.PROVIDER, diagnosticCode = "ADDON_STREAM_ERROR")
        }
        val encrypted = value.opt("encrypted")
        if (HttpAddon.flag(encrypted) == true || (encrypted is String && encrypted.isNotBlank() &&
                encrypted.lowercase(Locale.ROOT) !in listOf("false", "none", "0"))) {
            throw ModuleException(ModuleFailure.UNSUPPORTED, stage = ModuleLoadStage.PROVIDER, diagnosticCode = "PROTECTED_MANIFEST")
        }
        val url = ModuleHttpClient.webUrl(text(value, "url").ifBlank { throw invalidResponse("ADDON_STREAM_RESULT") })
        val transport = text(value, "manifest").ifBlank { text(value, "mediaType") }.ifBlank { text(value, "format") }.lowercase(Locale.ROOT)
        val codec = text(value, "codec").ifBlank { text(value, "fileCodec") }.lowercase(Locale.ROOT)
        val container = text(value, "container").ifBlank { text(value, "containerFormat") }.lowercase(Locale.ROOT)
        val mime = when (transport) {
            "hls", "m3u8", "application/x-mpegurl", "application/vnd.apple.mpegurl" -> "application/x-mpegURL"
            "dash", "mpd", "application/dash+xml" -> "application/dash+xml"
            else -> text(value, "mimeType").takeIf { it.contains('/') } ?: when {
                codec == "flac" || container == "flac" || transport == "flac" -> "audio/flac"
                codec == "mp3" || container == "mp3" || transport == "mp3" -> "audio/mpeg"
                container in listOf("mp4", "m4a") || transport in listOf("m4a", "mp4", "alac") || codec == "alac" -> "audio/mp4"
                codec in listOf("opus", "vorbis") || container in listOf("ogg", "webm") || transport in listOf("opus", "ogg") -> "audio/ogg"
                codec == "aac" || transport == "aac" -> "audio/aac"
                container == "wav" || transport == "wav" -> "audio/wav"
                else -> when (java.net.URI(url).path.orEmpty().substringAfterLast('.').lowercase(Locale.ROOT)) {
                    "m3u8" -> "application/x-mpegURL"
                    "mpd" -> "application/dash+xml"
                    "flac" -> "audio/flac"
                    "m4a", "mp4" -> "audio/mp4"
                    "opus", "ogg" -> "audio/ogg"
                    "wav" -> "audio/wav"
                    "aac" -> "audio/aac"
                    "mp3" -> "audio/mpeg"
                    else -> "application/octet-stream"
                }
            }
        }
        val label = listOf(text(value, "streamQuality"), text(value, "quality"), text(value, "audioQuality"), text(value, "format")).joinToString(" ")
        val sampleRate = value.optDouble("sampleRate").takeIf { it.isFinite() && it > 0 }?.let { if (it < 1000) (it * 1000).toInt() else it.toInt() }
            ?: Regex("([\\d.]+)\\s*kHz", RegexOption.IGNORE_CASE).find(label)?.groupValues?.get(1)?.toDoubleOrNull()?.takeIf { it > 0 }?.let { (it * 1000).toInt() }
        val bitrate = value.optDouble("bitrate").takeIf { it.isFinite() && it > 0 }?.let { if (it > 3_000) it.toInt() else (it * 1000).toInt() }
            ?: Regex("(\\d{2,4})\\s*kbps", RegexOption.IGNORE_CASE).find(label)?.groupValues?.get(1)?.toIntOrNull()?.let { it * 1000 } ?: 0
        return ModuleStream(url, emptyMap(), mime, codec, bitrate, sampleRate, 0L,
            System.currentTimeMillis() + STREAM_LIFETIME_MS,
            text(value, "streamQuality").ifBlank { text(value, "quality") }.ifBlank { text(value, "audioQuality") }.ifBlank { text(value, "format") }.ifBlank { mime },
            upstreamId = trackId)
    }

    /** Every configured setting goes along as a query parameter, as the protocol's reference host sends them. */
    private fun parameters(settings: Map<String, String>): Map<String, String> = LinkedHashMap<String, String>().apply {
        settings.forEach { (key, json) -> HttpAddon.queryValue(json)?.let { put(key, it) } }
    }

    private suspend fun probe(base: String): Boolean = try {
        val reply = get(HttpAddon.endpoint(base, listOf("search"), mapOf("q" to PROBE_QUERY)))
        reply.status in 200..299 && when (val root = org.json.JSONTokener(reply.text.trim()).nextValue()) {
            is JSONObject -> root.opt("tracks") is JSONArray
            is JSONArray -> true
            else -> false
        }
    } catch (error: org.json.JSONException) { false }
    catch (error: ModuleException) { if (error.failure == ModuleFailure.UNSUPPORTED) throw error else false }

    /** One GET; a 429 is waited out briefly rather than read as the addon not having the track. */
    private suspend fun get(url: String): Reply {
        var attempt = 0
        while (true) {
            val response = JSONObject(http.fetch(JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("url", url)
                .put("method", "GET").put("headers", JSONObject().put("Accept", "application/json")).toString(), url, NAMESPACE))
            val reply = Reply(response.getInt("status"), response.optString("text"), response.optJSONObject("headers") ?: JSONObject())
            if (reply.status == 401 && header(reply, "WWW-Authenticate").contains("BitChord", ignoreCase = true)) {
                throw ModuleException(ModuleFailure.UNSUPPORTED, stage = ModuleLoadStage.PROVIDER, diagnosticCode = "ADDON_ATTESTATION")
            }
            if (reply.status != 429 || attempt >= 2) return reply
            attempt++
            delay((header(reply, "Retry-After").trim().toLongOrNull()?.times(1000) ?: (500L shl attempt)).coerceIn(250, 2_000))
        }
    }

    private fun header(reply: Reply, name: String): String = reply.headers.keys().asSequence()
        .firstOrNull { it.equals(name, ignoreCase = true) }?.let { reply.headers.opt(it) }?.let {
            if (it is JSONArray) it.optString(0) else it.toString()
        }.orEmpty()

    private fun failure(status: Int, code: String) = ModuleException(
        if (status in 400..499 && status != 408 && status != 429) ModuleFailure.EXECUTION else ModuleFailure.NETWORK,
        stage = ModuleLoadStage.PROVIDER, diagnosticCode = "${code}_HTTP_$status")

    private fun invalidResponse(code: String, cause: Throwable? = null) =
        ModuleException(ModuleFailure.EXECUTION, cause, ModuleLoadStage.PROVIDER, code)

    private fun text(item: JSONObject, key: String): String = when (val value = item.opt(key)) {
        is String -> value.trim()
        is Number -> value.toString()
        else -> ""
    }

    private fun rowKey(descriptor: HttpAddonDescriptor, trackId: String) = "${descriptor.baseUrl.length}:${descriptor.baseUrl}$trackId"

    private companion object {
        const val NAMESPACE = "http-addon"
        const val PROBE_QUERY = "test"
        const val STREAM_LIFETIME_MS = 10 * 60_000L
    }
}
