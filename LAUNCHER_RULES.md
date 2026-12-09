# Rules for keeping our code merge-friendly

Goal: when Nuvio One releases, `git merge` should touch as few of our lines as possible. Every line we
add inside a Nuvio One file is a possible conflict, so **our code lives in our own files** and Nuvio One's
files only get small hooks.

## 0. Don't edit Nuvio One's code

Every edit to a Nuvio One file is merge work forever. In order of preference:

1. **Change it from outside their files.** Launcher features go in our own files (sections 1 to 4). Efficiency and
   cleanup work that reaches into Nuvio One goes through:
   - `app/launcher.gradle`: build settings, packaging and dependency excludes, and R8 rules (e.g. a
     `launcher-rules.pro` with `-assumenosideeffects` to strip logging) added with `proguardFile`.
   - Resource overrides: a same-named resource in a higher-priority source set replaces theirs. The first time
     you need one, add `src/launcher/res` to the build-type source sets in `launcher.gradle`, next to the manifest line.
   - Manifest overrides in `app/src/launcher/AndroidManifest.xml`: `tools:node="remove"` drops their
     services, receivers or permissions we don't use; `tools:replace` changes an attribute.
2. **Report upstream.** Bugs or slop in Nuvio One or base Nuvio get reported (or PR'd) there, not fixed here.
   Their fix arrives with the next merge and costs us nothing to carry.
3. **If an edit is unavoidable**, make it a hook (section 2), record it in `LAUNCHER_TOUCHPOINTS.md`, and run
   `scripts/check_touchpoints.py --update`. CI runs the guard on every test build. It fails when a Nuvio One file
   not in `scripts/touchpoints_baseline.txt` is edited, or an edit grows past `max(baseline, 30)` added lines.
   When an edit shrinks or goes away, run `--update` to lock that in.

## 1. Where new code goes

| Kind of change | Put it in |
|---|---|
| New feature, screen, dialog, ViewModel, repository, service | A **new file**, in the same package family as the feature (`core/launcher`, `core/apps`, `ui/screens/apps`, `livetv/lists`, ...) |
| Logic an activity, screen or ViewModel needs | A **helper class or function** in a new file (see `LauncherHost.kt`, `LauncherHostCompose.kt`, `ListChannelsHooks.kt`) |
| A composable that sits inside a Nuvio One screen | A **new composable** in our own file; the Nuvio One screen calls it |
| Strings | `res/values/strings_launcher.xml` (never `strings.xml`) |
| Other resources (drawables, icons, XML) | New files with a `launcher_` prefix, not edits to existing ones |
| Manifest entries | `app/src/launcher/AndroidManifest.xml` where possible (see section 4), never scattered through the main manifest |
| Gradle values | `launcher.gradle` (Groovy: a Kotlin script applied with `apply(from)` cannot see the Android plugin; see section 4), not new blocks in `app/build.gradle.kts` |
| Tests | New test files next to ours (`core/launcher/*Test`), not additions to Nuvio One's tests |
| A file on the way to Home or used while it's open | Add its class pattern to `app/src/main/baselineProfiles/launcher-baseline-prof.txt`, so it's compiled at install |
| A timer or refresh loop | Wait on `LauncherInFront.await()` each round, so it stops while another app is in front |

## 2. What a hook in a Nuvio One file may look like

- **One line**, or one short block, that calls into our file: `launcher.onResume()`, `LauncherSetupGate(this)`.
- At the **edge** of a function or block (first or last statement), not threaded through its middle.
- **Additive**: a new line next to the existing code, not a rewritten existing line. If you must wrap
  upstream code, prefer an early-return guard (`if (launcher.suppressAppExit()) return`) over deleting or
  reindenting the body.
- **Never reformat, reorder or rename** Nuvio One code, and don't add blank lines or imports in unrelated places.
- A new parameter on a Nuvio One function gets a **default value** and goes **just before the last parameter**
  (or before a trailing `content` lambda). Adding after the last one rewrites their last line (it needs a comma),
  which is what conflicted in `HomeScreen` on 1.2.0-beta.4.6. Callers pass it by name.
- Prefer a function's **first statement** to its last. Nuvio One mostly appends, so a hook at the end of a block
  sits where their next addition goes (the `MainActivity.onCreate` conflict on 1.2.0-beta.4.5).
- State and flows we need in an activity go in our class (`LauncherHost`), not as new fields in `MainActivity`.
  Reach DI objects through a Hilt `@EntryPoint` in our file instead of a new `@Inject` field.

## 3. Before you edit a Nuvio One file

1. Ask: can this be a new file plus a one-line call? If yes, do that.
2. If the hook is new, add it to the table in `LAUNCHER_TOUCHPOINTS.md` (file and what the hook does).
3. If you are changing a hook, keep it as small as before.
4. `scripts/check_touchpoints.py` checks the size of our diff in each file (section 0). If a file
   grows past about 30 added lines, move code out.

Bug fixes in Nuvio One code that are not launcher features (Live TV, player zoom, ...) are also edits to
their files. Keep each one small, comment it with `Fork:` so it is easy to grep, and list it in
`LAUNCHER_TOUCHPOINTS.md`.

## 4. Manifest and Gradle

- **Manifest:** our entries go in `app/src/launcher/AndroidManifest.xml`. `launcher.gradle` points every
  build type's source set at it, so it is merged into all variants. Add a `<service>`, `<receiver>`,
  `<queries>` entry, or an `<intent-filter>` for an existing activity (`<activity android:name=".MainActivity">`)
  there. Only an attribute change on an existing Nuvio One element (like `launchMode`) has to go in the main manifest.
- **Gradle:** our app id, update repo and dependencies go in `app/launcher.gradle`, which is applied from the
  last line of `build.gradle.kts` and so runs after Nuvio One's own settings and overrides them.
- **Home rows:** the Apps row's behaviour goes in `ModernAppsRow.kt`; the Nuvio One row file only calls it.
  Exhaustive `when`s over Nuvio One's sealed types still need a branch for our types (one line each).

## 4b. Files that are entirely ours

`.gitattributes` marks files we own outright (README, privacy text, the issue-template config, app icons,
banners, logo and wordmark) with `merge=ours`, so a merge keeps our version instead of stopping on a
conflict. Run `scripts/setup-merge-drivers.sh` once per clone to turn it on; without it Git merges normally.
Note that Nuvio One's own changes to those files are ignored: if they change something we want (new
privacy wording, say), copy it over by hand. Add a path there only if the whole file is ours.

