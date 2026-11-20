/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import androidx.datastore.preferences.core.edit
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.headers
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import moe.rukamori.archivetune.App
import moe.rukamori.archivetune.BuildConfig
import moe.rukamori.archivetune.constants.AvailableUpdateVersionKey
import moe.rukamori.archivetune.constants.GitHubReleasesEtagKey
import moe.rukamori.archivetune.constants.GitHubReleasesFingerprintKey
import moe.rukamori.archivetune.constants.GitHubReleasesJsonKey
import moe.rukamori.archivetune.constants.GitHubReleasesLastCheckedAtKey
import moe.rukamori.archivetune.constants.GitHubReleasesRepoKey
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String?,
    val publishedAt: String,
    val htmlUrl: String,
    val downloadUrl: String? = null,
    // Size in bytes of the APK asset that matches this build; null when the release has no such asset.
    val downloadSize: Long? = null,
)

private data class ReleasesNetworkResult(
    val status: HttpStatusCode,
    val body: String?,
    val etag: String?,
)

object Updater {
    private val client = HttpClient()
    private const val ReleaseCacheCheckIntervalMs: Long = 6 * 60 * 60 * 1000L

    private val releaseOwner: String
        get() = BuildConfig.RELEASE_GITHUB_OWNER
    private val releaseRepo: String
        get() = BuildConfig.RELEASE_GITHUB_REPO

    private val stableReleaseBaseUrl: String
        get() = "https://github.com/$releaseOwner/$releaseRepo/releases"

    // MaxTune's own repository has a GitLab mirror that is used when GitHub cannot be reached;
    // other repositories (e.g. a fork set through RELEASE_GITHUB_OWNER) have none.
    private val hasReleaseMirror: Boolean
        get() = RepositoryMirror.isPrimaryRepository(releaseOwner, releaseRepo)
    var lastCheckTime = -1L
        private set
    private var latestReleaseTag: String? = null
    private var latestReleaseDownloadUrl: String? = null

    private val isUpdaterDistribution: Boolean
        get() =
            BuildConfig.UPDATER_AVAILABLE &&
                when (BuildConfig.DISTRIBUTION) {
                    "gms", "foss" -> true
                    else -> false
                }

    private val releaseArtifactPrefix: String
        get() =
            when (BuildConfig.DISTRIBUTION) {
                "gms" -> "gms-"
                "foss" -> "foss-"
                else -> ""
            }

    private val releaseArtifactBuildType: String
        get() = if (BuildConfig.IS_NIGHTLY_BUILD) "nightly" else "release"

    // "<distribution>-<device>-<architecture>-<build type>.apk": the part both naming schemes share.
    private fun releaseArtifactSuffix(architecture: String): String =
        "$releaseArtifactPrefix${BuildConfig.DEVICE}-$architecture-$releaseArtifactBuildType.apk"

    // Former name of the release assets, e.g. app-gms-mobile-arm64-release.apk. Releases keep
    // publishing a copy under this name: older installs look only for it, and the fixed
    // ".../releases/latest/download/<name>" links on the homepage rely on it.
    private fun legacyReleaseArtifactName(architecture: String): String =
        "app-${releaseArtifactSuffix(architecture)}"

    // Current name, "<app name>-v<version>-<suffix>", e.g. MaxTune-v1.0.0-gms-mobile-arm64-release.apk
    // (see apkBaseName in app/build.gradle.kts). Any version is accepted: an asset belongs to the
    // release it is listed under, and the release's own version decides whether it is an update.
    private fun isVersionedReleaseArtifactName(
        name: String,
        architecture: String,
    ): Boolean {
        val prefix = "${BuildConfig.APK_BASE_NAME}-"
        val suffix = "-${releaseArtifactSuffix(architecture)}"
        return name.length > prefix.length + suffix.length && name.startsWith(prefix) && name.endsWith(suffix)
    }

    private fun installedArchitecture(): String = InstalledApkArchitecture.get(App.instance)

