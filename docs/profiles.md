# Profiles and backup

## Profiles

A profile is a complete, independent panel configuration: appearance, layout,
per-sensor settings, sampling settings, methods and the panel's chart. The
Profiles tab lists them.

- **Create** adds an inactive profile with the default battery/RAM panel and the
  whole custom sensor library, none of it placed.
- **Duplicate** copies a profile under the next free trailing index
  (`Everyday` → `Everyday2` → `Everyday3`).
- **Rename** keeps the ID. **Use** switches the active profile; a running panel
  follows at once.
- **Delete** asks first. Deleting the active profile selects the next one (or
  the previous one at the end). The last profile cannot be deleted.

Permissions, GNSS activity, panel session state, traffic baselines, the data
usage start and observed values are not profile data. Switching profiles does
not reset counters.

On first use the app writes the bundled ready-made profiles from
`core/metrics` `default-profiles.json`: Cool Tool (active), Classic, Slim Bar,
Eq, Bottom Gauges, FOMO, Temperatures and Shitload, with the preset custom
sensor library. A schema change must regenerate this resource; its test fails
otherwise.

## Storage

`ProfilePreferences` owns one `profiles` DataStore document. The active ID,
every profile with its revision and the shared custom sensor library commit
together. Editors capture the profile ID and revision and write only if both
still match, so a stale editor cannot overwrite a newer revision.

Schema 46 is current. Older data (local, exports and backups) is upgraded step
by step. Schema 38 copies the former shared custom-sensor presentation into
every profile; explicit per-profile values win. Schema 39's single chart (a
sensor or the equalizer, and one chart color) becomes one chart lane with that
color; a sensor remembered while the equalizer was on is dropped. Schema 40 keeps
every lane/color/weight and adds remembered per-source chart settings and Audio
level controls. An existing spectrum enables Audio without adding a label or
gauge. Schema 41's chart colors keep only their alpha, as the source's opacity
when it differs from the new 60% global opacity; lanes then use sensor colors.
Schema 42's panel opacity is dropped: panels are drawn fully opaque. Schema 43's
Audio scale and alerts convert from percent of amplitude to dBFS; percent text stays.
Schema 44 sensors off the panel without a color of their own get their fixed
starting color; placed sensors keep their look. Schema 45 gains the Network
interval at 1 minute, and HTTP and Home Assistant sensors set to 60 s follow it.
The local upgrade is validated and persisted
atomically on first access, and a malformed original is left untouched. Other
versions are rejected.

## Profile files

Export and import use Android's Create Document / Open Document; the app needs
no storage permission. A profile file is UTF-8 JSON:

```json
{
  "format": "cooltool.profile",
  "schemaVersion": 46,
  "customSensors": [],
  "profile": { "name": "…", "appearance": {}, "sampling": {}, "positions": {}, "metrics": [] }
}
```

- `customSensors` is the whole library, written once, with source bindings
  (see [custom sensors](custom-sensors.md#export-and-import)). Metric rows of
  custom sensors carry only per-profile settings.
- IDs, revisions, the active ID and external volume indexes never travel.
- Bounds: 256 KiB, JSON depth ≤ 16, strings ≤ 1024 characters, names 1–80
  characters, at most 128 metric rows. Duplicate fields, malformed or truncated
  data, unsupported schemas and a panel with no usable element are rejected.
  Rows naming sensors this build does not know are skipped.
- Export snapshots the selected profile before the picker opens and suggests
  its name. A failed export changes no saved data.
- Import shows a summary first. **Import copy** adds a new inactive profile,
  adding a numeric suffix only on a case-insensitive name clash; **Use imported
  profile now** also selects it. Cancel changes nothing. Import never acquires access.

## Whole-app backup

Profiles › **Backup** shows the profile and custom sensor counts with **Back up**
and **Restore**. Back up writes one `cooltool.backup` document (schema 46, at most
4 MiB): `activeProfile` (list index), `customSensors`, `profiles` (portable, in
list order) and `settings`:

| Field | Setting |
| --- | --- |
| `sensorOrder` | Sensors list order of built-in sensors |
| `swatches` | Color chooser palette |
| `hideCoolToolNotifications` | Advanced › Hide CoolTool notifications |
| `runOnStartup` | Advanced › Run on startup |
| `shellLinkAutoReconnect` | Shell Link › Automatic reconnect |
| `homeAssistantAddress` | Home Assistant address (never the token) |
| `sections` | Open or folded collapsible sections |

Device-bound state never travels: the Home Assistant token, Shell Link pairing
and helper session, Hide status bar, the data usage start, update state, panel
session state and granted access (document grants included).

**Restore** (also reached by importing a backup file in Profiles) validates the
whole file, shows what it replaces, then replaces every profile, the library,
the active profile and the settings above in one write. Profiles get fresh IDs.
Restored switches start nothing and request no access; document-bound sensors
without a grant here show their access state. Any failure changes nothing.

## Android Auto Backup

Auto Backup is on, so Android backs up the app's private files to the user's
Google account and restores them on a new device. `data_extraction_rules.xml`
(Android 12+) and `backup_rules.xml` exclude `home_assistant`, `shell_link` and
`data_usage`; `noBackupFilesDir` (the Shell Link keys) is never backed up.
