# Synthetic custom-sensor document provider

This standalone APK is **test-only**, is not a dependency of `:app`, and must
not be shipped with Cool Tool. It serves deterministic synthetic text, not user
files. Its DocumentsProvider is protected by `MANAGE_DOCUMENTS`; a test-only
activity grants/revokes the named fixture URIs to `ds.cooltool.debug`.
The target app and its reader processes keep their ordinary app UID; the probe
does not adopt shell permissions or use ADB-readable values as source evidence.

Build:

```powershell
.\gradlew.bat :check :app:assembleDebugAndroidTest :testing:documents:assembleDebug :testing:documents:lintDebug
```

Use an explicitly selected visible emulator (replace SDK/serial as appropriate):

```powershell
C:\dev\android-sdk-windows\platform-tools\adb.exe devices -l
C:\dev\android-sdk-windows\platform-tools\adb.exe -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
C:\dev\android-sdk-windows\platform-tools\adb.exe -s emulator-5554 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
C:\dev\android-sdk-windows\platform-tools\adb.exe -s emulator-5554 install -r testing/documents/build/outputs/apk/debug/documents-debug.apk
C:\dev\android-sdk-windows\platform-tools\adb.exe -s emulator-5554 shell am instrument -w -e customSensors true ds.cooltool.debug.test/ds.cooltool.CpuAccessProbe
```

Success is `INSTRUMENTATION_CODE: -1`, with no `failure` result. The probe
checks allowed proc files under the app UID, valid SAF extraction/conversion,
oversized/malformed UTF-8 input, pipes, virtual documents, simulated denial,
actual URI grant revocation, no-read Apply validation, two concurrently hung
providers, overload rejection, cancellation and subsequent healthy acquisition.
The synthetic provider ignores cancellation for 20 seconds on `hangopen` and
`hangquery`; the target's watchdog must stop the client workers first.
This is not evidence that an uninterruptible real kernel operation is reclaimable.

The editor portion temporarily creates two profiles, checks draft Test/Cancel/
Apply, persisted read-grant ownership across duplicate profiles, and last-reference
cleanup. A `finally` block restores the original active profile and removes only
those temporary profiles. Run on a test emulator without an unsaved user draft.
No measurements or raw user documents are logged by the app/probe.

For manual picker coverage, open Custom sensors → Create → SAF document →
Select document → CoolTool fixtures → `ok.txt`. Select Text result with the
default `(.+)` extraction, then Test; expect Ready and `value=12.5`. Cancel
must leave the profile unchanged and release the unused persisted grant.
The fixture provider can remain installed for future emulator checks; it is
never installed on the maintainer's phone as part of this task.
