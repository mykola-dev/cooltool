# Optimized ARM release APKs

Release builds enable R8 full-mode code optimization and resource shrinking.
Debug builds retain all supported native ABIs for emulators. Release builds
contain ARM only: both ARMv7 and ARM64 by default, or one ABI selected with
`-PreleaseAbi=armeabi-v7a` / `-PreleaseAbi=arm64-v8a`.

## Local signing

Release builds are signed with the legacy Cool Tool key, kept locally in
`signing/legacy-release.keystore`. `signing/release.properties`
contains `storeFile` (relative to the repository root), `storePassword`,
`keyAlias` and `keyPassword`. The entire `signing/` directory is ignored by Git;
do not attach its contents to issues, logs or artifacts.

CI can instead provide `COOLTOOL_KEYSTORE_FILE`, `COOLTOOL_STORE_PASSWORD`,
`COOLTOOL_KEY_ALIAS` and `COOLTOOL_KEY_PASSWORD`. Partial signing configuration
fails closed. Without any signing configuration, release builds are unsigned
so fork pull requests can still check R8 without secrets.

Build on Windows:

```powershell
.\gradlew.bat :check :app:lintRelease
.\gradlew.bat :app:assembleRelease -PreleaseAbi=arm64-v8a
# Copy app/build/outputs/apk/release/app-release.apk and its mapping before
# building another ABI: Gradle uses the same output directory.
.\gradlew.bat :app:assembleRelease -PreleaseAbi=armeabi-v7a
```

The expected legacy certificate SHA-256 is:

```text
4824b3f5b8f2630e4c9168536e2c95ffc651738afdc1c1c2acbc886e7ce6adc6
```

Using the legacy key does not make Cool Tool 2 an update of the old app: the
package ID and stored configuration differ.

## GitHub Actions

[ARM release APKs](../.github/workflows/apk.yml) runs on pushed `v*` tags and
manual dispatch. Each matrix job runs the quality gate and release
lint, builds one optimized APK, verifies its signer and exact native ABI, and
uploads a 30-day artifact containing the APK, its SHA-256 sum, mapping,
signer details and source commit. On a tag, a final job publishes the GitHub
Release that installed apps update from; see [self-update](self-update.md).
Checkout and artifact actions are pinned to reviewed commit IDs; jobs have
read-only repository permissions. The restored keystore is outside the checkout
and is deleted even when a later step fails.

Repository Actions secrets:

- `COOLTOOL_KEYSTORE_BASE64`: Base64 encoding of the keystore.
- `COOLTOOL_STORE_PASSWORD`
- `COOLTOOL_KEY_ALIAS`
- `COOLTOOL_KEY_PASSWORD`

The [Quality workflow](../.github/workflows/quality.yml) additionally compiles
the optimized release on pull requests without requiring signing secrets.
Version name comes from `appVersion` in `app/build.gradle.kts` and the version
code is derived from it; a tag build fails unless the tag is `v` + that version. Retain the exact mapping with each distributed
APK to decode obfuscated stack traces.

## Size

R8 cuts the APK by roughly 70%: about 6.8 MB for ARM64 and 6.0 MB for ARMv7.
The only app keep rule retains the Shell Link helper entry point, which
`app_process` starts by name; Conscrypt brings its own JNI/reflection rules.
