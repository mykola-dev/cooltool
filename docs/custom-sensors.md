# Custom sensors

A custom sensor reads text from a source, extracts a value with RE2/J steps and
an optional formula, and then behaves like any built-in sensor: label, gauge,
chart, alerts, ranges and templates.

## Library and profiles

- Custom sensors form one library shared by every profile, with opaque
  `custom_<32 hex>` IDs. The library holds the definition: source binding,
  recipe, base unit and name.
- Presentation stays per profile, as for built-in sensors: template, icon, short
  label, display unit, range, alerts, placement, enablement, colors, widths and
  interval. Editing one profile never changes another.
- A new profile gets the whole library with nothing placed; Duplicate copies the
  placement. Deleting a sensor removes it from every profile atomically.
- Custom sensors are listed under the built-in ones in Sensors and open the same
  sensor page, with Source, Extraction, Value and a live Source preview. **Add
  custom sensor** creates an unbound sensor; a rightward swipe on the row
  reveals Clone and Delete (no confirmation).
- Edits save live. An invalid field shows its error and keeps the last valid
  definition running; text fields save when they lose focus. A sensor made from
  a preset offers **Reset to preset** once it differs.

## Source kinds

| Kind | Binding | Where it runs |
| --- | --- | --- |
| File | An allowlisted proc/sys attribute | Worker process |
| Document | One SAF document chosen with `ACTION_OPEN_DOCUMENT` | Worker process |
| Process | A program from a fixed list with arguments, through [Shell Link](shell-link.md) | App process |
| HTTP | An `http://` or `https://` address | App process |
| Home Assistant | One entity, or one attribute of it | App process |
| Derived | One built-in sensor's reading as text | Monitor, no IO |

### File

Exact paths only, checked component by component; no discovery or scanning:

- `/proc/meminfo`, `/proc/uptime`, `/proc/loadavg`
- `/sys/devices/system/cpu/cpufreq/policyN/` `scaling_cur_freq` or `cpuinfo_max_freq`
- `/sys/class/thermal/thermal_zoneN/` `temp` or `type`
- `/sys/class/power_supply/NAME/` `current_now`, `voltage_now`, `temp`,
  `capacity`, `status` or `type`

Sysfs class links are resolved and the canonical target must stay under
`/sys/devices/` with the same family and leaf. Reads use `O_NOFOLLOW`, require a
regular file and verify the opened descriptor. An allowed path is not a promise
that Android lets an ordinary app read it; denied reads are Unavailable.

### Document

A read-only persisted grant on one `content:` document. Virtual and non-regular
documents are rejected. Grants are kept while any profile references the
document and released otherwise. A document URI imported from another device
must be chosen again.

### Process

A program from `top`, `ps`, `dumpsys`, `getprop`, `df`, `uptime` and the user's
arguments, sent to the Shell Link helper as separate words with no shell: no
pipes, redirection or second command. Output is limited to 512 KiB (more is an
error, never a cut reading). Process sensors run on the shared Process run
interval. While Shell Link is stopped they show Needs Shell Link.

### HTTP

- A plain GET to any host, cleartext allowed. `User-Agent: CoolTool/<version>`,
  no custom headers.
- `user:password@` in the URL is percent-decoded and sent as
  `Authorization: Basic`; the header is not sent after a redirect to another
  host. Up to 5 redirects, http↔https included.
- The body is at most 64 KiB and decoded as UTF-8. A non-2xx status is an error
  (`HTTP 503`). Errors and logs never contain the URL.
- While the URL field has focus nothing is requested; the address saves on focus
  loss or Done.
- Interval: 1 s to 1 h; Global follows the shared **Network interval** (Sensors ›
  Defaults, default 1 minute), not the general one.

### Home Assistant

- One server per device: **Advanced › Tricks › Home Assistant** holds the
  address (`http(s)://host[:port][/path]`) and a long-lived access token. The token
  is never shown again once saved and never leaves the device: it is outside
  profiles, backups and Android Auto Backup. The page checks `GET /api/` after
  each change; 401/403 read as Access token rejected.
- Requests reuse the HTTP client with `Authorization: Bearer`, its timeouts,
  redirect rules (the header never follows a redirect to another host or from
  https to http) and its concurrency cap.
- **Choose entity** reads `/api/states` once and lists entities by friendly name
  with their attributes as branches; search matches every word against names, IDs
  and attribute names. Only single values (text, number, true/false) can be picked.
- A pick fills in name, short label, unit, decimals, gauge range and, unless the
  user chose an icon, an icon. Everything stays editable.
- Each read fetches `/api/states/<entity_id>` (up to 1 MiB). The binding is
  `entity_id` or `entity_id/attribute`. There is no Extraction section.
