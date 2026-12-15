package ds.cooltool.sensors

import android.content.Context
import android.os.BatteryManager
import ds.cooltool.metrics.currentNowSample
import timber.log.Timber

/** Public Android API only; no sysfs discovery or file fallback. Called on the polling IO worker. */
class AndroidCurrentNowSource(context: Context) {
    private val manager = context.applicationContext.getSystemService(BatteryManager::class.java)

    fun read(at: Long) = currentNowSample(try {
        // getLongProperty preserves the unsupported sentinel on API 26/27 too.
        manager?.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
    } catch (_: RuntimeException) {
        Timber.d("Battery current API unavailable")
        null
    }, at)
}
