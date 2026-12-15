package ds.cooltool.metrics

import ds.cooltool.access.Access
import org.junit.Assert.*
import org.junit.Test

class ShellLinkSourcesTest {
    private val thermal = """
        Cached temperatures:
        	Temperature{mValue=99.0, mType=0, mName=stale, mStatus=0}
        HAL Ready: true
        Current temperatures from HAL:
        	Temperature{mValue=41.5, mType=0, mName=cpu-0, mStatus=0}
        	Temperature{mValue=47.25, mType=0, mName=cpu-1, mStatus=0}
        	Temperature{mValue=NaN, mType=1, mName=gpu, mStatus=0}
        	Temperature{mValue=30.1, mType=3, mName=skin, mStatus=0}
        Current cooling devices from HAL:
        	CoolingDevice{mValue=0, mType=2, mName=cpu}
    """.trimIndent()

    @Test fun thermalTakesTheHottestCurrentHalSensorPerTypeAndDropsNaN() {
        val temperatures = decodeThermalHal(thermal)
        assertEquals(47.25, temperatures[ThermalType.Cpu]!!, 0.0)
        assertEquals(30.1, temperatures[ThermalType.Skin]!!, 0.0)
        assertNull(temperatures[ThermalType.Gpu])
        assertEquals(SampleState.Unavailable, thermalSample(temperatures, ThermalType.Gpu, 5).state)
        assertTrue(decodeThermalHal("no thermal service").isEmpty())
    }

    @Test fun diskStatsCountWholeDisksOnceAndSkipLayeredDevices() {
        val text = """
           1       0 ram0 9 0 9 0 9 0 9 0 0 0 0
           7       0 loop0 12 3 120 10 0 0 0 0 0 16 10
         253       0 vda 100 0 1000 0 5 0 200 0 0 0 0
         253       2 vda2 100 0 1000 0 5 0 200 0 0 0 0
         179       0 mmcblk0 10 0 20 0 1 0 2 0 0 0 0
         179       1 mmcblk0p1 10 0 20 0 1 0 2 0 0 0 0
         254       0 dm-0 50 0 500 0 5 0 50 0 0 0 0
         252       0 zram0 1 0 99 0 1 0 99 0 0 0 0
        """.trimIndent()
        assertEquals(DiskTotals(1020L * 512, 202L * 512), decodeDiskStats(text))
        assertNull(decodeDiskStats("   7 0 loop0 1 0 1 0 1 0 1 0 0 0 0"))
    }

    @Test fun aSampleWithoutShellLinkNamesTheMissingAccess() {
        val sample = shellLinkRequired()
        assertEquals(SampleState.PermissionRequired, sample.state)
        assertEquals(Access.ShellLink, sample.missingAccess)
    }

    @Test fun pagingCountersAreKibibytesAndBothFieldsAreRequired() {
        val text = "nr_free_pages 1000\npgpgin 1234\npgpgout 56\npswpin 7\n"
        assertEquals(DiskTotals(1234L * 1024, 56L * 1024), decodeVmStat(text))
        listOf("", "pgpgin 1\n", "pgpgout 1\n", "pgpgin x\npgpgout 1\n", "pgpgin -1\npgpgout 1\n")
            .forEach { assertNull(it, decodeVmStat(it)) }
        assertEquals(DiskMethod.PagingCounters, SamplingSettings().diskMethod)
    }
}