Settings that other code needs a hook for: put the screen in our own file and give it its own ViewModel
(see `IconPackSettingsSection.kt`) instead of adding fields to a Nuvio One ViewModel and its tests.

## 5. Merging Nuvio One

Usually: run the **Merge Nuvio One release** workflow with the tag. It does steps 1, 4 and 5 on a new branch
`merge/nuvio-one-<tag>` and starts a test build, or stops and lists the conflicts. By hand:

0. Once per clone: `scripts/setup-merge-drivers.sh`.
1. `git fetch https://github.com/zoga2o3-ops/Nuvio-One.git tag <tag>` and merge the tag into the working branch.
2. Conflicts should be only in the files listed in `LAUNCHER_TOUCHPOINTS.md`. Keep Nuvio One's version,
   then re-apply our hook lines.
3. A conflict in a file that is **not** on that list means we edited a file without recording it: fix the
   list and consider moving the code out.
4. Put the merged release's commit and tag in `NUVIO_ONE_BASE`, then run `scripts/gen_map.py` (it lists our
   files as those added since that commit).
5. Build, run `core/launcher` and `core/apps` tests. The build's APK size guard must pass (section 6).

## 6. APK size

These are left out of every APK on purpose. The trims are in `app/launcher.gradle` (Nuvio One's
`build.gradle.kts` stays untouched), and `scripts/check-apk-size.sh` fails CI if any of them come back.

| Left out | How | If it comes back |
|---|---|---|
| x86 / x86_64 native libraries | `launcher.gradle` excludes them and rewrites Nuvio One's `lib/*/` pick-firsts per ARM ABI (a pick-first beats an exclude) | A new library with its own `lib/*/` rule: add it to the per-ABI rewrite |
| VLC (`libvlc.so`, `libvlcjni.so`) | Excluded in `launcher.gradle`; `LauncherVlc` hides the option. `-PincludeVlc=true` restores it | Check Nuvio One didn't rename the libraries |
| Audio sync speech engine (sherpa-onnx, ONNX Runtime) | Nuvio One's AAR is dropped in `launcher.gradle`; `SherpaRuntime` downloads the libraries with the speech model | **If Nuvio One bumps `sherpaOnnxVersion`:** update `SherpaRuntime` (version, offsets, sizes, SHA-256) and the vendored API in `com/k2fsa/sherpa/onnx` to match |
| Usenet engine (`libnuvio_usenet.so`, about 9 MB) | Excluded in `launcher.gradle`, and its download/build tasks skipped, while `app/src/main/java/com/nuvio/tv/core/usenet` doesn't exist: Nuvio One 1.2.0-beta.5 packages it with nothing in the app starting it | Turns itself off when Nuvio One adds the package: check the feature works, then remove the exclude |
| Library translations for languages the app has none of | `launcher.gradle` keeps `resourceConfigurations` to the app's own `values-xx` folders and English (worked out from the folders, so a new Nuvio One language is kept) | Nothing to do |

Add new size trims to `launcher.gradle` and to the guard's pattern, not to `build.gradle.kts`.
