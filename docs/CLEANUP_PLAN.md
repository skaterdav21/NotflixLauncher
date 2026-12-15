# Clean-up plan

The plan for cleaning up the whole app (launcher layer and the code it is forked from). It started on `1.2.5`
on a Nuvio One base; since 1.3.0 the base is NuvioPlusIPTV (Step 0) and the clean-up is redone there, on
`1.3.0-npi`. Collaborators work from this file and tick items off as they land.

## How to use this file

- **Claim an item** before you start: put your name after it, e.g. `- [ ] ui/screens/search (Sam)`, and
  push that one-line change. That stops two people cleaning the same package.
- **Tick an item** (`- [x]`) in the same commit that finishes it, and add the short commit hash after it.
- **One area per commit or pull request**: one package, one file split or one fix. Each one is built, its
  tests pass, and it's checked against the baseline (Step 3) before it lands.
- **Found something outside your item?** Add it under "Found along the way" at the bottom instead of
  fixing it on the side.
- Rules for the code itself: `CLAUDE.md` and `LAUNCHER_RULES.md`.

## Decisions (agreed)

| Decision | Choice |
|---|---|
| Relationship with Nuvio One | **Hard fork.** We stop merging Nuvio One releases. All code is ours to change. Wanted upstream fixes are copied over by hand, with their tag named in the commit message. |
| Base (1.3.0) | **NuvioPlusIPTV 1.2.0-beta.6.2** (`UPSTREAM_BASE`; 1.2.0-beta.4.3 until Dec 9, 1.2.0-beta.5.1 until Dec 10), the app Nuvio One is built on. Kept from ours: the launcher and apps, the phone layout, Live TV lists, the setup screens, our Home and Settings additions and our bug fixes. Kept from Nuvio One: OneTube and Music. Dropped: Curio, AniList, WeTrakr, Nuvio One's Downloads (NuvioPlusIPTV has its own), VLC, our seek previews (NuvioPlusIPTV has its own seek thumbnails). Still a hard fork: fixes are copied by hand. |
| Features | **Keep every feature.** This clean-up removes dead code and fixes problems. It doesn't take features out. |
| Branch | **`1.2.5`**, with `dev`'s work merged in. The clean-up lands here, not on `dev`. |

## What "done" means for the whole clean-up

- Both flavors (`full`, `playstore`) build, and all unit tests pass.
- Clean and incremental build times are lower than the Step 3 baseline.
- APK size, cold start and memory are no worse than the Step 3 baseline. The goal is better.
- No file over about 800 lines, except generated or vendored code listed under "Exceptions" below.
- No dead code reported by the tools in Step 4, except entries listed under "Exceptions" with the reason.
- The screens in the Step 3 screenshot set look and behave as before, or better where Step 6 changed them on purpose.

---

## Step 0: Move to NuvioPlusIPTV (1.3.0, branch `1.3.0-npi`)

The clean-up below (Steps 1 to 9) was done on the Nuvio One base. The move took NuvioPlusIPTV's files, so its
ticks describe code that is gone or replaced; they stay as a record. The redo list at the end of this step is
what's left to do on the new base.

- [x] Every file 3-way merged: base Nuvio One 1.2.0-beta.5.2, ours `60e168e` (before the clean-up), theirs
      NuvioPlusIPTV 1.2.0-beta.4.3. Nuvio One-only code drops out; our additions stay.
- [x] OneTube and Music hooked back into NuvioPlusIPTV's player, navigation, Home (OneTube Continue Watching
      row in all three layouts), side menu, Settings (OneTube section), screensaver (Music), trailers (OneTube
      fallback) and start page.
- [x] Our launcher Remote Buttons settings renamed `LAUNCHER_BUTTONS`. NuvioPlusIPTV's per-screen
      `REMOTE_BUTTONS` (page, key router, app-button accessibility service) removed Dec 9: ours only.
- [x] Not brought back (Nuvio One code NuvioPlusIPTV doesn't have): OneTube caption translation, quality
      picker, audio gain, startup buffer, live red bar, debug report and the section scale settings; Sports'
      OneTube highlight search (Nuvio One's highlights); cloud sync of Music's Gemini key; the VPN bypass for
      OneTube; the settings search on the phone.
- [x] Brought back Dec 10: Nuvio One's Play best scoring, built into Best quality (no switch): the TV's
      decoders, line speed, each source's measured speed and dead links (marked by the player or by hand,
      hidden from the list, with "Play next best"). The phone setup's TV and speed checks (the TV line uses
      our Set up for this TV check). Nuvio Arc's Search before Play (Search Sources Before Play, on by default).
- [x] Fixes made after `60e168e` re-applied: Back after a held press (`94d3e8a`), polling waits while another
      app is in front (`d49648a`), Home's Sports clock waits (`5a14cbf`), failed collection save shown
      (`8533877`), Sports press guard (`2c79e26`).
- [x] `NUVIO_ONE_BASE` replaced by `UPSTREAM_BASE`; `CLAUDE.md`, `LAUNCHER_RULES.md`, `README.md`, `docs/INDEX.md`,
      `scripts/gen_map.py`, the quick check and the test build workflow point at NuvioPlusIPTV.
- [x] Both flavors compile.
- [x] Music's three services and its notification permission put back in the manifest (the merge had dropped
      them); Music's artist-name regex made one Android accepts (`AndroidRegexCompatibilityTest`).
- [x] Unit tests: 5,214 run, 40 failed after the move. Fixed: `CatalogOrderViewModelTest`, `LauncherManifestTest`,
      `SettingsCatalogTest`, `AndroidRegexCompatibilityTest`. The rest are listed under "Found along the way".

### Redo on the new base

- [x] Step 3, cloud part: both release flavors build, APK sizes, build times and unit test count recorded
      (the "1.3.0" column of Step 3's table). The device part (cold start, frames, memory, screenshots) is open.
- [ ] Step 4: dead code.
  - [x] Files nothing uses, back from the merge: 6 deleted, with the `SPOTIFY_LINK_BASE_URL` build field (`2326ca6`).
  - [x] `Fork:` / `Launcher:` markers: 728 dropped in 250 files (`5afc182`).
  - [x] Unused resources: 344 strings in every language, 9 drawables, 4 raw icons (`48be114`). None belongs to a
        feature the move lost (each checked against our code before the move).
  - [x] Unused imports: 743 in 192 files (detekt, `f0a2471`).
  - [ ] In each package's pass (detekt, Dec 9): 4 unused private classes, 45 unused private functions, 85 unused
        private properties, 185 unused parameters. All are unused in NuvioPlusIPTV's code or ours before the move
        too, so none is a call the merge lost.
- [ ] Step 5: large files split again, 149 files over about 800 lines. Next; see "Files to split next" in the
      Handoff section.
- [ ] Steps 6 to 9 as written below, against the new code.
- [x] Unit tests: get the full run back to green (failures from before the move are listed below). Dec 9: 5,214 run, all pass, 1 skipped.

## Handoff: picking up from here (Dec 9)

Written for the next collaborator, person or AI. Read this section first; it says where the work stopped and how
to continue without the history of the conversation that got it here.

### Prompt to start a new session

Paste this as the first message of a new AI coding session on this repo:

> You are continuing the clean-up of `Br0ck25/NuvioTVLauncher` (Android TV launcher; Kotlin, Compose for TV, Hilt).
> Work on branch `1.3.0-npi`. First read `CLAUDE.md`, `LAUNCHER_RULES.md`, `docs/INDEX.md`, `docs/MAP.md`, and
> in `docs/CLEANUP_PLAN.md` the sections "Handoff", "Step 0" and "Step 5". The next job is Step 5's file splits:
> take the files listed under "Files to split next" one at a time, largest first, and split each by
> responsibility into files under about 800 lines, without changing behaviour. One file per commit. For each:
> compile both flavors and the unit tests, run the tests of that package, run `scripts/gen_map.py`, tick the item in
> `docs/CLEANUP_PLAN.md` with the commit hash in the same commit, and add a row to the Log. Follow the method and
> the gotchas in the Handoff section. Ask before anything that changes behaviour, deletes a feature, or needs a
> device to check. Don't trigger CI builds or push unless asked.

### Where things stand

- Branch `1.3.0-npi` is the work branch (pushed). Base: NuvioPlusIPTV 1.2.0-beta.6.2 (`UPSTREAM_BASE`; was 1.2.0-beta.4.3, then 1.2.0-beta.5.1), with our
  launcher layer, OneTube and Music on top. `dev` and `1.2.5` are the old Nuvio One-based line; don't build on them.
- Done: Step 0 (the move), the cloud part of the Step 3 baseline (table in Step 3), and Step 4's whole-repo passes
  on the new base (unused files, markers, resources, imports). Step 4's per-package leftovers (detekt's unused
  private functions, properties and parameters) are listed in Step 0's redo list; do them in a package's pass.
