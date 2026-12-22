# Cool Tool 2 — agent guide

Android system monitor rebuilt in Kotlin/Compose, with a configurable floating
panel. Android 8.0+ (API 26); one MIT-licensed product, no Free/Pro flavors.
Production package: `ds.cooltool`; debug: `ds.cooltool.debug`.

## Start here

- [Documentation index](docs/README.md): current behavior by area —
  [architecture](docs/architecture.md), [built-in sensors](docs/sensors.md),
  [custom sensors](docs/custom-sensors.md), [panel](docs/panel.md),
  [profiles and backup](docs/profiles.md), [Shell Link](docs/shell-link.md),
  [localization](docs/localization.md), [Android TV](docs/android-tv.md),
  [development and quality gate](docs/development.md),
  [releases](docs/release-builds.md), [self-update](docs/self-update.md).
- [Cockpit components](ui/designsystem/README.md).
- The docs describe what is built, not a backlog. Verify details in source;
  new features need the maintainer's explicit approval.
- Legacy code is a read-only reference in a separate repository. Do not import
  its history or copy its settings UI.

## Architecture

`CoolToolApplication` wires dependencies; settings screens live in `:app`.
The Gradle module graph in `settings.gradle.kts` and module build files is the
source of truth; older design diagrams include proposed modules.

| Module | Responsibility |
| --- | --- |
| `:core:access` | Pure JVM access requirements and states. |
| `:core:metrics` | Pure JVM sensor/profile models, codecs, formatting and recipe logic. |
| `:core:engine` | Pure JVM demand/cadence scheduling, history and profile/settings editors. |
| `:sensors:android` | Android measurement adapters and GNSS acquisition. |
| `:data:preferences` | Preferences DataStore for all settings; one atomic document owns profiles, the custom sensor library and active ID. |
| `:feature:access` | Android access checks, requests and capability refresh. |
| `:feature:overlay` | Foreground panel service, window lifecycle/recovery and audio capture. |
| `:feature:shelllink` | ADB connection (port 5555 or Wireless debugging) and shell-UID helper. |
| `:ui:panel` | Shared panel rendering, geometry and plots. |
| `:ui:designsystem`, `:ui:fonts` | Cockpit components/tokens and bundled fonts. |
| `:app` | Composition root, navigation, settings and custom-reader worker services. |
| `:testing:documents` | Separate SAF fault-injection test APK; not a production dependency. |

- New production code, tests and Gradle scripts: Kotlin only; UI: Compose.
  Keep JVM modules free of Android/Compose. Keep acquisition, capabilities,
  units and scheduling independent of rendering.
- Pin dependencies in `gradle/libs.versions.toml`; do not use version candidates
  from planning tables. Audit licenses/provenance before adopting code or assets.
- Use Timber for Android diagnostics, never `android.util.Log`. Log failure
  stages, never readings, user data, device identifiers, commands or secrets.

## Current behavior and invariants

- Implemented: built-in catalog with independent sensor/global cadences,
  named profiles and local SAF import/export, layout/position/style editors,
  labels/gauges/history, equalizer, executable custom sensors, HTTP and
  Home Assistant sources, and Shell Link.
  Availability is device-dependent; implementation does not imply qualification.
- Ordinary valid settings live-save. Preserve incomplete input and save-error
  recovery. Custom sensor edits live-save as well: an invalid field keeps the
  last valid definition running. The color chooser retains its explicit Save workflow. Do not add bulk Apply screens.
- Profile schema 46 is current; preserve supported 38 to 39 presentation, 39 to 40
  chart-lane, 40 to 41 chart-settings/Audio, 41 to 42 chart-opacity, 42 to 43
  panel-opacity removal, 43 to 44 Audio dBFS, 44 to 45 sensor-color and 45 to 46 network-interval
  migrations. Keep strict local/portable codec validation.
- Every sensor has a fixed starting color (`SensorColors.kt`), stored once when it joins a
  profile. Placement never changes colors; a reset color stays on the global default.
- Custom sensor definitions are one library shared by all profiles (source, recipe,
  base unit and identity). Templates, icons, short labels, display units, ranges,
  alerts, placement, colors and widths stay per profile. IDs are opaque;
  deletion cleans every profile atomically. Exports
  carry the whole library with source bindings (a user backup); secrets outside
  profiles (Home Assistant token) never do. Profiles › Backup writes every
  profile, the library and app settings; Restore replaces them all (fresh IDs,
  no access acquired). Auto Backup excludes `home_assistant`, `shell_link`, `data_usage`. Imports keep local versions of known
  IDs and add new sensors hidden; never acquire access through import.
- Sampling is demand-driven, shared across consumers and gated by the sensor
  master switch. Release demand on screen exit. Source/method changes reset
  sample age/history. Missing, denied and stale readings are explicit states,
  never fabricated zeros or automatic source fallbacks.
