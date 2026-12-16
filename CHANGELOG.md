# Changelog

## Unreleased

- New app icon.
- Reorder lists auto-scroll near edges.

## 0.1.2

- Shell Link: one-tap Connect. Where ADB port 5555 is open (many TVs, or after `adb tcpip 5555` from a computer), just allow debugging and it runs; otherwise it pairs through Wireless debugging as before.
- Shell Link now works on Android 8–10 and on TVs without Wireless debugging, with a short computer setup guide on its screen.
- Data usage: fixed MiB and GiB units besides Auto and percent.
- Data usage no longer climbs by itself: it stopped counting traffic from before the start or the last Reset.

## 0.1.1

- Rewritten from scratch in Kotlin and Jetpack Compose.
- Open-sourced under the MIT license.
- No root required!
- New WYSIWYG layout editor.
- New flexible layouts for the panel.
- New HTTP sensor type.
- New Derived sensor type.
- New System UI tricks (status bar hiding, touch pass-through, and full-display positioning).
- Reworked UI and design system.
- Reworked profiles.
- Reworked sensor editor.
- Reworked custom sensors with new types and sources.
- Reworked unified permissions system.
- Reworked Equalizer.
- Multi-column spans layout (Space cards): lets any text cell span more than one column width.
- Icons in the panel.
- Shell Link: new way to read privileged system data without root.
- Lots of new sensors.
- Mega Button® with a built-in panel positioning joystick.
- Home Assistant integration and new sensor type.
- Optional auto-hide for trash system notifications.
- Independent refresh intervals.
- Alert thresholds and explicit unavailable states instead of false zeros.
- Android TV support
- Ready-made profiles out of the box.
- Updates itself from GitHub releases (can be turned off in Advanced).
- And many more!
