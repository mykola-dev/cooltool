package ds.cooltool.custom

import androidx.annotation.StringRes
import ds.cooltool.R

/**
 * A suggested on/off text ([ds.cooltool.metrics.SuggestedStateWords]) in the app's language; any
 * other text is null. "On"/"Off" (attributes) and "ON"/"OFF" share one word.
 */
@StringRes
internal fun suggestedStateRes(word: String): Int? = when (word) {
    "Open" -> R.string.seed_state_open
    "Closed" -> R.string.seed_state_closed
    "Detected" -> R.string.seed_state_detected
    "Clear" -> R.string.seed_state_clear
    "Wet" -> R.string.seed_state_wet
    "Dry" -> R.string.seed_state_dry
    "Alarm" -> R.string.seed_state_alarm
    "Problem" -> R.string.seed_state_problem
    "OK" -> R.string.seed_state_ok
    "Connected" -> R.string.seed_state_connected
    "Disconnected" -> R.string.seed_state_disconnected
    "Low" -> R.string.seed_state_low
    "Normal" -> R.string.seed_state_normal
    "Charging" -> R.string.seed_state_charging
    "Not charging" -> R.string.seed_state_not_charging
    "Unlocked" -> R.string.seed_state_unlocked
    "Locked" -> R.string.seed_state_locked
    "Plugged" -> R.string.seed_state_plugged
    "Unplugged" -> R.string.seed_state_unplugged
    "Running" -> R.string.seed_state_running
    "Stopped" -> R.string.seed_state_stopped
    "Light" -> R.string.seed_state_light
    "Dark" -> R.string.seed_state_dark
    "Update" -> R.string.seed_state_update
    "Up to date" -> R.string.seed_state_up_to_date
    "ON", "On" -> R.string.seed_state_on
    "OFF", "Off" -> R.string.seed_state_off
    else -> null
}
