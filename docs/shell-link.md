# Shell Link

Shell Link gives CoolTool shell-level (`shell` UID, the same rights as
`adb shell` from a computer) access on Android 11+ without root or a third-party
app such as Shizuku. It is the explicit exception to ordinary-app access, not a
security bypass. Sensors that do not need it keep working without it.

On Android 8–10 there is no Wireless debugging; Shell Link shows as unavailable.

## How it works

CoolTool pairs with the phone's own `adbd` over Wireless debugging, starts a
small helper (`app_process`, `ds.cooltool.shelllink.ShellLinkHelper`) with the
shell UID and then talks to it over a loopback socket. Wireless debugging can be
off again once the helper runs. The helper lives until reboot, an app update or
an explicit Stop.

### Setup (Advanced › Tricks › Shell Link)

1. **Developer options**: if off, the step opens About phone; CoolTool notices
   the change on return.
2. **Pair**: CoolTool listens for the pairing service, posts a notification with
   a code field and opens Wireless debugging. The user taps *Pair device with
   pairing code* and types the six digits into the notification.
3. CoolTool connects, grants itself `WRITE_SECURE_SETTINGS`, starts the helper
   and turns Wireless debugging off again if it was off before. Status becomes Running.

Android asks *Allow wireless debugging on this network?* on networks not marked
*Always allow*; automatic starts work only on such trusted networks and
otherwise notify with the reason and retry with backoff.

### Automatic reconnect

On by default. After boot (once Wi-Fi is connected) and after an app update
(which ends the helper), CoolTool turns Wireless debugging on, reconnects with
the stored key, starts the helper and restores the previous Wireless debugging
state. It also restarts a vanished helper on app resume and through a
once-a-minute loopback ping. An explicit Stop holds until the next Start or
reboot. **Forget pairing** deletes the ADB key pair.

## What uses it

- CPU usage › **Kernel CPU time** (`/proc/stat`, denied to ordinary apps since Android 8)
- **CPU, GPU and Skin temperature** (`dumpsys thermalservice`)
- **Disk read / Disk write** (`/proc/vmstat` or `/proc/diskstats`)
- Custom **Process** sources (see [custom sensors](custom-sensors.md#process))
- **Hide status bar** (below)

A sensor or method that needs Shell Link while it is stopped shows *Needs Shell
Link*, never a zero, and its access gate opens the Shell Link screen.

Every sensor that starts a program (Process sources and the three thermal
sensors) shares the **Process run interval** in Sensors › General (default 10 s,
5 s to 10 min); its page shows that instead of its own interval. File reads
through Shell Link keep their own intervals.

## Helper protocol

- Loopback TCP only, after a random 256-bit token passed through the helper's
  environment at start; `TCP_NODELAY` on every client socket.
- Fixed requests: `stat`, `diskstats`, `vmstat`, `thermal`, `ping`, `stop`,
  `statusbar-hide`, `statusbar-restore`, plus `run <program> <arguments>`.
  `run` accepts only `top`, `ps`, `dumpsys`, `getprop`, `df`, `uptime`, with
  arguments as separate words and no shell interpretation.
- Responses are at most 512 KiB; a program run is limited to 10 s. The single
  connection serves light reads before queued program runs.
- The helper exits when its APK disappears or on `stop`. A new launch kills an
  earlier helper of the same package (matched by its state directory) so an
  orphan cannot hold the state lock; helpers of the other package (release vs
  debug) are never touched.
- Command lines and settings values are never logged.

## Hide status bar

Advanced › Tricks › **Hide status bar** (default off, device setting, Android
11+, needs the running helper) hides the clock, notification and system icons
using fixed status-bar disable flags, `policy_control` and icon blacklists. It
does not disable navigation, quick settings or the shade, and whether the
reserved top area disappears depends on firmware.

Before writing, the helper journals the previous policy and blacklists in its
shell-private directory under `/data/local/tmp/<package>-shell-link`. Off, Stop,
Forget, graceful helper exit and APK removal restore that baseline; a failed
restore keeps the journal and reports an error. A new helper restores a leftover
journal before accepting connections. A forced kill or reboot cannot run
cleanup, so settings may stay until the helper starts again.

## Dependencies

- `libadb-android` 3.1.1 (Muntashir Al-Islam, used under Apache-2.0) for
  pairing (SPAKE2 + TLS 1.3), mDNS discovery and the ADB protocol, from JitPack.
- Its `spake2-android`, BouncyCastle `bcprov`, and `conscrypt-android` for TLS 1.3
  key export (Apache-2.0); BouncyCastle `bcpkix` for the self-signed client
  certificate (MIT-style).
