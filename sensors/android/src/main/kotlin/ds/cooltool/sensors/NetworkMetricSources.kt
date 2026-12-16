package ds.cooltool.sensors

import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TrafficStats
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.RemoteException
import android.os.SystemClock
import android.os.Handler
import android.os.Looper
import ds.cooltool.access.Access
import ds.cooltool.access.runtime.UsageAccess
import ds.cooltool.metrics.*
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*

/**
 * Download and Upload speed in KiB/s from TrafficStats, each for its own [NetworkChannel]. Counters
 * restart when a channel or the active network changes, so a switch never shows a wrong rate.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NetworkRateMetricSource(context: Context) : MetricSource {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    override val metrics = setOf(PanelMetric.NetworkRx, PanelMetric.NetworkTx)
    override fun frames(request: StateFlow<SourceRequest>) = request.map { it.network.download to it.network.upload }
        .distinctUntilChanged().flatMapLatest { (download, upload) ->
            flow {
                val rates = metrics.associateWith { CounterRate() }
                var network: Network? = connectivity?.activeNetwork
                emitAll(pollingFrames(metrics, request) { options, at ->
                    val active = connectivity?.activeNetwork
                    if (active != network) {
                        rates.values.forEach(CounterRate::reset)
                        network = active
                    }
                    // Mobile first, then the total: Wi-Fi (total minus mobile) cannot come out negative from read order.
                    val mobileRx = TrafficStats.getMobileRxBytes()
                    val mobileTx = TrafficStats.getMobileTxBytes()
                    val totalRx = TrafficStats.getTotalRxBytes()
                    val totalTx = TrafficStats.getTotalTxBytes()
                    val gap = maxOf(options.intervalMillis * 5, 10_000)
                    mapOf(
                        PanelMetric.NetworkRx to rates.getValue(PanelMetric.NetworkRx)
                            .sample(channelCounter(download, totalRx, mobileRx), at, gap).copy(network = NetworkRead(download)),
                        PanelMetric.NetworkTx to rates.getValue(PanelMetric.NetworkTx)
                            .sample(channelCounter(upload, totalTx, mobileTx), at, gap).copy(network = NetworkRead(upload)),
                    )
                })
            }
        }
}

/**
 * The one app-wide start of Data usage, stored outside profiles so switching profiles does not
 * change the count. Reset stores the current time; the very first start is the first use. With
 * the start it keeps the system's totals up to it (from [dataUsageAnchor]), taken once: read again
 * later, a start inside the then-open bucket would come out differently.
 */
class DataUsageStart(context: Context) {
    private val app = context.applicationContext
    private val prefs = ds.cooltool.preferences.PreferenceFile.of(context, File)
    private val mutable = MutableStateFlow(prefs.long(Key)?.takeIf { it > 0 } ?: now().also(::store))
    /** Epoch milliseconds the count starts from. */
    val since: StateFlow<Long> = mutable.asStateFlow()
    @Volatile private var cached: Pair<Long, DataCounters>? = null

    fun reset(at: Long = now()) {
        store(at)
        cached = null
        mutable.value = at
        // Taken now while it is exact (off the caller's thread); without Usage access, at the first read.
        kotlin.concurrent.thread(name = "data-usage-start") {
            try { app.getSystemService(NetworkStatsManager::class.java)?.let { baseline(it, at) } }
            catch (_: SecurityException) {} catch (_: RemoteException) {}
        }
    }

    /** The totals from the anchor to [since], read and stored the first time they are needed. */
    internal fun baseline(manager: NetworkStatsManager, since: Long): DataCounters {
        cached?.takeIf { it.first == since }?.let { return it.second }
        val stored = if (prefs.long(BaselineKey) == since) listOf(MobileRx, MobileTx, WifiRx, WifiTx).map(prefs::long) else null
        val counters = if (stored != null && stored.all { it != null }) {
            DataCounters(ChannelBytes(stored[0]!!, stored[1]!!), ChannelBytes(stored[2]!!, stored[3]!!))
        } else manager.counters(dataUsageWindow(dataUsageAnchor(since), minOf(since, now()))).also {
            prefs.edit {
                put(BaselineKey, since)
                put(MobileRx, it.mobile.received); put(MobileTx, it.mobile.sent)
                put(WifiRx, it.wifi.received); put(WifiTx, it.wifi.sent)
            }
        }
        cached = since to counters
        return counters
    }

    private fun store(at: Long) = prefs.edit { put(Key, at) }
    private fun now() = System.currentTimeMillis()

    companion object {
        const val File = "data_usage"
        private const val Key = "since_millis"
        private const val BaselineKey = "baseline_since_millis"
        private const val MobileRx = "baseline_mobile_rx"
        private const val MobileTx = "baseline_mobile_tx"
        private const val WifiRx = "baseline_wifi_rx"
        private const val WifiTx = "baseline_wifi_tx"
    }
}

/** Subscriber null: all SIMs for mobile, the one Wi-Fi history otherwise. */
internal fun NetworkStatsManager.counters(window: LongRange): DataCounters {
    fun bytes(type: Int) = querySummaryForDevice(type, null, window.first, window.last).let { ChannelBytes(it.rxBytes, it.txBytes) }
    return DataCounters(bytes(ConnectivityManager.TYPE_MOBILE), bytes(ConnectivityManager.TYPE_WIFI))
}

