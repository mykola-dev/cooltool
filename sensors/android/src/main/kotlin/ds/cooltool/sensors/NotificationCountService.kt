package ds.cooltool.sensors

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import ds.cooltool.access.Access
import ds.cooltool.access.AccessState
import ds.cooltool.access.runtime.NotificationListenerAccess
import ds.cooltool.metrics.Brief
import ds.cooltool.metrics.MetricSample
import ds.cooltool.metrics.MetricSource
import ds.cooltool.metrics.NotificationFacts
import ds.cooltool.metrics.NotificationKind
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.metrics.SourceRequest
import ds.cooltool.metrics.countNotifications
import ds.cooltool.metrics.isAutoDismissed
import ds.cooltool.metrics.isOwnOverlayNotice
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The bridge between Android's binding of [NotificationCountService] and the sensor. Android binds
 * the listener whenever Notification access is granted, even with no sensor reading it; the
 * service unbinds itself while nobody [acquire]s it, so idle CoolTool holds no notification state.
 */
internal object NotificationHub {
    val connected = MutableStateFlow(false)
    /** Active notifications by key: metadata only. Empty while disconnected. */
    val active = MutableStateFlow<Map<String, NotificationFacts>>(emptyMap())
    @Volatile var service: NotificationCountService? = null
    private var demand = 0
    /** CoolTool channels Auto-dismiss hides; null while it is off. */
    @Volatile var dismissedChannels: Set<String>? = null
        private set

    @Synchronized fun acquire(context: Context) {
        demand++
        if (service == null) rebind(context)
    }

    @Synchronized fun release() {
        demand = (demand - 1).coerceAtLeast(0)
        if (!wanted()) service?.let(::unbind)
    }

    /** Auto-dismiss keeps the listener bound on its own, sensor or not. */
    @Synchronized fun setAutoDismiss(context: Context, channels: Set<String>?) {
        dismissedChannels = channels
        when {
            channels == null -> if (demand == 0) service?.let(::unbind)
            service == null -> rebind(context)
            else -> service?.dismissShown()
        }
    }

    @Synchronized fun wanted() = demand > 0 || dismissedChannels != null

    fun rebind(context: Context) = try {
        NotificationListenerService.requestRebind(NotificationListenerAccess.component(context))
    } catch (failure: RuntimeException) {
        // Access revoked in the meantime, or a vendor build that refuses the request.
        Timber.w(failure, "Notification listener rebind refused")
    }

    fun unbind(service: NotificationCountService) = try {
        service.requestUnbind()
    } catch (failure: RuntimeException) {
        Timber.w(failure, "Notification listener unbind refused")
    }
}

/**
 * The Advanced tab's Auto-dismiss: while [channels] is not null and Notification access is granted,
 * CoolTool keeps its listener bound and snoozes Android's overlay notice and its own notifications
 * on those channels. Null turns it off and lets the listener unbind when no sensor reads it.
 */
fun setNotificationAutoDismiss(context: Context, channels: Set<String>?) =
    NotificationHub.setAutoDismiss(context.applicationContext, channels)

/**
 * Notification access for the Notifications sensor. Keeps a map of active notifications' metadata
 * (app, user, group, flags, category, importance); titles, texts and people are never read.
 */
class NotificationCountService : NotificationListenerService() {
    private val ranking = Ranking()

    override fun onListenerConnected() {
        NotificationHub.service = this
        if (!NotificationHub.wanted()) {
            NotificationHub.unbind(this)
            return
        }
        dismissShown()
        val snapshot = try {
            val map = currentRanking
            ignored.clear()
            activeNotifications.orEmpty().mapNotNull { sbn -> sbn.facts(map).also { if (it == null) ignored += sbn.key } }
                .associateBy { it.key }
        } catch (failure: RuntimeException) {
            Timber.w(failure, "Active notifications could not be read")
            null
        }
        if (snapshot != null) {
            NotificationHub.active.value = snapshot
            NotificationHub.connected.value = true
        }
    }

    override fun onListenerDisconnected() = disconnected()

    override fun onDestroy() {
        disconnected()
        super.onDestroy()
    }

