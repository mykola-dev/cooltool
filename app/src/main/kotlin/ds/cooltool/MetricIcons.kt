package ds.cooltool

import ds.cooltool.cockpit.icon.CockpitIcon
import ds.cooltool.metrics.PanelAppearance
import ds.cooltool.metrics.PanelMetric
import ds.cooltool.panel.panelIcon
import ds.cooltool.panel.sensorIcon

/** Cockpit glyph for a sensor (shared with the live panel); custom sensors use the gauge glyph. */
internal fun PanelMetric.icon(): CockpitIcon = panelIcon() ?: CockpitIcon.Gauge

/** The icon settings lists show for [metric]: the one chosen for it, else its default glyph. */
internal fun PanelAppearance.listIcon(metric: PanelMetric): CockpitIcon = sensorIcon(metric) ?: metric.icon()