/**
 * Data usage: bytes moved on the mobile and Wi-Fi connections since [DataUsageStart], from the
 * system's own network history (NetworkStatsManager), which needs Usage access: the totals from
 * the fixed anchor to now, less the totals to the start. Reset only moves the start; the system's
 * counters are never touched. No other source.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DataUsageMetricSource(context: Context, private val start: DataUsageStart) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.DataUsage)

    override fun frames(request: StateFlow<SourceRequest>) = combine(
        request.map { it.network.dataUsage to it.network.direction }.distinctUntilChanged(), start.since,
    ) { (channel, direction), since -> Triple(channel, direction, since) }.flatMapLatest { (channel, direction, since) ->
        val read = NetworkRead(channel, direction, since)
        pollingFrames(metrics, request, minimumMillis = 1_000) { _, at ->
            val manager = app.getSystemService(NetworkStatsManager::class.java)
                ?: return@pollingFrames mapOf(PanelMetric.DataUsage to MetricSample.unavailable("Network statistics are not available on this device", Brief.Unsupported).copy(network = read))
            val sample = if (!UsageAccess.check(app).granted) {
                MetricSample.missing(Access.UsageAccess, "Usage access is needed to read the system's data history")
            } else try {
                val baseline = start.baseline(manager, since)
                val total = manager.counters(dataUsageWindow(dataUsageAnchor(since), System.currentTimeMillis()))
                MetricSample.number(dataUsageBytes(total - baseline, channel, direction).toDouble(), at)
            } catch (_: SecurityException) {
                MetricSample.missing(Access.UsageAccess, "Usage access is needed to read the system's data history")
            } catch (_: RemoteException) {
                MetricSample.unavailable("The system could not read its network history", Brief.Failed)
            }
            mapOf(PanelMetric.DataUsage to sample.copy(network = read))
        }
    }
}

class TransportMetricSource(context: Context) : MetricSource {
    private val manager = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    override val metrics = setOf(PanelMetric.NetworkTransport)
    override fun frames(request: StateFlow<SourceRequest>) = callbackFlow {
        val cm = manager
        if (cm == null) {
            trySend(mapOf(PanelMetric.NetworkTransport to MetricSample.unavailable("Connectivity service unavailable", Brief.Unsupported)))
            close()
            return@callbackFlow
        }
        var current: Network? = null
        fun send(capabilities: NetworkCapabilities?) {
            val at = SystemClock.elapsedRealtime()
            val names = buildList {
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) add("Wi-Fi")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true) add("Cellular")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) add("Ethernet")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) add("VPN")
                if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) == true) add("Bluetooth")
            }
            val text = if (capabilities == null) "No default network" else
                names.ifEmpty { listOf("Other transport") }.joinToString(" + ")
            trySend(mapOf(PanelMetric.NetworkTransport to MetricSample.label(text, at)))
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { current = network }
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (network == current) send(capabilities)
            }
            override fun onLost(network: Network) {
                if (network == current) { current = null; send(null) }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
            current = cm.activeNetwork
            send(current?.let(cm::getNetworkCapabilities))
        } catch (_: SecurityException) {
            trySend(mapOf(PanelMetric.NetworkTransport to MetricSample.permission("Network-state access denied")))
            close()
            return@callbackFlow
        }
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.buffer(Channel.CONFLATED)
}

class WifiMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.WifiSignal)
    @Suppress("DEPRECATION")
    override fun frames(request: StateFlow<SourceRequest>) = callbackFlow {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val wifi = app.getSystemService(WifiManager::class.java)
        if (cm == null || wifi == null) {
            trySend(mapOf(PanelMetric.WifiSignal to MetricSample.unavailable("Wi-Fi hardware/service unavailable", Brief.Unsupported)))
            close()
            return@callbackFlow
        }
        val radios = mutableMapOf<Network, NetworkCapabilities>()
        var heard = false
        fun send() {
            heard = true
            val rssi = if (radios.size == 1) {
                val info = if (Build.VERSION.SDK_INT >= 31) radios.values.single().transportInfo as? WifiInfo else wifi.connectionInfo
                info?.rssi
            } else null
            val sample = decodeWifiSignal(radios.size, rssi, SystemClock.elapsedRealtime())
            trySend(mapOf(PanelMetric.WifiSignal to sample))
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                radios[network] = capabilities
                send()
            }
            override fun onLost(network: Network) { radios.remove(network); send() }
        }
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(),
                callback,
                Handler(Looper.getMainLooper()),
            )
        } catch (_: SecurityException) {
            trySend(mapOf(PanelMetric.WifiSignal to MetricSample.permission("Wi-Fi/network-state access denied")))
            close()
            return@callbackFlow
        }
        // Connected networks arrive through the callback just after registration; until then the
        // radio count is not known yet, so it is Waiting rather than a momentary "not connected".
        trySend(mapOf(PanelMetric.WifiSignal to MetricSample.waiting("Waiting for Wi-Fi network state")))
        launch {
            delay(SignalSettleMillis)
            if (!heard) send()
        }
        awaitClose { cm.unregisterNetworkCallback(callback) }
    }.buffer(Channel.CONFLATED)
}

/** How long a signal source waits for its first platform callbacks before reporting what it has. */
internal const val SignalSettleMillis = 1_000L
