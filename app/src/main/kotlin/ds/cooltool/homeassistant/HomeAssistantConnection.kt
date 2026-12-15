package ds.cooltool.homeassistant

import android.content.Context
import ds.cooltool.metrics.HomeAssistantServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The one Home Assistant server of this device: its address and long-lived access token. */
data class HomeAssistantSettings(val address: String = "", val token: String = "") {
    val addressProblem: ds.cooltool.metrics.Problem? get() = HomeAssistantServer.addressProblem(address)
    val tokenProblem: ds.cooltool.metrics.Problem? get() = HomeAssistantServer.tokenProblem(token)
    val configured: Boolean get() = addressProblem == null && tokenProblem == null

    /** Never prints the token. */
    override fun toString() = "HomeAssistantSettings(configured=$configured)"
}

/**
 * Advanced › Home Assistant. Stored in this app's private DataStore file (excluded from Auto Backup), outside every
 * profile, so neither a profile export nor an import carries the token (`docs/custom-sensors.md`).
 */
class HomeAssistantConnection(context: Context) {
    private val prefs = ds.cooltool.preferences.PreferenceFile.of(context, File)
    private val mutable = MutableStateFlow(
        HomeAssistantSettings(prefs.string(AddressKey).orEmpty(), prefs.string(TokenKey).orEmpty()),
    )
    val settings: StateFlow<HomeAssistantSettings> = mutable.asStateFlow()

    fun setAddress(address: String) = save(mutable.value.copy(address = address.trim()))
    fun setToken(token: String) = save(mutable.value.copy(token = token.trim()))

    private fun save(next: HomeAssistantSettings) {
        prefs.edit { put(AddressKey, next.address); put(TokenKey, next.token) }
        mutable.value = next
    }

    companion object {
        const val File = "home_assistant"
        private const val AddressKey = "address"
        private const val TokenKey = "token"
    }
}
