# Architecture

Cool Tool 2 is a single Android app (API 26+, Kotlin and Compose). The release
package is `ds.cooltool`; debug builds install beside it as `ds.cooltool.debug`.
`CoolToolApplication` wires the dependencies. The Gradle module graph in
`settings.gradle.kts` is the source of truth.

## Modules

| Module | Responsibility |
| --- | --- |
| `:core:access` | Pure JVM access model: `Access` (Overlay, Notifications, PreciseLocation, PhoneState, Microphone, UsageAccess, NotificationListener, ShellLink) and `AccessState`. |
| `:core:metrics` | Pure JVM sensor and profile models: metric catalog, units, formatting inputs, custom recipes, codecs, Home Assistant and HTTP address rules. |
| `:core:engine` | Pure JVM demand-driven scheduling, cadence, history, stale detection and the profile/settings editors. |
| `:sensors:android` | Android measurement adapters (battery, network, telephony, storage, GNSS, thermal, notifications). |
| `:data:preferences` | Preferences DataStore for every settings file, including the atomic profile document. |
| `:feature:access` | `AccessManager`, one `AccessHandler` per access, `AccessRequester` and the shared `AccessGate` UI. |
| `:feature:overlay` | `PanelService`, overlay window lifecycle and recovery, audio capture for the equalizer. |
| `:feature:shelllink` | ADB connection (port 5555 or Wireless-debugging pairing) and the shell-UID helper. See [Shell Link](shell-link.md). |
| `:ui:panel` | Panel rendering, geometry, plots and the words around readings (`ReadingWords`). |
| `:ui:designsystem`, `:ui:fonts` | Cockpit components and tokens ([index](../ui/designsystem/README.md)); bundled OFL fonts. |
| `:app` | Composition root, navigation, settings screens, custom-reader worker services, self-update. |
| `:testing:documents` | Separate SAF fault-injection test APK; never a production dependency. |

JVM modules stay free of Android and Compose. Acquisition, capabilities, units
and scheduling are independent of rendering.

## Sampling

- Sampling is demand-driven. A panel, a settings screen or a list that shows a
  reading subscribes to it; a source runs only while somebody reads it and is
  released when the last reader leaves. One acquisition serves every consumer
  at the fastest requested cadence, and each consumer keeps its own publication
  deadline.
- The sensor master switch gates every source. A switched-off sensor is never read.
- Each sensor has an interval: Global (the profile's global interval, default
  2 s), Recommended, or its own value between 250 ms and 10 minutes (1 hour for
  HTTP and Home Assistant), within the sensor's minimum. Sensors that run a program through Shell Link share the
  Process run interval instead (default 10 s, minimum 5 s). For HTTP and Home
  Assistant sensors Global is the profile's Network interval (default 1 minute).
- Event-driven sources (battery broadcast, signal, connectivity callbacks, GNSS,
  ambient temperature, notifications) publish when the world changes.
- Changing a source, method, binding or unit resets the sample age and history.
  Appearance-only changes never read a source or add samples.

## Reading states

`SampleState` is `Waiting`, `Ready`, `Unavailable`, `PermissionRequired` or
`Stale`. Missing, denied and stale readings are explicit; the app never shows a
fabricated zero and never falls back to another source by itself.

- **Stale** means the fresh reading is late: a polled sensor has no new sample
  after its interval plus a grace of max(1 s, half an interval), or a custom read
  is still in flight past its tick. Stale keeps the last value and renders exactly
  like Ready, except for a small "Stale" note in the sensor page's top bar.
  Silence from an event-driven source is never Stale.
- **Unavailable** and **PermissionRequired** carry a one- or two-word `Brief`
  (`Timeout`, `No network`, `HTTP 404`, `Permission`, `No match`,
  `Needs Shell Link`, `Unsupported`, …) shown in the muted foreground, never red.
  A sample that is missing access names the `Access` it needs.

## Access

Every permission goes through one model. `accessRequirements(metric, sampling,
registry)` in `:core:metrics` says what a sensor needs for its current settings
(for example CPU usage needs Shell Link only for a Shell Link method).
`AccessManager` refreshes all states when an activity resumes and after each
request, then refreshes source capabilities. Switching a sensor on, or choosing
a method that needs more access, asks right away; a refusal keeps the sensor on
and shows the gate. Advanced › Permissions lists every access with its state.
Sources still check access at read time, because a grant can be revoked at any moment.

## Settings storage

Every settings file is a Preferences DataStore through `PreferenceFile` in
`:data:preferences`: one instance per file, an in-memory snapshot for
synchronous reads and ordered background writes. The main process loads them
while the splash screen shows.

- `profiles`: one atomic document holding every profile, the shared custom sensor
  library and the active profile ID (see [Profiles](profiles.md)).
- App-level files: `startup`, `shell_link`, `chooser_swatches`, `data_usage`,
  `notifications`, `sensors`, `collapsible_sections`, `home_assistant`,
  `updates` and the panel position.
- The Shell Link ADB key pair lives in app-private no-backup files.

Ordinary valid settings save live. Incomplete input is kept in the field and a
failed save keeps the edit for retry. Custom recipes and the color chooser keep
their explicit transactions.

## Overlay lifecycle

`PanelService` is a foreground service that owns one `TYPE_APPLICATION_OVERLAY`
window titled `CoolTool live panel`. A requested panel session is recovered
after process death, resume and unlock; an explicit Stop stays stopped. **Run on
startup** (Advanced, default off) starts the panel after boot. The app asks for
no battery-optimization exemption and promises no OEM survival.

While the screen is off or the keyguard is locked the panel is Suspended: the
monitor is told the device is not interactive and audio capture stops, without
replacing the window. Unlock resumes it; a detached window is replaced. Losing
overlay access ends the session. Stop removes both the service record and the window.

## Logging and privacy

Android diagnostics use Timber, never `android.util.Log`; release builds plant
no tree. Logs name failure stages only, never readings, user data, device
identifiers, commands, URLs or secrets. There are no ads, analytics, tracking
or mandatory cloud services.