    private fun disconnected() {
        if (NotificationHub.service === this) NotificationHub.service = null
        NotificationHub.connected.value = false
        NotificationHub.active.value = emptyMap()
        // Unbound by Android (or by a release racing a new acquire) while a sensor still reads it.
        if (NotificationHub.wanted()) NotificationHub.rebind(this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap) {
        dismiss(sbn)
        if (!NotificationHub.connected.value) return
        val facts = sbn.facts(rankingMap)
        if (facts == null) ignored += sbn.key else ignored -= sbn.key
        val active = if (facts == null) NotificationHub.active.value - sbn.key
            else NotificationHub.active.value + (facts.key to facts)
        NotificationHub.active.value = reconciled(active, rankingMap)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap) {
        if (!NotificationHub.connected.value) return
        ignored -= sbn.key
        NotificationHub.active.value = reconciled(NotificationHub.active.value - sbn.key, rankingMap)
    }

    /** Importance changes (the user silenced a channel) and suspended apps arrive here. */
    override fun onNotificationRankingUpdate(rankingMap: RankingMap) {
        if (!NotificationHub.connected.value) return
        NotificationHub.active.value = reconciled(NotificationHub.active.value.mapNotNull { (key, facts) ->
            if (!rankingMap.getRanking(key, ranking)) return@mapNotNull key to facts
            if (Build.VERSION.SDK_INT >= 28 && ranking.isSuspended) null
            else key to facts.copy(silent = ranking.silent())
        }.toMap(), rankingMap)
    }

    /** Auto-dismiss for notifications already shown when it starts or the listener connects. */
    fun dismissShown() = try {
        activeNotifications.orEmpty().forEach(::dismiss)
    } catch (failure: RuntimeException) {
        Timber.w(failure, "Shown notifications could not be dismissed")
    }

    /**
     * Auto-dismiss: a listener cannot cancel these ongoing notices, but it can snooze them. Android
     * posts them again when the snooze ends (they are snoozed again) and drops them with the panel.
     */
    private fun dismiss(sbn: StatusBarNotification) {
        val channels = NotificationHub.dismissedChannels ?: return
        if (!isAutoDismissed(sbn.packageName, sbn.tag, sbn.notification?.channelId, sbn.id, packageName, channels)) return
        try {
            snoozeNotification(sbn.key, DismissMillis)
        } catch (failure: RuntimeException) {
            Timber.w(failure, "Notification could not be snoozed")
        }
    }

    /** Keys this listener saw but does not count (its own overlay notice, suspended apps). */
    private val ignored = mutableSetOf<String>()

    /**
     * Every callback carries the keys Android currently shows this listener. Android does not
     * post already-shown notifications again when the user changes the listener's allowed types
     * (Conversations, Silent …) in Settings, so the map follows those keys: keys that left are
     * dropped and keys it has not seen are read once.
     */
    private fun reconciled(active: Map<String, NotificationFacts>, rankingMap: RankingMap): Map<String, NotificationFacts> {
        val keys = rankingMap.orderedKeys?.toSet() ?: return active
        ignored.retainAll(keys)
        val kept = active.filterKeys { it in keys }
        val unseen = keys - kept.keys - ignored
        if (unseen.isEmpty()) return kept
        val fetched = try {
            getActiveNotifications(unseen.toTypedArray()).orEmpty()
        } catch (failure: RuntimeException) {
            Timber.w(failure, "New notifications could not be read")
            return kept
        }
        val added = fetched.mapNotNull { sbn -> sbn.facts(rankingMap).also { if (it == null) ignored += sbn.key } }
        // Keys Android lists but no longer returns are ignored until they change.
        ignored += unseen - fetched.map { it.key }.toSet() - added.map { it.key }.toSet()
        return kept + added.associateBy { it.key }
    }

    /** Null for a notification the shade does not show (its app is suspended). */
    private fun StatusBarNotification.facts(map: RankingMap?): NotificationFacts? {
        val known = map?.getRanking(key, ranking) == true
        if (known && Build.VERSION.SDK_INT >= 28 && ranking.isSuspended) return null
        // CoolTool's own overlay notice, posted by Android for the panel.
        if (isOwnOverlayNotice(packageName, tag, this@NotificationCountService.packageName)) return null
        val notification = notification ?: return null
        val flags = notification.flags
        val category = notification.category
        // Presence of structural keys only; no text, title or person is read.
        val extras = notification.extras
        val kinds = buildSet {
            if (category == Notification.CATEGORY_TRANSPORT || extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true) {
                add(NotificationKind.Media)
            }
            if (category == Notification.CATEGORY_CALL ||
                Build.VERSION.SDK_INT >= 31 && extras?.containsKey(Notification.EXTRA_CALL_TYPE) == true) {
                add(NotificationKind.Calls)
            }
            if (category == Notification.CATEGORY_NAVIGATION) add(NotificationKind.Navigation)
            if (category == Notification.CATEGORY_PROGRESS || (extras?.getInt(Notification.EXTRA_PROGRESS_MAX) ?: 0) > 0 ||
                extras?.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) == true) {
                add(NotificationKind.Progress)
            }
        }
        return NotificationFacts(
            key = key,
            packageName = packageName,
            user = user.hashCode(),
            groupKey = groupKey,
            groupSummary = flags and Notification.FLAG_GROUP_SUMMARY != 0,
            ongoing = isOngoing ||
                flags and (Notification.FLAG_NO_CLEAR or Notification.FLAG_FOREGROUND_SERVICE) != 0,
            silent = known && ranking.silent(),
            kinds = kinds,
        )
    }