    /**
     * The release asset for this build's distribution, device and [architecture]. Releases publish
     * some distributions (e.g. FOSS) only as a universal APK, which also runs on this build's
     * architecture; it is used when no architecture-specific asset exists. The versioned name is
     * preferred over the legacy one, which older releases carry alone.
     */
    private fun findReleaseAsset(
        assets: List<JSONObject>,
        architecture: String,
    ): JSONObject? {
        fun find(candidate: String): JSONObject? =
            assets.firstOrNull { asset -> isVersionedReleaseArtifactName(asset.optString("name"), candidate) }
                ?: assets.firstOrNull { asset -> asset.optString("name") == legacyReleaseArtifactName(candidate) }

        return find(architecture) ?: find(InstalledApkArchitecture.UNIVERSAL)
    }

    private data class SemVer(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val preRelease: List<PreReleaseIdentifier>,
    ) : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            val majorCompare = major.compareTo(other.major)
            if (majorCompare != 0) return majorCompare
            val minorCompare = minor.compareTo(other.minor)
            if (minorCompare != 0) return minorCompare
            val patchCompare = patch.compareTo(other.patch)
            if (patchCompare != 0) return patchCompare

            val thisIsStable = preRelease.isEmpty()
            val otherIsStable = other.preRelease.isEmpty()
            if (thisIsStable && !otherIsStable) return 1
            if (!thisIsStable && otherIsStable) return -1

