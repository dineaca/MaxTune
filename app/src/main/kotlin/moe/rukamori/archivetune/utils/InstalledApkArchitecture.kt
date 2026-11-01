/*
 * MaxTune (2026)
 * © dineaca — github.com/dineaca
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import android.content.Context
import java.util.zip.ZipFile

/**
 * Architecture of the installed APK, using the names of the release assets
 * (`arm64`, `armeabi`, `x86`, `x86_64` or `universal`).
 *
 * Release APKs are produced with Gradle ABI splits, so every APK of a release is built from the
 * same compiled code and BuildConfig cannot tell them apart. The installed APK can: an ABI split
 * carries native libraries for one ABI only, while the universal APK carries all of them.
 */
object InstalledApkArchitecture {
    const val UNIVERSAL = "universal"

    private val releaseNamesByAbi =
        mapOf(
            "arm64-v8a" to "arm64",
            "armeabi-v7a" to "armeabi",
            "x86" to "x86",
            "x86_64" to "x86_64",
        )

    @Volatile
    private var cached: String? = null

    fun get(context: Context): String = cached ?: detect(context).also { cached = it }

    private fun detect(context: Context): String {
        val apkPath = context.applicationInfo.sourceDir ?: return UNIVERSAL
        val packagedAbis =
            runCatching {
                ZipFile(apkPath).use { apk ->
                    apk
                        .entries()
                        .asSequence()
                        .map { entry -> entry.name }
                        .filter { name -> name.startsWith("lib/") }
                        .mapNotNull { name -> name.split('/').getOrNull(1) }
                        .filter { abi -> abi in releaseNamesByAbi }
                        .toSet()
                }
            }.getOrDefault(emptySet())
        // No native libraries (or an unreadable APK) gives no evidence of a split, so the universal
        // asset, which runs everywhere, is the safe answer.
        return packagedAbis.singleOrNull()?.let(releaseNamesByAbi::getValue) ?: UNIVERSAL
    }
}
