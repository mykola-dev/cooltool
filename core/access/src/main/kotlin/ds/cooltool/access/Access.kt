package ds.cooltool.access

/**
 * Everything CoolTool may need the user to allow. One entry per access, whatever the way it is
 * granted (a runtime permission, a system settings page or an in-app screen). Pure model: how to
 * check and request each one lives in `:feature:access`.
 */
enum class Access {
    Overlay, Notifications, PreciseLocation, PhoneState, Microphone, UsageAccess, NotificationListener, ShellLink,
}

/** What the app knows about one [Access] right now. */
sealed interface AccessState {
    data object Granted : AccessState
    data object Missing : AccessState
    /** This device cannot grant it (for example Shell Link below Android 11); [reason] says why. */
    data class Unsupported(val reason: String) : AccessState

    val granted: Boolean get() = this is Granted
}

/** The accesses in [states] that are not granted, in [Access] order. Unknown entries count as missing. */
fun Set<Access>.notGranted(states: Map<Access, AccessState>): List<Access> =
    sortedBy { it.ordinal }.filter { states[it]?.granted != true }
