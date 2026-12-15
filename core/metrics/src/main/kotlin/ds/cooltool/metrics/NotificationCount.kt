package ds.cooltool.metrics

/** What the Notifications sensor counts. */
enum class NotificationCount(val key: String, val title: String) {
    Notifications("notifications", "Notifications"), Apps("apps", "Apps with notifications");

    companion object {
        fun fromKey(key: String) = entries.first { it.key == key }
    }
}

/** Notification categories the user can leave out of the count; all are counted by default. */
enum class NotificationKind(val key: String, val title: String) {
    Media("media", "Media"), Calls("calls", "Calls"), Navigation("navigation", "Navigation"),
    Progress("progress", "Progress");

    companion object {
        fun fromKey(key: String) = entries.first { it.key == key }
    }
}

/**
 * The Notifications sensor's choices, kept per profile. Ongoing (sticky) and silent notifications
 * are left out by default; every [NotificationKind] is counted unless listed in [hiddenKinds].
 * CoolTool's own notifications are never counted and have no setting.
 */
data class NotificationSettings(
    val count: NotificationCount = NotificationCount.Notifications,
    val ongoing: Boolean = false,
    val silent: Boolean = false,
    val hiddenKinds: Set<NotificationKind> = emptySet(),
) {
    val isDefault get() = this == NotificationSettings()
}

/**
 * One active notification as the counter sees it: metadata only, never its title, text or people.
 * [kinds] can hold more than one category (an ongoing call with a progress bar).
 */
data class NotificationFacts(
    val key: String,
    val packageName: String,
    /** The Android user (profile) that posted it; the same app in a work profile is another app. */
    val user: Int,
    val groupKey: String?,
    val groupSummary: Boolean,
    /** Ongoing, not clearable or a foreground service: the user cannot swipe it away. */
    val ongoing: Boolean,
    /** Delivered without sound or interruption (importance low or minimal). */
    val silent: Boolean,
    val kinds: Set<NotificationKind> = emptySet(),
)

/**
 * Android itself posts "<app> displaying over other apps" (package `android`, this tag) while an
 * app shows an overlay. For CoolTool's panel that notice is CoolTool's own and never counts.
 */
fun isOwnOverlayNotice(packageName: String, tag: String?, ownPackage: String): Boolean =
    packageName == "android" && tag == overlayNoticeChannel(ownPackage)

/** Android's tag and channel ID of the overlay notice for [ownPackage] (in package `android`). */
fun overlayNoticeChannel(ownPackage: String) = "com.android.server.wm.AlertWindowNotification - $ownPackage"

/**
 * Android's "Wireless debugging connected" notice (AdbNotifications: package `android`, channel
 * DEVELOPER_IMPORTANT, ID SystemMessage.NOTE_ADB_WIFI_ACTIVE), shown while Shell Link's helper is
 * connected. USB debugging's notice on the same channel has another ID.
 */
fun isWirelessDebuggingNotice(packageName: String, channelId: String?, id: Int): Boolean =
    packageName == "android" && channelId == "DEVELOPER_IMPORTANT" && id == NoteAdbWifiActive

private const val NoteAdbWifiActive = 62

/**
 * What Auto-dismiss hides: Android's overlay notice for CoolTool, its Wireless debugging notice and
 * CoolTool's own notifications on [ownChannels] (the panel's). Other CoolTool notifications (Shell
 * link pairing) stay.
 */
fun isAutoDismissed(
    packageName: String, tag: String?, channelId: String?, id: Int, ownPackage: String, ownChannels: Set<String>,
): Boolean = isOwnOverlayNotice(packageName, tag, ownPackage) || isWirelessDebuggingNotice(packageName, channelId, id) ||
    packageName == ownPackage && channelId in ownChannels

/**
 * The count the sensor shows. CoolTool's own notifications ([ownPackage]) never count. A group
 * summary repeats its children, so it counts only while none of its group is still shown.
 */
fun countNotifications(active: Collection<NotificationFacts>, settings: NotificationSettings, ownPackage: String): Int {
    val others = active.filter { it.packageName != ownPackage }
    val grouped = others.filter { !it.groupSummary }.mapNotNull { it.groupKey }.toSet()
    val counted = others.filter { facts ->
        (!facts.groupSummary || facts.groupKey == null || facts.groupKey !in grouped) &&
            (settings.ongoing || !facts.ongoing) &&
            (settings.silent || !facts.silent) &&
            facts.kinds.none { it in settings.hiddenKinds }
    }
    return when (settings.count) {
        NotificationCount.Notifications -> counted.size
        NotificationCount.Apps -> counted.map { it.packageName to it.user }.distinct().size
    }
}