- CPU methods preserve native values but use a bounded 0–100% activity index
  for gauges/charts; raw text is an alternative to percent text. Preserve proxy
  semantics and real normalization references. RAM method applies to all RAM
  rows. Built-in battery current is instantaneous `BatteryManager.CURRENT_NOW`
  only: no sysfs fallback, averaging or guessed OEM scaling/sign.
- One non-focusable panel with no touch actions, dragging or long-press modes.
  Position belongs in settings. Full-display coordinates are allowed; critical
  System UI still stacks above the application overlay. Pass touches through
  defaults on (Android obscuring-opacity cap); off blocks underlying touches
  and removes that cap. There is no whole-panel opacity setting.
- Recover requested panel sessions after process death/resume/unlock; explicit
  Stop stays stopped. Panel Run on startup defaults off. Shell Link Automatic
  reconnect is separate and defaults on. No battery-exemption requests or OEM
  survival guarantees.
- Labels are Columns only. Space cells belong to their card; a row's last label
  overflows to the panel edge, others only into their own Spaces. Constructor
  gauge captions stay visible even when live captions are off. Text outline
  draws on the panel only, never in the editor.
  Chart lanes (up to 5, side by side by weight) live in Layout and own the single panel background;
  preserve color/gradient alpha.
- History uses fixed-width sample-order sticks, exactly one physical pixel
  between slots, newest at right, clipped overflow and up to 8192 slots.
  Per-source intervals add independent slots; interval/width/ARGB choices survive removal.
  No time expiry or adaptive squeezing; missing samples leave gaps, signed
  values use the zero baseline. Equalizer has separate capture/redraw cadence.
- Reading templates allow exactly one `{value}`, literals and escaped braces;
  retain formatted units and CPU raw/percent semantics.
- Custom reads use allowlisted proc/sys attributes or explicitly selected
  regular SAF documents, RE2/J and bounded arithmetic. Two ordinary-UID worker
  slots fail closed while blocked; coroutine timeout is not IO termination.
- Shell Link is the explicit shell-UID exception to ordinary-app access, not
  root. Requests are bounded; Process sources allow only `top`, `ps`, `dumpsys`,
  `getprop`, `df`, `uptime` with separate arguments and no shell interpretation.
  Sensors remain usable without the helper where ordinary access permits.
- Release builds self-update from GitHub Releases (Advanced switch, default on;
  see [self-update](docs/self-update.md)); tags `v<versionName>` publish them.
- No ads, analytics, tracking, anti-tamper or mandatory cloud services.
  Logging, Tasker and camera-aware panel gaps are not approved.

## UI rules

- Use `CockpitTheme`, Cockpit tokens and shared `Ct*` controls. The design system
  is frozen: no unsolicited restyling. Add reusable components only as needed
  and record additions in the [component index](ui/designsystem/README.md).
  Keep the implemented ColorChooser layout; do not re-port the `.cc` mockup.
- Compact add/delete/edit/reset actions use familiar icon buttons with meaningful
  accessibility labels, selected/disabled states and at least 48 dp targets.
  Keep text for ambiguous/transaction actions. Honor reduced motion.
- Do not add hints, help or explanatory subtitles unless specifically requested.
  Errors/unavailable states are allowed; retain the approved Android-transparency
  explanation under Pass touches through.

## Workflow and verification

- Keep `CHANGELOG.md` entries short: a few words for minor changes, one
  sentence at most for complex ones.
- Keep public documentation in English. Update the relevant doc in `docs/`
  when behavior, scope or compatibility changes; keep this guide concise.
- Before handing off Android changes, run `.\gradlew.bat :check` (debug APK,
  JVM tests, dependency lint and logging check). Documentation-only edits need
  link/diff checks. Build success is separate from install/runtime/visual evidence.
- Development is feature-first and emulator-first; avoid repeated qualification
  loops. Use focused physical-device checks when requested or validating a
  hardware-dependent change on a connected phone; report the device and limits.
- Emulators must have visible windows. Use `emulator`, `sdkmanager`,
  `avdmanager` and `adb`; run `adb devices -l` and select the serial
  explicitly for every device operation.
- UI navigation: Google's Android CLI (`android`,
  `--no-metrics`, version with `input` support), not MCP. Fall back to
  `adb shell uiautomator dump` / `adb shell input tap` if unavailable.
  Check each CLI action's `results[].status`.
- Verify Stop removes both the `PanelService` record and `CoolTool live panel`
  window using ADB dumpsys; a successful tap alone does not prove cleanup.
- Keep signing files/secrets ignored. Release signing, ARM variants and
  publication checks follow [release instructions](docs/release-builds.md).
- Before any release, audit GitHub first: tags (`git ls-remote --tags origin`),
  `gh release list`, `appVersion`, the top `CHANGELOG.md` section and commits
  since the last released tag. Only a GitHub Release proves a version shipped;
  a "Prepare X" commit does not. Show the maintainer what is released, prepared
  but unreleased and about to ship, and push the tag only after their go.
