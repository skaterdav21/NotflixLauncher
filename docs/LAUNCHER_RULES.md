# Rules for the launcher's code

## 0. This is a hard fork

Until 1.2.5 the launcher was a thin layer over Nuvio One: our code lived in our own files, Nuvio One's files
only got small recorded hooks, and every Nuvio One release was merged in. Since the 1.2.5 clean-up
(finished Dec 22, 2026; its plan is in the git history as `docs/CLEANUP_PLAN.md`) that is over. In 1.3.0 the base moved from Nuvio One to NuvioPlusIPTV
(`homelessbrian/NuvioPlusIPTV`), the app Nuvio One itself was built on: its files were taken as they are in the
release in `UPSTREAM_BASE` (`1.2.0-beta.4.3`, brought up to `1.2.0-beta.5.1` on Dec 9 `1.2.0-beta.6.2` on Dec 10, and `1.2.0` on Dec 22), with our launcher, phone layout, Live TV lists, setup screens and
fixes kept, plus nuTube, our YouTube app on SmartTube's engine. Since the 1.2.0 port, Music is NuvioPlusIPTV's (`music-tv/`), and Live TV, Sports, On
Demand, Recordings, Downloads and Calendar use their redesigned pages (`Mui*.kt`) with Nuvio's menus and pop-ups.

- **We don't merge upstream releases.** The upstream-merge workflows, the touchpoint guard and the `merge=ours`
  drivers are gone.
- **All the code is ours.** Fix bugs, remove dead code and restructure where the code needs it, in any file.
  The working rules in `CLAUDE.md` still apply: small, focused changes, each one built and checked.
- **Taking a fix from NuvioPlusIPTV (or Nuvio One, for nuTube):** read the change in their repository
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
| How a page looks on a phone or an upright tablet | `mobile/`: a layout of its own where it differs a lot. Which layout a screen gets is decided only in `mobile/MobileMode.kt`; what a page shows is worked out outside the layouts, once for all of them (`mobile/README.md`, "Which layout a screen gets") |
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
| Translations inside `resources.arsc` (Android stores that file uncompressed) | `app/language-packs.gradle` moves every language but English into compressed files in `assets/lang`; `LanguagePacks` adds the chosen one at run time. Release APKs only | If the build step fails after an Android Gradle plugin update, fix its task name or output there. New code that sets a language uses `localizedContext`, not `createConfigurationContext` |
| Unused strings | `android.r8.optimizedResourceShrinking` in `gradle.properties` | Nothing to do |
| Cronet (`libcronet`), a second network stack nothing called | Removed from `mediaservicecore`; its engine file is marked removed in `engine-files.txt` | Remove the dependency again |
| `libmediainfo.so`, a second copy of FFmpeg | Frame rates are read by `NativeThumbs.videoFacts`, with the FFmpeg that comes with mpv | Use `videoFacts` |
| BouncyCastle's Picnic tables | Excluded in `launcher.gradle` | Nothing to do |

Images are lossless WebP, not PNG, wherever that is smaller.

Add new size trims to `launcher.gradle` and to the guard's pattern.

## 4. Files allowed over 1,500 lines

Every other file stays under 1,500 lines, and these don't grow past their size in `scripts/file_size_baseline.txt`:

| What | Why |
|---|---|
| `com/k2fsa/sherpa/onnx/*` | Vendored sherpa-onnx API; must match the downloaded library version |
| `core/player/dvmkv/MatroskaExtractor.java` | Modified copy of the player library's MKV extractor; kept close to the original to follow its updates |
| `com/music/bitchord/data/innertube/InnertubeParser.kt`, `Innertube.kt` | Bundled YouTube Music library code |
| `ui/screens/player/iec/IecPassthroughAudioSink.kt` | Ported from Nuvio Arc's lossless audio; kept close to the original to follow its fixes |
| `core/server/AddonWebPage.kt`, `livetv/ui/LiveTvGuideScreen.kt`, `ui/navigation/NuvioNavHost.kt`, `ui/screens/settings/LiveTvSettingsContent.kt`, `ui/screens/player/PlayerScreen.kt`, `ui/screens/detail/MetaDetailsScreen.kt`, `ui/screens/player/PlayerRuntimeControllerInitialization.kt`, `livetv/ui/LiveTvPlayerScreen.kt` | Left as they are (owner, Dec 15). Each is mostly one very large function, so getting it under the limit means restructuring code rather than moving it, which needs device testing for each. (`MetaDetailsScreen` stands for `MetaDetailsContent.kt` too.) |
| `MainActivity.kt` (1,786) | Same kind (owner, Dec 15): an upstream file whose `onCreate` holds one 1,160-line composable lambda using its local values; what could move unchanged is about 230 lines, short of the 287 needed, so it stays as it is. |

## 5. Good to know

- The `full` flavor gets OkHttp 5 (through NiceHttp), `playstore` OkHttp 4, where `Response.body` is nullable. Code both
  compile must work with both (`checkNotNull(response.body)`).
- `LiveTvRepository.channels` and `programs` add the list channels on the IO scope, so their `value` lags a moment
  behind `_channels`.
- Trakt sign-in uses PKCE: `TRAKT_CLIENT_ID` is enough. Don't require `TRAKT_CLIENT_SECRET` again.
- Back on Home never exits the app (`launcherMode = { launcher.suppressAppExit() }` in `MainActivity`'s scaffolds).
- Working files mix CRLF and LF, each consistent (commits store LF). A script that edits one keeps its newlines.
- Tests that sometimes fail in a full run and pass alone: `StalkerMimeProbeTest`, `RecordingOptimizationPreferencesTest`,
  `LiveTvMenuProfilePreferencesTest` (a Windows file lock), `LocalhostZeroCopyDataSourceTest.testHttpError404`.
- Tests run in up to three JVMs side by side (`app/build.gradle.kts`), so a test must not lean on another one or on
  how fast the machine is: poll for what you wait for, with a long limit, instead of sleeping. Use the same `-P`
  flags for tests and builds: different ones recompile the whole app.

## 6. Still open

Nothing here is urgent.

- On Demand code that came with the base and isn't connected to anything: Tidy View's genres (`startGenreFill`,
  `toggleGenres`), a second downloads page (`PlaylistDownloadsScreen`), `posterFixFor`, and trailers on its Home cards.
- Theme check: upstream's own screens still have written-out sizes and colours. They stay as upstream draws them.
- Never measured: dropped frames on a real box, Home and the guide (`scripts/perf_baseline.sh`).
- Not seen on screen: a TV without internet, TalkBack on a TV, long translations on small buttons. The translations
  haven't been checked by native speakers.
- English on purpose or rare: provider (Stalker), VPN and phone setup errors.
- The guide ends 50 px from the right edge, which a TV that crops its picture could cut.
- The test builds' signing key and its password are public in the repo. Releases use repository secrets.
