# Rules for the launcher's code

## 0. This is a hard fork

Until 1.2.5 the launcher was a thin layer over Nuvio One: our code lived in our own files, Nuvio One's files
only got small recorded hooks, and every Nuvio One release was merged in. Since the 1.2.5 clean-up
(`docs/CLEANUP_PLAN.md`) that is over. In 1.3.0 the base moved from Nuvio One to NuvioPlusIPTV
(`homelessbrian/NuvioPlusIPTV`), the app Nuvio One itself was built on: its files were taken as they are in the
release in `UPSTREAM_BASE` (`1.2.0-beta.4.3`, brought up to `1.2.0-beta.5.1` on Dec 9 and `1.2.0-beta.6.2` on Dec 10), with our launcher, phone layout, Live TV lists, setup screens and
fixes kept, plus Nuvio One's OneTube and Music.

- **We don't merge upstream releases.** The upstream-merge workflows, the touchpoint guard and the `merge=ours`
  drivers are gone.
- **All the code is ours.** Fix bugs, remove dead code and restructure where the code needs it, in any file.
  The working rules in `CLAUDE.md` still apply: small, focused changes, each one built and checked.
- **Taking a fix from NuvioPlusIPTV (or Nuvio One, for OneTube and Music):** read the change in their repository
  (`homelessbrian/NuvioPlusIPTV`, `zoga2o3-ops/Nuvio-One`), copy or adapt it by hand, and name the tag it came from
  in the commit message ("From NuvioPlusIPTV 1.2.0-beta.4.4: ...").
  Don't merge their tags or branches: their history no longer fits ours.
- Don't mark comments with `Fork:` or `Launcher:`. They marked edits to Nuvio One's files before the fork and are
  gone from the code.

## 1. Where new code goes

| Kind of change | Put it in |
|---|---|
| New feature, screen, dialog, ViewModel, repository, service | A **new file**, in the package of the feature (`core/launcher`, `core/apps`, `ui/screens/apps`, `livetv/lists`, ...) |
| Strings | `res/values/strings_launcher.xml` for the launcher's own screens; the screen's existing strings file otherwise |
| Other resources (drawables, icons, XML) | New launcher files get a `launcher_` prefix |
| Manifest entries | `app/src/launcher/AndroidManifest.xml` for the launcher's own entries (see section 2) |
| Gradle values | `launcher.gradle` (see section 2) |
| Tests | Next to the code they test |
| A file on the way to Home or used while it's open | Add its class pattern to `app/src/main/baselineProfiles/launcher-baseline-prof.txt`, so it's compiled at install |
| A timer or refresh loop | Wait on `LauncherInFront.await()` each round, so it stops while another app is in front |

## 2. Manifest and Gradle

- **Manifest:** the launcher's entries are in `app/src/launcher/AndroidManifest.xml`. `launcher.gradle` points
  every build type's source set at it, so it is merged into all variants. `tools:node="remove"` there drops
  services, receivers or permissions from the main manifest that the launcher doesn't use.
- **Gradle:** our app id, update repo, dependencies and size trims are in `app/launcher.gradle`, applied from
  the last line of `build.gradle.kts`, so it runs after the main settings and overrides them.
- **Home rows:** the Apps row's behaviour is in `ModernAppsRow.kt`; the Home row files call it.

## 3. APK size

These are left out of every APK on purpose. The trims are in `app/launcher.gradle`, and
`scripts/check-apk-size.sh` fails CI if any of them come back.

| Left out | How | If it comes back |
|---|---|---|
| x86 / x86_64 native libraries | `launcher.gradle` excludes them and rewrites the `lib/*/` pick-firsts per ARM ABI (a pick-first beats an exclude) | A new library with its own `lib/*/` rule: add it to the per-ABI rewrite |
| VLC (`libvlc.so`, `libvlcjni.so`) | Excluded in `launcher.gradle`; `LauncherVlc` hides the option. `-PincludeVlc=true` restores it | Check the libraries weren't renamed |
| Audio sync speech engine (sherpa-onnx, ONNX Runtime) | The AAR is dropped in `launcher.gradle`; `SherpaRuntime` downloads the libraries with the speech model | **If `sherpaOnnxVersion` changes:** update `SherpaRuntime` (version, offsets, sizes, SHA-256) and the vendored API in `com/k2fsa/sherpa/onnx` to match |
| Usenet engine (`libnuvio_usenet.so`, about 9 MB) | Excluded in `launcher.gradle`, and its download/build tasks skipped, while `app/src/main/java/com/nuvio/tv/core/usenet` doesn't exist: nothing in the app starts it | Turns itself off when that package exists: check the feature works, then remove the exclude |
| Library translations for languages the app has none of | `launcher.gradle` keeps `resourceConfigurations` to the app's own `values-xx` folders and English (worked out from the folders) | Nothing to do |

Add new size trims to `launcher.gradle` and to the guard's pattern.
