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

package moe.rukamori.archivetune.playback.stream

import android.content.Context
import android.net.ConnectivityManager
import okhttp3.Dns
import okhttp3.OkHttpClient
import timber.log.Timber

internal fun playbackNetworkIdentity(context: Context): String {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return ""
    val network = manager.activeNetwork
    return "${network?.networkHandle}:${network?.let(manager::getLinkProperties)}"
}

internal fun playbackAddressFamilyDns(
    context: Context,
    delegate: Dns,
): Dns = playbackAddressFamilyFallback.dns(playbackNetworkIdentity(context), delegate)

internal fun OkHttpClient.Builder.withPlaybackAddressFamilyFallback(
    context: Context,
    delegate: Dns = Dns.SYSTEM,
): OkHttpClient.Builder =
    dns { hostname -> playbackAddressFamilyDns(context, delegate).lookup(hostname) }
        .eventListenerFactory {
            playbackAddressFamilyFallback.connectionListener(playbackNetworkIdentity(context)) {
                Timber.w("IPv6 connection to YouTube media failed; using IPv4 on this network")
            }
        }
