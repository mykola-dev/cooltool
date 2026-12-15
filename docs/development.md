# Development

## Quality gate

Run the same gate locally and on GitHub:

- Windows: `.\gradlew.bat :check`
- Linux/macOS: `bash ./gradlew :check`

The root gate builds the debug and instrumentation APKs, runs every JVM test
and runs Android lint across the app and its project dependencies. Lint errors
block the build. `checkLogging` also rejects references to Android `Log` or
wildcard `android.util` imports in project Kotlin sources, including modules
that do not depend on Timber. The gate does not install APKs or run device tests;
build success is separate from install, runtime and visual evidence.

The [Quality workflow](../.github/workflows/quality.yml) runs this gate and an
unsigned optimized release compile for pull requests and pushes to `main`.

## Logging

[Timber 5.0.1](https://github.com/JakeWharton/timber/tree/5.0.1) (Apache-2.0)
is the only Android logger. Debug builds plant a debug tree; release builds
plant none and send nothing anywhere. Log failure stages, never live samples,
user data, device identifiers, intent contents, commands, URLs or secrets. Pure
JVM modules stay independent of Android logging.

## Benchmark build

The `benchmark` build type builds release code under R8 as a separate,
debug-signed package `ds.cooltool.bench` for every ABI, so performance can be
measured on emulators and phones without touching `ds.cooltool` or
`ds.cooltool.debug`: `.\gradlew.bat :app:assembleBenchmark`.

## Instrumentation probes

The debug test APK contains `CpuAccessProbe`, which exercises production
providers inside the app's own UID, for example:

```powershell
adb -s <serial> shell am instrument -w -e cpuMethod kernel_time ds.cooltool.debug.test/ds.cooltool.CpuAccessProbe
```

Other switches include `memory`, `currentNow`, `equalizer` and `equalizerAlt`.
Probes report states and relationships, not readings. Readability from
`adb shell` is never evidence of ordinary-app access.
