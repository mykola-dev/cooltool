package ds.cooltool.shelllink

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** mDNS service types the phone's own adbd advertises while Wireless debugging is on. */
internal enum class AdbService(val type: String) {
    Pairing("_adb-tls-pairing._tcp"), Connect("_adb-tls-connect._tcp")
}

/** Ports of [service] advertised on the network; only ports open on this device's loopback qualify. */
@Suppress("DEPRECATION") // resolveService: its replacement needs API 34; one resolve at a time is enough here.
internal fun adbPorts(context: Context, service: AdbService): Flow<Int> = callbackFlow {
    val nsd = context.getSystemService(NsdManager::class.java)
    if (nsd == null) {
        close()
        return@callbackFlow
    }
    val pending = ArrayDeque<NsdServiceInfo>()
    var resolving = false
    fun resolveNext() {
        if (resolving) return
        val next = pending.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, error: Int) {
                resolving = false
                resolveNext()
            }
            override fun onServiceResolved(info: NsdServiceInfo) {
                resolving = false
                trySend(info.port)
                resolveNext()
            }
        })
    }
    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(type: String) = Unit
        override fun onDiscoveryStopped(type: String) = Unit
        override fun onStartDiscoveryFailed(type: String, error: Int) { close() }
        override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        override fun onServiceFound(info: NsdServiceInfo) {
            pending.addLast(info)
            resolveNext()
        }
        override fun onServiceLost(info: NsdServiceInfo) = Unit
    }
    nsd.discoverServices(service.type, NsdManager.PROTOCOL_DNS_SD, listener)
    awaitClose { runCatching { nsd.stopServiceDiscovery(listener) } }
}

/**
 * The first advertised [service] port, or null after [timeoutMillis]. Connect ports must be open on
 * loopback (this device). Pairing ports are not probed: a stray connection could abort the pairing.
 */
internal suspend fun findAdbPort(context: Context, service: AdbService, timeoutMillis: Long): Int? =
    withTimeoutOrNull(timeoutMillis) {
        adbPorts(context, service).filter { service == AdbService.Pairing || openOnLoopback(it) }.first()
    }

internal fun openOnLoopback(port: Int): Boolean = try {
    Socket().use { it.connect(InetSocketAddress(ShellLinkAdb.Loopback, port), 500); true }
} catch (_: java.io.IOException) { false }
