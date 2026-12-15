package ds.cooltool.metrics

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class NotificationCountTest {
    private val own = "ds.cooltool"
    private var next = 0

    private fun facts(
        app: String = "org.telegram.messenger", group: String? = null, summary: Boolean = false,
        ongoing: Boolean = false, silent: Boolean = false, kinds: Set<NotificationKind> = emptySet(), user: Int = 0,
    ) = NotificationFacts("key${next++}", app, user, group ?: "solo${next}", summary, ongoing, silent, kinds)

    private fun count(vararg active: NotificationFacts, settings: NotificationSettings = NotificationSettings()) =
        countNotifications(active.toList(), settings, own)

    @Test fun coolToolsOwnNotificationsNeverCountWhateverTheFilters() {
        val everything = NotificationSettings(NotificationCount.Notifications, ongoing = true, silent = true)
        assertEquals(1, count(facts(), facts(app = own), facts(app = own, ongoing = true), settings = everything))
        assertEquals(0, count(facts(app = own)))
    }

    @Test fun ongoingAndSilentAreLeftOutByDefault() {
        val active = arrayOf(facts(), facts(ongoing = true), facts(silent = true), facts(ongoing = true, silent = true))
        assertEquals(1, count(*active))
        assertEquals(2, count(*active, settings = NotificationSettings(ongoing = true)))
        assertEquals(2, count(*active, settings = NotificationSettings(silent = true)))
        assertEquals(4, count(*active, settings = NotificationSettings(ongoing = true, silent = true)))
    }

    @Test fun categoriesAreCountedUntilHidden() {
        val active = arrayOf(facts(), facts(kinds = setOf(NotificationKind.Media)),
            facts(kinds = setOf(NotificationKind.Calls, NotificationKind.Progress)), facts(kinds = setOf(NotificationKind.Navigation)))
        assertEquals(4, count(*active))
        assertEquals(3, count(*active, settings = NotificationSettings(hiddenKinds = setOf(NotificationKind.Media))))
        // A notification in a hidden category is left out even when it is also in a counted one.
        assertEquals(3, count(*active, settings = NotificationSettings(hiddenKinds = setOf(NotificationKind.Progress))))
        assertEquals(1, count(*active, settings = NotificationSettings(hiddenKinds = NotificationKind.entries.toSet())))
    }

    @Test fun aGroupSummaryIsNotCountedOnTopOfItsMessages() {
        val chats = arrayOf(facts(group = "chats"), facts(group = "chats"), facts(group = "chats", summary = true))
        assertEquals(2, count(*chats))
        // A summary whose children are all gone still shows something in the shade.
        assertEquals(1, count(facts(group = "lonely", summary = true)))
        // Children left out by a filter still stand for their group.
        assertEquals(0, count(facts(group = "g", silent = true), facts(group = "g", summary = true, silent = true)))
    }

    @Test fun appsCountsEachAppOncePerUser() {
        val apps = NotificationSettings(NotificationCount.Apps)
        val active = arrayOf(facts(), facts(), facts(app = "com.whatsapp"), facts(user = 10), facts(app = "a", ongoing = true))
        assertEquals(3, count(*active, settings = apps))
        assertEquals(4, count(*active))
    }

    @Test fun sensorNeedsNotificationAccessAndHasACountScale() {
        val descriptor = MetricCatalog[PanelMetric.Notifications]
        assertTrue(descriptor.eventDriven)
        assertEquals(MetricUnit.Scalar, descriptor.unit)
        assertTrue(PanelMetric.Notifications !in PanelMetric.entries.filter { it.defaultVisible })
        assertEquals(0.0, scalePolicy(PanelMetric.Notifications)!!.suggested.minimum, 0.0)
    }

    @Test fun filtersRoundTripAtSchema32AndRequireIt() {
        val settings = NotificationSettings(NotificationCount.Apps, ongoing = true, silent = false,
            hiddenKinds = setOf(NotificationKind.Media, NotificationKind.Progress))
        val value = PanelProfile("first", "Everyday", content = ProfileContent(sampling = SamplingSettings(notifications = settings)))
        val document = ProfileCodec.export(value)
        assertEquals(settings, ProfileCodec.decode(document).content.sampling.notifications)
        val local = ProfileCodec.encodeCollection(ProfileCollection("first", listOf(value)))
        assertEquals(settings, ProfileCodec.decodeCollection(local).profiles.single().content.sampling.notifications)
    }

    @Test fun aPlacedSensorKeepsDefaultFilters() {
        val placed = PanelProfile("first", "Everyday",
            content = ProfileContent(PanelAppearance(visibleMetrics = setOf(PanelMetric.Notifications))))
        val document = ProfileCodec.export(placed)
        assertTrue(PanelMetric.Notifications in ProfileCodec.decode(document).content.appearance.visibleMetrics)
        assertTrue(ProfileCodec.decode(document).content.sampling.notifications.isDefault)
    }

    @Test fun androidsOverlayNoticeForCoolToolIsOwnButOtherAppsNoticesAreNot() {
        val own = "ds.cooltool.debug"
        assertTrue(isOwnOverlayNotice("android", "com.android.server.wm.AlertWindowNotification - ds.cooltool.debug", own))
        assertFalse(isOwnOverlayNotice("android", "com.android.server.wm.AlertWindowNotification - com.other", own))
        assertFalse(isOwnOverlayNotice("com.other", "com.android.server.wm.AlertWindowNotification - ds.cooltool.debug", own))
        assertFalse(isOwnOverlayNotice("android", null, own))
    }

    @Test fun autoDismissHidesTheOverlayNoticeWirelessDebuggingAndThePanelNotificationOnly() {
        val own = "ds.cooltool"
        val panel = setOf("live_panel")
        assertTrue(isAutoDismissed("android", overlayNoticeChannel(own), "any", 0, own, panel))
        assertTrue(isAutoDismissed(own, null, "live_panel", 1, own, panel))
        assertFalse(isAutoDismissed(own, null, "shell_link", 1, own, panel))
        assertFalse(isAutoDismissed("org.telegram.messenger", null, "live_panel", 1, own, panel))
        assertFalse(isAutoDismissed("android", overlayNoticeChannel("com.other"), null, 0, own, panel))
        // Wireless debugging (ID 62) goes; USB debugging (26) on the same channel stays.
        assertTrue(isAutoDismissed("android", null, "DEVELOPER_IMPORTANT", 62, own, panel))
        assertFalse(isAutoDismissed("android", null, "DEVELOPER_IMPORTANT", 26, own, panel))
        assertFalse(isAutoDismissed("com.other", null, "DEVELOPER_IMPORTANT", 62, own, panel))
    }
}
