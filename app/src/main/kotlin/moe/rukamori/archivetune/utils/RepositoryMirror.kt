/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.head
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * MaxTune's repository is hosted on GitHub ([PrimaryRepositoryUrl]) and mirrored on GitLab
 * ([MirrorRepositoryUrl]). Links into the GitHub repository (repository page, files, releases,
 * release downloads and raw files) fall back to the same place on GitLab when GitHub cannot be
 * reached or no longer serves them.
 */
object RepositoryMirror {
    const val PrimaryOwner = "dineaca"
    const val PrimaryRepo = "MaxTune"
    const val PrimaryRepositoryUrl = "https://github.com/$PrimaryOwner/$PrimaryRepo"

    const val MirrorProjectPath = "dineacad/maxtune"
    const val MirrorRepositoryUrl = "https://gitlab.com/$MirrorProjectPath"

    /** GitLab REST API base of the mirror project (the project path must be URL-encoded). */
    const val MirrorApiProjectUrl = "https://gitlab.com/api/v4/projects/dineacad%2Fmaxtune"

    private const val ProbeCacheTtlMs: Long = 10 * 60 * 1000L

    private data class ProbeResult(
        val available: Boolean,
        val checkedAt: Long,
    )

    private val probeCache = ConcurrentHashMap<String, ProbeResult>()

    private val probeClient by lazy {
        HttpClient(OkHttp) {
            engine {
                config {
                    connectTimeout(5, TimeUnit.SECONDS)
                    readTimeout(5, TimeUnit.SECONDS)
                    retryOnConnectionFailure(false)
                    followRedirects(true)
                }
            }
        }
    }

    /** Whether [owner]/[repo] is MaxTune's own GitHub repository, the one that has the GitLab mirror. */
    fun isPrimaryRepository(
        owner: String,
        repo: String,
    ): Boolean = owner.equals(PrimaryOwner, ignoreCase = true) && repo.equals(PrimaryRepo, ignoreCase = true)

    /**
     * The GitLab mirror equivalent of [url], or null when [url] does not point into MaxTune's
     * GitHub repository. Query and fragment are kept.
     */
    fun mirrorUrlOrNull(url: String): String? {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase() ?: return null
        val segments =
            uri.rawPath
                .orEmpty()
                .split('/')
                .filter { it.isNotEmpty() }
        if (segments.size < 2 || !isPrimaryRepository(segments[0], segments[1])) return null
        val rest = segments.drop(2)

        val mirrorPath =
            when (host) {
                "github.com", "www.github.com" -> mirrorPathForRepositoryPage(rest)
                "raw.githubusercontent.com" -> mirrorPathForRawFile(rest)
                else -> null
            } ?: return null

        return buildString {
            append(MirrorRepositoryUrl)
            append(mirrorPath)
            uri.rawQuery?.let { append('?').append(it) }
            uri.rawFragment?.let { append('#').append(it) }
        }
    }

    private fun mirrorPathForRepositoryPage(rest: List<String>): String? {
        if (rest.isEmpty()) return ""
        val tail = rest.drop(1).joinToString("/")
        return when (rest[0].lowercase()) {
            "releases" -> mirrorPathForReleases(rest.drop(1))
            "pulls" -> "/-/merge_requests"
            "pull" -> "/-/merge_requests/$tail"
            // GitHub's issue template chooser has no GitLab counterpart; the new-issue form is the closest.
            "issues" -> if (rest.getOrNull(1) == "new") "/-/issues/new" else "/-/${rest.joinToString("/")}"
            "blob", "tree", "raw", "blame", "commits", "commit", "tags", "wikis" ->
                "/-/${rest.joinToString("/")}"
            else -> null
        }
    }

    private fun mirrorPathForReleases(rest: List<String>): String? =
        when {
            rest.isEmpty() -> "/-/releases"
            // releases/latest/download/<file>
            rest[0] == "latest" && rest.getOrNull(1) == "download" && rest.size > 2 ->
                "/-/releases/permalink/latest/downloads/${rest.drop(2).joinToString("/")}"
            rest[0] == "latest" && rest.size == 1 -> "/-/releases/permalink/latest"
            // releases/download/<tag>/<file>
            rest[0] == "download" && rest.size > 2 ->
                "/-/releases/${rest[1]}/downloads/${rest.drop(2).joinToString("/")}"
            // releases/tag/<tag>
            rest[0] == "tag" && rest.size == 2 -> "/-/releases/${rest[1]}"
            else -> null
        }

    // raw.githubusercontent.com/<owner>/<repo>/<ref>/<path>, where <ref> may be spelled refs/heads/<branch>.
    private fun mirrorPathForRawFile(rest: List<String>): String? {
        val (ref, path) =
            if (rest.size >= 4 && rest[0] == "refs" && (rest[1] == "heads" || rest[1] == "tags")) {
                rest[2] to rest.drop(3)
            } else if (rest.size >= 2) {
                rest[0] to rest.drop(1)
            } else {
                return null
            }
        if (path.isEmpty()) return null
        return "/-/raw/$ref/${path.joinToString("/")}"
    }

    /**
     * [url] itself while it is reachable, otherwise its GitLab mirror equivalent. URLs outside
     * MaxTune's GitHub repository are returned unchanged without any network request. The result
     * of a check is remembered for a few minutes, so repeated calls are cheap.
     */
    suspend fun resolve(url: String): String {
        val mirrorUrl = mirrorUrlOrNull(url) ?: return url
        return if (isAvailable(url)) url else mirrorUrl
    }

    /**
     * Like [resolve], but never waits for the network: it answers from the last check of [url]
     * (GitHub until a check failed) and, when that check is missing or older than a few minutes,
     * starts a new one in the background for the next call. For hot paths that must not stall,
     * such as Discord presence updates.
     */
    fun resolveCached(url: String): String {
        val mirrorUrl = mirrorUrlOrNull(url) ?: return url
        val probeUrl = url.substringBefore('#')
        val cached = probeCache[probeUrl]
        if (cached == null || System.currentTimeMillis() - cached.checkedAt >= ProbeCacheTtlMs) {
            if (probesInFlight.add(probeUrl)) {
                backgroundScope.launch {
                    try {
                        isAvailable(url)
                    } finally {
                        probesInFlight.remove(probeUrl)
                    }
                }
            }
        }
        return if (cached?.available == false) mirrorUrl else url
    }

    private val probesInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private suspend fun isAvailable(url: String): Boolean {
        val probeUrl = url.substringBefore('#')
        val now = System.currentTimeMillis()
        probeCache[probeUrl]?.let { cached ->
            if (now - cached.checkedAt < ProbeCacheTtlMs) return cached.available
        }

        val available =
            try {
                val status = probeClient.head(probeUrl).status.value
                // 405: the server is up but does not answer HEAD for this address.
                status in 200..399 || status == 405
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                false
            }
        probeCache[probeUrl] = ProbeResult(available, now)
        return available
    }
}
