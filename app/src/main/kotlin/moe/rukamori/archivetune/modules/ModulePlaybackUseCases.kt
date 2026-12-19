/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.modules

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.utils.isLocalMediaId
import org.json.JSONObject
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class ModuleMatchMetadata(
    val title: String,
    val artists: List<String>,
    val album: String?,
    val duration: Int,
    val explicit: Boolean?,
    val eligible: Boolean,
    val id: String = "",
    val artistIds: List<String?> = emptyList(),
    val albumId: String? = null,
    val albumArtist: String? = null,
    val year: Int? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val thumbnailUrl: String? = null,
)

fun MediaMetadata.moduleMatchMetadata() = ModuleMatchMetadata(title, artists.map { it.name }, album?.title,
    duration, explicit.takeIf { it }, !id.isLocalMediaId() && !isPodcast && !isMusicVideo,
    id, artists.map { it.id }, album?.id, thumbnailUrl = thumbnailUrl)

internal fun ModuleMatchMetadata.moduleSong(originalId: String): ModuleSong = ModuleSong(
    id = id.ifBlank { originalId },
    title = title,
    artists = artists.mapIndexed { index, name -> ModuleSongArtist(name, artistIds.getOrNull(index)?.takeIf(String::isNotBlank)) },
    album = album?.takeIf(String::isNotBlank),
    albumId = albumId?.takeIf(String::isNotBlank),
    albumArtist = albumArtist?.takeIf(String::isNotBlank),
    durationSeconds = duration.takeIf { it > 0 },
    explicit = explicit,
    year = year?.takeIf { it > 0 },
    trackNumber = trackNumber?.takeIf { it > 0 },
    discNumber = discNumber?.takeIf { it > 0 },
    thumbnailUrl = thumbnailUrl?.takeIf(String::isNotBlank),
    query = ModuleTrackMatcher.query(this),
)

data class ModuleAudioSelection(
    val originalId: String,
    val module: InstalledModule,
    val trackId: String,
    val stream: ModuleStream,
    val cacheKey: String,
    val metadata: ModuleTrack? = null,
    val song: ModuleMatchMetadata? = null,
)

enum class ModuleCheckStatus { READY, CONFIGURATION, UNAVAILABLE, FAILED, NO_MATCH, RESOLVED, TIMEOUT }

enum class ModuleResolutionPhase { SEARCH, MATCH, STREAM }
enum class ModuleMatchRejection { NO_RESULTS, METADATA, TITLE, ARTIST, RECORDING, DURATION, EXPLICIT }

data class ModuleDiagnostic(
    val status: ModuleCheckStatus,
    val atMs: Long,
    val elapsedMs: Long,
    val failure: ModuleFailure? = null,
    val revision: String? = null,
    val phase: ModuleResolutionPhase? = null,
    val candidateCount: Int = 0,
    val rejection: ModuleMatchRejection? = null,
    val upstream: String = "",
    val variant: String = "",
    val code: String = "",
)

data class ModuleHealth(val check: ModuleDiagnostic?, val playback: ModuleDiagnostic?)

val InstalledModule.displayLabel: String get() = metadata?.name ?: manifest.displayName.ifBlank { manifest.name }

val InstalledModule.displayAuthor: String get() = metadata?.author ?: manifest.author

val InstalledModule.resolvesAudio: Boolean get() = enabled && manifest.providesAudio

internal val InstalledModule.engineId: String get() = "$id:$revision"

private val ModuleDiagnosticLabelPattern = Regex("[\\p{L}\\p{N} _().+/-]*")

fun moduleDiagnosticLabel(value: String): String = value.takeIf { it.length <= 96 && it.matches(ModuleDiagnosticLabelPattern) }.orEmpty()

@Singleton
class ModuleDiagnostics @Inject constructor() {
    private val mutableState = MutableStateFlow<Map<String, ModuleDiagnostic>>(emptyMap())
    private val mutableChecks = MutableStateFlow<Map<String, ModuleDiagnostic>>(emptyMap())
    val state = mutableState.asStateFlow()
    val checks = mutableChecks.asStateFlow()
    fun record(id: String, diagnostic: ModuleDiagnostic) {
        mutableState.update { it + (id to diagnostic) }
    }
    fun recordCheck(id: String, diagnostic: ModuleDiagnostic) {
        mutableChecks.update { it + (id to diagnostic) }
    }
}

