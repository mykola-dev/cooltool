package ds.cooltool.metrics

/**
 * One- or two-word reasons for an Unavailable or PermissionRequired sample (`docs/architecture.md`).
 * Set where the sample is created; the Sensors list and the sensor page's top bar show them, while the
 * full [MetricSample.reason] stays for the custom source preview. Never contains an address or reading.
 */
object Brief {
    const val Timeout = "Timeout"
    const val NoNetwork = "No network"
    const val HostNotFound = "Host not found"
    const val CantConnect = "Can't connect"
    const val SecureFailed = "TLS error"
    const val IoError = "IO error"
    const val Permission = "Permission"
    const val NoMatch = "No match"
    const val BadNumber = "Bad number"
    const val BadText = "Bad text"
    const val BadData = "Bad data"
    const val TooLarge = "Too large"
    const val NeedsShellLink = "Needs Shell Link"
    const val Unbound = "Unbound"
    const val Unsupported = "Unsupported"
    const val Invalid = "Invalid"
    const val NoSensor = "No sensor"
    const val NoSignal = "No signal"
    const val NotReported = "Not reported"
    const val NoData = "No data"
    const val Unreliable = "Unreliable"
    const val Rejected = "Rejected"
    const val Off = "Off"
    const val Offline = "Offline"
    const val NoSim = "No SIM"
    const val Disabled = "Disabled"
    const val Unmounted = "Unmounted"
    const val Failed = "Failed"
    const val Cancelled = "Cancelled"
    const val RedirectLoop = "Redirect loop"
    const val NotSetUp = "Not set up"

    /** "HTTP 404"; the status is a number, never part of the address. */
    fun http(status: Int) = "HTTP $status"
}
