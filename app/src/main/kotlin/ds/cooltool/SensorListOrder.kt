package ds.cooltool

import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [SensorListOrder.builtIn] for pickers, so they list sensors like the Sensors tab does. */
internal val LocalSensorOrder = compositionLocalOf<List<String>> { emptyList() }

/**
 * The user's order of predefined sensors in the Sensors list, shared by every profile (storage keys;
 * empty is the catalog order). Custom sensors keep their order in each profile. It never changes
 * the panel's own arrangement.
 */
internal class SensorListOrder(context: Context) {
    private val prefs = ds.cooltool.preferences.PreferenceFile.of(context, File)
    private val mutable = MutableStateFlow(decode(prefs.string(Key)))
    val builtIn: StateFlow<List<String>> = mutable.asStateFlow()

    fun setBuiltIn(keys: List<String>) {
        prefs.edit { put(Key, keys.joinToString(",")) }
        mutable.value = keys
    }

    companion object {
        const val File = "sensors"
        private const val Key = "builtin_order"
        fun decode(value: String?) = value?.split(',')?.filter { it.isNotEmpty() }.orEmpty()
    }
}
