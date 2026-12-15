package ds.cooltool.metrics

import org.junit.Assert.*
import org.junit.Test

class MemoryMethodsTest {
    private val valid = "Cached: 200 kB\nMemAvailable: 800 kB\nBuffers: 70 kB\nMemTotal: 1000 kB\nMemFree: 100 kB\n"

    @Test fun legacyFormulaUsesNamesAndDoesNotConfuseAvailableOrBuffersWithCached() {
        val frame = parseFreeCachedMemory(valid)!!
        assertEquals(MemoryFrame(300 * 1024L, 1000 * 1024L), frame)
        assertEquals(AvailableMemory.Ready(700 * 1024L), decodeMemory(frame).used)
        assertEquals(MemoryFrame(0, 1024), parseFreeCachedMemory("MemTotal: 1 kB\nCached: 0 kB\nMemFree: 0 kB"))
    }

    @Test fun missingMalformedDuplicateOverflowAndImpossibleFieldsAreUnavailable() {
        listOf(
            "", valid.replace("Cached: 200 kB\n", ""), valid + "Cached: 200 kB\n",
            valid.replace("200 kB", "-1 kB"), valid.replace("200 kB", "200 MB"),
            valid.replace("200 kB", "oops kB"), valid.replace("200 kB", "200 kB extra"),
            valid.replace("200 kB", "${Long.MAX_VALUE} kB"),
            valid.replace("200 kB", "901 kB"), valid.replace("1000 kB", "0 kB"),
            valid + "x".repeat(65_536),
        ).forEach { assertNull(parseFreeCachedMemory(it)) }
    }

    @Test fun methodIsPortableAndAtomic() {
        MemoryMethod.entries.forEach { method ->
            val profile = PanelProfile("one", "Everyday", content = ProfileContent(
                sampling = SamplingSettings(memoryMethod = method)))
            assertEquals(method, ProfileCodec.decode(ProfileCodec.export(profile)).content.sampling.memoryMethod)
            val collection = ProfileCollection(profile.id, listOf(profile))
            assertEquals(collection, ProfileCodec.decodeCollection(ProfileCodec.encodeCollection(collection)))
        }
        val profile = PanelProfile("one", "Everyday")
        val json = ProfileCodec.export(profile)
        assertThrows(IllegalArgumentException::class.java) {
            ProfileCodec.decode(json.replace("android_memoryinfo", "unknown_method"))
        }
    }
}