class ModuleTrackMetadataRepository @Inject constructor(private val database: MusicDatabase) {
    suspend fun get(id: String): ModuleMatchMetadata? = withContext(Dispatchers.IO) {
        database.withTransaction {
            getSongByIdBlocking(id)?.let { item ->
                ModuleMatchMetadata(item.title, item.artists.map { it.name }, item.song.albumName, item.song.duration,
                    item.song.explicit.takeIf { it }, !item.song.isLocal && !item.song.isPodcast && !item.song.isMusicVideo,
                    item.song.id, item.artists.map { it.id }, item.song.albumId,
                    thumbnailUrl = item.song.thumbnailUrl)
            }
        }
    }
}

@Singleton
class ResolveModuleAudioUseCase @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ModuleRepository,
    private val metadataRepository: ModuleTrackMetadataRepository,
    private val diagnostics: ModuleDiagnostics,
) {
    private val locks = Array(LOCK_STRIPES) { Mutex() }
    private data class Entry(val moduleId: String, val fingerprint: String, val metadata: ModuleMatchMetadata, val selection: ModuleAudioSelection?, val expiresAtMs: Long)
    private data class Match(val fingerprint: String, val metadata: ModuleMatchMetadata, val track: ModuleTrack, val candidateCount: Int, val expiresAtMs: Long)
    private sealed interface SearchOutcome {
        data class Found(val match: Match) : SearchOutcome
        data object Missed : SearchOutcome
        data object Failed : SearchOutcome
        data object Skipped : SearchOutcome
    }
    private class Search(val key: String) {
        @Volatile var started = false
        val waiters = java.util.concurrent.atomic.AtomicInteger()
        lateinit var job: Deferred<SearchOutcome>
    }
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Entry>()
    private val matches = java.util.concurrent.ConcurrentHashMap<String, Match>()
    private val exclusions = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val searches = java.util.concurrent.ConcurrentHashMap<String, Search>()
    private val misses = ModuleMissStore(context)
    private val stats = ModuleLookupStats()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun enabled(): Boolean = repository.state.value?.let { it.enabled && it.modules.any(InstalledModule::resolvesAudio) } == true

    fun peek(id: String, metadata: ModuleMatchMetadata?): ModuleAudioSelection? {
        val registry = repository.state.value ?: return null
        if (!registry.enabled) return null
        val lossless by lazy { context.hasLosslessOutput() }
        for (module in registry.modules.filter(InstalledModule::resolvesAudio)) {
            if (excluded(id, module.id) || !usable(module, false) { lossless }) continue
            val fingerprint = fingerprint(module, registry)
            val entry = cache[cacheId(id, module.id)]?.takeIf {
                it.fingerprint == fingerprint && (metadata == null || it.metadata == metadata) && it.expiresAtMs > System.currentTimeMillis()
            } ?: return null
            if (entry.selection != null) return entry.selection
        }
        return null
    }

    /**
     * Resolves [id] from the enabled modules in their priority order. Searches start for all candidate
     * modules at once and are awaited in order, so a lower-priority module is ready when a higher one
     * misses. Searches that have not started running yet are cancelled once the walk is decided.
     * [forDownload] leaves out HTTP addons that only allow playback.
     */
    suspend fun resolve(id: String, metadata: ModuleMatchMetadata? = null, forDownload: Boolean = false): ModuleAudioSelection? {
        val registry = try { repository.snapshot() }
        catch (error: CancellationException) { throw error }
        catch (_: Exception) {
            diagnostics.record("registry", ModuleDiagnostic(ModuleCheckStatus.FAILED, System.currentTimeMillis(), 0, ModuleFailure.INVALID_CONFIGURATION))
            return null
        }
        if (!registry.enabled || registry.modules.none(InstalledModule::resolvesAudio) || id.isLocalMediaId()) return null
        val target = metadata ?: metadataRepository.get(id) ?: return null
        if (!target.eligible || target.title.isBlank() || target.artists.none(String::isNotBlank)) return null
        return withTimeoutOrNull(OVERALL_MS) {
            locks[(id.hashCode() and Int.MAX_VALUE) % locks.size].withLock { resolveOrdered(registry, id, target, forDownload) }
        }
    }

    private suspend fun resolveOrdered(registry: ModuleRegistry, id: String, target: ModuleMatchMetadata, forDownload: Boolean): ModuleAudioSelection? {
        val lossless by lazy { context.hasLosslessOutput() }
        val modules = registry.modules.filter { it.resolvesAudio && usable(it, forDownload) { lossless } }
        val started = LinkedHashMap<String, Search>()
        try {
            for (module in modules) {
                if (excluded(id, module.id)) continue
                val fingerprint = fingerprint(module, registry)
                val key = cacheId(id, module.id)
                val entry = cached(key, fingerprint, target)
                if (entry?.selection != null || match(key, fingerprint, target) != null) break
                if (entry != null || missed(id, module, target, fingerprint) || stats.open(module.engineId)) continue
                started[module.id] = acquire(id, module, target, registry, fingerprint)
            }
            for (module in modules) {
                if (!stillCurrent(registry, module)) return null
                if (excluded(id, module.id)) continue
                val fingerprint = fingerprint(module, registry)
                val key = cacheId(id, module.id)
                val entry = cached(key, fingerprint, target)
                if (entry != null) {
                    if (entry.selection != null) return entry.selection
                    continue
                }
                var found = match(key, fingerprint, target)
                if (found == null) {
                    if (missed(id, module, target, fingerprint) || stats.open(module.engineId)) continue
                    val search = started.getOrPut(module.id) { acquire(id, module, target, registry, fingerprint) }
                    val outcome = try { search.job.await() } catch (error: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        SearchOutcome.Skipped
                    }
                    found = (outcome as? SearchOutcome.Found)?.match ?: continue
                }
                val selection = stream(id, module, found, target, fingerprint) ?: continue
                return if (stillCurrent(registry, module)) selection else null
            }
            return null
        } finally {
            started.values.forEach { release(it) }
            while (cache.size > 256) cache.keys.firstOrNull()?.let(cache::remove)
            while (matches.size > 256) matches.keys.firstOrNull()?.let(matches::remove)
        }
    }

    private fun acquire(id: String, module: InstalledModule, target: ModuleMatchMetadata, registry: ModuleRegistry, fingerprint: String): Search {
        val key = "${cacheId(id, module.id)}|$fingerprint|${target.hashCode()}"
        while (true) {
            val search = searches.computeIfAbsent(key) { name ->
                Search(name).also { created ->
                    created.job = scope.async(start = CoroutineStart.LAZY) { runSearch(created, id, module, target, registry, fingerprint) }
                }
            }
            search.waiters.incrementAndGet()
            if (search.job.isCancelled) {
                search.waiters.decrementAndGet()
                searches.remove(key, search)
                continue
            }
            search.job.start()
            return search
        }
    }

    /** A search nobody waits for any more is cancelled while it is still queued; one already running finishes and is remembered. */
    private fun release(search: Search) {
        if (search.waiters.decrementAndGet() <= 0 && !search.started && search.job.isActive) {
            search.job.cancel()
            searches.remove(search.key, search)
        }
    }

    private suspend fun runSearch(search: Search, id: String, module: InstalledModule, target: ModuleMatchMetadata,
        registry: ModuleRegistry, fingerprint: String): SearchOutcome {
        val key = cacheId(id, module.id)
        val queued = System.currentTimeMillis()
        var runStarted = 0L
        var candidateCount = 0
        var phase = ModuleResolutionPhase.SEARCH
        try {
            val tracks = withTimeoutOrNull(stats.searchLimit(module.engineId)) {
                ModuleRepository.validateConfiguration(module.manifest, module.configuration)
                repository.runtime.search(module.engineId, module.source, module.origin, ModuleTrackMatcher.query(target),
                    settings(module, registry), target.moduleSong(id)) {
                    runStarted = System.currentTimeMillis()
                    search.started = true
                }
            }
            if (tracks == null) {
                if (!search.started) return SearchOutcome.Skipped
                diagnostics.record(module.id, ModuleDiagnostic(ModuleCheckStatus.TIMEOUT, System.currentTimeMillis(),
                    System.currentTimeMillis() - runStarted, ModuleFailure.TIMEOUT, module.revision, phase))
                stats.failed(module.engineId)
                cache[key] = Entry(module.id, fingerprint, target, null, System.currentTimeMillis() + FAILURE_MS)
                return SearchOutcome.Failed
            }
            stats.searched(module.engineId, System.currentTimeMillis() - runStarted)
            candidateCount = tracks.size
            phase = ModuleResolutionPhase.MATCH
            val evaluated = tracks.map { it to ModuleTrackMatcher.evaluate(target, it) }
            val match = evaluated.filter { it.second.rejection == null }.maxByOrNull { it.second.score }?.first
            if (match == null) {
                val rejection = evaluated.maxByOrNull { it.second.score }?.second?.rejection ?: ModuleMatchRejection.NO_RESULTS
                diagnostics.record(module.id, ModuleDiagnostic(ModuleCheckStatus.NO_MATCH, System.currentTimeMillis(),
                    System.currentTimeMillis() - runStarted, revision = module.revision, phase = phase,
                    candidateCount = candidateCount, rejection = rejection))
                misses.add(missKey(id, module, target, fingerprint), module.id)
                cache[key] = Entry(module.id, fingerprint, target, null, System.currentTimeMillis() + MISS_MS)
                return SearchOutcome.Missed
            }
            return Match(fingerprint, target, match, candidateCount, System.currentTimeMillis() + MATCH_MS).let {
                matches[key] = it
                SearchOutcome.Found(it)
            }
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            val failure = recordFailure(module, error, if (search.started) runStarted else queued, phase, candidateCount)
            if (failure != ModuleFailure.INVALID_CONFIGURATION) stats.failed(module.engineId)
            cache[key] = Entry(module.id, fingerprint, target, null, System.currentTimeMillis() + FAILURE_MS)
            return SearchOutcome.Failed
        } finally {
            searches.remove(search.key, search)
        }
    }

    private suspend fun stream(id: String, module: InstalledModule, match: Match, target: ModuleMatchMetadata, fingerprint: String): ModuleAudioSelection? {
        val key = cacheId(id, module.id)
        val started = System.currentTimeMillis()
        return try {
            val selection = withTimeoutOrNull(stats.streamLimit(module.engineId)) { selection(id, module, match.track.id, match.track, target) }
            if (selection == null) {
                diagnostics.record(module.id, ModuleDiagnostic(ModuleCheckStatus.TIMEOUT, System.currentTimeMillis(), System.currentTimeMillis() - started,
                    ModuleFailure.TIMEOUT, module.revision, ModuleResolutionPhase.STREAM, match.candidateCount))
                stats.failed(module.engineId)
                matches.remove(key)
                cache[key] = Entry(module.id, fingerprint, target, null, System.currentTimeMillis() + FAILURE_MS)
                null
            } else {
                stats.streamed(module.engineId, System.currentTimeMillis() - started)
                cache[key] = Entry(module.id, fingerprint, target, selection, selection.stream.expiresAtMs - 60_000)
                diagnostics.record(module.id, ModuleDiagnostic(ModuleCheckStatus.RESOLVED, System.currentTimeMillis(),
                    System.currentTimeMillis() - started, revision = module.revision, phase = ModuleResolutionPhase.STREAM,
                    candidateCount = match.candidateCount, upstream = selection.stream.upstreamProvider, variant = selection.stream.variant))
                selection
            }
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            val failure = recordFailure(module, error, started, ModuleResolutionPhase.STREAM, match.candidateCount)
            if (failure != ModuleFailure.INVALID_CONFIGURATION) stats.failed(module.engineId)
            matches.remove(key)
            cache[key] = Entry(module.id, fingerprint, target, null, System.currentTimeMillis() + FAILURE_MS)
            null
        }
    }

    private fun recordFailure(module: InstalledModule, error: Exception, started: Long, phase: ModuleResolutionPhase, candidateCount: Int): ModuleFailure {
        val failure = (error as? ModuleException)?.failure ?: ModuleFailure.EXECUTION
        diagnostics.record(module.id, ModuleDiagnostic(when (failure) {
            ModuleFailure.INVALID_CONFIGURATION -> ModuleCheckStatus.CONFIGURATION
            ModuleFailure.NETWORK -> ModuleCheckStatus.UNAVAILABLE
            ModuleFailure.TIMEOUT -> ModuleCheckStatus.TIMEOUT
            else -> ModuleCheckStatus.FAILED
        },
            System.currentTimeMillis(), System.currentTimeMillis() - started, failure, module.revision, phase, candidateCount,
            code = listOfNotNull((error as? ModuleException)?.stage?.name, (error as? ModuleException)?.diagnosticCode, error.javaClass.simpleName,
                error.cause?.javaClass?.simpleName).joinToString("/")))
        return failure
    }

    private fun cached(key: String, fingerprint: String, target: ModuleMatchMetadata): Entry? =
        cache[key]?.takeIf { it.fingerprint == fingerprint && it.metadata == target && it.expiresAtMs > System.currentTimeMillis() }

    private fun match(key: String, fingerprint: String, target: ModuleMatchMetadata): Match? =
        matches[key]?.takeIf { it.fingerprint == fingerprint && it.metadata == target && it.expiresAtMs > System.currentTimeMillis() }

    private fun missed(id: String, module: InstalledModule, target: ModuleMatchMetadata, fingerprint: String): Boolean {
        if (!misses.contains(missKey(id, module, target, fingerprint))) return false
        cache[cacheId(id, module.id)] = Entry(module.id, fingerprint, target, null, System.currentTimeMillis() + MISS_MS)
        return true
    }

    private fun missKey(id: String, module: InstalledModule, target: ModuleMatchMetadata, fingerprint: String): String =
        ModuleMissStore.key(id, module.id, fingerprint, target.title, target.artists.joinToString("\u0000"), target.album.orEmpty(),
            target.duration.toString(), target.explicit.toString())

    /** HTTP addons may be limited to playback, or to outputs that carry lossless audio. */
    private fun usable(module: InstalledModule, forDownload: Boolean, lossless: () -> Boolean): Boolean {
        val addon = module.httpAddon ?: return true
        return if (forDownload) addon.allowDownloads else !addon.requiresLosslessOutput || lossless()
    }

    /** The quality sent to a module that has no quality setting of its own; blank when the module declares one. */
    private fun quality(module: InstalledModule, registry: ModuleRegistry?): String =
        if (module.manifest.settings.any { it.key == HttpAddon.QUALITY_KEY }) ""
        else registry?.audioQuality ?: ModuleRegistry.AUDIO_QUALITY_LOSSLESS

    private fun settings(module: InstalledModule, registry: ModuleRegistry?): Map<String, String> =
        quality(module, registry).takeIf(String::isNotBlank)?.let { module.configuration + (HttpAddon.QUALITY_KEY to JSONObject.quote(it)) }
            ?: module.configuration

    private fun fingerprint(module: InstalledModule, registry: ModuleRegistry?): String = "${module.revision}|${quality(module, registry)}"

    suspend fun refresh(selection: ModuleAudioSelection): ModuleAudioSelection {
        if (selection.stream.expiresAtMs > System.currentTimeMillis() + 60_000) return selection
        val song = selection.song ?: metadataRepository.get(selection.originalId)
        val refreshed = this.selection(selection.originalId, selection.module, selection.trackId, selection.metadata, song)
        if (refreshed.cacheKey != selection.cacheKey ||
            (selection.stream.contentLength > 0 && refreshed.stream.contentLength > 0 && selection.stream.contentLength != refreshed.stream.contentLength)) {
            throw ModuleException(ModuleFailure.EXECUTION)
        }
        return refreshed
    }

    suspend fun handlePlaybackError(selection: ModuleAudioSelection, failure: ModulePlaybackFailure): ModulePlaybackDecision {
        val module = currentModule(selection) ?: return ModulePlaybackDecision.Default
        if ("onPlaybackError" !in module.manifest.capabilities) return ModulePlaybackDecision.Default
        val started = System.currentTimeMillis()
        val decision = try {
            withTimeoutOrNull(10_000) {
                repository.runtime.playbackError(engineId(module), module.source, module.origin, selection.trackId, failure,
                    settings(module, repository.state.value), selection.metadata, selection.song?.moduleSong(selection.originalId))
            } ?: ModulePlaybackDecision.Default
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            diagnostics.record(module.id, playbackDiagnostic(module, failure, started, "HANDLER_FAILED",
                listOfNotNull((error as? ModuleException)?.diagnosticCode, error.javaClass.simpleName).joinToString("/")))
            return ModulePlaybackDecision.Default
        }
        diagnostics.record(module.id, playbackDiagnostic(module, failure, started, when (decision) {
            ModulePlaybackDecision.Retry -> "RETRY"
            ModulePlaybackDecision.Fallback -> "FALLBACK"
            is ModulePlaybackDecision.Fail -> "FAIL"
            ModulePlaybackDecision.Default -> "DEFAULT"
        }))
        return decision
    }

    suspend fun retry(selection: ModuleAudioSelection, failure: ModulePlaybackFailure): ModuleAudioSelection? {
        val module = currentModule(selection) ?: return null
        val target = selection.song ?: return null
        val started = System.currentTimeMillis()
        var problem = "TIMEOUT"
        val fresh = (try {
            withTimeoutOrNull(stats.streamLimit(module.engineId)) {
                this@ResolveModuleAudioUseCase.selection(selection.originalId, module, selection.trackId, selection.metadata, target, failure)
            }
        } catch (error: CancellationException) { throw error }
        catch (error: Exception) {
            problem = listOfNotNull((error as? ModuleException)?.diagnosticCode, error.javaClass.simpleName).joinToString("/")
            null
        }) ?: run {
            diagnostics.record(module.id, playbackDiagnostic(module, failure, started, "RETRY_FAILED", problem))
            return null
        }
        cache[cacheId(selection.originalId, module.id)] = Entry(module.id, fingerprint(module, repository.state.value), target, fresh, fresh.stream.expiresAtMs - 60_000)
        return fresh
    }

    fun exclude(id: String, moduleId: String) {
        val key = cacheId(id, moduleId)
        cache.remove(key)
        matches.remove(key)
        exclusions[key] = System.currentTimeMillis() + EXCLUSION_MS
        exclusions.entries.removeIf { it.value <= System.currentTimeMillis() }
        while (exclusions.size > 256) exclusions.keys.firstOrNull()?.let(exclusions::remove)
    }

    private fun excluded(id: String, moduleId: String): Boolean {
        val key = cacheId(id, moduleId)
        val until = exclusions[key] ?: return false
        if (until > System.currentTimeMillis()) return true
        exclusions.remove(key, until)
        return false
    }

    private fun currentModule(selection: ModuleAudioSelection): InstalledModule? =
        repository.state.value?.modules?.firstOrNull { it.id == selection.module.id && it.revision == selection.module.revision && it.resolvesAudio }

    private fun playbackDiagnostic(module: InstalledModule, failure: ModulePlaybackFailure, started: Long, outcome: String, detail: String = "") =
        ModuleDiagnostic(when (failure.category) {
            "network" -> ModuleCheckStatus.UNAVAILABLE
            "timeout" -> ModuleCheckStatus.TIMEOUT
            else -> ModuleCheckStatus.FAILED
        }, System.currentTimeMillis(), System.currentTimeMillis() - started, when (failure.category) {
            "http", "network" -> ModuleFailure.NETWORK
            "timeout" -> ModuleFailure.TIMEOUT
            else -> ModuleFailure.EXECUTION
        }, module.revision, ModuleResolutionPhase.STREAM, variant = moduleDiagnosticLabel(failure.variant),
            code = listOf("PLAYBACK", failure.category.uppercase(java.util.Locale.ROOT), failure.httpStatus?.toString().orEmpty(), outcome, detail)
                .filter(String::isNotBlank).joinToString("/"))

    private suspend fun selection(id: String, module: InstalledModule, trackId: String, metadata: ModuleTrack?,
        song: ModuleMatchMetadata?, retry: ModulePlaybackFailure? = null): ModuleAudioSelection {
        val stream = repository.runtime.stream(engineId(module), module.source, module.origin, trackId, settings(module, repository.state.value), metadata,
            song?.moduleSong(id), retry)
        val identity = listOf(id, module.id, module.revision, trackId, stream.upstreamProvider, stream.upstreamId, stream.variant, stream.mimeType, stream.codecs,
            stream.bitrate.toString(), stream.sampleRate?.toString().orEmpty()).joinToString("") { "${it.length}:$it" }
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
        return ModuleAudioSelection(id, module, trackId, stream, "module:$digest", metadata, song)
    }

    /** Forgets failures and remembered misses of a module, after it was authorised or reconfigured. */
    fun invalidateFailures(moduleId: String) {
        cache.entries.removeIf { it.value.selection == null && it.value.moduleId == moduleId }
        misses.clear(moduleId)
        stats.reset(moduleId)
    }

    private fun engineId(module: InstalledModule) = module.engineId
    private companion object {
        const val EXCLUSION_MS = 10 * 60_000L
        const val OVERALL_MS = 30_000L
        const val FAILURE_MS = 15_000L
        const val MISS_MS = 6 * 60 * 60_000L
        const val MATCH_MS = 30 * 60_000L
        const val LOCK_STRIPES = 32
    }
    private fun cacheId(id: String, moduleId: String) = "${id.length}:$id$moduleId"

    private fun stillCurrent(expected: ModuleRegistry, module: InstalledModule): Boolean {
        val current = repository.state.value ?: return false
        if (!current.enabled) return false
        val preceding = expected.modules.filter(InstalledModule::resolvesAudio).takeWhile { it.id != module.id } + module
        return current.modules.filter(InstalledModule::resolvesAudio).take(preceding.size).map { it.id to it.revision } == preceding.map { it.id to it.revision }
    }
}
