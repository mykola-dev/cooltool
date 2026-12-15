package ds.cooltool.sensors

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.ContextCompat
import ds.cooltool.metrics.BatteryFrame
import ds.cooltool.metrics.BatterySource
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

class BatteryBroadcastSource(context: Context) : BatterySource {
    private val app = context.applicationContext

    override fun frames() = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != Intent.ACTION_BATTERY_CHANGED) return
                trySend(
                    BatteryFrame(
                        level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1).takeUnless { it == -1 },
                        scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1).takeUnless { it == -1 },
                        temperatureTenthsCelsius = intent.optionalInt(BatteryManager.EXTRA_TEMPERATURE),
                        voltageMillivolts = intent.optionalInt(BatteryManager.EXTRA_VOLTAGE),
                        status = intent.optionalInt(BatteryManager.EXTRA_STATUS),
                        plugged = intent.optionalInt(BatteryManager.EXTRA_PLUGGED),
                    ),
                )
            }
        }
        val sticky = try {
            ContextCompat.registerReceiver(
                app, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                // Before API 33 AndroidX emulates NOT_EXPORTED with an app-only
                // permission. Oreo registers the receiver but drops this sticky
                // delivery. BATTERY_CHANGED is a protected system broadcast.
                if (Build.VERSION.SDK_INT >= 33) ContextCompat.RECEIVER_NOT_EXPORTED
                else ContextCompat.RECEIVER_EXPORTED,
            )
        } catch (_: SecurityException) {
            trySend(BatteryFrame(null, null))
            close()
            return@callbackFlow
        }
        // Android also delivers a present sticky intent to onReceive.
        if (sticky == null) trySend(BatteryFrame(null, null))
        awaitClose { app.unregisterReceiver(receiver) }
    }.buffer(Channel.CONFLATED)
}

private fun Intent.optionalInt(name: String): Int? =
    if (hasExtra(name)) getIntExtra(name, 0) else null