            val maxIndex = minOf(preRelease.size, other.preRelease.size)
            for (i in 0 until maxIndex) {
                val c = preRelease[i].compareTo(other.preRelease[i])
                if (c != 0) return c
            }
            return preRelease.size.compareTo(other.preRelease.size)
        }

        fun normalizedName(): String =
            if (preRelease.isEmpty()) {
                "$major.$minor.$patch"
            } else {
                "$major.$minor.$patch-" + preRelease.joinToString(".") { it.raw }
            }
    }

    private sealed interface PreReleaseIdentifier : Comparable<PreReleaseIdentifier> {
        val raw: String
    }

    private data class NumericIdentifier(
        override val raw: String,
        val value: Long,
    ) : PreReleaseIdentifier {
        override fun compareTo(other: PreReleaseIdentifier): Int =
            when (other) {
                is NumericIdentifier -> value.compareTo(other.value)
                is AlphaIdentifier -> -1
            }
    }

    private data class AlphaIdentifier(
        override val raw: String,
    ) : PreReleaseIdentifier {
        override fun compareTo(other: PreReleaseIdentifier): Int =
            when (other) {
                is NumericIdentifier -> 1
                is AlphaIdentifier -> raw.compareTo(other.raw)
            }
    }

    private val semVerRegex =
        Regex("""(?i)\bv?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\b""")

    private fun parseSemVerOrNull(text: String): SemVer? {
        val match = semVerRegex.find(text) ?: return null
        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return null
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: return null
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: return null
        val preReleaseText = match.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() }
        val preRelease =
            preReleaseText
                ?.split('.')
                ?.filter { it.isNotBlank() }
                ?.map { identifier ->
                    if (identifier.all { it.isDigit() }) {
                        NumericIdentifier(raw = identifier, value = identifier.toLong())
                    } else {
                        AlphaIdentifier(raw = identifier)
                    }
                }
                ?: emptyList()
        return SemVer(
            major = major,
            minor = minor,
            patch = patch,
            preRelease = preRelease,
        )
    }

    private fun parseReleaseSemVerOrNull(release: ReleaseInfo): SemVer? =
        parseSemVerOrNull(release.tagName) ?: parseSemVerOrNull(release.name)

    internal fun isSameVersion(
        a: String,
        b: String,
    ): Boolean {
        val aSemVer = parseSemVerOrNull(a)
        val bSemVer = parseSemVerOrNull(b)
        return if (aSemVer != null && bSemVer != null) {
            aSemVer.major == bSemVer.major &&
                aSemVer.minor == bSemVer.minor &&
                aSemVer.patch == bSemVer.patch &&
                aSemVer.preRelease == bSemVer.preRelease
        } else {
            a.trim() == b.trim()
        }
    }

    internal fun isUpdateAvailable(
        latestVersion: String,
        currentVersion: String,
    ): Boolean {
        val latestSemVer = parseSemVerOrNull(latestVersion)
        val currentSemVer = parseSemVerOrNull(currentVersion)
        return if (latestSemVer != null && currentSemVer != null) {
            latestSemVer > currentSemVer
        } else {
            !isSameVersion(latestVersion, currentVersion)
        }
    }

    internal fun findLatestRelease(releases: List<ReleaseInfo>): ReleaseInfo? {
        if (releases.isEmpty()) return null
        val parsed =
            releases.mapNotNull { release ->
                parseReleaseSemVerOrNull(release)?.let { version -> version to release }
            }

        if (parsed.isEmpty()) return releases.firstOrNull()

        val stable = parsed.filter { it.first.preRelease.isEmpty() }
        val candidates = stable.ifEmpty { parsed }
        return candidates.maxWithOrNull(compareBy({ it.first }, { it.second.publishedAt }))?.second
    }

    private fun preferredReleaseVersionNameOrNull(release: ReleaseInfo): String? =
        parseReleaseSemVerOrNull(release)?.normalizedName()

    internal fun getReleaseVersionName(release: ReleaseInfo): String =
        preferredReleaseVersionNameOrNull(release) ?: release.name.ifBlank { release.tagName }

    private fun parseReleasesJson(
        json: String,
        architecture: String,
    ): List<ReleaseInfo> {
        val jsonArray = JSONArray(json)
        val releases = ArrayList<ReleaseInfo>(jsonArray.length())
        for (i in 0 until jsonArray.length()) {
            val item = jsonArray.getJSONObject(i)
            val assets = item.optJSONArray("assets")
            val matchingAsset =
                assets?.let { releaseAssets ->
                    val assetObjects =
                        (0 until releaseAssets.length()).mapNotNull(releaseAssets::optJSONObject)
                    findReleaseAsset(assetObjects, architecture)
                }
            val assetDownloadUrl =
                matchingAsset
                    ?.optString("browser_download_url")
                    ?.takeIf { it.isNotBlank() }
            val assetSize = matchingAsset?.optLong("size", 0L)?.takeIf { it > 0L }
            releases.add(
                ReleaseInfo(
                    tagName = item.optString("tag_name", ""),
                    name = item.optString("name", ""),
                    body = if (item.isNull("body")) null else item.optString("body"),
                    publishedAt = item.optString("published_at", ""),
                    htmlUrl = item.optString("html_url", ""),
                    downloadUrl =
                        if (item.isNull("download_url")) {
                            null
                        } else {
                            item.optString("download_url").takeIf { it.isNotBlank() }
                        }
                            ?: assetDownloadUrl,
                    downloadSize = assetSize,
                ),
            )
        }
        return releases
    }

    private fun getTopReleaseFingerprint(releases: List<ReleaseInfo>): String {
        val latest = findLatestRelease(releases) ?: return ""
        return listOf(
            latest.tagName,
            latest.name,
            latest.publishedAt,
            latest.body.orEmpty(),
            latest.htmlUrl,
        ).joinToString("||")
    }

    private suspend fun fetchReleasesNetwork(
        perPage: Int,
        cachedEtag: String?,
    ): ReleasesNetworkResult {
        val response: HttpResponse =
            client.get("https://api.github.com/repos/$releaseOwner/$releaseRepo/releases?per_page=$perPage") {
                headers {
                    append("Accept", "application/vnd.github+json")
                        append("User-Agent", "MaxTune")
                    if (!cachedEtag.isNullOrBlank()) {
                        append("If-None-Match", cachedEtag)
                    }
                }
            }
        val etag = response.headers["ETag"]
        return when (response.status) {
            HttpStatusCode.NotModified -> {
                ReleasesNetworkResult(
                    status = response.status,
                    body = null,
                    etag = cachedEtag ?: etag,
                )
            }

            else -> {
                ReleasesNetworkResult(
                    status = response.status,
                    body = response.bodyAsText(),
                    etag = etag,
                )
            }
        }
    }

    /**
     * Fetches the release list from the GitLab mirror and returns it in the shape of GitHub's
     * releases API, so it is parsed and cached like GitHub's list. Null when there is no mirror for
     * the release repository, the mirror cannot be reached, or it has no releases.
     */
    private suspend fun fetchMirrorReleasesJson(perPage: Int): String? {
        if (!hasReleaseMirror) return null
        return try {
            val response: HttpResponse =
                client.get("${RepositoryMirror.MirrorApiProjectUrl}/releases?per_page=$perPage") {
                    headers {
                        append("Accept", "application/json")
                        append("User-Agent", "MaxTune")
                    }
                }
            if (response.status.value !in 200..299) return null
            val body = response.bodyAsText().takeIf { it.isNotBlank() } ?: return null
            convertMirrorReleasesJson(body).takeIf { it.length() > 0 }?.toString()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    // GitLab release -> the GitHub release fields that parseReleasesJson reads.
    private fun convertMirrorReleasesJson(json: String): JSONArray {
        val source = JSONArray(json)
        val converted = JSONArray()
        for (i in 0 until source.length()) {
            val item = source.optJSONObject(i) ?: continue
            if (item.optBoolean("upcoming_release", false)) continue
            val tagName = item.optString("tag_name", "")

            val assets = JSONArray()
            val links = item.optJSONObject("assets")?.optJSONArray("links")
            if (links != null) {
                for (j in 0 until links.length()) {
                    val link = links.optJSONObject(j) ?: continue
                    val linkUrl = link.optString("url", "")
                    val downloadUrl = link.optString("direct_asset_url", "").ifBlank { linkUrl }
                    if (downloadUrl.isBlank()) continue
                    // A link's display name may differ from the file name, so both are offered for matching.
                    listOf(link.optString("name", ""), fileNameOf(downloadUrl), fileNameOf(linkUrl))
                        .filter { it.isNotBlank() }
                        .distinct()
                        .forEach { name ->
                            assets.put(
                                JSONObject()
                                    .put("name", name)
                                    .put("browser_download_url", downloadUrl),
                            )
                        }
                }
            }

            val htmlUrl =
                item
                    .optJSONObject("_links")
                    ?.optString("self", "")
                    .orEmpty()
                    .ifBlank { "${RepositoryMirror.MirrorRepositoryUrl}/-/releases/$tagName" }
            converted.put(
                JSONObject()
                    .put("tag_name", tagName)
                    .put("name", item.optString("name", ""))
                    .put("body", if (item.isNull("description")) JSONObject.NULL else item.optString("description"))
                    .put("published_at", item.optString("released_at", "").ifBlank { item.optString("created_at", "") })
                    .put("html_url", htmlUrl)
                    .put("assets", assets),
            )
        }
        return converted
    }

    private fun fileNameOf(url: String): String =
        runCatching {
            val lastSegment =
                URI(url)
                    .rawPath
                    .orEmpty()
                    .substringAfterLast('/')
            URLDecoder.decode(lastSegment, "UTF-8")
        }.getOrDefault("")

    /** Fetches the mirror's release list and caches it in place of GitHub's; null when that fails. */
    private suspend fun fetchAndCacheMirrorReleases(
        perPage: Int,
        now: Long,
    ): List<ReleaseInfo>? {
        val mirrorJson = fetchMirrorReleasesJson(perPage) ?: return null
        val releases = parseReleasesJson(mirrorJson, installedArchitecture())
        App.instance.dataStore.edit { settings ->
            settings[GitHubReleasesLastCheckedAtKey] = now
            // The ETag belongs to GitHub's response, which the cache no longer holds.
            settings.remove(GitHubReleasesEtagKey)
            settings[GitHubReleasesJsonKey] = mirrorJson
            settings[GitHubReleasesFingerprintKey] = getTopReleaseFingerprint(releases)
        }
        lastCheckTime = now
        return releases
    }

    /**
     * Drops the cached release list (and the update it announced) when it was fetched from another
     * repository than [releaseOwner]/[releaseRepo], e.g. upstream ArchiveTune before the release
     * channel moved. Without this, a failed fetch would keep serving the other repository's releases.
     */
    private suspend fun discardCacheFromOtherRepo() {
        val currentRepo = "$releaseOwner/$releaseRepo"
        val cachedRepo = App.instance.dataStore.getAsync(GitHubReleasesRepoKey)
        if (cachedRepo.equals(currentRepo, ignoreCase = true)) return

        App.instance.dataStore.edit { settings ->
            settings.remove(GitHubReleasesJsonKey)
            settings.remove(GitHubReleasesEtagKey)
            settings.remove(GitHubReleasesFingerprintKey)
            settings.remove(GitHubReleasesLastCheckedAtKey)
            settings.remove(AvailableUpdateVersionKey)
            settings[GitHubReleasesRepoKey] = currentRepo
        }
        latestReleaseTag = null
        latestReleaseDownloadUrl = null
    }

    suspend fun getCachedReleases(): List<ReleaseInfo> {
        if (!isUpdaterDistribution) {
            return emptyList()
        }

        discardCacheFromOtherRepo()
        val cachedJson = App.instance.dataStore.getAsync(GitHubReleasesJsonKey)
        return cachedJson
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { parseReleasesJson(it, installedArchitecture()) }.getOrNull() }
            ?: emptyList()
    }

    /** The published release whose version is [version], or null when it is not among the releases. */
    internal fun findReleaseForVersion(
        releases: List<ReleaseInfo>,
        version: String,
    ): ReleaseInfo? =
        releases.firstOrNull { release -> isSameVersion(getReleaseVersionName(release), version) }

    /**
     * The GitHub release of [version] (normally the installed version), looked up in the release
     * list, which is cached; null when that version was never published as a release.
     */
    suspend fun getReleaseInfoForVersion(version: String): Result<ReleaseInfo?> =
        getAllReleases().map { releases -> findReleaseForVersion(releases, version) }

    suspend fun getLatestVersionName(): Result<String> = getLatestReleaseInfo().map(::getReleaseVersionName)

    suspend fun getLatestReleaseNotes(): Result<String?> = getLatestReleaseInfo().map { it.body }

    suspend fun getLatestReleaseInfo(forceRefresh: Boolean = false): Result<ReleaseInfo> =
        runCatchingCancellable {
            if (!isUpdaterDistribution) {
                throw IllegalStateException("Updater is not available for this distribution")
            }

            val releases = getAllReleases(forceRefresh = forceRefresh).getOrThrow()
            val latest =
                findLatestRelease(releases)
                    ?: throw IllegalStateException("No releases found")
            lastCheckTime = System.currentTimeMillis()
            latestReleaseTag = latest.tagName
            latestReleaseDownloadUrl = latest.downloadUrl
            latest
        }

    /**
     * Direct URL of the latest stable release APK that matches this build's distribution, device
     * and architecture. Call [getLatestReleaseInfo] first so the exact release asset URL is known.
     */
    fun getLatestDownloadUrl(): String {
        if (!isUpdaterDistribution) {
            return ""
        }

        // Fallback for a release without a matching asset: a fixed URL needs a fixed file name, so
        // it uses the legacy name, which releases keep publishing.
        val artifactName = legacyReleaseArtifactName(installedArchitecture())
        latestReleaseDownloadUrl?.let { return it }
        val tag = latestReleaseTag
        if (tag != null) {
            return "$stableReleaseBaseUrl/download/$tag/$artifactName"
        }
        return "$stableReleaseBaseUrl/latest/download/$artifactName"
    }

    suspend fun getAllReleases(
        perPage: Int = 30,
        forceRefresh: Boolean = false,
    ): Result<List<ReleaseInfo>> {
        if (!isUpdaterDistribution) {
            return Result.success(emptyList())
        }

        return runCatchingCancellable {
            discardCacheFromOtherRepo()
            val now = System.currentTimeMillis()
            val cachedJson = App.instance.dataStore.getAsync(GitHubReleasesJsonKey)
            val cachedEtag = App.instance.dataStore.getAsync(GitHubReleasesEtagKey)
            val lastCheckedAt = App.instance.dataStore.getAsync(GitHubReleasesLastCheckedAtKey, 0L)
            val cachedFingerprint = App.instance.dataStore.getAsync(GitHubReleasesFingerprintKey)

            val cachedReleases =
                cachedJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { parseReleasesJson(it, installedArchitecture()) }.getOrNull() }

            val shouldCheckNetwork =
                forceRefresh || cachedJson.isNullOrBlank() || (now - lastCheckedAt) >= ReleaseCacheCheckIntervalMs

            if (!shouldCheckNetwork) {
                lastCheckTime = now
                return@runCatchingCancellable cachedReleases ?: emptyList()
            }

            val networkResult =
                try {
                    fetchReleasesNetwork(
                        perPage = perPage,
                        cachedEtag = cachedEtag,
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }

            if (networkResult == null) {
                fetchAndCacheMirrorReleases(perPage, now)?.let { return@runCatchingCancellable it }
                val fallback = cachedReleases
                if (fallback != null) {
                    lastCheckTime = now
                    return@runCatchingCancellable fallback
                }
                throw IllegalStateException("Failed to fetch releases")
            }

            when {
                networkResult.status == HttpStatusCode.NotModified -> {
                    App.instance.dataStore.edit { settings ->
                        settings[GitHubReleasesLastCheckedAtKey] = now
                        networkResult.etag?.let { settings[GitHubReleasesEtagKey] = it }
                    }
                    val fallback = cachedReleases
                    if (fallback != null) {
                        lastCheckTime = now
                        return@runCatchingCancellable fallback
                    }
                    fetchAndCacheMirrorReleases(perPage, now)?.let { return@runCatchingCancellable it }
                    throw IllegalStateException("Release cache is empty")
                }

                networkResult.status.value in 200..299 && !networkResult.body.isNullOrBlank() -> {
                    val networkBody = networkResult.body
                    val releases = parseReleasesJson(networkBody, installedArchitecture())
                    val newFingerprint = getTopReleaseFingerprint(releases)
                    val hasPayloadChanged = cachedJson != networkBody
                    val hasTopReleaseChanged = cachedFingerprint != newFingerprint

                    App.instance.dataStore.edit { settings ->
                        settings[GitHubReleasesLastCheckedAtKey] = now
                        networkResult.etag?.let { settings[GitHubReleasesEtagKey] = it }
                        if (hasPayloadChanged || hasTopReleaseChanged || cachedJson.isNullOrBlank()) {
                            settings[GitHubReleasesJsonKey] = networkBody
                            settings[GitHubReleasesFingerprintKey] = newFingerprint
                        }
                    }
                    lastCheckTime = now
                    releases
                }

                else -> {
                    // GitHub answered with an error (rate limit, outage, repository gone): try the mirror.
                    val mirrorReleases = fetchAndCacheMirrorReleases(perPage, now)
                    val fallback = mirrorReleases ?: cachedReleases
                    if (fallback != null) {
                        lastCheckTime = now
                        fallback
                    } else {
                        throw IllegalStateException("Failed to fetch releases: HTTP ${networkResult.status.value}")
                    }
                }
            }
        }
    }

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            Result.failure(error)
        }
}
