/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune

import moe.rukamori.archivetune.constants.UpdateChannel

private val CanaryVersionRegex = Regex("""^N\d{8}$""")

internal val isCanaryBuild: Boolean
    get() = CanaryVersionRegex.matches(BuildConfig.VERSION_NAME)

internal val isNightlyBuild: Boolean
    get() = BuildConfig.IS_NIGHTLY_BUILD

internal val defaultUpdateChannel: UpdateChannel
    get() = if (isCanaryBuild) UpdateChannel.ARTIFACT else UpdateChannel.STABLE

internal val channelTitle: String
    get() = if (isNightlyBuild) "Nightly" else "Stable"

internal val currentBuildHash: String?
    get() = BuildConfig.NIGHTLY_BUILD_HASH.takeIf { it.isNotBlank() }

internal fun formatVersionName(
    versionName: String = BuildConfig.VERSION_NAME,
    buildHash: String? = currentBuildHash,
): String = listOfNotNull(versionName.takeIf { it.isNotBlank() }, buildHash).joinToString(" ")

/**
 * Build label recorded alongside diagnostics, for example `14.1.0 (140)`.
 *
 * An archived error is useless without knowing which build produced it, and the version has to be
 * readable from a plain text file long after the build is gone.
 */
internal val appVersionLabel: String
    get() {
        val name = formatVersionName().trim()
        val code = BuildConfig.VERSION_CODE.takeIf { it > 0 }
        return when {
            name.isNotBlank() && code != null -> "$name ($code)"
            name.isNotBlank() -> name
            code != null -> code.toString()
            else -> ""
        }
    }
