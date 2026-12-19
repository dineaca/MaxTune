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
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.net.Inet6Address
import java.net.InetAddress
import java.net.Proxy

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

internal class PlaybackAddressFamilyCallFactory(
    private val client: OkHttpClient,
) : Call.Factory {
    private val ipv4Client by lazy { client.newBuilder().dns(StreamAddressFamilyDns(client.dns, ipv6 = false)).build() }
    private val ipv6Client by lazy { client.newBuilder().dns(StreamAddressFamilyDns(client.dns, ipv6 = true)).build() }

    override fun newCall(request: Request): Call {
        val direct = client.proxy.let { it == null || it.type() == Proxy.Type.DIRECT }
        val requestedIpv6 =
            request.url.queryParameter("ip")
                ?.takeIf { it.isNotBlank() && direct && request.url.host.isGoogleVideoHost() }
                ?.contains(':')
        val target =
            when (requestedIpv6) {
                null -> client
                true -> ipv6Client
                false -> ipv4Client
            }
        return target.newCall(request)
    }
}

private data class StreamAddressFamilyDns(
    private val delegate: Dns,
    private val ipv6: Boolean,
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = delegate.lookup(hostname)
        if (!hostname.isGoogleVideoHost()) return addresses
        return addresses.filter { (it is Inet6Address) == ipv6 }.ifEmpty { addresses }
    }
}
