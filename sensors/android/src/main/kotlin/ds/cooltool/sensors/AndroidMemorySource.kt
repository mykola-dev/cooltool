package ds.cooltool.sensors

import android.app.ActivityManager
import android.content.Context
import ds.cooltool.metrics.MemoryFrame
import ds.cooltool.metrics.MemorySource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidMemorySource(context: Context) : MemorySource {
    private val manager = context.applicationContext.getSystemService(ActivityManager::class.java)

    override suspend fun read(): MemoryFrame? = withContext(Dispatchers.IO) {
        val activityManager = manager ?: return@withContext null
        val info = ActivityManager.MemoryInfo()
        try {
            activityManager.getMemoryInfo(info)
            MemoryFrame(info.availMem, info.totalMem)
        } catch (_: SecurityException) {
            null
        }
    }
}
