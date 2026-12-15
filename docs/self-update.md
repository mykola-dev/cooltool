# Self-update from GitHub Releases

Cool Tool 2 is distributed through GitHub only; release
builds update themselves from the repository's GitHub Releases. Debug and
benchmark builds have no updater (`BuildConfig.SELF_UPDATE` is false): their
packages differ from `ds.cooltool`, so a release APK would install beside them.

## Publishing

A pushed `v<versionName>` tag runs [ARM release APKs](../.github/workflows/apk.yml).
Ordinary pushes to `main` no longer build release APKs (the Quality workflow still
checks them). The tag must equal `v` + `appVersion` in `app/build.gradle.kts`, or
the build fails (`-PreleaseTag`). `versionCode` follows the version:
`major * 10000 + minor * 100 + patch` (0.1.0 is 100), so minor and patch stay
below 100.

Both ABI jobs build, verify the signer and native ABI, and upload artifacts;
the `release` job then creates the GitHub Release with `cooltool-arm64-v8a.apk`,
`cooltool-armeabi-v7a.apk` and `SHA256SUMS`. Its text is the version's
`CHANGELOG.md` section, which must exist. Mapping files stay workflow artifacts.

To release: set `appVersion`, add the `## <version>` changelog section, commit,
then `git tag v<version>` and push the tag.

## In the app

- Opening settings checks `releases/latest` (GitHub API, generic user agent, no
  account) at most every 6 hours when **Advanced › Updates › Check for updates**
  is on (default on). A skipped version is never offered automatically.
- **⋮ › Check for updates** checks at once and offers even a skipped version;
  it shows a toast when the app is up to date or the check fails.
- The dialog shows the release text with **Skip** and **Update**. Dismissing it
  (Back) is neither: the next automatic check may offer it again.
- Update downloads the APK of the installed ABI: the build's `-PreleaseAbi`
  (`BuildConfig.RELEASE_ABI`), or for a both-ABI build the device's preferred
  ARM ABI. An ARMv7 APK on an ARM64 phone keeps receiving ARMv7. Size and the
  GitHub asset SHA-256 digest (when published) are verified.
- Android's package installer session installs it after its own confirmation
  (`REQUEST_INSTALL_PACKAGES`; the first time Android asks to allow installs
  from Cool Tool). Android accepts only an APK signed with the same key.
- Update state, the switch, the skipped version and the last check time live in
  the `updates` preferences file; none of it is in backups.

Not done: background checks, notifications, delta updates, pre-releases.