    private companion object {
        /** One hour: after Auto-dismiss is turned off the notices return within it, or with the next panel. */
        const val DismissMillis = 60 * 60 * 1000L
    }

    private fun Ranking.silent() =
        importance in NotificationManager.IMPORTANCE_MIN..NotificationManager.IMPORTANCE_LOW
}

/**
 * The Notifications sensor: active notifications of other apps that pass the profile's filters,
 * counted again on every change Android reports. Reading it keeps the listener bound; when the
 * last reader stops, the listener unbinds. A listener Android does not connect is shown as
 * unavailable, never as zero.
 */
class NotificationMetricSource(context: Context) : MetricSource {
    private val app = context.applicationContext
    override val metrics = setOf(PanelMetric.Notifications)

    override fun frames(request: StateFlow<SourceRequest>): Flow<Map<PanelMetric, MetricSample>> = channelFlow {
        fun publish(sample: MetricSample) = trySend(mapOf(PanelMetric.Notifications to sample))
        when (val access = NotificationListenerAccess.check(app)) {
            is AccessState.Unsupported -> {
                publish(MetricSample.unavailable(access.reason, Brief.Unsupported))
                return@channelFlow
            }
            AccessState.Missing -> {
                publish(MetricSample.missing(Access.NotificationListener, "Notification access is needed to count notifications"))
                return@channelFlow
            }
            AccessState.Granted -> Unit
        }
        NotificationHub.acquire(app)
        try {
            // Some vendor builds forget a listener after an update; ask again while it stays away.
            launch {
                NotificationHub.connected.collectLatest { connected ->
                    if (connected) return@collectLatest
                    delay(ConnectTimeoutMillis)
                    publish(MetricSample.unavailable("Android did not connect the notification listener", Brief.Failed))
                    while (true) {
                        NotificationHub.rebind(app)
                        delay(RebindMillis)
                    }
                }
            }
            combine(NotificationHub.connected, NotificationHub.active,
                request.map { it.notifications }.distinctUntilChanged()) { connected, active, settings ->
                if (!connected) MetricSample.waiting("Connecting to Android's notification listener")
                else MetricSample.number(countNotifications(active.values, settings, app.packageName).toDouble(),
                    SystemClock.elapsedRealtime()).copy(notifications = settings)
            }.collect { publish(it) }
        } finally {
            NotificationHub.release()
        }
    }.buffer(Channel.CONFLATED)

    private companion object {
        const val ConnectTimeoutMillis = 10_000L
        const val RebindMillis = 30_000L
    }
}