- **On/Off** value type (Home Assistant only): `on`/`true`/`1` reads 1 and
  `off`/`false`/`0` reads 0, with a fixed 0–1 range; the text shows the sensor's
  On and Off words (binary sensors start with their device class's words, such
  as Open/Closed).
- `unavailable`, `unknown`, a missing attribute or an unexpected word is a
  failure, never a zero or a guessed state.
- Interval: 1 s to 1 h; Global follows the shared **Network interval** (Sensors ›
  Defaults, default 1 minute), not the general one.

### Derived

Picks one built-in sensor. Its reading reaches Extraction as plain text: a
number in native units without exponent, a text reading as text, satellites as
`used/visible`, date/time as its formatted text. The recipe runs whenever the
source changes. The source's state, brief and access requirements pass through;
a switched-off source makes the derived sensor Unavailable. Chains of custom
sensors are not offered. Input is limited to 4 KiB.

## Recipe

1. **Input**: at most 4096 bytes for File and Document, strict UTF-8, one leading
   BOM stripped. Oversize input is an error, never a truncated reading.
2. **Extraction steps**: up to 8, each an RE2/J pattern and a With output (`$0`
   the whole match, `$1`… a group; default `$1` when the pattern has a group).
   Step 1 must match the source; later steps read the previous result and pass
   it on unchanged when they do not match. Only the first match counts.
   Flags are RE2 inline syntax (`(?i)`, `(?m)`, `(?s)`, `(?U)`). Patterns are
   1–512 code units, at most 4096 compiled instructions and 16 groups. Output
   is single-line, without control characters, at most 256 code units.
3. **Value type**: Number, Text or (Home Assistant) On/Off.
4. **Formula** (Number): `+ - * /`, unary minus, parentheses, decimals and `x`.
   No functions, exponents, hex or localized commas. Division by zero, overflow
   and non-finite results fail. Empty means `x`.
5. **Formatting**: unit suffix, 0–6 decimals, an explicit finite range for
   gauges, charts and alerts. Newly created numeric sensors start at 0–100 when
   no range is known; preset or source-provided bounds take precedence. These
   are editable display bounds, never inferred readings or calibration.
6. **On error** (default `—`, up to 32 characters): the panel text when a read
   fails. The sample stays Unavailable, so the gauge is empty and the chart has
   a gap; the source preview shows the real reason.

Compiled recipes are cached (eight per worker). Name, template and color
changes never read the source or reset history; binding, extraction,
conversion, value type and unit changes do.

## Scheduling and limits

- Every custom sensor reads in its own coroutine on its own interval grid, with
  at most one read in flight. A tick that arrives during a read is skipped and
  the last value republished as Stale; a late result is published, and the next
  read waits for the next tick.
- Failures back off per sensor: 5, 10, 20, 40, 60 s. Denied access waits for
  explicit action (rebind, retry or a capability change).
- File and Document reads run in two non-exported, ordinary-UID service
  processes (`:custom_reader_1/2`). A read waits for a free slot. A slot that
  times out is quarantined and aborted, and is reused only after Android reports
  its process gone; if both are stuck, reads fail closed instead of growing the
  pool. A coroutine timeout is not IO termination.
- HTTP and Home Assistant allow 8 requests at once.
- Total time per read: HTTP 60 s, Process 10 s, File and Document 10 s.

## Presets

A new install starts with these in the library, enabled but not placed.
Deleted presets do not return.

| Preset | Kind | Source |
| --- | --- | --- |
| Top process | Process | `top -b -n 1 -m 5 -o NAME,%CPU -s 2 -q`, busiest process name |
| Battery cycles | Process | `dumpsys battery` cycle count |
| Kyiv temperature | HTTP | Open-Meteo current temperature, °C |
| Refresh rate | Process | `dumpsys SurfaceFlinger --displays` `renderRate`, Hz |
| Foreground app | Process | `dumpsys window displays` `mCurrentFocus` package |
| Battery charge | Process | `dumpsys battery` charge counter, mAh |
| Thermal zone 0 | File | `/sys/class/thermal/thermal_zone0/temp` |
| Load average | Process | `uptime`, 1-minute value |
| Free swap | File | `/proc/meminfo` `SwapFree` |
| Bitcoin (USD) | HTTP | Kraken public ticker, last trade in whole thousands (`45k`) |

Lines a device does not print leave the sensor Unavailable, never zero.

## Export and import

Exports carry the whole library with every source binding: file paths,
document URIs, Process command lines, HTTP addresses including credentials in
them, and Home Assistant entities. An export is the user's own backup.
Secrets kept outside profiles, such as the Home Assistant token, never travel.
Import never acquires access: an ID the library already has keeps the local
definition, and new sensors join the library hidden in every profile.

## Testing

The `:testing:documents` APK is a separate SAF provider for fault injection
(hangs, rejected input, revoked grants) under the target's ordinary UID. It is
not a production dependency.
