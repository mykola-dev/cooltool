package ds.cooltool.metrics

import ds.cooltool.access.Access
import org.junit.Assert.*
import org.junit.Test

class SensorAccessTest {
    private fun needs(metric: PanelMetric, sampling: SamplingSettings = SamplingSettings(), registry: SensorRegistry = SensorRegistry.BuiltIn) =
        accessRequirements(metric, sampling, registry)

    @Test fun shellLinkSensorsNeedShellLinkWhateverTheirSettings() {
        listOf(PanelMetric.CpuTemperature, PanelMetric.GpuTemperature, PanelMetric.SkinTemperature,
            PanelMetric.DiskRead, PanelMetric.DiskWrite).forEach { metric ->
            assertEquals(metric.storageKey, setOf(Access.ShellLink), needs(metric))
            DiskMethod.entries.forEach {
                assertEquals(setOf(Access.ShellLink), needs(metric, SamplingSettings(diskMethod = it)))
            }
        }
    }

    @Test fun cpuUsageNeedsShellLinkOnlyWithAShellLinkMethod() {
        CpuMethod.entries.forEach { method ->
            val expected = if (method.shellLink) setOf(Access.ShellLink) else emptySet()
            assertEquals(method.id, expected, needs(PanelMetric.CpuSystem, SamplingSettings(cpuMethod = method)))
        }
        assertTrue(CpuMethod.entries.any { it.shellLink } && CpuMethod.entries.any { !it.shellLink })
    }

    @Test fun runtimePermissionAndUsageAccessSensors() {
        assertEquals(setOf(Access.PreciseLocation), needs(PanelMetric.GnssSatellites))
        assertEquals(setOf(Access.PhoneState), needs(PanelMetric.CellSignal))
        assertEquals(setOf(Access.UsageAccess), needs(PanelMetric.DataUsage))
        assertEquals(setOf(Access.NotificationListener), needs(PanelMetric.Notifications))
    }

    @Test fun dataUsageNeedsUsageAccessWhateverChannelOrDirection() {
        NetworkChannel.entries.forEach { channel ->
            DataDirection.entries.forEach { direction ->
                val sampling = SamplingSettings(network = NetworkSettings(dataUsage = channel, direction = direction))
                assertEquals(setOf(Access.UsageAccess), needs(PanelMetric.DataUsage, sampling))
            }
        }
    }

    @Test fun speedSensorsAndPlainSensorsNeedNothing() {
        NetworkChannel.entries.forEach { channel ->
            val sampling = SamplingSettings(network = NetworkSettings(download = channel, upload = channel))
            assertTrue(needs(PanelMetric.NetworkRx, sampling).isEmpty())
            assertTrue(needs(PanelMetric.NetworkTx, sampling).isEmpty())
        }
        listOf(PanelMetric.BatteryLevel, PanelMetric.MemoryAvailable, PanelMetric.Clock, PanelMetric.WifiSignal,
            PanelMetric.NetworkTransport, PanelMetric.StorageAvailable, PanelMetric.CpuProcess).forEach {
            assertTrue(it.storageKey, needs(it).isEmpty())
        }
    }

    @Test fun customProcessSourcesNeedShellLinkButOtherCustomSourcesDoNot() {
        fun sensor(kind: CustomSourceKind) = CustomSensor(title = "Probe", shortLabel = "P", unit = MetricUnit.Scalar,
            recipe = CustomRecipe(sourceKind = kind, instructions = "", pattern = "(.+)"))
        val process = sensor(CustomSourceKind.Process)
        val document = sensor(CustomSourceKind.Document)
        val registry = SensorRegistry(listOf(process, document))
        assertEquals(setOf(Access.ShellLink), needs(process.id, registry = registry))
        assertTrue(needs(document.id, registry = registry).isEmpty())
    }

    @Test fun everySensorHasARequirementsAnswer() {
        PanelMetric.entries.forEach { needs(it) } // no sensor throws
    }

    @Test fun samplesCarryTheAccessThatIsMissing() {
        val sample = MetricSample.missing(Access.PreciseLocation, "Needs location")
        assertEquals(SampleState.PermissionRequired, sample.state)
        assertEquals(Access.PreciseLocation, sample.missingAccess)
        assertEquals("Needs location", sample.reason)
        assertEquals(Access.ShellLink, shellLinkRequired().missingAccess)
        // A permission outside the access model names no access.
        assertNull(MetricSample.permission("Revoked").missingAccess)
        assertNull(MetricSample.number(1.0, 0).missingAccess)
    }
}
