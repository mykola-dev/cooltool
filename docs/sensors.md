# Built-in sensors

Sensor details have three tabs under a shared reading header:

- **Sensor**: the master switch, **Show on panel** (Label, Gauge and Chart
  toggled independently in one segmented row; Chart is disabled at five lanes),
  source, Used or Available, units, scale, alerts and a custom sensor's source editor.
- **Appearance**: name, icon, short label, color and alert color, then Label (template, text
  states, CPU raw/percent text), Gauge (width) and Chart (opacity, bar width).
- **Advanced**: measurement interval, chart update interval with its visible
  duration (for Audio: update interval, Label and gauge level, then
  Equalizer), and Source details last.

Plot-only controls are omitted for text sensors. Sensor-list entries open
Sensor; Layout label, gauge and chart cards open Appearance. Returning to Layout
preserves its card selection and scroll. Audio uses the same details structure;
see [Audio and spectrum](panel.md#equalizer). Detail tabs use the same
full-width fixed tab strip as the main screens and switch by tap or swipe; only
their content scrolls.

Sensors opens on the sensor list; the second tab, **Sensors › Defaults**, holds global sampling controls and the global chart update
interval. The chart interval adds history slots independently of sampling;
a sensor's Advanced tab can override it.

The catalog lives in `MetricCatalog` (`:core:metrics`). Each sensor has a stable
storage key, a short label, a unit, a recommended and a minimum interval, and a
plain-language source description shown on its page (`SourceDescriptions` in
`:app`). Availability depends on the device; an unsupported sensor cannot be
switched on and says so.

## Catalog

Listed in the Sensors tab in this order until rearranged there; sensor choosers use the same
order. Custom sensors follow in their own order.

| Sensor | Label | Source | Notes |
| --- | --- | --- | --- |
| CPU usage | C | Selected CPU method | 0–100% activity index, see below |
| RAM usage | R | Selected RAM method | Show: Used or Available |
| Battery | B | Battery broadcast | Event-driven |
| Charging status | BS | Battery broadcast | Charging, Discharging, Not charging, Full, Unknown; two-state colors |
| Battery current | BC | `BatteryManager.CURRENT_NOW` | Net battery current in mA, see below |
| Battery voltage | BV | Battery broadcast | |
| Battery temperature | BT | Battery broadcast | Battery, not ambient |
| Battery power source | BP | Battery broadcast | Unplugged, AC, USB, Wireless, Dock; plugged does not mean charging |
| Wi-Fi signal | W | Connected Wi-Fi `WifiInfo` | dBm or %; no SSID/BSSID is read or stored |
| Mobile signal | S | Telephony signal strength | Android bars of the default subscription |
| Download, Upload | D, U | `TrafficStats` | Channel: All, Mobile, Wi-Fi |
| Data usage | DU | `NetworkStatsManager` | Usage access; Channel and Direction; Reset |
| Default network | N | Connectivity callbacks | Transports, VPN included |
| Storage usage | DA | `StatFs` | Volume choice; Show: Used or Available |
| Date/time | T | System clock and time zone | `java.time` pattern |
| CPU, GPU, Skin temperature | CT, GT, ST | Thermal HAL through Shell Link | Hottest sensor of that type |
| Ambient temperature | ET | Ambient temperature sensor | Never substituted by battery temperature |
| Disk read, Disk write | DR, DW | Selected disk method through Shell Link | KiB/s |
| CPU policy frequency | CF | cpufreq policy | Policy chosen by friendly name (Efficient, Performance, Prime cores) |
| CPU capacity headroom | CH | `SystemHealthManager` | Android 16 (API 36)+ |
| GNSS satellites | G | GNSS status | Used / visible; no coordinates stored |
| CoolTool CPU | CP | Process CPU time | This app only, share of all online cores |
| Notifications | NT | Notification listener | See below |

Two hidden sensors, Total RAM (`memory_total`) and Storage total
(`storage_total`), serve as the measured totals for RAM and storage usage and
are not offered in the list.

## Measurement methods

Methods are per profile. A method change cancels the previous provider, starts
a new baseline and clears the history. There is never an automatic fallback.

### CPU usage

CPU usage is always presented as a bounded 0–100% activity index on labels,
gauges and charts. **Show raw value** (per profile, default off) switches the
label text to the native value of the method instead; gauges and charts stay
normalized.

| Method | Meaning | Minimum |
| --- | --- | --- |
| Kernel CPU time | `/proc/stat` busy %, idle and iowait excluded; read through Shell Link | 250 ms |
| Idle-time estimate | Non-idle residency across every online CPU from cpuidle states | 10.1 s |
| Scheduler activity estimate (WALT) | Mean online-CPU WALT `Busy%` from `cpu0/core_ctl/global_state` | 1 s |
| System load, 1 minute | `100 × load1 / online CPUs`, saturated at 100%; a Maximum (Auto = online cores) sets the 100% reference | 5 s |

The estimates are proxies, not elapsed busy time, and their source details say
so. Missing coverage (a CPU without data, an invalid reference) is Unavailable,
never an average of the readable subset.

### RAM usage

| Method | Definition |
| --- | --- |
| Android available memory (default) | `ActivityManager.MemoryInfo` `availMem` and `totalMem` |
| Free + cached (legacy estimate) | `/proc/meminfo` `MemFree + Cached` and `MemTotal`, parsed by field name |

Used is total minus available from the same frame. Free + cached is not
`MemAvailable`.

### Disk read and write

One method, shared by both rows, read through Shell Link:

- **Paging counters** (default): `/proc/vmstat` `pgpgin`/`pgpgout`. System-wide,
  may include zram swap.
- **Disk statistics**: `/proc/diskstats`, whole physical disks only (sd*,
  mmcblk*, vd*, nvme*n*); partitions, dm, loop, zram and ram devices are left
  out. Some firmware denies this file even to the shell UID.

### Battery current

Only `BatteryManager.getLongProperty(BATTERY_PROPERTY_CURRENT_NOW)`, converted
from µA to mA with its sign: positive charges, negative discharges. There is no
sysfs fallback, averaging or guessed OEM scaling or sign. The API-26/27
unsupported sentinel and API errors are Unavailable; a real zero is a reading.

### Network

- Download and Upload use `TrafficStats`: All = total bytes, Mobile = mobile
  bytes, Wi-Fi = All − Mobile (so Wi-Fi also counts Ethernet, Bluetooth
  tethering and VPN tunnel traffic). No permission is needed.
- Data usage reads the system history behind Settings › Data usage
  (`NetworkStatsManager`, needs Usage access): Mobile (`TYPE_MOBILE`, all SIMs),
  Wi-Fi (`TYPE_WIFI`) or both, as Total, Download or Upload. **Reset** stores a
  start time; the value is the traffic since then. The start time is one value
  for the whole app (`data_usage` file), outside profiles and backups.
- The system keeps traffic in hour-long buckets and prorates a bucket a query
  window cuts. Data usage therefore queries from a fixed anchor one day before
  the start, whose cut bucket is long closed, and subtracts the totals up to the
  start, stored once with it (at Reset, or at the first read without Usage
  access then). Values grow only when the system records traffic, in steps.
- Units: Auto (B to GiB), fixed MiB, fixed GiB, or percent of the range.

### GNSS satellites

Needs precise location. Active GNSS runs in `GnssService` only while an attached
panel shows the sensor, with its own notification and Stop action; there is no
background-location request.

## Text values

Sensors with a fixed set of text values (charging status, power source, default
network) offer one field per value to rename it. Renames are stored per profile
by the English state key. Free-text sensors (custom text sensors) offer up to 8
ordered RE2/J replacement rules; the first matching rule applies.

## Ranges, units and alerts

- Numeric sensors have a display range. Where the app knows a bound (total RAM,
  100%) it shows no slider for it; unknown bounds have Minimum/Maximum wheels
  with Auto defaults. `%` units map the range to 0–100% (for example Wi-Fi
  −100…−30 dBm).
- Signed sensors (battery current) split two colors at zero; two-state sensors
  use the positive color for the "yes" state.
- **Alert below / Alert above** color a reading outside the thresholds; they need
  a range first.

## Notifications sensor

Counts the notifications other apps currently show. It needs **Notification
access** (`Access.NotificationListener`); Android 11+ opens the per-app page.
Android Go devices from Android 10 cannot grant it and report Unsupported.
Android 12+ lets the user limit which notification types the listener receives;
the service asks for all four by default, and conversations hidden by that
setting cannot be counted.

| Rule | Default | Setting |
| --- | --- | --- |
| CoolTool's own notifications and Android's "displaying over other apps" notice for CoolTool | never counted | none |
| Group summary while a child of its group is active | never counted | none |
| Ongoing (`FLAG_ONGOING_EVENT`, `FLAG_NO_CLEAR`, foreground service) | left out | Include ongoing |
| Silent (channel importance Min or Low) | left out | Include silent |
| Media, Calls, Navigation, Progress categories | counted | Categories |

**Count** is either Notifications or Apps with notifications (distinct app per
Android user). The settings are per profile. The listener keeps only key,
package, user, group key, flags, category and importance: never titles, texts,
people or actions. It binds only while somebody reads the sensor (or while Hide
CoolTool notifications is on). If Android has not connected it after 10 s the
sensor is Unavailable and rebinding is retried every 30 s.

**Hide CoolTool notifications** (Advanced › Tricks, off by default, device
setting) uses the same listener to snooze, for an hour at a time, Android's
overlay notice, the "Wireless debugging connected" notice while Shell Link runs,
and the panel's own notification. Android does not let a listener cancel them.
