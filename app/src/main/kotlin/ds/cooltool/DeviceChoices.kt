package ds.cooltool

import android.content.Context
import android.content.res.Resources
import android.os.storage.StorageManager
import java.io.File

/** One selectable device resource: the stored [id] (`policy4`, `external0`) and a friendly [label]. */
internal data class DeviceChoice(val id: String, val label: String)

/**
 * CPU frequency policies, weakest first, named by their place in the capacity order
 * (`cpu_capacity`, else `cpuinfo_max_freq`). The raw `policyN` stays in source details.
 */
internal fun cpuPolicyChoices(resources: Resources, root: File = File("/sys/devices/system/cpu")): List<DeviceChoice> {
    data class Policy(val id: String, val cores: Int, val strength: Long)
    fun read(file: File) = runCatching { file.readText().trim() }.getOrNull()
    val policies = File(root, "cpufreq").listFiles { f -> f.name.matches(Regex("policy[0-9]+")) }.orEmpty().map { dir ->
        val cores = read(File(dir, "related_cpus"))?.split(Regex("""\s+"""))?.mapNotNull(String::toIntOrNull).orEmpty()
        val first = cores.firstOrNull() ?: dir.name.removePrefix("policy").toInt()
        val strength = read(File(root, "cpu$first/cpu_capacity"))?.toLongOrNull()
            ?: read(File(dir, "cpuinfo_max_freq"))?.toLongOrNull() ?: 0
        Policy(dir.name, cores.size.coerceAtLeast(1), strength)
    }.sortedWith(compareBy({ it.strength }, { it.id.removePrefix("policy").toInt() }))
    fun cores(id: Int, count: Int, vararg extra: Any) = resources.getQuantityString(id, count, count, *extra)
    return policies.mapIndexed { i, policy ->
        val n = policy.cores
        val label = when {
            policies.size == 1 -> resources.getString(R.string.cpu_cores_all, n)
            i == 0 -> cores(R.plurals.cpu_cores_efficient, n)
            i == policies.lastIndex && policies.size > 2 -> cores(R.plurals.cpu_cores_prime, n)
            policies.size <= 3 -> cores(R.plurals.cpu_cores_performance, n)
            else -> cores(R.plurals.cpu_cores_performance_numbered, n, i)
        }
        DeviceChoice(policy.id, label)
    }
}

/** The app's internal volume and every app-accessible external volume, by its system name. */
internal fun storageVolumeChoices(context: Context): List<DeviceChoice> {
    val storage = context.getSystemService(StorageManager::class.java)
    val external = context.getExternalFilesDirs(null).mapIndexedNotNull { i, dir ->
        dir ?: return@mapIndexedNotNull null
        val name = runCatching { storage?.getStorageVolume(dir)?.getDescription(context) }.getOrNull() ?: context.getString(R.string.storage_external, i + 1)
        DeviceChoice("external$i", name)
    }
    return listOf(DeviceChoice("internal", context.getString(R.string.storage_app_data))) + external
}