- Steps 5 to 9 below were written and partly done on the old base. Their ticks describe code that the move
  replaced with NuvioPlusIPTV's; treat every file split in Step 5 as **not done** on the new base. The old split
  commits on `1.2.5` are good templates for the same files: `c8ae7c0` (LiveTvRepository), `4f8a1be`
  (SportsRepository), `36049a0` (Home's Continue Watching), `0c2d758` (details screen). Read them with
  `git show <hash>`; don't cherry-pick, the code under them changed.
- Unit tests: 5,214 run and all pass (Dec 9); `StalkerMimeProbeTest` and `RecordingOptimizationPreferencesTest`
  sometimes fail under load and pass on a rerun. A split must keep the run green.
- Step 8 (build speed) is done except the feature modules, which wait for Step 5. While working, build
  `./gradlew assembleFullDebug -PdevAbi=arm64-v8a --max-workers=2` (one APK, one ABI): a one-line code change takes
  about 2 min, a clean build about 12 (3.4 from the build cache). Debug builds skip lint-vital unless `CI=true`.
  The build workflows' shared setup step (`.github/actions/android-setup`, caches for Gradle, the NDK, CMake and Go)
  hasn't run on GitHub yet: check the first run's log for the cache steps.
- Needs a TV or a 1080p Android TV emulator (the cloud machines have no KVM): cold start, scroll frames, memory,
  the screenshot set, the StrictMode report (Step 3), and the splits that wait for a device check (Step 5).

### Files to split next

Over 800 lines on the new base (Dec 9): 149 files in `app/src/main`, `full` and `playstore` (vendored
`com/k2fsa` excluded). These are the 54 over 1,500; list the rest with the command after the list.

- [ ] `livetv/ui/LiveTvGuideScreen.kt` (5,549)
- [ ] `ui/screens/player/PlayerScreen.kt` (5,318)
- [ ] `livetv/data/LiveTvRepository.kt` (4,642)
- [ ] `ui/screens/settings/LiveTvSettingsContent.kt` (3,976)
- [ ] `ui/screens/detail/MetaDetailsScreen.kt` (3,664)
- [ ] `ui/screens/home/HomeViewModelContinueWatching.kt` (3,534)
- [ ] `livetv/sports/SportsRepository.kt` (3,482)
- [ ] `core/server/AddonWebPage.kt` (3,479)
- [ ] `ui/screens/detail/MetaDetailsViewModel.kt` (3,473)
- [ ] `ui/screens/player/autosync/AutoSyncTimelineRetime.kt` (3,406)
- [ ] `livetv/player/LiveTvPlaybackController.kt` (3,241)
- [ ] `MainActivity.kt` (3,186)
- [ ] `ui/screens/player/PlayerRuntimeControllerInitialization.kt` (3,160)
- [ ] `livetv/sports/SportsScreen.kt` (2,964)
- [ ] `data/repository/TraktProgressService.kt` (2,960)
- [ ] `ui/screens/profile/ProfileSelectionScreen.kt` (2,845)
- [ ] `ui/screens/player/PlayerRuntimeControllerPlaybackEvents.kt` (2,726)
- [ ] `ui/screens/stream/StreamScreenViewModel.kt` (2,718)
- [ ] `ui/screens/player/PlayerRuntimeControllerStreams.kt` (2,617)
- [ ] `livetv/ui/LiveTvPlayerScreen.kt` (2,615)
- [ ] `ui/navigation/NuvioNavHost.kt` (2,609)
- [ ] `livetv/data/LiveTvPreferences.kt` (2,461)
- [ ] `ui/screens/player/autosync/AutomaticSubtitleSync.kt` (2,450)
- [ ] `livetv/ondemand/OnDemandViewModel.kt` (2,421)
- [ ] `ui/screens/player/SubtitleSelectionOverlay.kt` (2,292)
- [ ] `data/local/PlayerSettingsDataStore.kt` (2,288)
- [ ] `ui/screens/player/autosync/EmbeddedSubtitleTimelineLoader.kt` (2,214)
- [ ] `livetv/ui/LiveTvViewModel.kt` (2,178)
- [ ] `livetv/sports/SportsFeeds.kt` (2,137)
- [ ] `ui/screens/player/PlayerRuntimeControllerTracks.kt` (2,063)
- [ ] `livetv/calendar/CalendarScreen.kt` (2,054)
- [ ] `ui/screens/addon/AddonManagerScreen.kt` (2,024)
- [ ] `livetv/record/RecordingsScreen.kt` (2,008)
- [ ] `livetv/sports/SportsMatcher.kt` (2,006)
- [ ] `youtube/YouTubeScreen.kt` (1,934)
- [ ] `ui/screens/player/ParallelRangeDataSource.kt` (1,868)
- [ ] `core/tmdb/TmdbMetadataService.kt` (1,864)
- [ ] `com/music/bitchord/data/innertube/InnertubeParser.kt` (1,839)
- [ ] `ui/screens/collection/FolderDetailViewModel.kt` (1,777)
- [ ] `ui/screens/stream/StreamScreen.kt` (1,724)
- [ ] `ui/screens/plugin/PluginScreen.kt` (1,708)
- [ ] `livetv/data/EpgDatabase.kt` (1,701)
- [ ] `livetv/ondemand/OnDemandDatabase.kt` (1,650)
- [ ] `core/player/FrameRateUtils.kt` (1,650)
- [ ] `ui/screens/settings/DebridSettingsScreen.kt` (1,644)
- [ ] `ui/screens/home/ModernHomeRows.kt` (1,639)
- [ ] `youtube/YouTubeViewModel.kt` (1,633)
- [ ] `core/player/ExternalPlaybackTracker.kt` (1,633)
- [ ] `livetv/calendar/CalendarRepository.kt` (1,625)
- [ ] `ui/screens/library/LibraryScreen.kt` (1,593)
- [ ] `ui/screens/search/SearchScreen.kt` (1,578)
- [ ] `music/MusicLibraryScreen.kt` (1,515)
- [ ] `ui/screens/detail/EpisodesSection.kt` (1,513)
- [ ] `data/repository/WatchProgressRepositoryImpl.kt` (1,509)

Paths are under `app/src/main/java/com/nuvio/tv/` unless they start with `com/`. The full list:

```bash
git ls-files 'app/src/main/*.kt' 'app/src/full/*.kt' 'app/src/playstore/*.kt' | grep -v k2fsa | xargs wc -l | grep -v ' total$' | sort -rn | awk '$1>800'
```

### How to split a file (the method the old splits used)

1. Read the file and group its declarations by what they do (state, loading, matching, UI sections, dialogs).
   Each group becomes a file next to it in the same package, named `<File><Part>.kt`
   (e.g. `LiveTvRepositoryGuide.kt`).
2. Move code unchanged. Class methods move as `internal fun TheClass.method(...)` extensions in the new file, as
   `PlayerRuntimeController*.kt` already do; the fields stay in the class, and the private ones the new files use
   become `internal`. Private top-level helpers become `internal` only when another file needs them; watch for a
   same-named private helper elsewhere in the package, which an internal one would clash with.
3. Keep members that tests mock or reach by reflection as members (check `app/src/test` for the class first).
4. A composable too big to split without moving its local state into a holder class (the guide, the player,
   Live TV settings, the details screen) waits for a device check: split around it, note what is left in the
   item, and don't change how it recomposes.
5. Imports: add what each new file needs, drop what the old one no longer uses (detekt's `UnusedImports`).
6. Baseline and startup profiles name classes: if a split moves a function into a new file class (`...Kt`), the
   generated `baseline-prof.txt` lines for it go stale; note it in the commit, it's regenerated in Step 8.

### Checking a change

```bash
./gradlew compileFullDebugKotlin compilePlaystoreDebugKotlin compileFullDebugUnitTestKotlin --max-workers=2
./gradlew testFullDebugUnitTest --tests 'com.nuvio.tv.<package>.*' -I testheap.gradle --max-workers=2
python3 scripts/gen_map.py      # after adding or removing a file; CI fails if docs/MAP.md is stale
```

- `testheap.gradle`, outside the repo: `allprojects { tasks.withType(Test).configureEach { maxHeapSize = "3g" } }`.
  The default 512 MB test heap runs out of memory on the full suite (it hangs in GC instead of failing).
- 4 cores and 15 GB of RAM need `--max-workers=2`. A release build needs the Gradle heap at 5 GB
  (`-Dorg.gradle.jvmargs=-Xmx5120m`), not the repo's 6 GB, next to the 6 GB Kotlin daemon.
- A release build needs signing: set `NUVIO_RELEASE_STORE_FILE`, `NUVIO_RELEASE_KEY_ALIAS`,
  `NUVIO_RELEASE_KEY_PASSWORD` and `NUVIO_RELEASE_STORE_PASSWORD` to any throwaway keystore made with `keytool`.
- `docs/` is in `.gitignore`, but its files are tracked: stage them with `git add -u` or `git add -f`.

### Gotchas

- Two OkHttp versions: the `full` flavor gets OkHttp 5 (through NiceHttp), `playstore` OkHttp 4, where
  `Response.body` is nullable. Code both compile must work with both (`checkNotNull(response.body)`).
- The full test run is green (Dec 9); a failure after a split comes from the split, unless it is one of the two load flakes below.
  `StalkerMimeProbeTest` and `RecordingOptimizationPreferencesTest` fail now and then under load and pass alone.
- `LiveTvRepository.channels` and `programs` add the list channels through `stateIn` on the IO scope, so their
  `value` lags a moment behind `_channels`; keep that in mind if a split touches them.
- Trakt sign-in uses PKCE: Trakt gives new apps no client secret. Don't add a requirement for
  `TRAKT_CLIENT_SECRET` back anywhere; `TRAKT_CLIENT_ID` is enough.
- Back on Home never exits the app (`launcherMode = { launcher.suppressAppExit() }` in `MainActivity`'s
  scaffolds); keep it when splitting `MainActivity.kt`.
- Keep the live doc in step: https://claude.ai/artifact/6iPuFJHjeWXgp1ynhCaizt mirrors this file.

### Open items for Brock

- The test-build workflow log prints the test keystore passwords. Move them to repository secrets.
- The device checks listed under "Where things stand".

## Step 1: Bring `dev` into `1.2.5`

`1.2.5` split from `dev` on Dec 6 and then took Nuvio One 1.2.0-beta.5.2. `dev` went on to get 88 commits
of its own (Mobile, the Usenet APK trim, phone-first setup, Nuvio One speed fixes, the TV-is-never-a-phone
fix and more).

- [x] Merge `dev` into `1.2.5`. Both branches had taken in Nuvio One beta.5 their own way, so the merged
      content is `dev` merged straight into Nuvio One's beta.5.2 commit (one clean base, 4 conflicts instead of 31).
- [x] Check that the lines `1.2.5`'s own merge commit wrote by hand survive (present, or replaced by `dev`'s newer version).
- [x] `NUVIO_ONE_BASE` set to 1.2.0-beta.5.2, the fork point.
- [x] Kotlin compile of the full debug variant passes.
- [x] Unit tests run: 4,615 tests, 27 fail, 2 skipped. None is caused by the merge: 23 fail the same way on
      `dev` or on `1.2.5` before the merge, 3 are Robolectric's download refused in the build machine, and
      1 passes on its own but not after a sibling test (listed under "Found along the way").
- [x] Duplicate Curio row in side-menu settings removed: Nuvio One has its own since beta.5.1.
- [ ] newell00's three bug fixes land on `1.2.5` as their own pull request: Sports hold-OK into the guide,
      Home at interface size below 100%, update banner buttons on a phone.
- [ ] Check on a device: Mobile layout, phone-first setup, TV-is-never-a-phone, Live TV reveal from Home, Curio Home rows next to the Apps row.

## Step 2: Make the hard fork official

- [x] `CLAUDE.md` and `LAUNCHER_RULES.md` rewritten for the hard fork.
- [x] Touchpoint guard removed (`scripts/check_touchpoints.py`, its baseline, its CI steps).
- [x] `merge=ours` merge drivers removed (`.gitattributes`, `scripts/setup-merge-drivers.sh`).
- [x] Upstream-merge workflows removed: `merge-nuvio-one`, `merge-nuvio-release`, `sync-upstream`, `sync-nuvio-releases`.
- [x] "Launcher: ship" no longer merges the latest Nuvio One release, and its PR text no longer mentions it.
- [x] `LAUNCHER_TOUCHPOINTS.md` marked historical (kept as a map until Step 4 is done).
- [x] `docs/INDEX.md`: workflow names fixed, fork noted.
- [x] **Brock:** the scheduled `sync-upstream` (every 6 h) and `sync-nuvio-releases` (hourly; it merges a Nuvio
      release and publishes a release in this repo) still run from `dev`, the default branch. Disable them in
      the Actions tab, or make `1.2.5` the default branch. Both disabled.
- [ ] Decide what happens to `apply-livetv-kit.yml` (unpacks an uploaded Live TV kit zip over the repo). Kept for now.
- [x] Upstream watch for fixes to copy by hand: a weekly scheduled task (newell00, Sundays 6:41 PM Eastern) lists new
      Nuvio One and Nuvio + IPTV releases and commits, whether we have each, and how hard it is to bring over.
- [ ] Point that upstream watch at `1.2.5` once it is the main branch.

## Step 3: Baseline

Record before Step 4 starts. Every later change is compared against these numbers.

- [x] Both flavors build (`assembleFullRelease`, `assemblePlaystoreRelease`). The full release needs more than
      15 GB of RAM with an 8 GB Gradle heap; with the release workflow's 5 GB heap it builds.
- [x] All unit tests pass: `./gradlew testFullDebugUnitTest` (Dec 9: 5,214 run, all pass, 1 skipped).
- [x] APK size per ABI (`scripts/check-apk-size.sh`): all six release APKs pass the guard.
- [x] Build times: clean `assembleFullDebug`, and incremental after a one-line change, with the machine's core count.

Still to do, on a TV or a 1080p Android TV emulator (the cloud build machine has no KVM, so it can't run one):

- [ ] Cold start to first Home frame (`scripts/perf_baseline.sh`, `StartupTiming` lines), median of 5.
- [ ] Home scroll and Live TV guide scroll: dropped frames (`NuvioFrameMetricsBenchmark` in `:baselineprofile`, run by `scripts/perf_baseline.sh`).
- [ ] Memory after 5 minutes on Home, and after opening the guide and a player.
- [ ] Screenshot set on a 1080p Android TV emulator: Home (Modern, Classic, Grid), Apps page, top-bar panels,
      side menu, Settings → Launcher, Button Mapper, setup wizard, Live TV guide, Live TV player, details page,
      stream list, player controls, Music, OneTube, phone layout.
- [ ] Turn on StrictMode in debug builds (disk and network on the main thread), and list what it reports under "Found along the way".
      On since `afc1649` (`NuvioApplication.onCreate`, logcat tag `StrictMode`); the report still needs a device run.

| Measure | Baseline (1.2.5, Dec 8) | 1.3.0 baseline (Dec 9) | Now |
|---|---|---|---|
| APK size, arm64-v8a (full / playstore) | 91 / 87 MB | 92 / 88 MB | |
| APK size, armeabi-v7a (full / playstore) | 87 / 83 MB | 88 / 85 MB | |
| APK size, universal (full / playstore) | 133 / 128 MB | 138 / 133 MB | |
| Cold start (median) | | | |
| Home scroll, dropped frames | | | |
| Guide scroll, dropped frames | | | |
| Memory on Home after 5 min | | | |
| Kotlin compile, full debug (min) | 9.5 (4 cores, 2 workers; Dec 8) | 6.7 | |
| Clean debug APK build (min) | 20.2 (`clean`, no build cache, 4 cores, 2 workers) | 18.2 | 12.0 without the build cache, 3.4 from it (Dec 9) |
| Incremental debug build, one-line change (min) | 3.7 (8 GB Gradle heap; fails at the repo's 6 GB) | 3.5 (8 GB heap) | 2.1 for a code change, 0.75 when the classes don't change (6 GB heap, Dec 9) |
| Unit tests (passed / total) | 4,586 / 4,615 (27 failed, 2 skipped; 2026-12-08) | 5,181 / 5,214 (32 failed, 2 of them flaky; 1 skipped) | |
| Release build, full / playstore (min) | 13.6 / 19.0 | 32.5 / 19.4 (5 GB Gradle heap) | 23.0 full (Dec 9) |

The 1.3.0 APK sizes and release build times are from `5758a88`, before the Step 4 redo; the debug build times and
test count from `f0a2471`, after it.

## Step 4: Dead code (whole repo, no features removed)

Tools first, reading second. For each package: run the tools, delete what they report as unused, delete what
that made unused, build, test, tick.

**Tool runs** (once, results attached to the first package commit):

- [x] R8's removed-code list from a release build (`-printusage`), filtered by package. A hint only: of the 891
      app classes it lists as removed, many are in use (`SportsHostKt`, for one), because R8 also lists classes
      whose code it inlined or merged elsewhere. Check each by search in the package pass. To get it again: add
      `-printusage <file>` to `app/proguard-rules.pro` for one `assembleFullRelease` (about 15 min), and don't commit it.
- [x] Android Lint: `UnusedResources`, `UnusedIds`, unused strings in every language. Lint flagged 1,858; 1,850 of
      those names appear nowhere else (checked against all source sets and modules, and no name is built at
      runtime with `getIdentifier` in our own package). Removed: 1,445 strings and 5 plurals in every language
      (about 21,800 entries), 9 drawables and 4 raw icons. Kept for a decision: Usenet's 384 strings and 4 plurals
      (see "Found along the way"). To run it again: an `app/lint.xml` that sets `all` to `ignore` and these two
      to `warning`, then `:app:lintFullDebug` (about 5 min); don't commit the file.
- [x] Kotlin compiler warnings for unused parameters, variables and imports. The K2 compiler doesn't report
      unused code (that's IDE-only now), so detekt covers it. Of its 2,058 warnings, the ones worth a look in each
      package pass: unnecessary safe calls (161), unnecessary `!!` (57), Elvis that never runs (28), conditions
      always true or false (24), deprecated APIs (about 200).
- [x] detekt `UnusedPrivateMember`, `UnusedPrivateClass`, `UnusedParameter` (config and how to run it:
      `scripts/detekt-unused.yml`). Found: 805 unused imports (removed), 51 unused private functions, composables
      and classes, 94 unused private properties (many are unused loop variables or injected constructor
      parameters), 201 unused parameters. The last three are fixed in each package's pass; most are in
      `ui/screens/home` (78), `core/plugin` (33), `ui/screens/player` (27), `livetv/ui` (22) and `livetv/sports` (15).
- [x] Files nothing imports or references: 19 app files (and the 6 tests that only tested them) deleted, none
      used in Nuvio One, `dev` or `1.2.5` either: Curio's "How was it?" card and its gate, Spotify's old phone-page
      link (its page in `spotify-link/` and `site/spotify-link/`, `SPOTIFY_LINK_BASE_URL`), VOD picture cache,
      VOD home window and workers, player letterbox mask, an old top bar, music sidebar, addon channel stream
      resolver, recording commercial status, on-demand adult guard, VPN playback signal, profile avatar colors,
      a crossfade factory; 43 strings only they used (740 across languages). Hilt modules, previews, benchmarks
      and tests show up in the scan but are used. `mediaservicecore` hits wait for its own item.
- [x] Unused Gradle dependencies: none to remove. Six have no import in our code, and each is still needed:
      `recyclerview` by the bundled media3 UI library (`app/libs` AARs carry no dependency list of their own),
      media3 RTSP and Smooth Streaming are loaded by reflection, `slf4j-android` is the SMB libraries' log
      backend, and `re2j` and media3 `transformer` code survive R8 in the release APK, so a library uses them.
- [x] Settings keys in `data/local/*DataStore.kt` that nothing reads: none (the only unread ones are old keys
      removed on purpose by a migration).
- [x] Debug and diagnostic code that is never shown (reports, logs nobody reads). The shared ones reach the
      debug report a user can send (Live TV load report, last crash, recent log). `StartupTiming`'s file is read
      over adb, but it's the cold-start measure for Step 3. Smaller logs are checked in each package pass.

**Code that existed only for upstream merges** (now just indirection):

- [x] `launcher/LauncherNuvioFixes.kt`: move each fix into the code it fixes. Hex and the Live TV row check are
      private in their only user; the Curio, music and link-shape helpers sit in their own packages.
- [x] `Fork:` and `Launcher:` comments: drop the marker and keep any explanation that's still useful. 702 markers
      removed across 257 files (also `Live TV fork:`, `YouTube fork:`, `Music fork:`); the explanations stay.
- [x] Hooks that only forward into `LauncherHost`, `LauncherHostCompose` or `LauncherHomeOverlays`: inline where simpler.
      Kept: they hold the launcher's own logic, and inlining would add it back into `MainActivity.kt` (3,347 lines)
      and `NuvioNavHost.kt` (2,750), which Step 5 splits.
- [x] Compatibility code waiting for Nuvio One to catch up (`LAUNCHER_TOUCHPOINTS.md` lists it). Nothing left to
      undo: `LauncherNuvioFixes.kt` is moved, and the speed fixes it lists are now simply our code. The one switch
      waiting on a merge is Usenet's (see the Usenet decision).
- [x] When this step is done, delete `LAUNCHER_TOUCHPOINTS.md`: deleted, with its mentions in `docs/INDEX.md` and the
      launcher manifest.
- [x] Decide whether `docs/MAP.md` should cover the whole app. **Brock:** no, it stays to the launcher's own files
      (296 lines); `docs/INDEX.md` already maps the whole app by package.

**Packages** (`tv/` = `app/src/main/java/com/nuvio/tv/`; lines, files):

- [x] `ui/screens/player` (77k, 215): 9 unused functions (the old More actions dialog among them, and its 4
      strings), 14 properties, 12 parameters, and a stream probe cache that was read but never written. R8's
      list names nothing else. 17 redundant null checks and conversions the compiler flags. Left: the 17
      `@OptIn(UnstableApi::class)` the compiler calls no-ops (lint still reads them) and 16 deprecated calls.
- [x] `ui/screens/settings` (43k, 119): an old Discover-location row and dialog (9 strings), a brand panel,
      `SettingsStandaloneScaffold`'s title and subtitle (it never showed them; 8 callers passed them), a duplicate
      buffer-limit helper, trailer setters and a Torbox wrapper nothing calls, 4 injected stores, 3 locals. 5
      redundant null checks. Left: `onWeTrakrOpened` (see the WeTrakr item below).
- [x] `music` and `music/bitchord` (40k, 103): 7 composables from an old library layout (account and playlist
      grids, a brand mark; one icon and 2 strings), 25 functions nothing calls (lyrics helpers, a second lyrics
      endpoint, locale helpers, track-matcher checks, cache getters, `setRepeatMode` next to `cycleRepeat`), 8
      parameters (`isPlaying` on track and download rows draws nothing), 6 properties, 2 redundant null checks.
      Left: YouTube Music play reporting and `adoptSessionScope` (see the music item below).
- [x] `livetv/sports` (28k, 71): 6 functions nothing calls (an extras row, a highlights channel, reminder and
      league toggles, a Hilt entry point method, an ESPN cache read), 11 parameters (`now` on the listing
      filters, `onQuickWatch` and `playing` on rows that ignore them), 6 unused values (an old top bar among
      them; 1 string), 20 redundant null checks and always-true conditions.
- [x] `ui/screens/home` (23k, 53): a no-op Continue Watching debug session (64 calls, a `debug` parameter on 10
      functions) and a no-op Next Up trace, 13 functions nothing calls (6 private forwarders to the pipelines,
      focus-key and IMDb-rating updaters, a drawer row), 10 parameters (`season` and `episode` on
      `nextUpDismissKey`, `showImdbRatings` on the item builders, trailer preview lists on the rows list),
      4 constants, 21 unused values, 26 redundant null checks and always-true conditions.
- [x] `livetv/ui` (20k, 45): an unused "Channel info" dialog (the overlay's own Program info shows the same)
      and the title helper only it used (and its test), 7 functions and a class nothing uses (old menu item colors and
      shape, an EPG picker filter, a "starts in" label, a single-channel group add, a series check, an EPG
      reset that "Unassign" replaced), 11 parameters (`onOpenFullscreen` on the guide, the preview's `player`
      and `onSurfaceAttached` on the header, four labels the player bar no longer draws), 4 unused values,
      1 constant, 15 redundant null checks and always-true conditions. Left: see the Live TV item below.
- [x] `ui/screens/detail` (15k, 28): a bottom-gradient bitmap built for every details screen and never drawn,
      2 functions nothing calls (a dither and a comment line limit), 5 parameters (`restoreFocusToken` on More like
      this and Collection, which restore by item id; `nextEpisode` on the hero; `librarySourceMode`;
      `bottomGradient`), 5 unused values. No redundant null checks.
- [x] `ui/components` (15k, 73): 8 functions nothing calls (a "time left" formatter, three upcoming-card size
      helpers, two error-message helpers and the English fallback texts only they used, a skeleton pill),
      2 parameters, 1 unused value, 1 always-true condition. Left: Classic Home trailer previews (see below).
- [x] `livetv/data`, `livetv/model` (17k, 49): the old single-file guide cache (save, load, its two field
      helpers and size limit; the guide lives in the EPG database, and the old file is still deleted on start),
      a saved archive-fill record (archive fetches are tracked per session now), 6 more functions nothing
      calls (an add-on channel-list picker and its class, all-profile playlist and guide getters, a VOD-hidden
      check On Demand does itself, a request wrapper), 2 settings fields nothing saves, reads or shows
      (`recordingKeepDays`, `simpleLiveTv`), `fromMs`/`toMs` on `putChannelRange` (it replaces per show),
      2 unused values, 5 redundant null checks.
- [x] `data/repository`, `data/remote`, `data/mapper` (20k, 91): 2 functions nothing calls (an episode-progress
      "loaded" flow, a string helper), 4 parameters (`fallbackItemType`, `contentType`, `episode` and
      `originalTitleValue`, each ignored), 1 unused value, a Trakt history branch that can't run and 5 more
      always-true conditions or safe calls. R8's list had nothing else unused. Warnings in Moshi's generated
      adapters are left. Left: two data paths with nothing on the other end (see below).
- [x] `livetv/ondemand` (12k, 41): 6 redundant null checks. Nothing else removed: what has no caller here reads
      like On Demand features with nothing hooked up, not leftovers (see the On Demand item below).
- [x] `data/local` (11k, 44): 4 functions nothing calls, none at the merge either (an addon-list migration the
      reads already cover, a Trakt "logged out unexpectedly" check next to the reconnect-required one Trakt uses,
      a watched-items merge sync replaced, a scraper-code wipe), 1 parameter. No redundant null checks.
- [x] `core/player` (10k, 43): 4 functions nothing calls (two Dolby Vision helpers unused at the merge too,
      an allocating RPU converter the non-allocating one replaced, an external-player input builder callers
      skip), 1 always-true null check. The vendored Matroska extractor in `dvmkv` is left as Media3 ships it.
- [x] `ui/screens/collection` (10k, 12): 4 functions nothing calls, none at the merge either (a one-step
      import the validate-then-confirm flow replaced, an export the web page does instead, its clear, a file
      handler `loadFromFile` replaced), a follow-layout focus saver for a Grid path the folder screen doesn't
      have, 1 UI state field, 3 parameters (both screens' `onBack`, back is the system's; the old import's
      `onImport`), 1 string in 33 locales, 6 redundant null checks. Left: folder scroll-to-top (see below).
- [x] `livetv/record`, `livetv/crash` (10k, 35): 8 functions nothing calls, none at the merge either (a text
      fetch and its connection helper, a content-type reader, a VPN reset for a Test that never changes it,
      a saved free-space pair `SmbSpace` replaced, a share-folder helper, a drive check), 4 parameters never
      read, 1 unused value, 10 redundant null checks. Left: three network-folder pieces with
      nothing hooked up (see below).
- [x] `youtube` (9k, 29): 1 unused value (a narrow-TV header flag whose use is gone), 2 parameters (a
      profile loader's `context`, never read; the player panel's `onScrollFractionChange`, never called: the
      fraction is set when the panel opens and closes), 2 redundant null checks. R8's list had nothing else.
- [x] `livetv/player`, `livetv/multiview` (12k, 43): 3 functions nothing calls, none at the merge either (a
      timeshift text fetch and its connection helper, a relative seek the player's own seeking replaced), 1
      injected `ProfileManager` never read, 8 redundant null checks. Left: multiview pane show times (see below).
- [x] `data/mediaserver` (7k, 31): 1 redundant null check. Nothing unused: detekt and R8's list found none.
- [x] `livetv/calendar`, `livetv/home` (12k, 40): 4 functions nothing calls, none at the merge either (a tall
      Sports card `DrawnGameCard` replaced, a day-and-time label, a snooze check Continue Watching doesn't need,
      a poster-size row style Classic and Grid don't use), 3 parameters (a focus flag that is always true, an
      injected poster resolver and app context never read), 10 imports, 6 redundant null checks. Left: the
      Calendar channel picker's label (see below).
- [x] `core/server` (6k, 15): 1 unused value (a "Current:" label the custom-poster web page no longer shows)
      and its string in 24 locales. No redundant null checks; R8's list had nothing else.
- [x] `data/simkl`, `data/mdblist`, `data/wetrakr`, `data/anilist`, `data/trailer`, `data/tracking` (18k, 101): 1
      unused coroutine scope, 1 parameter (Simkl related `fallbackItemType`, ignored), 1 redundant conversion,
      2 redundant null checks. Left: `WeTrakrWrites.currentStatus` (added to the WeTrakr item below).
- [x] `core/sync`, `core/auth`, `core/profile` (8k, 38): 3 injected services the settings sync never reads
      (TMDB settings, metadata, the Continue Watching cache). No redundant null checks. Left: realtime sync
      pulls (see below).
- [x] `ui/screens/stream`, `ui/screens/search`, `ui/screens/library` (14k, 22): 4 functions nothing calls,
      none at the merge either (external-player progress saving in the stream and player view models, which
      `ExternalPlaybackTracker` does now, with the scrobble helper only it used; a message clear the timer does),
      2 parameters never read, 3 injected or local values never read (a scrobble coordinator, a debrid
      presenter, a search focus requester the section order replaced), 1 unused saved state, 8 imports, 3
      redundant null checks or conditions. Left: holding OK on a downloaded episode (see below).
- [x] `ui/screens/addon`, `ui/screens/plugin`, `core/plugin` (7k, 15): 1 parameter no caller sets (`showHeader`),
      2 unused values and their import, 2 redundant elvis operators. R8's list had nothing else.
- [x] `ui/screens/account`, `ui/screens/profile`, `ui/screens/party`, `core/party` (11k, 32): 1 file
      (`AuthSignInScreen`, a "use QR instead" page; its route shows the QR sign-in screen) and its 3 strings
      in 38 locales, 4 functions nothing calls, none at the merge either (email sign-up and the `AuthManager`
      call only it used, a manual QR poll, a sync stat chip), 2 injected preferences never read. Left: the
      profile PIN badge (see below).
- [x] `ui/screens/curio`, `core/curio`, `core/recommendations` (7k, 23): leftovers of the old Newer and Older
      moods (the year passed through 8 functions to score them, and a "new release" reason nothing gives), a
      genre overlap `sharedGenreShare` replaced, a family-genre set and an age-rating parameter the genre-only
      Family rule no longer reads, an unused trailer offset, the screen's `onClose` (Back opens the side menu),
      and 2 Watch Next helpers nothing calls, none at the merge either. Left: the prompt code (see below).
- [x] `core/debrid`, `core/cloud`, `core/torrent`, `core/downloads`, `ui/screens/downloads` (7k, 41): 4 functions
      nothing calls, none at the merge either (debrid source names, a source-name check, connected cloud
      credentials, a Torbox id-name map the typed `TorboxApi` queries replaced) and their import, 1 unused local.
      Left: holding OK on a downloaded episode (see below).
- [x] `core/tmdb`, `ui/screens/tmdb`, `core/trakt`, `core/tracking` (5k, 29): 2 unused tuple classes, a
      tracking list-writer interface nothing implements and a TMDB cache pre-fill nothing calls, none used at
      the merge either, 1 condition that is always true.
- [x] `livetv/sync`, `livetv/thumbs`, `livetv/lists`, `livetv/stalker`, `nuvio/stalker` and the small `livetv/*` packages (8k, 30):
      2 list-channel listeners nobody sets (the channel and programme flows replaced them) and a "what is on now"
      lookup nothing calls, 2 unused sync messages, 1 unused result, 5 redundant null checks or branches. Left:
      parental login and adult locks, and two list-channel pieces (see below).
- [x] `ui/navigation`, `ui/theme`, `ui/util`, `ui/scale`, `ui/membership`, `ui/screens/cast`, `ui/screens/ambient` (8k, 54):
      theme tokens nothing reads: the elevation and media token sets, seven colour groups (surfaces, focus,
      selection, media, status, disabled, source) and their contrast pairs, 19 colour-scheme fields only they used,
      the palette's panel, overlay and modal slots that fed them, and the `NuvioColors` accessor (its last reader was
      Nuvio One's Discover screen), and a `MainActivity` local that read the media group and was never used. 2 unused
      values in `NuvioNavHost` the YouTube view model replaced. Left: the sync-code screens (see below).
- [x] `domain` (4k, 65): an optimistic Continue Watching flow that is emitted but never observed, none at the merge
      either (its repository method, implementation and three emits), 1 redundant elvis. The plugin binge group's ignored
      `url` stays: tests pass it to show a server change keeps the group.
- [x] `core/di`, `core/network`, `core/image`, `core/diagnostics`, `core/util` and the other small `core/*` packages (6k, 70):
      1 file (`TrailerPlaybackMode`, with the flavour policy value the in-app and external trailer switches
      replaced), an import result type and a "previous" on the Now playing card (it has only Next), none used at the
      merge either, 2 parameters never read, 4 redundant `!!`.
- [x] Root files: `MainActivity.kt`, `NuvioApplication.kt`, `ModernSidebarBlurPanel.kt` (4k, 5): 10 unused locals
      in `MainActivity` (side menu sizes, timings and offsets the graphics-layer animation replaced, and three pill
      colours), and the "press back again to exit" composition local it provides twice that nothing reads, nor at
      the merge. `liveTvPlayerHooks` stays: it is injected for its setup.
- [x] Launcher layer: `core/launcher`, `core/apps`, `core/notification`, `launcher`, `ui/screens/apps`, `ui/screens/setup`, `mobile` (10k, 76):
      1 file (`GearPanelRequest`, from before "Open Apps" became "Go to Apps Row") with the Home overlay that watched
      it and the settings drawer's start-on-apps option only it set; the automatic launcher-role request, its policy
      check, its two tests and its saved flag (the phone setup wizard replaced it); a self-setup status the wizard
      replaced; a seek-bar height the phone check replaced; a default-icon restore `normalizeLauncherEntries` covers;
      5 more functions nothing calls (an icon-pack check, a key cancel, a shared gesture, a foreground check, a stock
      launcher entry check) and 3 Hilt entry points nobody fetches; 1 parameter never read, 1 unused tag.
- [x] `app/src/full`, `app/src/playstore` (8k): a hex helper nothing calls, the CloudStream runner's extractor-call
      log that nothing read, 1 parameter never read, 3 redundant null checks on the update banner. The Play Store
      stubs keep their unused parameters: they mirror the full flavour's signatures.
- [x] `mediaservicecore` module (120k): only what the app reaches is needed. 73 files nothing reaches from the app
      (5.6k lines: the Google Drive and OAuth2 clients, the old V1 video-info, watch-next and auth services, the
      cloud and V8 PO-token generators with the 3 scripts only they loaded, the old signature extractors, an MPD
      parser, 5 dialogs and their 2 strings, test helpers in the main sources); the bundled commons-io copy (44k
      lines), whose only live use was a reader wrapper for skipping a first line, now done on the stream; and the
      `androidTest` folders (53 tests, 21k lines, plus 256k lines of test scripts), which no module could compile.
      Reach was checked per file by the names each one mentions, so files the app reaches stay whole (the service
      manager ties most of the engine together); `j2v8` stays whole because its native library calls back into it.
- [x] `vpn-core`, `vpn-android`, `ffmpeg-decoder-downmix`, `baselineprofile` (10k): a "video is playing" flag the
      VPN kept for a stall check that no longer exists (its setter, `VpnPlaybackSignal`, went with the unreferenced
      files above). Two `VpnStalkerRoutingTest` tests failed before this pass because they saved a mode with no
      profile, which the VPN now counts as off; they now save one. Left: VPN recovery and the home bypass (see below).
- [x] Resources: drawables, layouts, raw files and strings no longer referenced after the packages above. The YouTube
      engine's dialog resources the removed dialogs used (5 layouts, 7 drawables, 7 colours, 3 styles) and 2 of its
      strings; the guide's "No description available." (10 languages), unused since the channel overlay stopped
      showing it; and the single-pass Anime4K "Fast" shader the five-pass set replaced (its notice now names the
      files it covers). Left: 388 Usenet strings (784 with translations) no code reads, for the Usenet decision.

## Step 5: Backend

Fix what the profiler and StrictMode show first. Then make the structure easier to work in.

**Measured problems** (filled in from Step 3):

- [ ] Main-thread disk and network work reported by StrictMode (needs a run on a device: no emulator on the build machine)
- [ ] The slowest parts of cold start (`StartupTiming`)
- [x] Work that keeps running with another app in front (should wait on `LauncherInFront.await()`). Six app-wide
      jobs polled on a timer behind other apps and now wait, running on return instead: Trakt progress (every minute),
      member access (15 min), the guide's update check (30 min), Calendar (3 h), Live TV settings sync (hourly), and
      Sports (the minute tick that ends live games, its safety round and its new-day round). Left running on
      purpose: the phone setup page's close-when-idle check (security), Live TV reminders, and Home's own loops,
      which only count (Compose pauses drawing when the launcher is stopped, but `delay` loops keep going).
- [x] Coroutines and flows that outlive their screen (scopes, `stateIn` with `Eagerly`). No `GlobalScope`; the
      hand-made scopes belong to app-wide singletons, except a saved download's subtitle load in `NuvioNavHost`,
      which ran in a scope of its own and could start the player after you had left Library: it now ends with the
      Library page. `Eagerly` in a view model ends with it; the one fed by a timer, Home's Sports rows (rebuilt every
      minute), now waits while another app is in front.
- [x] Errors swallowed silently (`runCatching { }` with the failure dropped, empty `catch`). Reviewed the 91 empty
      or one-value `catch` blocks and the 186 dropped `runCatching` results that write or send something: nearly all
      are deliberate best effort (a cache, a close, focus, a parse with a fallback, a token revoke). One hid a loss: a
      collection change sent with add-ons from the phone page was dropped unseen if it failed to save; Add-ons now
      shows the error. The other 742 dropped `runCatching` results (focus, release, delete and similar) weren't
      reviewed one by one.
- [x] Duplicate helpers across `livetv`, `music`, `ui` and `core` (HTTP clients, image loading, time formatting, title matching)
      Done: seven copies of the player clock ("1:02:03", or "2:03" under an hour) in the player, chapters, music,
      music add-ons, YouTube chapters and the Live TV player are now one `ui/util/MediaTimeFormat.kt`. Other time
      formats that differ on purpose (zero-padded, `1h 5m`, a fixed locale, blank for zero) stay. Image loading has
      one app loader plus the badge chips' own small cache, kept on purpose. HTTP clients: 41 built separately, on
      `ForkHttp.builder()` where they share a pool; folding the rest would change pooling, thread limits and the
      Live TV DNS choice, which needs a device to check, so they stay. Title matching: the small `norm()` helpers
      treat `&`, accents, non-Latin letters and spaces differently for their own source, so they stay.

**Files over 1,500 lines** (split by responsibility to under about 800 each; one file per commit):

- [ ] `livetv/ui/LiveTvGuideScreen.kt` (5,780)
      Part done: its rows and header, group and playlist columns, Assign EPG panel, logo panel, dialogs and scale
      helpers moved to `LiveTvGuideGrid`, `LiveTvGuideGroups`, `LiveTvGuideEpgPanel`, `LiveTvGuideLogoPanel`,
      `LiveTvGuideDialogs` and `LiveTvGuideScale` (each under about 800). 2,822 lines are left, almost all one
      composable, `LiveTvGuideScreenBody`: about 150 pieces of state and 25 local functions that its layout and
      key handling share. Splitting that needs the state moved into a holder class, which changes how the guide
      redraws, so it waits for a device check.
- [ ] `ui/screens/player/PlayerScreen.kt` (5,744)
      Part done: the video surfaces and subtitle layout, the controls overlay, the progress bar and seek controls,
      the indicators and the error and speed dialogs moved to `PlayerSurfaces`, `PlayerControlsOverlay`,
      `PlayerProgressControls`, `PlayerIndicators` and `PlayerDialogs`. 2,464 lines are left, almost all the one
      `PlayerScreen` composable (2,324), whose state its overlays and key handling share; like the guide, that
      waits for a device check. `PlayerControlsOverlay` is one 853-line composable.
- [x] `livetv/data/LiveTvRepository.kt` (4,802)
      Done: 756 lines. Its methods moved, unchanged, to `internal fun LiveTvRepository.…` extensions in nine files
      beside it (downloads, providers, guide build, guide matching, guide reading, guide ranges, channels, refresh,
      sources), as the player controller already does. The fields stay in the class; the private ones those files
      use are internal now. `recordingProgramDetails` and `upcomingListings` stay members because tests mock them.
      Two tests that reached private methods by reflection now call them directly.
- [ ] `ui/screens/settings/LiveTvSettingsContent.kt` (3,982)
      Part done: the sync cards and phone dialogs, the source dialogs, and the shared labels and small parts moved to
      `LiveTvSettingsSync`, `LiveTvSettingsDialogs` and `LiveTvSettingsParts`. 2,314 lines are left, almost all the
      one `LiveTvSettingsContent` composable (2,221); it waits for the same device check as the guide.
      `SettingsNote` stays private here: the package has another one, which an internal copy would override.
- [ ] `ui/screens/detail/MetaDetailsScreen.kt` (3,663)
      Part done: 970 lines. The return-focus rules, the backdrop and people tabs, and the `MetaDetailsContent`
      composable moved to `MetaDetailsReturnFocus`, `MetaDetailsBackdrop` and `MetaDetailsContent`. Left over
      800: the `MetaDetailsScreen` composable (867) and `MetaDetailsContent.kt` (one 2,004-line composable), which
      wait for the same device check as the guide. The generated baseline and startup profiles now name the files
      the moved player and details functions live in, so they keep their ahead-of-time compiling.
- [ ] `ui/screens/home/HomeViewModelContinueWatching.kt` (3,614)
      Part done: 486 lines. Next Up, enrichment, metadata and badges, and the loading pipeline moved to
      `HomeViewModelNextUp`, `HomeViewModelCwEnrichment`, `HomeViewModelCwMeta` and `HomeViewModelCwPipeline`, and
      the baseline and startup profiles follow them. Left over 800: `HomeViewModelCwPipeline.kt` is one 945-line
      function, `loadContinueWatchingPipeline`, which needs breaking into steps.
- [x] `livetv/sports/SportsRepository.kt` (3,507)
      Done: 809 lines. Its methods moved, unchanged, to `internal fun SportsRepository.…` extensions in eight files
      beside it (updates, fetch and saved data, matching, scores and tables, settings, games, events, lifecycle). The
      fields stay in the class; private ones those files use are internal now. `activeLeagues`, `dayStart`,
      `requiredDuringPlayback` and `runMatch` stay members (tests mock or call them); two tests that reached the last
      two by reflection now call them directly, and one mock names its fixture's `videos` explicitly, since the
      repository's own `videos` is visible to it now.
- [x] `core/server/AddonWebPage.kt` (3,468)
      Done: 257 lines. Its styles (two files) and script (four files, by part of the page) moved word for word
      into constants and `AddonWebPageValues` extensions beside it; the script's values (strings, the three
      "allow" flags, tabs) come from that class under the same names. The page it builds is unchanged: the
      parts put back into the template give the old template text exactly.
- [ ] `MainActivity.kt` (3,347)
- [ ] `ui/screens/detail/MetaDetailsViewModel.kt` (3,290)
- [ ] `livetv/player/LiveTvPlaybackController.kt` (3,274)
- [ ] `ui/screens/player/PlayerRuntimeControllerInitialization.kt` (3,185)
- [ ] `livetv/sports/SportsScreen.kt` (3,009)
- [ ] `data/repository/TraktProgressService.kt` (2,961)
- [ ] `ui/screens/stream/StreamScreenViewModel.kt` (2,847)
- [ ] `ui/screens/profile/ProfileSelectionScreen.kt` (2,821)
- [ ] `ui/navigation/NuvioNavHost.kt` (2,750)
- [ ] `ui/screens/player/PlayerRuntimeControllerStreams.kt` (2,609)
- [ ] `ui/screens/player/PlayerRuntimeControllerPlaybackEvents.kt` (2,607)
- [ ] `livetv/ui/LiveTvPlayerScreen.kt` (2,543)
- [ ] `livetv/data/LiveTvPreferences.kt` (2,541)
- [ ] `ui/screens/player/SubtitleSelectionOverlay.kt` (2,506)
- [ ] `data/local/PlayerSettingsDataStore.kt` (2,433)
- [ ] `ui/screens/player/autosync/AutoSyncTimelineRetime.kt` (2,365)
- [ ] `ui/screens/player/PlayerRuntimeControllerTracks.kt` (2,205)
- [ ] `ui/screens/player/autosync/AutomaticSubtitleSync.kt` (2,203)
- [ ] `livetv/ui/LiveTvViewModel.kt` (2,197)
- [ ] `livetv/sports/SportsFeeds.kt` (2,140)
- [ ] `livetv/calendar/CalendarScreen.kt` (2,059)
- [ ] `livetv/sports/SportsMatcher.kt` (2,006)
- [ ] `youtube/YouTubeScreen.kt` (1,955)
- [ ] `ui/screens/stream/StreamScreen.kt` (1,952)
- [ ] `ui/screens/player/ParallelRangeDataSource.kt` (1,870)
- [ ] `core/tmdb/TmdbMetadataService.kt` (1,865)
- [ ] `com/music/bitchord/data/innertube/InnertubeParser.kt` (1,839)
- [ ] `ui/screens/addon/AddonManagerScreen.kt` (1,820)
- [ ] `ui/screens/player/autosync/EmbeddedSubtitleTimelineLoader.kt` (1,788)
- [ ] `ui/screens/collection/FolderDetailViewModel.kt` (1,751)
- [ ] `livetv/data/EpgDatabase.kt` (1,741)
- [ ] `ui/screens/library/LibraryScreen.kt` (1,721)
- [ ] `ui/screens/plugin/PluginScreen.kt` (1,708)
- [ ] `livetv/calendar/CalendarRepository.kt` (1,693)
- [ ] `ui/screens/home/ModernHomeRows.kt` (1,666)
- [ ] `youtube/YouTubeViewModel.kt` (1,650)
- [ ] `livetv/ondemand/OnDemandDatabase.kt` (1,650)
- [ ] `core/player/FrameRateUtils.kt` (1,648)
- [ ] `ui/screens/settings/DebridSettingsScreen.kt` (1,647)
- [ ] `ui/screens/search/SearchScreen.kt` (1,597)
- [ ] `ui/components/ContinueWatchingSection.kt` (1,585)
- [ ] `core/player/ExternalPlaybackTracker.kt` (1,542)
- [ ] `music/MusicLibraryScreen.kt` (1,515)
- [ ] Then the files between 800 and 1,500 lines (list made when the ones above are done)
- [ ] Launcher files already past 800: `ui/screens/settings/ButtonCaptureDialog.kt` (1,197), `livetv/lists/ListChannels.kt` (1,020)

## Step 6: Front end and UI

Each item is checked on the TV emulator against the Step 3 screenshots, and on a phone for the screens Mobile covers.

- [ ] D-pad focus on every screen: no dead ends, focus visible, Back returns focus where it came from, Home goes to the top.
- [ ] Unnecessary redraws: Compose compiler reports (`compose_stability_config.conf` exists) and Layout Inspector recomposition counts on Home, the guide and the player.
- [ ] One set of theme tokens: colours, spacing, corner radius and type from `ui/theme`, not literals in screens.
- [ ] One look for panels and dialogs (`LauncherPanel` and the settings cards): same paddings, titles, focus style.
- [ ] Text: hard-coded strings moved into string resources; truncation and marquee consistent.
- [ ] Accessibility: content descriptions on icon-only buttons; TalkBack reads the main screens.
- [ ] Sizes: 720p, 1080p and 4K TVs, overscan-safe margins, phone portrait and landscape.
- [ ] Loading, empty and error states on every screen that loads data.

## Step 7: Repo hygiene

- [ ] Root Markdown files (`ACCESSIBILITY_HANDOVER`, `BUILT_IN_USENET`, `CONTROLS`, `MUSIC-PORTING`,
      `MUSIC_RELEASE_NOTES`, `STREAM_FALLBACK`, `TEST_NOTES`, ...): move the ones still useful into `docs/`, delete the rest.
- [ ] Workflows nothing uses anymore (check each one's last run first).
- [ ] `docs/INDEX.md` and `docs/MAP.md` match the final layout.
- [ ] Root folders that aren't part of the build (`org/`, `tools/`, `design/`, `nuvio-livetv.patch`, ...): keep, move or delete.

## Step 8: Build speed

A Kotlin compile of the app takes about 9.5 minutes on a 4-core machine: the whole app is one Gradle module, and
several native libraries build from source. The first six items can start any time after Step 3; the module
split comes after Step 5, whose file splits show where the module boundaries are.

- [x] Measure: `--profile` or a build scan of `assembleFullDebug`, so the slowest tasks are known before changing anything.
      Dec 9, 4 cores: of a one-line change's 197 s, lint-vital took 161 s, KSP 22 s, packaging 16 s, Kotlin 10 s. A
      no-change build reruns the CMake tasks, but they take 0.06 s each. Configuration takes about 1 s.
- [x] `gradle.properties`: turn on `org.gradle.caching`, `org.gradle.parallel` and `org.gradle.configuration-cache`, fixing any script or plugin the configuration cache rejects.
      Caching and parallel on (`7ba44e7`). The configuration cache stays off: configuration takes about 1 s, and
      `native/dvr` and `native/usenet`'s `android.gradle.kts` call `project.exec` and script values from task actions.
- [x] Debug builds skip lint-vital outside CI (`4201cb6`): debug builds aren't debuggable, so Android ran release
      lint on them. The PR build (CI) and release builds keep it. This also ended the "Java heap space" failure below.
- [x] vpn-android's OpenVPN library builds for ARM only (`a8bfe01`), like its x86 Go builds already.
- [x] `clean` also clears `vpn-android/.cxx` (`ea58cb9`): after a clean, its CMake state pointed at deleted OpenVPN
      sources, ran git in the empty folder, reached this repository and failed.
- [x] A fast developer variant: arm64-v8a only, no minify or resource shrinking, no baseline profile. Documented as the one to build while working.
      `assembleFullDebug -PdevAbi=arm64-v8a` (or `armeabi-v7a` for a box with 32-bit Android) is the one to build
      while working: one APK with that ABI's native code, nothing native compiled for the other. Debug builds already
      had no minify and no baseline profile. Gain is small: a one-line code change takes 110 s against 124 s (Dec 9,
      no build cache), and a clean build is no quicker (12.6 min), since its native work ran alongside the Kotlin
      compile. Lint-vital is now skipped in the library modules' debug builds too (youtubeapi alone was 37 s).
- [x] Native libraries (DVR, Usenet, OpenVPN and its Go engine, FFmpeg downmix, J2V8, libdovi): build once per version and reuse the `.so` files, instead of rebuilding them in every build.
      Measured Dec 9 (clean build profile): they're already reused between builds. Comskip takes 4.3 s and the Go
      tunnel 3.8 s per ABI (Go keeps its own cache); the app's CMake under 1 s; FFmpeg downmix isn't built without
      its FFmpeg paths; J2V8 is prebuilt; Usenet is off. Only OpenVPN costs anything: 111 s per ABI, and only after a
      `clean` (CMake keeps it in `.cxx`). Android's CMake tasks can't go in Gradle's build cache, and committing the
      `.so` files isn't worth it for that, so nothing changed here.
- [x] Release build: 13.6 min on 1.2.5, 32.5 min on 1.3.0 (full flavor, 5 GB heap). Profile `assembleFullRelease`,
      find which tasks grew (R8, or garbage collection at the 5 GB heap), and fix what it shows.
      Dec 9, 4 cores, the release workflow's settings: 23.0 min now, from this step's earlier changes (OpenVPN for ARM
      only). Of its task time, R8 took 720 s, the app's lint-vital 520 s, Kotlin 364 s, OpenVPN 133 s. Rerunning only
      R8 and lint: 654 s together, 643 s with lint in its own process (`android.experimental.runLintInProcess=false`,
      not worth its extra 4 GB), 505 s for R8 alone. R8 uses all four cores (86% busy), so about 8.5 min is its floor
      for this much code; its thread pool already matches the core count. What's left: Kotlin waits for the module
      split; R8 shrinks only with less code or narrower keep rules (`kotlin.**`, `io.ktor.**`, Jackson and others
      are kept whole), which needs testing on a TV; skipping lint-vital in release builds would save about 2.3 min,
      but it's the release's last check for fatal errors: kept (decided Dec 9).
- [x] CI: cache the NDK and CMake, Gradle's build cache and Robolectric's Android jars between runs; review the release build's `--no-daemon` and `--max-workers=2`.
      The build workflows share `.github/actions/android-setup`: Java, `setup-gradle` (downloads and the build cache;
      every run but a pull request saves it, since builds run from branches other than dev), Go with its caches
      (only `release.yml` had them, and its build didn't use them: vpn-android reads `GOCACHE` and `GOMODCACHE`), and the NDK and CMake kept with `actions/cache`, so sdkmanager runs on a miss only.
      Robolectric's jars need no cache: CI runs only the updater tests, and none of them uses Robolectric. The release
      build keeps `--no-daemon` and `--max-workers=2`: they hold its memory to the runner's (the 5 GB heap and swap step).
- [x] Turn off Android build features nothing uses (AIDL, RenderScript, shaders, BuildConfig in modules that don't read it).
      BuildConfig is off in `youtubeapi` and `mediaserviceinterfaces`, which never read it (`sharedutils` does, and
      keeps it). AIDL, RenderScript and shaders were already off: Android Gradle Plugin 8 turns them off by default.
- [ ] Feature modules: split `app` into modules (`livetv`, `player`, `music`, `youtube`, `launcher`, shared `core` and `ui`), so a change recompiles only its module and modules compile in parallel.

## Step 9: Finding and reusing code

Small files, a map of the whole app and a catalog of shared helpers let people and Claude find and reuse code
without reading whole files. Most of the saving comes from Step 5's file splits: a 5,700-line file costs about
70k tokens to read, an 800-line one about 10k.

- [ ] Extend `docs/MAP.md` to the whole app: one section per package, each file with its main declarations (`scripts/gen_map.py` lists only launcher files today).
- [ ] A short `CLAUDE.md` in the large packages (`livetv/`, `ui/screens/player/`, `music/`, `youtube/`): what lives where and which helpers to use. Claude Code reads it when working in that folder.
- [ ] A catalog of shared helpers and UI components (`ui/components`, `ui/util`, `ui/theme`, `core/network`, `core/util`), one line each, in `docs/`. Helpers merged in Step 5 go into it.
- [ ] `CLAUDE.md` points to the catalog: check it before writing a new helper or component.
- [ ] A check that fails when a file goes past 800 lines, so the splits from Step 5 stay split.
- [ ] A per-module check that compiles and tests only what changed (needs Step 8's modules). Until then, `scripts/launcher_quick_check.sh` compiles the whole app.

---

## Exceptions

Files allowed over 800 lines, and dead-code reports deliberately kept, with the reason:

| What | Why |
|---|---|
| `com/k2fsa/sherpa/onnx/*` | Vendored sherpa-onnx API; must match the downloaded library version |

## Found along the way

Problems noticed while working on another item. Add a line; whoever takes it moves it into the right step.

**Seen on a device, cause not found yet** (Dec 9; need a logcat of the repro):

- [ ] Sports → game → full player: Back to hide the info bar, then Back again, returns to the game page with
      the side menu open (a further Back reaches Sports with it still open). Waiting for the bar to go away
      first, then Back, works. Ruled out: the player's Back branches all set `longPressBackHeld`, and the
      route change collapses a menu already open, so something opens it after Sports is back.
- [ ] Same path: the game page's mini player stays black after coming back from the full player.

**Unit tests that already fail** (on `dev` and `1.2.5` before the merge too):

- [x] `CatalogOrderViewModelTest` (5): positions off by one since the Apps row is listed among the collections. Fixed on `1.3.0-npi`.
- [x] `CurioEngineTest`, `CurioFilterTest`, `CurioMoodShelfTest` (5): gone with Curio in the move.
- [x] `LauncherManifestTest` (3): reads only `src/main/AndroidManifest.xml`; the HOME filter and accessibility service are in `src/launcher/AndroidManifest.xml`. Fixed on `1.3.0-npi`.
- [x] `SettingsCatalogTest` (1): doesn't expect the Curio settings category Nuvio One added in beta.5.1. Fixed on `1.3.0-npi`.
- [x] `LiveTvImportProgressPreferencesTest` (3), `MdbListLibraryServiceTest` (2), `RecordingNameTest` (1): pass after the move.
- [x] `TraktAuthServiceTest` (2): the refresh tests need `TRAKT_CLIENT_ID` (Trakt's public app ID) set at build time; without it the service skips the refresh. The tests now spy the service and report the credentials as present (`9ba5205`). Sign-in uses PKCE, so no client secret is needed; the release workflow no longer requires one (`8165c5a`).
- [x] `LiveTvPlaylistStreamingTest` (1): `LiveTvRepository.channels` adds the list channels through `stateIn` on the IO
      scope, so `channels.value` lags a moment behind a rebuild. The test now waits until it equals the built rows
      (`df94c69`). The code is fine: every other reader of `channels.value` acts on a user action or a timer.
- [x] Tests that NuvioPlusIPTV 1.2.0-beta.4.3 left behind its own code, fixed in the tests (Dec 9):
      `AfrPreflightPolicyTest` (1, its timeouts are now 4 s and 6 s, `bf1ffd5`), `LiveTvDecoderRecoveryTest` (1, the
      mocked `Context` gives `ChannelAudioSync` its preferences, `3a35d70`), `LocalTsPlaylistTrackerTest` (3, unwraps
      `AudioDelayMediaSource`, `fb13b92`), `ContinuousTsMediaSourceTest` (1, preferences and unwrap, `4770a3e`), `SportsParserReuseTest`
      (1, possession now shows only while the game reads "In Progress", `d0d44a4`), `SubtitleCredentialScopeTest` (1,
      `executeSubtitleRequest` goes through `VpnHttpClient.wrap`, stubbed as in `EmbeddedSubtitleTimelineLoaderTest`,
      `0985d6e`).
- [x] `SearchViewModelSuggestionsTest` (1, "clearing the field retires the suggestions and the submitted query"):
      NuvioPlusIPTV's code, not the test. `SearchViewModel.onQueryChanged` took any change to an empty query for a
      recomposition artifact, so the Clear button emptied the text but kept the old results. `QueryChanged` now
      carries `cleared`, set only by the Clear button (`8f033d3`).
- [x] Failed in NuvioPlusIPTV 1.2.0-beta.4.3's own code too, fixed in the tests: `OnDemandHomeViewModelTest` (11
      timed out: unit tests run without the app's resources, so the playlist chooser's `getString` threw and Home never
      published; the fixture's Application now answers it, `5e50c84`), `AutoSyncReliabilityAndEdgeCasesTest` (7: subtitle
      loads go through `VpnHttpClient.wrap`, which refuses calls without the VPN layer; the shared `VpnPassThroughRule`
      hands them straight through, `faed959`).
- [ ] Robolectric tests (`BadStreamLinksAutoPlayTest`, `PlaybackLinkCheckTest`, `PlaybackImageCacheTest`) need its Android jars from Maven Central; on a throttled machine they fail before running. Cache them in CI.

**Build** (for Step 8):

- [ ] `app/src/androidTest` doesn't compile, in Nuvio One 1.2.0-beta.5.2 as well: tests for classes that aren't
      there (`CollectionCoverNetworkClient`, the Usenet ones) and `TrackingSettingsOverviewTest` calling old
      parameters. Fix or delete them so device tests can run.

- [x] An incremental debug build after any code change fails in `packageFullDebug` with "Java heap space" at
      `gradle.properties`' 6 GB heap; it passes at 8 GB. A clean build packages fine. Passes at 6 GB since debug
      builds skip lint-vital (`4201cb6`).
- [x] A debug build with no change still runs 22 tasks: both CMake builds every time (`app` and `vpn-android`,
      which also builds x86 and x86_64 in debug though we ship neither), dex merge, art profile, lint-vital and packaging.
      Measured Dec 9: the CMake reruns take 0.06 s each; lint-vital is skipped and x86 dropped (see Step 8).
- [ ] The full release build's daemon was killed (out of memory) with an 8 GB Gradle heap plus the 6 GB Kotlin
      daemon on a 15 GB machine without swap. The release workflow adds 8 GB of swap for this.

- [ ] Two OkHttp versions: `response.body` is nullable in one compile and not in the other, so the compiler
      flags safe calls that the other build needs (`PlayerMediaSourceFactory`, `PlayerRuntimeControllerSubtitleTiming`).

**Dead code** (for its package pass):

- [ ] **Decision: Usenet.** Nuvio One ships a Usenet engine (`native/usenet`), but its Kotlin side never came over;
      `app/launcher.gradle` leaves the engine out until `core/usenet` appears in `src/main`, which only a merge would
      have brought. As a hard fork, either copy Usenet's Kotlin side over by hand, or remove `native/usenet`, that
      Gradle switch, the two Usenet tests in `app/src/androidTest` (they use card classes that don't exist) and
      the 384 Usenet strings and 4 plurals.

- [ ] **Decision: YouTube Music play reporting.** `Innertube.playbackTracking`, `pingPlayback`, `pingWatchtime`,
      `pingAtr` and `newCpn` register a play in the account's YouTube Music history, and nothing calls them, so
      plays on the TV never reach it. `Innertube.adoptSessionScope` (which Google account in the sign-in cookie
      requests act as) has no caller either. Wire them up, or remove them.

- [ ] WeTrakr sign-in: `ExtraTrackersViewModel.onWeTrakrOpened` is the only caller of
      `WeTrakrAccount.resumePolling`, and nothing calls it, so a pending sign-in may not resume polling when
      the screen is reopened. Wire it to the screen opening, or remove both. Also
      `WeTrakrWrites.currentStatus` (a title's status on your WeTrakr lists, read from the synced copy) has no
      caller, nor at the merge.

- [ ] Live TV, three things with nothing wired to them: the guide's channel menu takes an `onSearch` that
      opens Nuvio search limited to live channels (`LiveTvSearchBridge.GUIDE`), but the menu has no Search
      item; `LiveTvSettingsViewModel.restoreFromFile` (restore a backup from a .json file) has no caller; and
      `LiveTvViewModel.rememberPriority` (which channels to fill in first next time) has no caller. Wire each
      up, or remove it.

- [ ] Classic Home trailer previews: `ContentCard` takes `onRequestTrailerPreview` (Classic Home and the folder
      screen pass it down) and has a 140 ms focus debounce for it, but never calls it, so focusing a card there
      may never ask for a preview. Modern Home asks on its own. Wire it to card focus, or remove both.

- [ ] Two data paths with nothing on the other end: `WatchProgressRepository.observeOptimisticContinueWatchingUpdates`
      (three places emit a just-watched item so Continue Watching can update at once, and nothing collects it),
      and the library logo backfill (`LibraryRepositoryImpl.hydrateLibraryLogos`, its `hydratedLogoIds` and
      `LibraryPreferences.updateLogo`), which nothing calls. Neither had a caller at the merge either. Wire them up, or remove them.

- [ ] Network folder pieces with nothing hooked up (none had a caller at the merge either):
      `NetworkFolderStore.bindSync` keeps the recordings network folder in step with the synced copy across
      devices; `SmbClient.listShares` lists a server's shares "so the setup dialog can offer them";
      `SmbClient.downloadTree` and `sizeOfTree` copy a recording folder down from the share. Wire them up, or
      remove them.

- [ ] Multiview pane show times: `MultiviewPane` takes `now` and `use24h` (the screen passes its minute clock
      and the 24-hour setting, "for the panes' on now and progress"), and `multiviewShowTimes` formats a show's
      times, but the pane's label shows only the title and nothing calls `multiviewShowTimes` (nor at the
      merge). Wire the times and progress into the pane label, or remove them.

- [ ] Calendar channel picker label: `ChannelPicker` takes `label` ("a channel's name, with its group when
      another of yours has the same name") and both callers pass `CalendarRepository.channelLabel`, but each
      option is drawn with `h.channelName`, so two channels with the same name look alike. Use `label(h)`
      there (a one-word fix), or drop the parameter.

- [ ] Realtime sync pulls: `StartupSyncService.requestRealtimeSurfacePull` pulls one surface (addons, plugins,
      library, watch progress, watched items, profiles) when told another device changed it, and nothing calls
      it (nor at the merge), so changes arrive only at the usual startup and periodic syncs. Wire it to a
      realtime subscription, or remove it and what only it reaches (such as `pullRealtimeAddons`).

- [ ] Downloads, hold OK on an episode: the downloads dialog passes `onLongClick = { onDelete(episode) }` to
      `DownloadEpisodeRow`, which never uses it, so holding OK on an episode does not delete it. Hook it to the
      row's long press, or drop it.

- [ ] Profile PIN badge: `ProfileGrid` takes `profilePinEnabled` (which profiles have a PIN) and the profile
      screen passes it down, but the grid never draws anything from it, so PIN-protected profiles look like any
      other until picked. Draw a lock on them, or drop the parameter.

- [ ] Parental locks with no way in: `LiveTvSettings.lockLogins` has no setting, so `loginsLocked`, `hideLogins`
      and `unlockLogins` never apply; and nothing calls `unlockAdult` or `adultLocked`, so On Demand adult content
      locked by "Lock adult content" can only be opened group by group. Add the setting and the Adult unlock, or
      remove them.

- [ ] List channels: `ListChannelSettings.setTorboxDownloads` has no switch, so Torbox downloads for list channels
      are always on; and nothing calls `takePendingTorrentChannel` or `clearPendingTorrentChannel`, so the channel a
      torrent was started for is recorded but never read. Add the switch and wire the hand-off, or remove them.

- [ ] Sync-code screens: `SyncCodeGenerateScreen` and `SyncCodeClaimScreen` (with `AccountViewModel`'s
      `generateSyncCode`, `getSyncCode` and `claimSyncCode`) are complete, and `Screen` declares their routes, but no
      route is registered and nothing opens them (nor at the merge). Wire them into Account, or remove them.

- [ ] VPN recovery: `MultiviewPlaybackSession` and `SportsProbeHost` listen for `VpnPlaybackProtection`'s
      connection-recovered events, but nothing calls `connectionRecovered()` (nor at the merge), so they never fire.
      Call it where the tunnel carries traffic again, or remove the listeners.

- [ ] VPN home bypass: `NetworkFolderStore` saves the recordings folder's host with `VpnHomeBypass.set` so the
      Full app VPN reaches it directly, but nothing reads `VpnHomeBypass.hosts` (its own comment says the routing
      is not wired yet). Exclude those hosts from the Full app tunnel, or remove both.

- [ ] Folder scroll-to-top: `FolderDetailScreen` scrolls to the top when `FolderDetailViewModel.scrollToTopTrigger`
      changes, but nothing calls `scrollToTop()` (nor at the merge). Wire it (for example to Back), or remove both.

- [ ] **Decision: On Demand pieces with nothing hooked up** (none had a caller at the merge either; their callers,
      where there were any, sat in files nothing referenced, deleted in `774d3c0`). Check each on a device first:
      - Tidy View genres: `OnDemandRepository.startGenreFill`, `OnDemandViewModel.toggleGenres`,
        `OnDemandDatabase.needsTidyGenres`, `tagTidyGenres`, `replaceGenreFile`, `TidyGenres.fromTmdbIds`. Does
        Tidy View's Genres collection fill?
      - A second Downloads page, `PlaylistDownloadsScreen` ("laid out like Recordings"), with no route; the app
        opens `ui/screens/downloads/VodDownloadsScreen`. Also `rememberMatchedDownloadAction`,
        `rememberCatalogDownloadAction`, `canDownloadCatalogStream`, `VodDownloads.playbackUri`.
      - Fix match and Fix poster: `OnDemandViewModel.pinned` ("the title picked with Fix match… always wins")
        and `posterFixFor`. Does a Fix match pick stick?
      - Trailers and TMDB look-ups on On Demand cards: `OnDemandHomeScreen`'s `trailers` parameter (its
        `audioUrls`, `requestById`, `requestItem`), `OnDemandViewModel.matchedMeta`, `OnDemandHome.tmdbLookupId`,
        `OnDemandRepository.tmdbFacts`.
      - Smaller: `currentSort` (for the Sort button), `allCategories` (Manage visibility), `selectKind`,
        `OnDemandRepository.awaitContentCheck`.

- [ ] `core/curio`: `CurioStore.markPrompted`, `isPromptDue`, `react`'s `promptKey` and the stored `prompted`
      list have no caller (the deleted "How was it?" card never called them either). The list is saved and
      synced, so remove it with care.

**From newell00's scan of the Nuvio One code:**

- [ ] Private details in info logs: SMB share hosts and paths, bad-link keys, Curio title lookups.
- [ ] `NuvioNavHost` `onPlayDownload` uses `CoroutineScope(Dispatchers.Main).launch` outside any lifecycle, so a double press opens the player twice.
- [ ] Duplicated helpers: five byte-size formatters, three sha1, two `countryOf`.
- [ ] Regexes rebuilt on every call in `AddonChannels.cleanName`, `ChannelNameTags` and `RugbyLive`.
- [ ] Sports: if Back still misbehaves with the hold-OK fix in, look at `SportsLaunch.dropReturn()`, which clears "Back returns to Sports" when the guide is disposed more than 5 seconds after opening.

**Bugs reported** (seen on a device):

- [x] Sports, every tab (My Sports for one): holding OK on a tile opens its details page, then releasing OK also
      selects whatever is highlighted. The release that ends a hold must not count as a press.
      Fixed: the game page swallows the rest of a press that began before it opened, using the same guard
      as Sports pop-ups (`swallowPressFromBefore`, `SportsPressGuard.kt`). Check on a device.
- [ ] Sports, My Sports: the on-screen player stays black instead of playing the item.
- [x] Sports, game page: Back from full screen returns to the game page but also opens the side menu.
      Fixed: Live TV leaves full screen on Back's key-down and marks the rest of the press to be swallowed,
      but the older side menu cleared that mark on every page change, so the key-up reached the menu's Back
      handler on Sports. A new Back press now clears a leftover mark itself, and the page-change reset is
      gone. Check on a device.

## Log

| Date | Step | What | Commit |
|---|---|---|---|
| 2026-12-09 | 0 | NuvioPlusIPTV 1.2.0-beta.4.3 → 1.2.0-beta.5.1 brought over in one commit: its changes applied three-way on `UPSTREAM_BASE` (66 clashes resolved, no merge history). Kept ours: the remote buttons stay removed (its per-setting sharing entry too), our phone layout, Title Case, our watched-game alert hook beside its own. Taken from it: the Calendar redesign (re-check on a phone), the profile copy dialogs | this commit |
| 2026-12-09 | 8 | Release build profiled: 23.0 min; R8 is the floor (8.5 min, all cores), lint 2.3 min | this commit |
| 2026-12-09 | 8 | Build speed, second pass: developer build (`-PdevAbi`), library lint-vital skipped, unused BuildConfig off, CI caches; native libraries measured | `ce459a6`, `30ca068`, `6a070fa`, this commit |
| 2026-12-09 | 8 | Build speed, first pass: debug builds skip lint-vital, build cache and parallel on, OpenVPN for ARM only, clean fixed | `4201cb6`, `7ba44e7`, `a8bfe01`, `ea58cb9` |
| 2026-12-09 | 0 | Unit tests green: 30 failures fixed in the tests, and Search's Clear button | `bf1ffd5` … `5e50c84`, `8f033d3` |
| 2026-12-09 | 0 | Move to NuvioPlusIPTV 1.2.0-beta.4.3, keeping the launcher, OneTube and Music | this commit |
| 2026-12-09 | 5 | Large files: AddonWebPage's styles and script moved into six files | this commit |
| 2026-12-09 | 5 | Bug: Back from full screen to a Sports game page no longer opens the side menu | 94d3e8a |
| 2026-12-09 | 5 | Bug: holding OK on a Sports tile no longer also presses the game page's first item | 2c79e26 |
| 2026-12-09 | 5 | Large files: SportsRepository split into eight files by responsibility | 4f8a1be |
| 2026-12-08 | 5 | Large files: Continue Watching split into Next Up, enrichment, metadata and pipeline | 36049a0 |
| 2026-12-08 | 5 | Large files: details screen content, backdrop and return focus in their own files | 0c2d758 |
| 2026-12-08 | 5 | Large files: Live TV settings sync, dialogs and parts in their own files | 83169d8 |
| 2026-12-08 | 5 | Large files: LiveTvRepository split into nine files by responsibility | c8ae7c0 |
| 2026-12-08 | 5 | Large files: player surfaces, controls, indicators and dialogs in their own files | 38c2d92 |
| 2026-12-08 | 5 | Large files: Live TV guide panels, dialogs and rows in their own files | 2d7d79d |
| 2026-12-08 | 5 | Duplicate helpers: one media clock formatter | 28e3d47 |
| 2026-12-08 | 5 | Swallowed errors: add-ons page shows a failed collection save | 8533877 |
| 2026-12-08 | 5 | Scopes: download playback tied to Library, Home Sports clock waits | 5a14cbf |
| 2026-12-08 | 5 | Background work waits while another app is in front; MAP stays launcher-only | d49648a |
| 2026-12-08 | 4 | `LAUNCHER_TOUCHPOINTS.md` deleted | 590f211 |
| 2026-12-08 | 4 | Resources pass | 0db409b |
| 2026-12-08 | 4 | VPN, ffmpeg and baseline profile modules pass | 8f74128 |
| 2026-12-08 | 4 | `mediaservicecore` pass | 73eaf6d |
| 2026-12-08 | 4 | Flavour sources pass | ea7b5f4 |
| 2026-12-08 | 4 | Launcher layer pass | 098fb65 |
| 2026-12-08 | 4 | Root files pass | d4d55dc |
| 2026-12-08 | 4 | small `core/*` packages pass | c8b0f8f |
| 2026-12-08 | 4 | `domain` pass | 7d2b475 |
| 2026-12-08 | 4 | `ui/navigation`, `theme`, `util`, `scale`, `membership`, `ui/screens/cast`, `ambient` pass | 241daec |
| 2026-12-08 | 4 | `livetv/sync`, `thumbs`, `lists`, `stalker`, `nuvio/stalker` and small `livetv/*` pass | a29343c |
| 2026-12-08 | 4 | `core/tmdb`, `ui/screens/tmdb`, `core/trakt`, `core/tracking` pass | aa8c609 |
| 2026-12-08 | 4 | `core/debrid`, `cloud`, `torrent`, `downloads`, `ui/screens/downloads` pass | 358e147 |
| 2026-12-08 | 4 | `ui/screens/curio`, `core/curio`, `core/recommendations` pass | ebcc52c |
| 2026-12-08 | 4 | `ui/screens/account`, `profile`, `party`, `core/party` pass | c658bd7 |
| 2026-12-08 | 4 | `ui/screens/addon`, `plugin`, `core/plugin` pass | 7fcceb9 |
| 2026-12-08 | 4 | `ui/screens/stream`, `search`, `library` pass | 9c2cb65 |
| 2026-12-08 | 4 | `core/sync`, `core/auth`, `core/profile` pass | f603f26 |
| 2026-12-08 | 4 | data services pass | 11cc4c1 |
| 2026-12-08 | 4 | `core/server` pass | 6851b57 |
| 2026-12-08 | 4 | `livetv/calendar`, `livetv/home` pass | d8569d5 |
| 2026-12-08 | 4 | `data/mediaserver` pass | 3337e77 |
| 2026-12-08 | 4 | `livetv/player`, `livetv/multiview` pass | c91b81e |
| 2026-12-08 | 4 | `youtube` pass | ed5bb31 |
| 2026-12-08 | 4 | `livetv/record`, `livetv/crash` pass | 9dc52e7 |
| 2026-12-08 | 4 | `ui/screens/collection` pass | 6d8d4e1 |
| 2026-12-08 | 4 | `core/player` pass | f016e33 |
| 2026-12-08 | 4 | `data/local` pass | ca2ab7b |
| 2026-12-08 | 4 | `livetv/ondemand` pass | `37b185d` |
| 2026-12-08 | 4 | `data/repository`, `data/remote`, `data/mapper` pass | `a4e56b2` |
| 2026-12-08 | 4 | `livetv/data` and `livetv/model` pass | `b617cc5` |
| 2026-12-08 | 4 | `ui/components` pass | `24c42f1` |
| 2026-12-08 | 4 | `ui/screens/detail` pass | `0a692bd` |
| 2026-12-08 | 4 | Two Sports bugs recorded | `b5e48ca` |
| 2026-12-08 | 4 | `livetv/ui` pass | `a9c9378` |
| 2026-12-08 | 4 | `ui/screens/home` pass | `14337db` |
| 2026-12-08 | 4 | `livetv/sports` pass | `ac91808` |
| 2026-12-08 | 4 | `music` and `music/bitchord` pass | `4e29de7` |
| 2026-12-08 | 4 | `ui/screens/settings` pass | `cc51a10` |
| 2026-12-08 | 4 | `ui/screens/player`: redundant null checks; item ticked | `af8c8e3` |
| 2026-12-08 | 4 | `ui/screens/player`: unused code removed (detekt, R8 hints) | `3ba24cc` |
| 2026-12-08 | 4 | 702 `Fork:` and `Launcher:` comment markers removed | `74adf3b` |
| 2026-12-08 | 4 | detekt run; 805 unused imports removed | `09e1145` |
| 2026-12-08 | 4 | `LauncherNuvioFixes.kt` split into the code it fixes | `aee2e17` |
| 2026-12-08 | 4 | 1,450 unused strings and plurals (every language), 13 unused images and icons | `702d7c1` |
| 2026-12-08 | 4 | Tool runs; 19 files nothing used, their 6 tests, 43 strings, Spotify phone page | `774d3c0` |
| 2026-12-08 | 3 | Baseline: both flavors build, APK sizes, build times; StrictMode in debug builds | `e47f60b`, `afc1649` |
| 2026-12-08 | 1 | One Curio row in side-menu settings | `6c2eca8` |
| 2026-12-08 | 2 | Hard fork: rules, guard, merge tools, upstream workflows | `c167820` |
| 2026-12-08 | 1 | Merge `dev` into `1.2.5` on Nuvio One 1.2.0-beta.5.2 | `60e168e` |
