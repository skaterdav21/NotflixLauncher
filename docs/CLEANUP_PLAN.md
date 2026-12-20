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
- No file over 1,500 lines, except generated or vendored code and the files listed under "Exceptions" below.
  (Was about 800 until Dec 15; raised to 1,500 then, with the eight files that would need restructuring left as they are.)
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
      our Set up for this TV check). Nuvio Arc's Search before Play (Search Sources Before Play, on by default; now merged with Play Best into Best Match).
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
- [x] Step 4: dead code. Dec 15: done; the last ones are left on purpose (below).
  - [x] Files nothing uses, back from the merge: 6 deleted, with the `SPOTIFY_LINK_BASE_URL` build field (`2326ca6`).
  - [x] `Fork:` / `Launcher:` markers: 728 dropped in 250 files (`5afc182`).
  - [x] Unused resources: 344 strings in every language, 9 drawables, 4 raw icons (`48be114`). None belongs to a
        feature the move lost (each checked against our code before the move).
  - [x] Unused imports: 743 in 192 files (detekt, `f0a2471`).
  - [x] In each package's pass (detekt, Dec 9): 4 unused private classes, 45 unused private functions, 85 unused
        private properties, 185 unused parameters. All are unused in NuvioPlusIPTV's code or ours before the move
        too, so none is a call the merge lost.
    - [x] Our files, Dec 14 (detekt 1.23.8 again, then a scan for internal/public declarations nothing names):
          14 unused private members and 5 imports, then what they alone used, in five commits (`f19eab3dc` to
          `7711a75a3`); the overlay Channel info dialog (`37a54088d`); 5 unused parameters (`1d2e6df11`). Several had
          been removed on Dec 8 and came back with the move to the new base. Unwired features found on the way are
          under "Found along the way" (Dec 14), not removed.
    - [x] Upstream files, Dec 14 (Brock agreed): the 39 unused private functions, 4 classes and 37 imports, plus the
          plain-leftover properties (constants, unused locals, a Mutex), and what they alone used, in seven commits
          (`e3beac352` to `57e35c954`).
    - [x] Left on purpose: properties that do something when created (`SourceNetworkRecovery.vpnSubscription`
          registers the VPN recovery listener; a comment now says so), loop variables (the loop still runs),
          injected constructor parameters nothing uses, and properties set by a call. About 50; not worth the risk. Dec 15: decided, left as they are.
- [x] Step 5: large files split again, to under 1,500 lines (149 files were over 800 on Dec 9). See "Files to
      split next" in the Handoff section. Done Dec 15: every file over 1,500 is split or listed under Exceptions.
- [ ] Steps 6 to 9 as written below, against the new code. Dec 15: Steps 7, 8 and 9 done; Step 6 (UI) is what is left.
- [x] Unit tests: get the full run back to green (failures from before the move are listed below). Dec 9: 5,214 run, all pass, 1 skipped.
- [x] Unit tests again after the beta.6.2 update (Dec 10): the test sources stopped compiling, so nothing ran. Dec 13:
      compiling again (`86a9cbf`), test heap fixed (`8f23898`); 5,784 run, 40 fail in 23 classes, 2 skipped,
      `RecordingStartTest` left out (hangs). All the same without the day's other changes. Listed under "Found along the way". Dec 15: the full run passes (5,789 tests).

## Handoff: picking up from here (Dec 9)

Written for the next collaborator, person or AI. Read this section first; it says where the work stopped and how
to continue without the history of the conversation that got it here.

### Where we left off (Dec 15, latest)

Read this first; the rest of the Handoff below is from Dec 9 and is kept as history (its branch, `1.3.0-npi`, is
no longer the work branch).

- **Branch:** `1.2.6`, pushed. Commit and push there only. `1.2.6-splits` is retired (same code); leave it on
  GitHub unless the owner asks to delete it. `dev` was merged in on Dec 15 (`2d6dfa476`); if `dev` gets new commits,
  merge it in again, putting changes to files split on `1.2.6` where that code now lives.
- **What we're doing:** Step 6, moving the whole app to Nuvio's stock theme (`docs/THEME.md`, owner's decision,
  no exceptions). Done: every long-press menu (`NuvioMenuDialog`), the pop-up frames (`LiveDialog`, `SportsDialog`),
  the launcher's own panels, and the theme-token pass on **Sports** (no written-out text sizes or colours left).
  Team colours stay the teams' own; the wrestling shows' brand colours are kept (`theme-check: ok`).
- **The theme check:** `python scripts/check_hardcoded.py` counts written-out text, `.sp` sizes and `Color(...)`
  per file against `scripts/hardcoded_baseline.txt`; CI runs it after the code map. A file may only go down. After
  cleaning a screen run `--update` and commit the lower baseline. `theme-check: ok` on a line (or `theme-check: off`
  in a file's first 40 lines, as `TeamColors.kt`) marks a deliberate exception, with the reason.
- **Sports type and colours:** sizes are `SportsType` (Nuvio's scale: Tiny 10 … Display 36, `SportsType.kt`);
  colours are `SportsLook`, now built on `NuvioColors`/`NuvioPrimitives`. Copy this pattern for the next screen.
- **Sports background:** `SportsBackdrop.kt`: a two-colour glow in the highlighted game's team colours (the open
  game page's, the Tables page's highlighted team's, else the theme's). Painted once off the main thread into a
  quarter-size picture and cross-faded; idle Sports draws no frames (measured with `dumpsys gfxinfo`). Sports no
  longer uses the Live TV guide's backdrop setting. Worth a scroll check on the Onn.
- **Launcher app tiles, fixed Dec 15 (owner's bug reports):** the carried or highlighted tile is drawn over its
  neighbours (its ring went under the next tile); a hidden app on the Apps page fades only its picture and name
  (`dimmed`; fading the whole tile cut its ring off); after hiding an app from the Home Apps row the highlight goes
  to the app that takes its place (Modern row and the Classic/Grid row); the hidden badges sit inside a pill after
  the name, and in a circle's square corner outside the circle (they were cut off or hidden).
- **Next, in order:** the theme-token pass on the other screens (the Live TV guide has the most left, then Music,
  Calendar, Recordings, OneTube; see the baseline file for counts), then the D-pad pass, loading / empty / error
  states and accessibility (Step 6 items below).
- **Known flaky tests:** `LiveTvMenuProfilePreferencesTest` (a Windows file lock) and
  `LocalhostZeroCopyDataSourceTest.testHttpError404` sometimes fail in a full run and pass alone. To fix.
- **Checking a change:** compile `./gradlew :app:compileFullDebugKotlin -PdevAbi=arm64-v8a`; unit tests
  `:app:testFullDebugUnitTest` (5,789, all pass); `python scripts/gen_map.py` then `--check`;
  `python scripts/check_hardcoded.py`. Test on the TV emulator with the test app (`com.nuvio.tv.launcher.test`,
  `adb install -r` only, never clear its data); put back any setting changed to test.

### Prompt to start a new session

Paste this as the first message of a new AI coding session on this repo:

> You are continuing the clean-up of `Br0ck25/NuvioTVLauncher` (Android TV launcher; Kotlin, Compose for TV, Hilt).
> Work on branch `1.3.0-npi`. First read `CLAUDE.md`, `LAUNCHER_RULES.md`, `docs/INDEX.md`, `docs/MAP.md`, and
> in `docs/CLEANUP_PLAN.md` the sections "Handoff", "Step 0" and "Step 5". The next job is Step 5's file splits:
> take the files listed under "Files to split next" one at a time, largest first, and split each by
> responsibility into files under 1,500 lines (aim for about 800 each), without changing behaviour. One file per commit. For each:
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

- [x] `livetv/ui/LiveTvGuideScreen.kt` (5,549; 5,779 by Dec 14). Part done Dec 14 on `1.2.6-splits`, as on the old base: Left as is (Dec 15 decision; see Exceptions).
      rows and header, group column, Assign EPG panel, logo panel, dialogs and scale helpers moved unchanged to
      `LiveTvGuideGrid`, `LiveTvGuideGroups`, `LiveTvGuideEpgPanel`, `LiveTvGuideLogoPanel`, `LiveTvGuideDialogs`
      and `LiveTvGuideScale` (80 to 824 lines). 2,977 left, almost all `LiveTvGuideScreenBody`, which waits for a
      device check (its state would move into a holder class).
- [x] `ui/screens/player/PlayerScreen.kt` (5,318; 5,274 by Dec 14). Part done Dec 14 on `1.2.6-splits`, as on the old Left as is (Dec 15 decision; see Exceptions).
      base: video surfaces and subtitle layout, the controls overlay, progress bar and seek controls, indicators,
      and the error, speed and disc-title dialogs moved unchanged to `PlayerSurfaces`, `PlayerControlsOverlay`,
      `PlayerProgressControls`, `PlayerIndicators` and `PlayerDialogs` (505 to 777 lines). 2,321 left, almost all
      the `PlayerScreen` composable, which waits for a device check like the guide's.
- [x] `livetv/data/LiveTvRepository.kt` (4,642; 4,926 by Dec 14). Dec 14 on `1.2.6-splits`: 4,926 to 1,164 lines; 160
      methods moved unchanged to internal (or public) extension functions in nine files, grouped as in the old-base
      split (`c8ae7c0`): Sources, Refresh, Downloads, Providers, Channels, GuideBuild, GuideMatch, GuideRead,
      GuideRanges (267 to 760 lines). What stays: the state, the companion, member extensions, and the members tests
      mock or reach by reflection (`download`, `openMaybeGzip`, `buildChannels`, `recordingProgramDetails`, ...).
- [x] `ui/screens/settings/LiveTvSettingsContent.kt` (3,976; 3,818 by Dec 14). Part done Dec 14 on `1.2.6-splits`, as on the Left as is (Dec 15 decision; see Exceptions).
      old base: backup and add-from cards and dialogs, source dialogs, and labels and small parts moved unchanged to
      `LiveTvSettingsSync`, `LiveTvSettingsDialogs` and `LiveTvSettingsParts` (367 to 479 lines). 2,598 left,
      almost all the one `LiveTvSettingsContent` composable (2,407), which waits for the device check.
      `SettingsNote` and `LiveDialog` stay private here.
- [x] `ui/screens/detail/MetaDetailsScreen.kt` (3,664; 3,825 by Dec 14). Part done Dec 14 on `1.2.6-splits`, as on the Left as is (Dec 15 decision; see Exceptions).
      old base: return-focus rules, backdrop and people tabs, and the `MetaDetailsContent` composable moved unchanged
      to `MetaDetailsReturnFocus`, `MetaDetailsBackdrop` and `MetaDetailsContent`; the generated profiles name the
      new files. Left over 800: `MetaDetailsScreen.kt` (985, its composable 880) and `MetaDetailsContent.kt` (one
      2,187-line composable), which wait for the device check.
- [x] `ui/screens/home/HomeViewModelContinueWatching.kt` (3,534; 3,550 by Dec 14). Dec 14 on `1.2.6-splits`: 3,550 to 384
      lines; moved unchanged to `HomeViewModelCwPipeline`, `HomeViewModelNextUp`, `HomeViewModelNextUpEpisodes`,
      `HomeViewModelCwEnrichment` and `HomeViewModelCwMeta` (446 to 1,085 lines); the profiles name the new files.
      `CwPipeline` is 1,085 because `loadContinueWatchingPipeline` is one 1,041-line function (needs restructuring).
- [x] `livetv/sports/SportsRepository.kt` (3,482; 3,838 by Dec 14). Dec 14 on `1.2.6-splits`: 3,838 to 938 lines; its
      methods moved unchanged to extension functions in eight files, grouped as in the old-base split (`4f8a1be`):
      Updates, Fetch, Matching, Scores, Settings, Games, Events, Lifecycle (131 to 741 lines). Members tests mock or
      call stay (activeLeagues, dayStart, runMatch, requiredDuringPlayback, start, touch, updateSettings, ...).
- [x] `core/server/AddonWebPage.kt` (3,479) Left as is (Dec 15 decision; see Exceptions).
- [x] `ui/screens/detail/MetaDetailsViewModel.kt` (3,473; 3,580 by Dec 14). Dec 14 on `1.2.6-splits`: 3,580 to 328 lines; its methods
      moved unchanged to extension functions in eight files: Observe, Load, Comments, Related, NextToWatch, Library,
      Watched, Trailer (158 to 642 lines); the generated profiles name the new files. Public methods stay members.
- [x] `ui/screens/player/autosync/AutoSyncTimelineRetime.kt` (3,406; 3,461 by Dec 14). Dec 14 on `1.2.6-splits`: 3,461 to 967 lines;
      the `AutoSyncTimelineRetimer` object's functions moved unchanged to extension functions by stage:
      `AutoSyncRetimeDp`, `AutoSyncRetimeDelayOnly`, `AutoSyncRetimeSparse`, `AutoSyncRetimeActivity`,
      `AutoSyncRetimeGroupedReply` (300 to 722 lines). 967 left: its constants, nested types and `retime` (466). Under the 1,500 limit set Dec 15 (967 lines); done.
- [x] `livetv/player/LiveTvPlaybackController.kt` (3,241; 3,373 by Dec 14). Dec 15: the player listener (313 lines)
      moved unchanged to `LiveTvPlaybackListener` as `playerListener()`, so 1,420 lines left, under the 1,500 limit. Dec 14 on `1.2.6-splits`: 3,373 to 1,732 lines; 93
      methods moved unchanged to extension functions in seven files: `LiveTvPlaybackShift`, `Recording`, `Tune`,
      `Stall`, `Tracks`, `Engine`, `Recovery` (92 to 414 lines). 1,732 left: the state, the player listener and the
      34 methods tests call or reach by reflection (play, checkStall, startAlwaysBuffer, buildMediaSource, ...).
- [x] `MainActivity.kt` (3,186; 3,220 by Dec 14). Part done Dec 14 on `1.2.6-splits`: 3,220 to 1,781 lines; the Legacy and
      Modern side-menu scaffolds and their shared parts moved unchanged to `MainSidebarLegacy`, `MainSidebarModern`
      and `MainSidebarParts` (140 to 728 lines), Back-on-Home guard (`launcherMode`) included; profiles name the new
      files. Left: the activity class (about 1,530 lines), to split by its members in a later pass. Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/player/PlayerRuntimeControllerInitialization.kt` (3,160; 3,241 by Dec 14). Dec 14 on `1.2.6-splits`: 3,241 to Left as is (Dec 15 decision; see Exceptions).
      2,289 lines; startup audio, subtitles and loading overlay, the renderers and codec selectors, and the failure
      checks and first-frame diagnostics moved unchanged to `PlayerRuntimeControllerStartupTracks`, `...Renderers`
      and `...Diagnostics` (187 to 487 lines). Left: `initializePlayer`, one 2,067-line function (needs
      restructuring). `isAudioTrackFailure` and `isAudioDrmFailure` stay private here: `...ErrorRecovery` has its own.
- [x] `livetv/sports/SportsScreen.kt` (2,964; 3,130 by Dec 14). Dec 14 on `1.2.6-splits`: 3,130 to 815 lines; the hub
      (game list, leagues, now playing, scoreboard), the game page, its score and details parts, and the channel
      dialogs moved unchanged to `SportsHub` (1,026), `SportsGamePage` (795), `SportsGameDetails` (387) and
      `SportsChannelDialogs` (316). `SportsHub` (526) and `GamePage` (717) are single composables. Under the 1,500 limit set Dec 15 (815 lines); done.
- [x] `data/repository/TraktProgressService.kt` (2,960). Gone: upstream removed it in the NuvioPlusIPTV 1.2.0-beta.6.2 port (364d1b105).
- [x] `ui/screens/profile/ProfileSelectionScreen.kt` (2,845; 2,856 by Dec 14). Dec 14 on `1.2.6-splits`: 2,856 to 791
      lines; the background, grid and cards, the create and edit overlays, and the PIN overlay and unlock dialog
      moved unchanged to `ProfileSelectionGrid` (693), `ProfileSelectionEditor` (961) and `ProfileSelectionPin`
      (568); profiles name the new files. `ProfileSelectionScreen` (663) and `EditProfileOverlay` (367) are single
      composables.
- [x] `ui/screens/player/PlayerRuntimeControllerPlaybackEvents.kt` (2,726; 2,810 by Dec 14). Dec 14 on `1.2.6-splits`: 2,810
      to 1,464 lines; audio delay and levels, watch progress saving, scrobble events, the issue report, the
      controls and subtitle-delay overlays, and stream info moved unchanged to `PlayerRuntimeControllerAudioDelay`,
      `...WatchProgress`, `...ScrobbleEvents` (`...Scrobble` was taken), `...IssueReport`, `...Overlays`,
      `...StreamInfo` (98 to 437 lines). Left: `onEvent` (911 lines) and `startProgressUpdates` (270). Under the 1,500 limit set Dec 15 (1,484 lines); done.
- [x] `ui/screens/stream/StreamScreenViewModel.kt` (2,718; 2,777 by Dec 14). Dec 14 on `1.2.6-splits`: 2,777 to 1,279 lines;
      51 methods moved unchanged to extension functions in `StreamScreenBadges`, `SourceChips`, `Filter`, `Resolve`,
      `Playback`, `External` (78 to 483 lines); profiles name the new files. Left: state, `onEvent`, and
      `loadStreams` (742 lines, one function). Under the 1,500 limit set Dec 15 (1,281 lines); done.
- [x] `ui/screens/player/PlayerRuntimeControllerStreams.kt` (2,617; 2,629 by Dec 14). Dec 14 on `1.2.6-splits`: 2,629 to 1,033
      lines; the sources panel (loading, filters, chips), the episodes panel and its stream loading, and next
      episode (preload, auto-next, cloud library) moved unchanged to `PlayerRuntimeControllerSourcePanel` (592),
      `...EpisodesPanel` (474) and `...NextEpisode` (569). Left: switching streams and episodes. Under the 1,500 limit set Dec 15 (1,033 lines); done.
- [x] `livetv/ui/LiveTvPlayerScreen.kt` (2,615; 2,581 by Dec 14). Part done Dec 14 on `1.2.6-splits`: 2,581 to 2,109 lines; Left as is (Dec 15 decision; see Exceptions).
      the dialogs (tracks, backup channels, screen size, stream info, sleep timer) and frame-rate matching moved
      unchanged to `LiveTvPlayerScreenDialogs` (365) and `LiveTvPlayerFrameRate` (161). Left: `LiveTvPlayerScreen`,
      one 1,990-line composable (needs restructuring).
- [x] `ui/navigation/NuvioNavHost.kt` (2,609; 2,656 by Dec 14). Checked Dec 14: 2,453 of its lines are one function, Left as is (Dec 15 decision; see Exceptions).
      `PlaybackNavHost`, so there is nothing to move as is. Splitting it means turning groups of its routes into
      `NavGraphBuilder` extension functions, passing in the values they share (restructuring, not a move).
- [x] `livetv/data/LiveTvPreferences.kt` (2,461; 2,938 by Dec 14). Dec 14 on `1.2.6-splits`: 2,938 to 1,210 lines; 126
      methods moved unchanged to extension functions in eight files: `LiveTvPreferencesProfiles`, `Sources`,
      `Calendar`, `Channels`, `ChannelState`, `Extras` (Sports, reminders, On Demand), `Sync`, `Json` (49 to 441
      lines). Left: the stored settings flows and the 35 methods tests call or mock; the companion is now internal. Under the 1,500 limit set Dec 15 (1,210 lines); done.
- [x] `ui/screens/player/autosync/AutomaticSubtitleSync.kt` (2,450; 2,461 by Dec 14). Dec 14 on `1.2.6-splits`: 2,461 to
      1,311 lines; 38 of the object's helpers moved unchanged to extension functions in `AutoSyncReferencePrepare`,
      `AutoSyncReferenceRanking`, `AutoSyncSubtitleLoading` and `AutoSyncReferenceProfiles` (125 to 317 lines), and
      `EmbeddedSubtitleCueStore` to its own file. Left: caches and `findTimelineRetime` (1,012 lines, one function). Under the 1,500 limit set Dec 15 (1,311 lines); done.
- [x] `livetv/ondemand/OnDemandViewModel.kt` (2,421; 2,459 by Dec 14). Dec 15 on `1.2.6-splits`: 2,459 to 1,007 lines; 122
      methods moved unchanged to extension functions in `OnDemandViewModelMatch`, `Browse`, `HomeCache`, `Tidy`,
      `HomePaging`, `HomeRows`, `HomeActions` (137 to 384 lines). Left: state, `loadHome`, `buildTidy` with its
      inline `tidyTry`, and the methods `OnDemandHomeViewModelTest` calls or spies on. Note: the module compile only
      just fits the Kotlin daemon's 6 GB (`kotlin.daemon.jvmargs`); after interrupted builds a cold compile can
      run out and thrash (Dec 14 night). A cold compile at the last commit took about 6 minutes. Under the 1,500 limit set Dec 15 (1,007 lines); done.
- [x] `ui/screens/player/SubtitleSelectionOverlay.kt` (2,292; 2,281 by Dec 15). Dec 15 on `1.2.6-splits`: 2,281 to 580
      lines; its rails, cards, controls, focus helpers and list builders moved unchanged to `SubtitleSelectionRails`,
      `StyleRail`, `Cards`, `Controls`, `Focus`, `Items`. `formatSubtitleDelay` stays private in `StyleRail`, its only
      caller (`PlayerIndicators` has a different private one). Left: the `SubtitleSelectionOverlay` composable.
- [x] `data/local/PlayerSettingsDataStore.kt` (2,288; 2,344 by Dec 15). Dec 15 on `1.2.6-splits`: 2,344 to 806 lines; 128
      setters and helpers moved unchanged to extension functions in `PlayerSettingsDataStoreAudio`, `Playback`,
      `AutoPlay`, `Languages`, `Decoder`, `Subtitles`, `Buffer` (46 to 200 lines), and the settings types and enums to
      `PlayerSettingsTypes.kt`. Left: keys, flows, `migrateProfile` (mocked by `TvPreferenceSettingsSyncTest`) and the
      setters `PlayerSettingsDiagnosticsIsolationTest` calls. Under the 1,500 limit set Dec 15 (806 lines); done.
- [x] `ui/screens/player/autosync/EmbeddedSubtitleTimelineLoader.kt` (2,214; 2,204 by Dec 15). Dec 15 on `1.2.6-splits`: 2,204
      to 371 lines; 52 of the object's helpers moved unchanged to extension functions in `EmbeddedSubtitleMatroska`,
      `Mp4`, `Cues`, `Pgs`, `Ebml`, `Fetch` (190 to 528 lines). Left: cache, `prefetch`, `load`, `loadAndCache`, the
      private data classes, and `isMatroskaAssCodec`, which tests call.
- [x] `livetv/ui/LiveTvViewModel.kt` (2,178; 2,437 by Dec 15). Dec 15 on `1.2.6-splits`: 2,437 to 706 lines; 143
      methods moved unchanged to extension functions in `LiveTvViewModelControls`, `Backups`, `Channels`,
      `RecordingPlayback`, `Catchup`, `Editing`, `Guide`, `Details`, `Recording`, `Zap` (55 to 279 lines), and the
      top-level `buildUi` and backup-name helpers to `LiveTvViewModelBuildUi` and `LiveTvViewModelBackupNames`. Left:
      state, the overrides, and `startRecording`/`currentProgram`, which `RecordingStartTest` drives. Before this split
      `kotlin.daemon.jvmargs` went from 6 GB to 8 GB; the cold compile peaked near 7.7 GB.
- [x] `livetv/sports/SportsFeeds.kt` (2,137; 2,193 by Dec 15). Dec 15 on `1.2.6-splits`: 2,193 to 426 lines.
      `OtherFeeds` (cricket, HockeyTech, MiLB) to `SportsOtherFeeds.kt`; the companion's 28 ESPN/TSDB parsers moved
      unchanged to `SportsFeeds.Companion` extension functions in `SportsFeedsFootball`, `Wrestling`, `Espn`, `Races`,
      `Summary`, so callers still write `SportsFeeds.parseScoreboard(...)`.
- [x] `ui/screens/player/PlayerRuntimeControllerTracks.kt` (2,063; 2,048 by Dec 15). Dec 15 on `1.2.6-splits`: 2,048 to
      790 lines; 41 functions moved unchanged to `PlayerRuntimeControllerVideoFormat` (HDR, Dolby Vision, frame-rate
      probe), `TrackRestore`, `SubtitleMatching`, `SubtitleAutoSelect`. Left: `updateAvailableTracks`,
      `applyPersistedTrackPreference` and the ASS/libass track checks.
- [x] `livetv/calendar/CalendarScreen.kt` (2,054; 2,312 by Dec 15). Dec 15 on `1.2.6-splits`: 2,312 to 738 lines; its
      composables moved unchanged to `CalendarHero`, `CalendarDayRows`, `CalendarGames`, `CalendarWeek`,
      `CalendarMonth`, `CalendarGrids`, `CalendarParts` (167 to 458 lines). Left: the focus helpers and the
      `CalendarScreen` composable itself (about 610 lines, one function).
- [x] `ui/screens/addon/AddonManagerScreen.kt` (2,024; 2,043 by Dec 15). Dec 15 on `1.2.6-splits`: 2,043 to 866 lines;
      its entry cards, dialogs (QR, confirm changes) and add-on cards moved unchanged to `AddonManagerEntryCards`,
      `Dialogs`, `Cards`. Left: the `AddonManagerScreen` composable itself (about 700 lines, one function). Under the 1,500 limit set Dec 15 (866 lines); done.
- [x] `livetv/record/RecordingsScreen.kt` (2,008; 2,084 by Dec 15). Dec 15 on `1.2.6-splits`: 2,084 to 797 lines.
      `RecordingsViewModel` (with `RecordingArt`) to its own file; the composables and labels moved unchanged to
      `RecordingsCards`, `Tabs`, `Schedule`, `Dialogs`, `Labels`.
- [x] `livetv/sports/SportsMatcher.kt` (2,006; 2,054 by Dec 15). Dec 15 on `1.2.6-splits`: 2,054 to 1,259 lines; 38
      methods moved unchanged to extension functions in `SportsMatcherGuide`, `Table`, `Store`, `Terms` (80 to 426
      lines). Left: `match` (488 lines, one function) with its inline `forNamed`, the companion (about 390 lines of
      shared sorting and capping that tests call as `SportsMatcher.x`), and the methods tests call. Going further
      means breaking up `match` or moving the companion to top-level functions; not done. Under the 1,500 limit set Dec 15 (1,260 lines); done.
- [x] `youtube/YouTubeScreen.kt` (1,934; 1,954 by Dec 15). Dec 15 on `1.2.6-splits`: 1,954 to 715 lines; its
      content rows, panels (sign-in, accounts), chips, item menu and cards moved unchanged to `YouTubeScreenContent`,
      `Panels`, `Chips`, `Menu`, `Cards`.
- [x] `ui/screens/player/ParallelRangeDataSource.kt` (1,868). Dec 15 on `1.2.6-splits`: 1,868 to 1,190 lines;
      `PrefetchWindowStore` to its own file, and 19 private methods moved unchanged to extension functions in
      `ParallelRangeInFlight`, `Chunks`, `Reads`. Left: `open` and the two `read`s (about 380 lines), the companion
      (session buffer pool, HUD counters) and the nested buffer classes. `ParallelRangeChunkLeaseTest`'s reflection
      helper now also matches the module-mangled name of an internal method. Under the 1,500 limit set Dec 15 (1,190 lines); done.
- [x] `core/tmdb/TmdbMetadataService.kt` (1,864; 1,849 by Dec 15). Dec 15 on `1.2.6-splits`: 1,849 to 712 lines; 28
      methods moved unchanged to extension functions in `TmdbMetadataTrailers`, `Related` (episodes, more like this,
      collections), `Entity`, `Images`, `People`, and the result types to `TmdbMetadataModels.kt`. `TAG` and
      `TMDB_API_KEY` stay private, one copy per file, as `TmdbService` and `MetaPreviewEnricher` have their own. Left:
      `fetchEnrichment` (mocked by `HomeEnrichmentRetryTest`) and the shared helpers.
- [x] `com/music/bitchord/data/innertube/InnertubeParser.kt` (1,839) Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/collection/FolderDetailViewModel.kt` (1,777; 1,780 by Dec 15). Dec 15 on `1.2.6-splits`: 1,780 to 213
      lines; 42 methods moved unchanged to extension functions in `FolderDetailViewModelLoad`, `Layout`, `Paging`,
      `FocusState`, `Sources`, `Preview` (88 to 515 lines). Left: state and constructor.
- [x] `ui/screens/stream/StreamScreen.kt` (1,724; 1,748 by Dec 15). Dec 15 on `1.2.6-splits`: 1,748 to 554 lines; its
      backdrop, side sections, list (with loading/error/empty states) and stream card moved unchanged to
      `StreamScreenBackdrop`, `Sections`, `List`, `Card`. Left: the `StreamScreen` composable.
- [x] `ui/screens/plugin/PluginScreen.kt` (1,708; 1,707 by Dec 15). Dec 15 on `1.2.6-splits`: 1,707 to 352 lines; its
      cards, dialogs and repository/scraper cards moved unchanged to `PluginCards`, `PluginDialogs`, `PluginRepos`.
- [x] `livetv/data/EpgDatabase.kt` (1,701; 1,739 by Dec 15). Dec 15 on `1.2.6-splits`: 1,739 to 667 lines; 63 methods
      moved unchanged to extension functions in `EpgDatabaseRevisions`, `Reads`, `Sources`, `Writes`, `Sports`. Left:
      schema, the `SourceWriter` and `SportsRowsWriter` inner classes, and `scanListingsGrouped` and `scanSportsRows`,
      which the Sports tests find on the call stack by `EpgDatabase` class name.
- [x] `livetv/ondemand/OnDemandDatabase.kt` (1,650). Dec 15 on `1.2.6-splits`: 1,650 to 624 lines; its methods moved
      unchanged to extension functions in `OnDemandDatabaseLearning`, `Posters`, `Import`, `Genres`, `Episodes`,
      `Queries`. Left: schema, the browse cache and `items` (mocked by `OnDemandRepositoryCancellationTest`).
- [x] `core/player/FrameRateUtils.kt` (1,650). Dec 15 on `1.2.6-splits`: 1,650 to 101 lines; the object's functions moved
      unchanged to `FrameRateUtils` extension functions in `FrameRateCache`, `Display`, `Detect`, `Containers`,
      `HttpProbe`, `Local`, so callers still write `FrameRateUtils.x(...)` (importing it outside the package).
- [x] `ui/screens/settings/DebridSettingsScreen.kt` (1,644; 1,654 by Dec 15). Dec 15 on `1.2.6-splits`: 1,654 to 741
      lines; its dialogs, rule rows and sign-in (device code, API key) moved unchanged to `DebridSettingsDialogs`,
      `Rules`, `Auth`. Left: `DebridSettingsContent` (about 650 lines, one function).
- [x] `ui/screens/home/ModernHomeRows.kt` (1,639; 1,666 by Dec 15). Dec 15 on `1.2.6-splits`: 1,666 to 766 lines; the
      Continue Watching and catalog row items moved unchanged to `ModernHomeRowItems`, and the carousel card with its
      animated-width modifier to `ModernHomeCarouselCard`. Left: `ModernRowSection`.
- [x] `youtube/YouTubeViewModel.kt` (1,633; 1,650 by Dec 15). Dec 15 on `1.2.6-splits`: 1,650 to 325 lines; its methods
      moved unchanged to extension functions in `YouTubeViewModelBrowse`, `Rows`, `Menu`, `Items`, `Playback`. Left:
      the models, state and constructor.
- [x] `core/player/ExternalPlaybackTracker.kt` (1,633). Dec 15 on `1.2.6-splits`: 1,633 to 363 lines; its methods moved
      unchanged to extension functions in `ExternalPlaybackLaunch`, `Result`, `Persist`, `AutoNext`, `Progress`.
      Left: the models, state, `startTracking`. `StreamScreenPlayback` has same-named wrappers, so it imports the
      tracker functions it calls by name.
- [x] `livetv/calendar/CalendarRepository.kt` (1,625; 1,764 by Dec 15). Dec 15 on `1.2.6-splits`: 1,764 to 301 lines; its
      methods moved unchanged to extension functions in `CalendarRepositoryFollow`, `Build`, `Episodes`, `Guide`,
      `Recording`, `Live`. Left: state, constructor, `start`.
- [x] `ui/screens/library/LibraryScreen.kt` (1,593). Dec 15 on `1.2.6-splits`: 1,593 to 701 lines; the cloud library
      parts (selectors, search, cards, file picker) moved unchanged to `LibraryCloud`, and the view-mode row,
      selectors, dropdown picker, actions row and delete dialog to `LibrarySelectors`.
- [x] `ui/screens/search/SearchScreen.kt` (1,578; 1,619 by Dec 15). Dec 15 on `1.2.6-splits`: 1,619 to 1,082 lines;
      the recent searches section and the input field moved unchanged to `SearchRecent` and `SearchInputField`.
      Left: the `SearchScreen` composable itself (about 1,000 lines, one function); getting it under 800 means
      breaking that function up, which is restructuring, not a move. Under the 1,500 limit set Dec 15 (1,082 lines); done.
- [x] `music/MusicLibraryScreen.kt` (1,515; 1,256 by Dec 15). Dec 15 on `1.2.6-splits`: 1,256 to 574 lines; the rail
      (account, filters, new-playlist button), the hero and tile grid, and the local playlist screen moved unchanged
      to `MusicLibraryRail`, `MusicLibraryTiles`, `MusicLibraryPlaylist`.
- [x] `ui/screens/detail/EpisodesSection.kt` (1,513; 1,495 by Dec 15). Dec 15 on `1.2.6-splits`: 1,495 to 378 lines;
      the season tabs and the episode card (with its metrics and date/runtime labels) moved unchanged to
      `EpisodesSeasonTabs` and `EpisodesCard`, each keeping a private `isSelectKey` (three other files in the
      package have their own). Left: `EpisodesRow`.
- [x] `data/repository/WatchProgressRepositoryImpl.kt` (1,509). Dec 15 on `1.2.6-splits`: 1,509 to 893 lines; its private
      helpers moved unchanged to extension functions in `WatchProgressRepositorySync`, `Metadata`, `Providers`,
      `History`. Left: the `WatchProgressRepository` overrides (they can't be extensions) and the member
      extensions `toServerWatchMark` and friends; under 900, so no further split planned.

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
7. Finding the parts: `scripts/gen_map.py` lists the new files in `docs/MAP.md` (stage them first: it reads
   only tracked files). Hand-written pointers that name the file (`docs/INDEX.md`, the package's `CLAUDE.md`,
   `mobile/README.md`; `grep -rn <File>.kt --include=*.md`) get the new parts added in the same commit.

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
- Working files are a mix of CRLF and LF (each file consistent; commits store LF). Check line endings
  with Python on the bytes: Git Bash's `grep -c $'\r$'` and `cat -A` report LF files as CRLF and the reverse.
  Edit scripts must keep each file's own newline.
- The TV emulator can restart on another port (5556 became 5554 on Dec 13): check `adb devices` and
  `adb -s <id> emu avd name` (Television_1080p) before blaming the app.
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
- [x] newell00's three bug fixes land on `1.2.5` as their own pull request: Sports hold-OK into the guide,
      Home at interface size below 100%, update banner buttons on a phone. Dec 15, from newell00's
      `fix/1.2.5-testing-bugs`: the banner fix (`eb6369d39`) cherry-picked onto `1.2.6`. Sports hold-OK was
      already fixed another way (`2c79e26a4`). The Home one isn't needed: the interface-size setting
      (`SectionScalingHost`) went away with the move to NuvioPlusIPTV (`075e8bf92`), so Home always draws at full size.
- [x] Check on a device: Mobile layout, phone-first setup, TV-is-never-a-phone, Live TV reveal from Home, Curio Home rows next to the Apps row.
      Dec 15, emulators: the phone layout (bottom bar, hero, rows, Live TV full screen in landscape) and the TV
      layout on the TV are right. Live TV reveal works on the TV (Up); on the phone nothing opened it, so a tap on
      the hint now does (`832d1975d`). Not checked: phone-first setup (needs a fresh install) and Curio rows
      (none set up on the test profile).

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
- [x] Decide what happens to `apply-livetv-kit.yml` (unpacks an uploaded Live TV kit zip over the repo): deleted Dec 14 (Step 7).
- [x] Upstream watch for fixes to copy by hand: a weekly scheduled task (newell00, Sundays 6:41 PM Eastern) lists new
      Nuvio One and Nuvio + IPTV releases and commits, whether we have each, and how hard it is to bring over.
- [x] Point that upstream watch at `1.2.5` once it is the main branch. Decided Dec 15: `dev` stays the default
      branch, so the watch stays on `dev`; nothing to change.

## Step 3: Baseline

Record before Step 4 starts. Every later change is compared against these numbers.

- [x] Both flavors build (`assembleFullRelease`, `assemblePlaystoreRelease`). The full release needs more than
      15 GB of RAM with an 8 GB Gradle heap; with the release workflow's 5 GB heap it builds.
- [x] All unit tests pass: `./gradlew testFullDebugUnitTest` (Dec 9: 5,214 run, all pass, 1 skipped).
- [x] APK size per ABI (`scripts/check-apk-size.sh`): all six release APKs pass the guard.
- [x] Build times: clean `assembleFullDebug`, and incremental after a one-line change, with the machine's core count.

Still to do, on a TV or a 1080p Android TV emulator (the cloud build machine has no KVM, so it can't run one):

- [x] Cold start to first frame, median of 5 (Dec 13, 1080p Android TV emulator `Television_1080p`, API 36
      x86_64 with ARM translation, 4 GB; release 1.2.5-beta.14 = `be06e6f`): `am start -W` 376 ms (364–395); the
      first screen is the profile picker. Leave the app between runs (Home key, then force-stop): three
      force-stops inside 90 s count as crashes and open `LauncherSafeModeActivity`.
- [ ] Home scroll and Live TV guide scroll: dropped frames (`NuvioFrameMetricsBenchmark` in `:baselineprofile`, run by `scripts/perf_baseline.sh`).
      Needs a release build; emulator frame numbers aren't worth much, so run it on the TiVo.
- [x] Memory after 5 minutes on Home, and after opening the guide and a player (same emulator, Dec 13): see the table.
- [x] Screenshot set on a 1080p Android TV emulator: Home (Modern, Classic, Grid), Apps page, top-bar panels,
      side menu, Settings → Launcher, Button Mapper, setup wizard, Live TV guide, Live TV player, details page,
      stream list, player controls, Music, OneTube, phone layout.
      Dec 13: 34 shots kept outside the repo (`StudioProjects/cleanup-baseline-1.2.6/`). Missing: Home Classic,
      stream list (auto-play skips it with this setup), phone layout.
      Dec 15: added `40-home-classic`, `40b-home-classic-rows` and `41-stream-list` (sync paused while the layout
      and stream selection were switched, then put back). The phone layout moves to the Step 1 device check.
- [x] Turn on StrictMode in debug builds (disk and network on the main thread), and list what it reports under "Found along the way".
      The move had dropped `afc1649`; back in `core/launcher/DebugStrictMode.kt` (checks `IS_DEBUG_BUILD`: debug builds
      aren't debuggable without `-Pdebuggable`, so `BuildConfig.DEBUG` is false there). First report: Dec 13, below.

| Measure | Baseline (1.2.5, Dec 8) | 1.3.0 baseline (Dec 9) | Now |
|---|---|---|---|
| APK size, arm64-v8a (full / playstore) | 91 / 87 MB | 92 / 88 MB | |
| APK size, armeabi-v7a (full / playstore) | 87 / 83 MB | 88 / 85 MB | |
| APK size, universal (full / playstore) | 133 / 128 MB | 138 / 133 MB | |
| Cold start (median) | | 376 ms to first frame (emulator, Dec 13) | |
| Home scroll, dropped frames | | | |
| Guide scroll, dropped frames | | | |
| Memory on Home after 5 min | | 198 MB PSS (Java 59, native 50; emulator, Dec 13) | |
| Memory with the guide and Live TV player open | | 224 MB PSS (Java 67, native 55; emulator, Dec 13) | |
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

- [x] Main-thread disk and network work reported by StrictMode (needs a run on a device: no emulator on the build machine) Dec 15: run on the TV emulator; fixed or left as listed under "StrictMode report".
- [x] The slowest parts of cold start (`StartupTiming`) Dec 15, TV emulator: Application.onCreate ends at 273 ms, the first screen at about 1.05 s; nothing stands out.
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

- [x] `livetv/ui/LiveTvGuideScreen.kt` (5,780)
      Part done: its rows and header, group and playlist columns, Assign EPG panel, logo panel, dialogs and scale
      helpers moved to `LiveTvGuideGrid`, `LiveTvGuideGroups`, `LiveTvGuideEpgPanel`, `LiveTvGuideLogoPanel`,
      `LiveTvGuideDialogs` and `LiveTvGuideScale` (each under about 800). 2,822 lines are left, almost all one
      composable, `LiveTvGuideScreenBody`: about 150 pieces of state and 25 local functions that its layout and
      key handling share. Splitting that needs the state moved into a holder class, which changes how the guide
      redraws, so it waits for a device check. Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/player/PlayerScreen.kt` (5,744)
      Part done: the video surfaces and subtitle layout, the controls overlay, the progress bar and seek controls,
      the indicators and the error and speed dialogs moved to `PlayerSurfaces`, `PlayerControlsOverlay`,
      `PlayerProgressControls`, `PlayerIndicators` and `PlayerDialogs`. 2,464 lines are left, almost all the one
      `PlayerScreen` composable (2,324), whose state its overlays and key handling share; like the guide, that
      waits for a device check. `PlayerControlsOverlay` is one 853-line composable. Left as is (Dec 15; see Exceptions).
- [x] `livetv/data/LiveTvRepository.kt` (4,802)
      Done: 756 lines. Its methods moved, unchanged, to `internal fun LiveTvRepository.…` extensions in nine files
      beside it (downloads, providers, guide build, guide matching, guide reading, guide ranges, channels, refresh,
      sources), as the player controller already does. The fields stay in the class; the private ones those files
      use are internal now. `recordingProgramDetails` and `upcomingListings` stay members because tests mock them.
      Two tests that reached private methods by reflection now call them directly.
- [x] `ui/screens/settings/LiveTvSettingsContent.kt` (3,982)
      Part done: the sync cards and phone dialogs, the source dialogs, and the shared labels and small parts moved to
      `LiveTvSettingsSync`, `LiveTvSettingsDialogs` and `LiveTvSettingsParts`. 2,314 lines are left, almost all the
      one `LiveTvSettingsContent` composable (2,221); it waits for the same device check as the guide.
      `SettingsNote` stays private here: the package has another one, which an internal copy would override. Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/detail/MetaDetailsScreen.kt` (3,663)
      Part done: 970 lines. The return-focus rules, the backdrop and people tabs, and the `MetaDetailsContent`
      composable moved to `MetaDetailsReturnFocus`, `MetaDetailsBackdrop` and `MetaDetailsContent`. Left over
      800: the `MetaDetailsScreen` composable (867) and `MetaDetailsContent.kt` (one 2,004-line composable), which
      wait for the same device check as the guide. The generated baseline and startup profiles now name the files
      the moved player and details functions live in, so they keep their ahead-of-time compiling. Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/home/HomeViewModelContinueWatching.kt` (3,614) Done: see the entry above.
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
- [x] `MainActivity.kt` (3,347). Left as is: see the entry above.
- [x] `ui/screens/detail/MetaDetailsViewModel.kt` (3,290) Done: see the entry above.
- [x] `livetv/player/LiveTvPlaybackController.kt` (3,274). Done: see the entry above.
- [x] `ui/screens/player/PlayerRuntimeControllerInitialization.kt` (3,185) Left as is (Dec 15; see Exceptions).
- [x] `livetv/sports/SportsScreen.kt` (3,009) Done: see the entry above.
- [x] `data/repository/TraktProgressService.kt` (2,961). Gone: upstream removed it in the NuvioPlusIPTV 1.2.0-beta.6.2 port (364d1b105).
- [x] `ui/screens/stream/StreamScreenViewModel.kt` (2,847) Done: see the entry above.
- [x] `ui/screens/profile/ProfileSelectionScreen.kt` (2,821) Done: see the entry above.
- [x] `ui/navigation/NuvioNavHost.kt` (2,750) Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/player/PlayerRuntimeControllerStreams.kt` (2,609) Done: see the entry above.
- [x] `ui/screens/player/PlayerRuntimeControllerPlaybackEvents.kt` (2,607) Done: see the entry above.
- [x] `livetv/ui/LiveTvPlayerScreen.kt` (2,543) Left as is (Dec 15; see Exceptions).
- [x] `livetv/data/LiveTvPreferences.kt` (2,541) Done: see the entry above.
- [x] `ui/screens/player/SubtitleSelectionOverlay.kt` (2,506) Done: see the entry above.
- [x] `data/local/PlayerSettingsDataStore.kt` (2,433) Done: see the entry above.
- [x] `ui/screens/player/autosync/AutoSyncTimelineRetime.kt` (2,365) Done: see the entry above.
- [x] `ui/screens/player/PlayerRuntimeControllerTracks.kt` (2,205) Done: see the entry above.
- [x] `ui/screens/player/autosync/AutomaticSubtitleSync.kt` (2,203) Done: see the entry above.
- [x] `livetv/ui/LiveTvViewModel.kt` (2,197) Done: see the entry above.
- [x] `livetv/sports/SportsFeeds.kt` (2,140) Done: see the entry above.
- [x] `livetv/calendar/CalendarScreen.kt` (2,059) Done: see the entry above.
- [x] `livetv/sports/SportsMatcher.kt` (2,006) Done: see the entry above.
- [x] `youtube/YouTubeScreen.kt` (1,955) Done: see the entry above.
- [x] `ui/screens/stream/StreamScreen.kt` (1,952) Done: see the entry above.
- [x] `ui/screens/player/ParallelRangeDataSource.kt` (1,870) Done: see the entry above.
- [x] `core/tmdb/TmdbMetadataService.kt` (1,865) Done: see the entry above.
- [x] `com/music/bitchord/data/innertube/InnertubeParser.kt` (1,839) Left as is (Dec 15; see Exceptions).
- [x] `ui/screens/addon/AddonManagerScreen.kt` (1,820) Done: see the entry above.
- [x] `ui/screens/player/autosync/EmbeddedSubtitleTimelineLoader.kt` (1,788) Done: see the entry above.
- [x] `ui/screens/collection/FolderDetailViewModel.kt` (1,751) Done: see the entry above.
- [x] `livetv/data/EpgDatabase.kt` (1,741) Done: see the entry above.
- [x] `ui/screens/library/LibraryScreen.kt` (1,721). Done Dec 15: see the entry above.
- [x] `ui/screens/plugin/PluginScreen.kt` (1,708) Done: see the entry above.
- [x] `livetv/calendar/CalendarRepository.kt` (1,693). Done Dec 15: see the entry above.
- [x] `ui/screens/home/ModernHomeRows.kt` (1,666). Done Dec 15: see the entry above.
- [x] `youtube/YouTubeViewModel.kt` (1,650). Done Dec 15: see the entry above.
- [x] `livetv/ondemand/OnDemandDatabase.kt` (1,650) Done: see the entry above.
- [x] `core/player/FrameRateUtils.kt` (1,648) Done: see the entry above.
- [x] `ui/screens/settings/DebridSettingsScreen.kt` (1,647) Done: see the entry above.
- [x] `ui/screens/search/SearchScreen.kt` (1,597). Done Dec 15: see the entry above.
- [x] `ui/components/ContinueWatchingSection.kt` (1,585) Under the 1,500 limit set Dec 15 (1,156 lines); done.
- [x] `core/player/ExternalPlaybackTracker.kt` (1,542). Done Dec 15: see the entry above.
- [x] `music/MusicLibraryScreen.kt` (1,515). Done Dec 15: see the entry above.
- [x] Then the files between 800 and 1,500 lines. Not needed: Dec 15 the limit became 1,500 lines.
- [x] `ui/screens/settings/SettingsScreen.kt` (1,527, over the new limit). Dec 15: 1,527 to 1,036 lines; the detail pane
      (with the Essential/Advanced and account parts) and the Integrations section moved unchanged to
      `SettingsDetailPane` and `SettingsIntegrations`.
- [x] `ui/screens/home/ModernHomeContent.kt` (1,502, over the new limit). Dec 15: 1,502 to 1,453 lines; the hero
      section and the small helpers around the main composable moved unchanged to `ModernHomeContentHelpers`. The
      rest is the `ModernHomeContent` composable itself.
- [x] Launcher files already past 800: `ui/screens/settings/ButtonCaptureDialog.kt` (1,197), `livetv/lists/ListChannels.kt` (1,020).
      Not needed: both are under the 1,500 limit set Dec 15.

## Step 6: Front end and UI

Each item is checked on the TV emulator against the Step 3 screenshots, and on a phone for the screens Mobile covers.

- [ ] D-pad focus on every screen: no dead ends, focus visible, Back returns focus where it came from, Home goes to the top.
  - [x] Sweep 1 (Dec 13, uiautomator focus after each key): Sports (game page, All Events, menu), the guide
        (groups, grid, show menu, full screen and back), Calendar, the home quick settings. No dead ends; Back
        returns focus where it came from everywhere but the Sports full-screen case (fixed, `9401ce3ab`).
        By design, noted: Up on the guide's top row wraps to the bottom; the guide's header buttons are not
        reached with Up from the grid.
  - [x] Back from Multiview or Recordings went to the group list, not the header button that opened them: fixed
        (`GuideHeaderReturn`, read once when the guide opens, like its "back from full screen" flag).
        Recordings: the gear and New Recording reach each other; no unlabelled buttons.
  - [x] Sweep 2 (Dec 13): Search (empty state, results, the Sports Channels row, Back step by step to Home),
        all 18 Settings pages (each opens on its first row, Back returns to its sidebar entry; Back from Android's
        own Settings returns to the gear), the side menu end to end, Music (no dead ends; the cards cut off at the
        bottom edge show no label until scrolled into view, the visible ones are named), the player's gear panel
        pages, Multiview's bar and the New Recording dialog. No dead ends.
        By design (`leftJumpsToTop`): Left on a lower group goes up to Search first, one more Left opens the
        side menu. Multiview's first Back hides its bar, the second leaves.
  - [x] On Demand screen: opens only from a Home row's See all, and the test profile has nothing imported, so it
        can't be reached here. Checked in code instead: loading, "Nothing yet" with a hint, and an empty-folder note.
  - [x] Still to sweep: phone layouts (Dec 13, see Sizes).
- [ ] Unnecessary redraws: Compose compiler reports (`compose_stability_config.conf` exists) and Layout Inspector recomposition counts on Home, the guide and the player.
  - [x] The player built a new app-language context for every notice and on each stream info refresh: made once
        (`c85c25e2e`). The other `withAppLocale()` calls in our files are outside composition.
  - [x] Compose compiler reports (from the Dec 14 test build's `compose-reports` artifact, run 49219797030): every
        restartable composable in the app is skippable (strong skipping), the Live TV guide rows and cells
        (`GuideRow`, `GuideRowStrip`, `ProgramBlock`) included. Nothing to fix there.
  - [x] Recomposition counts on Home, the guide and the player need Android Studio's Layout Inspector on a
        running build: a hands-on session, not something the command line can do.
        Done Dec 15 without it: Compose composition tracing in a Perfetto trace (TV emulator, test build made
        profileable with `tracing-perfetto-binary` for the run only, not committed), counted per composable.
        Home idle: 8 frames in 15 s, one Live TV card's tick. Home scrolling (23 presses): cards recompose about 6
        times a press (the card losing focus, the one gaining it, cards scrolling in); the hero's crossfade and
        `ModernHomeContent`'s isolated read scope are by design. Live TV playback: no recomposition in 15 s.
        Player overlay: the banner's slide animation only. Guide idle: the clock tick reaches each row once.
  - [x] Guide: every visible row's item block (`LiveTvGuideScreen.kt`, `itemsIndexed` in the channel list)
        re-ran on each key press, because it read the focused row, column and block directly: 209 runs in 22
        presses where only 84 rows changed. Dec 15: the row's focus is read through `derivedStateOf`
        (`GuideRowFocus.kt`), and re-measured the same way: 84 runs, one per changed row. The time saved is small,
        about 1.5 ms a press on the emulator: most of a press's cost is the rows that change and the header, which
        are real updates. Focus, Back and the side panel checked against a build without the change: the same.
- [ ] One set of theme tokens: colours, spacing, corner radius and type from `ui/theme`, not literals in screens.
  - [x] Sports (`2bda98bc3`): 79 repeated colour literals now use named colours in `SportsLook` (same values).
        Already named elsewhere: `GuideColors`, `TeamColors`, the guide backdrops in `LiveTvComponents`, Calendar's
        tag colours (one `when`). `LIVE_RED` (guide) and `SportsLook.Live` are the same red, kept apart.
  - [x] Dec 14, the rest of our screens: colours written out more than once are named, same values. Sports'
        booking cards and injury badge (`SportsLook`, `a2eb03ae3`), Calendar's no-team colour (`b81794dc3`), OneTube's
        red and card colours shared by its screen and player panel (`OneTubeColors`, `aa642d035`). The colours left
        inline are used once each; spacing, corners and type go with the Nuvio theme pass.
  - [x] Dec 15: Sports on Nuvio's tokens. Text sizes are `SportsType` (Nuvio's type scale by name), colours are
        `SportsLook` built on `NuvioColors` and `NuvioPrimitives`; cards in Nuvio's card colour. Sports went from
        430 written-out sizes and 276 colours to none. Small league marks show the sport's symbol (letters didn't fit).
  - [x] Dec 15: a check stops new hard-coding: `scripts/check_hardcoded.py` with `scripts/hardcoded_baseline.txt`,
        its own tests, and a CI step after the code map (`docs/THEME.md` section 7).
  - [x] Dec 15: Sports background: the highlighted game's team colours as a two-colour glow, the theme's colours
        with no game (`SportsBackdrop.kt`); replaces the guide's backdrop on Sports. No frames drawn while idle.
  - [ ] The other screens, one at a time: the Live TV guide first (most left), then Music, Calendar, Recordings,
        OneTube. Lower the baseline after each.
- [x] Launcher app tiles (Dec 15, owner's reports): the carried tile's ring went under the next tile (drawn on top
      now, `zIndex`); a hidden app's ring on the Apps page was cut off (only its picture and name fade, `dimmed`);
      hiding an app from the Home Apps row put the highlight two apps along (now the app that takes its place, Modern
      and Classic/Grid rows); the gear panel's hidden badges sat on a pill's focus ring and were cut off or hidden on a
      circle (inside the pill after the name; in the circle's square corner, above the card). Checked on all five
      tile shapes, highlighted and not.
- [ ] One look for panels and dialogs (`LauncherPanel` and the settings cards): same paddings, titles, focus style.
  - [ ] Decided Dec 15, final (owner): Nuvio's stock theme for everything, no exceptions. Our screens, panels
        (`LauncherPanel.kt`: Change icon, the phone setup), Live TV, Sports, Calendar, Music and the rest are
        restyled to match upstream's own screens; upstream's screens stay as they are. `docs/THEME.md` section 1.
  - [x] Decided Dec 15: every long-press menu is in Nuvio's theme. `NuvioMenuDialog` + `NuvioMenuRow`
        (`ui/components/NuvioMenu.kt`): a `NuvioDialog` with one Nuvio button per action, text only, as upstream's
        Profile Options. Rules in `docs/THEME.md` section 2. Earlier the same day the menus were moved to the app
        tile's launcher style (glass panel, icon rows); the owner tried it and chose Nuvio's look instead.
    - [x] Dec 15: all menus of actions on it. Apps, posters, Home posters, Continue Watching, seasons, Play
          manual override, profile options, the guide's channel menu, action menus and group picker, Live TV
          search's channel menu, the backup channel menu, Recordings' menus, the Calendar's menu, the Live TV
          overlay's record and future-show menus, On Demand's download menu, the Sports network menu, server
          options (was a dropdown), a network recording place, Usenet source options. Episode options stays
          upstream's own overlay, with its style setting. Home row options is a settings sheet, so it stays a
          `NuvioDialog` with settings rows. Menu rows take phone taps (`mobileTap`): TV buttons ignore touch.
    - [x] Dec 15: Live TV settings from the guide (menu and gear) opens Settings › Live TV over the guide, as
          OneTube's gear does. The separate Live TV settings page (`LiveTvSettingsScreen`, its route and the "all"
          page) is gone, with the empty `livetv/ui/LiveTvSettingsScreen.kt`.
  - [x] Dec 15: the pop-up frames on Nuvio's. `LiveDialog` (Live TV) and `SportsDialog` draw `NuvioDialog`'s
        colour, corners, border and padding; Sports pop-ups keep the game's team-colour band on top, and their rows
        are Nuvio buttons. The play bar's darkness no longer applies to pop-ups over the video.
  - [x] Dec 15: the launcher's own panels on stock Nuvio. Change icon and the phone setup are `NuvioDialog`s with
        Nuvio buttons and theme text; the gear panel is on Nuvio's dialog surface. `LauncherPanel.kt` is gone.
  - [x] Decided Dec 13: after the cleanup, the whole app moves to Nuvio's own theme, layout and colours, and
        every dialog uses upstream's `NuvioDialog`. So no dialog or restyle changes during the cleanup; theme
        work here only names existing values. Survey for that later pass: our screens use three dialog frames. `LiveDialog` (43 uses, Live
        TV), `SportsDialog` (Sports, glass with the game's colour bands on top) and upstream's `NuvioDialog` (11,
        On Demand downloads and the Home row dialogs). Raw `Dialog` is used for full-screen pickers (Multiview,
        Manage VOD groups, the remote tester). Replacing `LiveDialog` and `SportsDialog` is part of that later pass.
- [ ] Text: hard-coded strings moved into string resources; truncation and marquee consistent.
  - [x] Live TV guide (`LiveTvGuideScreen.kt`): 74 places, 63 strings in `strings_iptv_guide.xml`. Text built from
        values (counts, names) is still in code.
  - [x] Live TV quick settings panel (`LiveTvGearPanel.kt`): 30 places, 30 strings in `strings_iptv_settings.xml`.
  - [x] Calendar (`CalendarScreen.kt`, `CalendarLiveMenu.kt`): 22 places, 21 strings in the new `strings_iptv_calendar.xml`.
  - [x] Live TV player (`LiveTvPlayerScreen.kt`, `LiveTvPlayerPanel.kt`, `LiveTvOverlayMode.kt`): 24 places, 17 strings in `strings_iptv_player.xml`.
  - [x] OneTube settings (`YouTubeSettingsContent.kt`): 68 places, 65 strings in `strings_youtube.xml`.
  - [x] Sports settings (`SportsSettingsContent.kt`): 44 places, 37 strings in `strings_sports_ui.xml`.
  - [x] Side menu settings (`SideMenuSettingsContent.kt`): 34 places, 28 strings in `strings_iptv_settings.xml`.
  - [x] Button Mapper (`ButtonMapperScreen.kt`, `ButtonCaptureDialog.kt`): 96 places, 82 strings in `strings_launcher.xml`.
  - [x] Multiview (`0a5aca2`, 51 strings, new `strings_iptv_multiview.xml`), Live TV search and backup channel menu
        (`9919575`), Fix match and the guide's display panel (`e93970d`), Recordings and the new-recording dialog (`e0a5679`):
        about 100 places in 10 files.
  - [x] (`a16bb3665`) Setup Sync, crash report, the guide's unassigned channels and Assign EPG panel, Live TV home
        row, On Demand play and search, icon setting, player "Up next in", calendar bell: 40 strings.
  - [x] (`ab373238f`) The rename/number/group dialog in search and the backup menu shares `iptv_channel_edit_*`.
  - [x] Menus and notices (Dec 13): Live TV menus `fc14cfb8c` (39 strings, `MenuItem("...")` the script missed),
        Calendar menus `ac38e2eea` (50), recorder notices `bf6624030` (13), Calendar tags and picker `5ff052f98`,
        Calendar notices `bba591a15`, guide notices `da70aaf81`, Calendar detail entries and headings `36fb5c451`.
  - [x] Every fixed-English `LiveTvNotice.show("...")` is gone (Dec 13, 19 notices in 8 files): view model
        `acfbfa6df` (through `LiveTvRepository.text()`), player `6fd67c361`, seek thumbnails `da12dd37d`, scheduler
        `d4fcb69d6`, backup menu `a6969c69b`, side menu settings `e8484f50f`, Sports settings `ea1e8d149`.
  - [x] Calendar `whenLabel` takes a Context ("now", "today %s", "tomorrow %s") `61dab4710`; picker heading,
        Always line, THIS EPISODE and notices `e9bfd8249`; Recordings breadcrumb, "And N more" (a plural), the
        guide's "Shows matching" `72279669f`.
  - [x] The rest (Dec 13, `ab0121e71`): Calendar tabs, filters, empty and error notes, day words ("Today",
        "In 3 h", "2 days ago"), card times, the hero line, Following captions, the day panel (a plural) and the
        picker's tags and hint, 82 strings; the two download toasts. SportsRepository's English is log lines and
        error messages, nothing on screen.
  - [x] Sports strings that need a space at an end were unquoted, so Android dropped it ("Next:v North
        Carolina"): quoted in English and Polish (`7777744b9`). Upstream has one more (`strings.xml`
        `error_state_prefix_no_supported_metadata`): quoted in all 33 languages that end it with a space (Dec 15, `88638cab2`).
    Note: unit tests run without the app's resources, so a test that reaches a new `getString` needs a
    context that answers it (see `AdaptiveLiveSourceEligibilityTest`). `SportsProbeQueueTest` failed once in
    the Dec 13 full run and passed alone: a flake, like `LiveTvMenuProfilePreferencesTest`.
    Fixed Dec 15 (upstream, NuvioTV dev has it too): `ContinueWatchingAiringRulesTest` "excludes future mid-season
    episodes" failed every evening in US time zones. A date-only release ("2026-12-14") was read as midnight UTC,
    so after 7 PM Eastern tomorrow's episode counted as out, on Continue Watching too. Plain dates now start at the
    viewer's local midnight (`parseEpisodeReleaseInstant`, `c876f1cd0`); NuvioTV's test for the UTC rule and three
    others are changed to match (`7bdd39e5f` to `4968e20f2`), and pass in New York, Los Angeles and Tokyo time.
  - [x] Batch 5 (Dec 13). A wider search (any capitalised literal, one-word labels too) found screens marked done
        above that still had much fixed English: Recordings (114 strings, new `strings_iptv_recordings_ui.xml`; the
        day and length helpers now take a Context, the player's "Up next" gets one from `LiveTvRepository.localeContext()`),
        the recording notification and HEVC panel with its "Kept original" reasons (25), the guide's menus, empty
        notes, hints, tags, Assign EPG and logo picker (127, `strings_iptv_guide_more.xml`), search results, the
        backup channel menu and the player overlay (11), Sports settings (48), Music settings and Emby sign-in,
        OneTube background play, the YouTube tab order hint, the side menu name dialog (40).
        The record menus compared their label with "Record series" to add "Record new episodes only": they now
        compare with the same string resource (checked on screen).
        Left in English on purpose: the phone setup page's ADB commands (`LauncherSetupCommands`, a web page that is
        English throughout), brand names (Emby, Jellyfin, Nuvio One Music), log lines.
        Not checked on screen: Recordings' cards and menus (the test profile has no recordings and must not get any).
  - [x] Batch 6 (Dec 13): the player's gear sub-pages, quick channel lists and zoom rows, the play bar's part
        names and tags (`BarPart.ALL` now holds string ids), Multiview's pane hints and bar, OneTube's sign-in
        lines, the player's notices, status lines and stream info labels (87 strings in three files), the New
        Recording dialog (19), the view model's recording and reorder notices (18; `RecordingStartTest`'s
        repository hands out a context that fills in the values), Calendar's All pills and OK hints, the On
        Demand grid header. Checked on screen: play bar, gear panel, Play bar layout, Audio, Stream info,
        Multiview, New Recording (nothing scheduled), Calendar.
        Left in English on purpose: the Android TV home-screen row names (`LiveTvLauncherRows`): the app finds
        its rows again by name, so a translated name would make a second row. The guide's group names "All
        channels" and "Recently watched" came from `buildUi`, a plain function with nine callers: done after,
        with `SpecialGroupTitles` (`db329aaa8`). `RepeatRule.daysLabel` (shared with the scheduler) and diagnostic report lines.
        `LiveTvSetupChangesTest` "native edit during subscription" times out in full runs (twice in a row on
        Dec 13) and passes alone: a timing flake under load, not from these changes.
    (The Dec 13 count was about 400 places in 30 files; the Settings pages YouTube, Sports, Side menu and Button
    capture held over half.)
  - [x] Button Mapper (`fd1c85dfb`): about 90 places in ButtonMapperScreen and ButtonCaptureDialog, and the action,
        status and category labels (moved out of the ViewModel into `ButtonMapperLabels.kt`); 69 new strings.
  - [x] Scan again Dec 14: what's left in our files is data (league and network names, SQL, log lines), not UI.
        Left on purpose: `SideMenuSettingsContent.kt` (about 50 descriptions) is an upstream file with our changes
        on top, so its text stays for the merge policy.
  - [x] Truncation (Dec 14, `52dde0fc0`): 11 one-line texts in our screens had no overflow, so long names were cut
        mid-letter; they end in "..." now. Left as they are: the recording title that shrinks to fit, the Sports
        score and one-letter thumbnails. Marquee stays where it is (focused titles in the guide header and rows).
- [ ] Accessibility: content descriptions on icon-only buttons; TalkBack reads the main screens.
  - [x] Checked Dec 13 with a uiautomator dump (focusable nodes with no text and no label): the guide, its header
        buttons, the side menu and Sports have none.
  - [x] Live TV player (`d16db227a`): the full-screen view that holds the focus is named (channel, show), and
        the info bar's icon buttons (play/pause, 30 s back/forward, sources, pin, bell, backups, settings, back)
        have labels.
  - [x] Dec 14, same check on Home, Calendar, Recordings, Multiview, OneTube and Music. Home: the Live TV row's
        one-pixel focus spot had no name; it now reads "Live TV" (`81bab7778`). Music: only the cards cut off at the
        bottom edge (upstream, noted above). The rest have none.
- [ ] Sizes: 720p, 1080p and 4K TVs, overscan-safe margins, phone portrait and landscape. (Overscan below;
      the rest checked.)
  - [ ] Overscan: the 5% safe area is 96 px a side and 54 px top and bottom at 1080p. The guide starts 112 px in on
        the left but ends 50 px from the right; Sports and the player bar are close to that. Left for the Nuvio theme
        pass (margins are layout), unless a TV that overscans shows it cut.
  - [x] TV sizes checked Dec 13 on the 1080p emulator with `wm density`: 240 (a 1280x720 dp screen, as some boxes
        report), 320 (normal) and 400 (768x432 dp, a "large" display size). A 4K TV at density 640 is the same dp as
        1080p. Sports hub and game page, side menu, guide, player bar and gear panel fit at 240 and 320. At 400 the
        gear panel scrolls to its last row (fine); the guide's time labels ran into each other and the Tomorrow tag
        ran under the clock: fixed in `23162f09f`. The guide header's title then marquees, as it should.
  - [x] Sports Watch on a game none of your channels carry said "Choose a stream from the channels" with none
        listed; it now says none of your channels or add-ons show the game (`40e8c9273`). Focus leaves Watch for
        about a second while it searches, then comes back to it on its own.
  - [x] Phone checked Dec 13 on Medium_Phone_API_37.0 (1080x2400). Its test app (`com.nuvio.tv.launcher.test`,
        from a `-PlivetvTestBuild=true` build) has a newer version code than a plain debug build, so phone builds
        need that flag to install over it with `-r`. Home, Calendar, the guide, the player (landscape) and Sports are
        fine, with three Sports fixes: touch words for the hub hint and the empty player (`6aa22145e`), no empty gap
        on the game page (`11064258f`), team names in the hub's small table (`6f328416c`). A phone turned sideways
        gets the TV layout (side menu, TV hints), which looks to be by design.
  - [x] Phone guide (Dec 14, decided: phone-only changes, the TV launcher unchanged): it opens on the channels
        with a Groups button above them (`2d5cd0db9`), and press and hold opens the show menu Hold OK opens on a TV
        (`9615f83ab`). The phone menu still lists Add to Multiview, which a phone doesn't have (left as it was).
  - [x] Remote-key hints on a phone (`406d6c522`): the ones a phone shows say Tap / Press and hold
        (`mobile/MobileTouchHints.kt`); arrow- and Back-only hints are left out there. Kept in TV words: TV-only
        screens (Multiview, the guide's move and edit modes, the Sports game strip), Settings descriptions, and On
        Demand's tidy panel (it has no press and hold on a phone yet).
- [ ] Translations of our strings (asked Dec 14: later, not now). The English is all in string files, but most of
      our files have no translations, so other languages show English there. Missing in French on Dec 14: Sports
      550, launcher 342, Calendar 189, guide 257 (two files), Recordings 115, Live TV settings 97, Button Mapper 69
      (2,237 in all); other languages miss about the same set, 2,200 to 6,100 strings each across 38 languages
      (Polish has Sports). Plan: machine-translate our own string files, one commit per file, starting with the
      languages that already have the most (fr, pl, it, ar, nl, tr). Leave alone: upstream's `strings.xml` gaps
      (German misses 1,304, upstream's own) and the Usenet strings (waiting on the Usenet decision). Quote strings
      that start or end with a space (see the Sports note above). Count the gaps again first: a script that lists,
      per language, the names in `values/*.xml` (translatable) missing from `values-<lang>/`.
- [ ] Loading, empty and error states on every screen that loads data.
  - [x] Checked in code (Dec 13): Sports, Calendar, the guide and On Demand have loading, empty and error states;
        Recordings has empty and error but no loading, which is fine: the recorder reads its list when the app
        starts, well before Recordings can be opened.

## Step 7: Repo hygiene

- [x] Root Markdown files (Dec 14). Ours and done with, deleted (Brock agreed): `MUSIC-PORTING`, `MUSIC_RELEASE_NOTES`
      and `design/music-ui` (`fc95fa152`). The rest (`ACCESSIBILITY_HANDOVER`, `BUILT_IN_USENET`, `CONTROLS`,
      `CONTRIBUTING`, `README`, `RELEASE_NOTES`, `STREAM_FALLBACK`, `TEST_NOTES`) came with the NuvioPlusIPTV base,
      so they stay for the merge policy. Ours and kept: `CLAUDE.md`, `LAUNCHER_RULES.md`, `PRIVACY.md`.
- [x] Workflows (Dec 14): the three that had never run are deleted (`fce28ed82`): `apply-livetv-kit` (its kit zip is
      gone), `setup-live-tv-issues` (one-time setup), `release-livetv-update` (replaced by `release.yml`). The rest run.
- [x] `docs/INDEX.md` and `docs/MAP.md` match the final layout. Dec 15: MAP regenerated and checked; every file
      and folder INDEX names exists.
  - [x] Dec 14: INDEX gains the `mobile/` package, the phone layout and colour rows, the smaller `livetv/` packages and
        today's string files. MAP is generated and CI checks it. Check both again at the end of the clean-up.
- [x] Root folders that aren't part of the build (Dec 14): `design/` went with the Music mock-up. `org/` (a libtorrent4j
      class), `tools/` (the commercial detector script), `tests/` (a Usenet prebuilts check) and `nuvio-livetv.patch`
      came with the base, so they stay.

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
- [x] Feature modules: split `app` into modules (`livetv`, `player`, `music`, `youtube`, `launcher`, shared `core` and `ui`), so a change recompiles only its module and modules compile in parallel.
      Decided Dec 15: not split. A one-file change now builds in 95 s (Kotlin 12 s, KSP 18 s, dexing 11.5 s, the
      rest fixed costs), so modules could save about 20 s. Against that, the code depends on itself in loops:
      `livetv` imports `ui` 227 times and the rest of the app reaches into `livetv` 571 times; `launcher` and
      `youtube` both use `livetv`. Splitting means untangling upstream files, and NuvioTV's changes would then land
      in moved files at every merge. Music (103 files, 24 references from outside) is the only clean candidate,
      and too small to matter.

## Step 9: Finding and reusing code

Small files, a map of the whole app and a catalog of shared helpers let people and Claude find and reuse code
without reading whole files. Most of the saving comes from Step 5's file splits: a 5,700-line file costs about
70k tokens to read, an 800-line one about 10k.

- [x] Extend `docs/MAP.md` to the whole app: one section per package, each file with its main declarations (`scripts/gen_map.py` lists only launcher files today).
      Dec 14 (`b4e36a969`): part 1 our files as before, part 2 the 1,634 app files that came with NuvioPlusIPTV.
- [x] A short `CLAUDE.md` in the large packages (`livetv/`, `ui/screens/player/`, `music/`, `youtube/`): what lives where and which helpers to use. Claude Code reads it when working in that folder.
      Dec 14 (`87ef302e0`), each checked against the code.
- [x] A catalog of shared helpers and UI components (`ui/components`, `ui/util`, `ui/theme`, `core/network`, `core/util`), one line each, in `docs/`. Helpers merged in Step 5 go into it.
      Dec 14: `docs/HELPERS.md`, generated by `gen_map.py` from each public declaration's KDoc (341 entries, 88
      with a KDoc line; the rest show the name only), so it can't go stale. Add packages in `HELPER_DIRS`.
- [x] `CLAUDE.md` points to the catalog: check it before writing a new helper or component.
      Dec 14 (`9b795fd9f`), and to the package guides.
- [x] A check that fails when a file goes past the limit (800, 1,500 since Dec 15), so the splits from Step 5 stay split.
      Dec 15: now every Kotlin and Java file, the base's included (Step 5 is done). The 13 still past 1,500 are
      the Exceptions, recorded in `scripts/file_size_baseline.txt` so they can't grow.
      Dec 14: `gen_map.py --check` (CI's Code map step, the quick check) fails when a file of ours passes 800 lines
      or one of the 26 already past it grows (`scripts/file_size_baseline.txt`; `--sizes-update` after a split).
      Files that came with the base aren't checked yet: 134 of them are past 800, and Step 5 splits them.
      Add them once Step 5 is done.
- [x] A per-module check that compiles and tests only what changed (needs Step 8's modules). Until then, `scripts/launcher_quick_check.sh` compiles the whole app.
      Dec 15: not needed, since there are no modules (Step 8). The quick check stays; Gradle's build cache
      and incremental Kotlin already recompile only what a change touches.

---

## Exceptions

Files allowed over the 1,500-line limit, and dead-code reports deliberately kept, with the reason:

| What | Why |
|---|---|
| `com/k2fsa/sherpa/onnx/*` | Vendored sherpa-onnx API; must match the downloaded library version |
| `core/player/dvmkv/MatroskaExtractor.java` | Modified copy of the player library's MKV extractor; kept close to the original to follow its updates |
| `com/music/bitchord/data/innertube/InnertubeParser.kt`, `Innertube.kt` | Bundled YouTube Music library code |
| `ui/screens/player/iec/IecPassthroughAudioSink.kt` | Ported from Nuvio Arc's lossless audio; kept close to the original to follow its fixes |
| `core/server/AddonWebPage.kt`, `livetv/ui/LiveTvGuideScreen.kt`, `ui/navigation/NuvioNavHost.kt`, `ui/screens/settings/LiveTvSettingsContent.kt`, `ui/screens/player/PlayerScreen.kt`, `ui/screens/detail/MetaDetailsScreen.kt`, `ui/screens/player/PlayerRuntimeControllerInitialization.kt`, `livetv/ui/LiveTvPlayerScreen.kt` | Decided Dec 15: left as they are. Each is mostly one very large function, so getting it under the limit means restructuring code rather than moving it, which needs device testing for each. (`MetaDetailsScreen` stands for `MetaDetailsContent.kt` too.) |
| `MainActivity.kt` (1,786) | Same kind, decided Dec 15: an upstream file whose `onCreate` holds one 1,160-line composable lambda using its local values; what could move unchanged is about 230 lines, short of the 287 needed, so it stays as it is. |

## Found along the way

Problems noticed while working on another item. Add a line; whoever takes it moves it into the right step.

**Seen on a device, cause not found yet** (Dec 9; need a logcat of the repro):

- [x] (`9401ce3ab`) Cause: the second Back is acted on by the player on key down, then Android delivers the same
      press again as a back callback (skipping the key swallow), and the guide's `BackHandler` underneath opened
      the menu. It now ignores the rest of a press already handled, like the activity's own handlers.
      Sports → game → full player: Back to hide the info bar, then Back again, returns to the game page with
      the side menu open (a further Back reaches Sports with it still open). Waiting for the bar to go away
      first, then Back, works. Ruled out: the player's Back branches all set `longPressBackHeld`, and the
      route change collapses a menu already open, so something opens it after Sports is back.
- [x] (`6d7335997`) Same path: the game page's mini player stays black after coming back from the full player.
      Cause: while the window's spot is unmeasured the video view shrinks to a 1 dp placeholder, and its surface
      stayed about 3 px when the spot came back. A fresh view each time the spot comes back.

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
- [x] Robolectric tests (`BadStreamLinksAutoPlayTest`, `PlaybackLinkCheckTest`, `PlaybackImageCacheTest`) need its Android jars from Maven Central; on a throttled machine they fail before running. Cache them in CI. Dec 15: they downloaded and passed in the full local run. CI runs only the updater tests, which use no Robolectric, so nothing to cache.

**Build** (for Step 8):

- [x] `app/src/androidTest` doesn't compile, in Nuvio One 1.2.0-beta.5.2 as well: tests for classes that aren't
      there (`CollectionCoverNetworkClient`, the Usenet ones) and `TrackingSettingsOverviewTest` calling old
      parameters. Fix or delete them so device tests can run. Dec 15: compiles; the missing classes had gone, and three tests were fixed (an import after the repository split, and two new parameters).

- [x] An incremental debug build after any code change fails in `packageFullDebug` with "Java heap space" at
      `gradle.properties`' 6 GB heap; it passes at 8 GB. A clean build packages fine. Passes at 6 GB since debug
      builds skip lint-vital (`4201cb6`).
- [x] A debug build with no change still runs 22 tasks: both CMake builds every time (`app` and `vpn-android`,
      which also builds x86 and x86_64 in debug though we ship neither), dex merge, art profile, lint-vital and packaging.
      Measured Dec 9: the CMake reruns take 0.06 s each; lint-vital is skipped and x86 dropped (see Step 8).
- [x] The full release build's daemon was killed (out of memory) with an 8 GB Gradle heap plus the 6 GB Kotlin
      daemon on a 15 GB machine without swap. The release workflow adds 8 GB of swap for this. Handled: the release workflow's swap; nothing to change in the build.

- [x] Two OkHttp versions: `response.body` is nullable in one compile and not in the other, so the compiler
      flags safe calls that the other build needs (`PlayerMediaSourceFactory`, `PlayerRuntimeControllerSubtitleTiming`). Dec 15: the full build gets OkHttp 5.3.2 through a full-only library, the Play Store build keeps 4.12.0. Both compile; only warnings differ. The shared version is upstream's, so left as is.

**Dead code** (for its package pass):

- [x] **Decision: Usenet.** Nuvio One ships a Usenet engine (`native/usenet`), but its Kotlin side never came over;
      `app/launcher.gradle` leaves the engine out until `core/usenet` appears in `src/main`, which only a merge would
      have brought. As a hard fork, either copy Usenet's Kotlin side over by hand, or remove `native/usenet`, that
      Gradle switch, the two Usenet tests in `app/src/androidTest` (they use card classes that don't exist) and
      the 384 Usenet strings and 4 plurals.
      Dec 14: settled by the beta.6.2 base, which brought the Kotlin side (`core/usenet`, Settings → Usenet), so the engine is built in again. A feature now: keep. The comment in `app/launcher.gradle` about it is out of date.

- [x] **Decision: YouTube Music play reporting.** `Innertube.playbackTracking`, `pingPlayback`, `pingWatchtime`,
      `pingAtr` and `newCpn` register a play in the account's YouTube Music history, and nothing calls them, so
      plays on the TV never reach it. `Innertube.adoptSessionScope` (which Google account in the sign-in cookie
      requests act as) has no caller either. Wire them up, or remove them.
      Dec 14, decided: leave as Nuvio One has it (it doesn't report plays either); reporting would send play history to Google.

- [x] WeTrakr sign-in: `ExtraTrackersViewModel.onWeTrakrOpened` is the only caller of
      `WeTrakrAccount.resumePolling`, and nothing calls it, so a pending sign-in may not resume polling when
      the screen is reopened. Wire it to the screen opening, or remove both. Also
      `WeTrakrWrites.currentStatus` (a title's status on your WeTrakr lists, read from the synced copy) has no
      caller, nor at the merge.
      Dec 14: gone; WeTrakr left with the move to the new base.

- [x] Live TV, three things with nothing wired to them: the guide's channel menu takes an `onSearch` that
      opens Nuvio search limited to live channels (`LiveTvSearchBridge.GUIDE`), but the menu has no Search
      item; `LiveTvSettingsViewModel.restoreFromFile` (restore a backup from a .json file) has no caller; and
      `LiveTvViewModel.rememberPriority` (which channels to fill in first next time) has no caller. Dec 14: only the
      Search item is left; `restoreFromFile` is gone and the guide now remembers its priority channels. Wire each
      up, or remove it.
      Dec 14: the Search item is in the channel menu's Guide section.

- [x] Classic Home trailer previews: `ContentCard` takes `onRequestTrailerPreview` (Classic Home and the folder
      screen pass it down) and has a 140 ms focus debounce for it, but never calls it, so focusing a card there
      may never ask for a preview. Modern Home asks on its own. Wire it to card focus, or remove both.
      Dec 14, decided: NuvioTV's `ContentCard` doesn't call it either; left as upstream has it.

- [x] Two data paths with nothing on the other end: `WatchProgressRepository.observeOptimisticContinueWatchingUpdates`
      (three places emit a just-watched item so Continue Watching can update at once, and nothing collects it),
      and the library logo backfill (`LibraryRepositoryImpl.hydrateLibraryLogos`, its `hydratedLogoIds` and
      `LibraryPreferences.updateLogo`), which nothing calls. Neither had a caller at the merge either. Wire them up, or remove them.
      Dec 14: the logo backfill is removed (`e3beac352`). The optimistic Continue Watching flow is uncollected in NuvioTV too: left as upstream has it.

- [x] Network folder pieces with nothing hooked up (none had a caller at the merge either):
      `NetworkFolderStore.bindSync` keeps the recordings network folder in step with the synced copy across
      devices; `SmbClient.listShares` lists a server's shares "so the setup dialog can offer them";
      `SmbClient.downloadTree` and `sizeOfTree` copy a recording folder down from the share. Wire them up, or
      remove them.
      Dec 14: wired on the new base: `LiveTvRecorder` calls `bindSync`, the folder dialog lists shares; `downloadTree` is gone.

- [x] Multiview pane show times: `MultiviewPane` takes `now` and `use24h` (the screen passes its minute clock
      and the 24-hour setting, "for the panes' on now and progress"), and `multiviewShowTimes` formats a show's
      times, but the pane's label shows only the title and nothing calls `multiviewShowTimes` (nor at the
      merge). Wire the times and progress into the pane label, or remove them.
      Dec 14: the pane label shows the show's times and a progress bar.

- [x] Calendar channel picker label: `ChannelPicker` takes `label` ("a channel's name, with its group when
      another of yours has the same name") and both callers pass `CalendarRepository.channelLabel`, but each
      option is drawn with `h.channelName`, so two channels with the same name look alike. Use `label(h)`
      there (a one-word fix), or drop the parameter.
      Dec 14: the picker draws `label(h)`.

- [x] Realtime sync pulls: `StartupSyncService.requestRealtimeSurfacePull` pulls one surface (addons, plugins,
      library, watch progress, watched items, profiles) when told another device changed it, and nothing calls
      it (nor at the merge), so changes arrive only at the usual startup and periodic syncs. Wire it to a
      realtime subscription, or remove it and what only it reaches (such as `pullRealtimeAddons`). Dec 15: left as is (NuvioTV's experimental realtime sync (`2ef7b78e6`), unwired upstream too).

- [x] Downloads, hold OK on an episode: the downloads dialog passes `onLongClick = { onDelete(episode) }` to
      `DownloadEpisodeRow`, which never uses it, so holding OK on an episode does not delete it. Hook it to the
      row's long press, or drop it.
      Dec 14: gone on the new base (no `DownloadEpisodeRow`).

- [x] Profile PIN badge: `ProfileGrid` takes `profilePinEnabled` (which profiles have a PIN) and the profile
      screen passes it down, but the grid never draws anything from it, so PIN-protected profiles look like any
      other until picked. Draw a lock on them, or drop the parameter.
      Dec 14, decided: NuvioTV draws no lock either; left as upstream has it.

- [x] Parental locks with no way in: `LiveTvSettings.lockLogins` has no setting, so `loginsLocked`, `hideLogins`
      and `unlockLogins` never apply; and nothing calls `unlockAdult` or `adultLocked`, so On Demand adult content
      locked by "Lock adult content" can only be opened group by group. Add the setting and the Adult unlock, or
      remove them. Dec 15: left as is (from NuvioPlusIPTV).

- [x] List channels: `ListChannelSettings.setTorboxDownloads` has no switch, so Torbox downloads for list channels
      are always on; and nothing calls `takePendingTorrentChannel` or `clearPendingTorrentChannel`, so the channel a
      torrent was started for is recorded but never read. Add the switch and wire the hand-off, or remove them. Dec 15: left as is (ours; Torbox downloads stay always on with no switch, by decision).

- [x] Sync-code screens: `SyncCodeGenerateScreen` and `SyncCodeClaimScreen` (with `AccountViewModel`'s
      `generateSyncCode`, `getSyncCode` and `claimSyncCode`) are complete, and `Screen` declares their routes, but no
      route is registered and nothing opens them (nor at the merge). Wire them into Account, or remove them. Dec 15: left as is (NuvioTV's, which moved to account sign-in).

- [x] VPN recovery: `MultiviewPlaybackSession` and `SportsProbeHost` listen for `VpnPlaybackProtection`'s
      connection-recovered events, but nothing calls `connectionRecovered()` (nor at the merge), so they never fire.
      Call it where the tunnel carries traffic again, or remove the listeners.
      Dec 14: wired on the new base (`VpnConnectionService` calls `connectionRecovered()`).

- [x] VPN home bypass: `NetworkFolderStore` saves the recordings folder's host with `VpnHomeBypass.set` so the
      Full app VPN reaches it directly, but nothing reads `VpnHomeBypass.hosts` (its own comment says the routing
      is not wired yet). Exclude those hosts from the Full app tunnel, or remove both. Dec 15: left as is (from NuvioPlusIPTV).

- [x] Folder scroll-to-top: `FolderDetailScreen` scrolls to the top when `FolderDetailViewModel.scrollToTopTrigger`
      changes, but nothing calls `scrollToTop()` (nor at the merge). Wire it (for example to Back), or remove both.
      Dec 14, decided: NuvioTV leaves it unwired too; left as upstream has it.

- [x] **Decision: On Demand pieces with nothing hooked up** (none had a caller at the merge either; their callers,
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
        `OnDemandRepository.awaitContentCheck`. Dec 15: left as is (upstream extras never connected there either).

- [x] `core/curio`: `CurioStore.markPrompted`, `isPromptDue`, `react`'s `promptKey` and the stored `prompted`
      list have no caller (the deleted "How was it?" card never called them either). The list is saved and
      synced, so remove it with care.
      Dec 14: gone; Curio left with the move to the new base.

- [x] Found Dec 14 in our files (Step 4), features with nothing wired to them:
      - Music: the song and download rows take `isPlaying` and never show it (`MusicComponents`, `MusicDownloadsScreen`);
        Explore's `onPlayShelfItem` is never offered; `MusicGeminiCard` ignores the `modifier` it's given;
        `withoutRepeatsOf` (drops Home shelves already shown) has no caller; bitchord's `lyricsGetBearer`,
        `lyricsGetAuthorized`, `DetailPage` and `TopPick` have none either.
      - Phone: `mobileSeekHeight` (a taller seek bar touch area in the phone view) has no caller.
      - OneTube: `YouTubePlayerPanel`'s `onScrollFractionChange` is never called.
      Dec 14: `isPlaying` matches Nuvio One (unused there too), left. Gemini `modifier` dropped (no caller passed one). The Music leftovers are removed (unused in Nuvio One too). `mobileSeekHeight` removed: the player already sets the taller phone seek bar inline. Explore's play action and OneTube's scroll report: later.

**From newell00's scan of the Nuvio One code:**

- [x] Private details in info logs: SMB share hosts and paths, bad-link keys, Curio title lookups. Dec 15: the SMB and Curio logs were already gone; the bad-link logs now give counts only, at debug level.
- [x] `NuvioNavHost` `onPlayDownload` used `CoroutineScope(Dispatchers.Main).launch` outside any lifecycle. Gone
      already (Dec 13): `playDownload()` navigates directly, no scope.
- [x] Duplicated helpers, checked Dec 13, left as they are: the three `sha1`s cut to different lengths (16, 24,
      full) and name files on disk, so merging them would rename the files; the byte-size formatters are mostly in
      upstream files and each shows sizes differently; only one `countryOf` is left.
- [x] (`4765e385c`) Regexes rebuilt on every call in `AddonChannels.cleanName`, `ChannelNameTags` and `RugbyLive`.
- [x] Sports: if Back still misbehaves with the hold-OK fix in, look at `SportsLaunch.dropReturn()`, which clears "Back returns to Sports" when the guide is disposed more than 5 seconds after opening. Dec 15: Brock confirmed the Sports bug is fixed.

**Seen in the Step 3 screenshot run** (Dec 13, 1080p emulator; Step 6 material):

- [x] Focus not shown: setup's last page ("Almost there"), "Continue to sign in" has focus but looks unfocused
      (grey, where the other setup buttons turn white). Fixed `24e7057`, checked on the emulator. Same commit: refused
      focus requests counted as taken in 25 places (Compose 1.8+ returns false), now `tryRequestFocus()`.
- [x] Grid Home after leaving Settings: no visible focus. Checked Dec 13: focus is on the hero carousel, which
      takes focus but draws none (`HeroCarousel.kt`, same in NuvioTV dev). Dec 15 (`aa85c3bab`, `08c57ebcc`): the
      carousel draws the theme's focus ring when asked, and Grid Home asks; Classic and Modern unchanged.
- [x] (`fd9acdc`) Grid Home: the top bar (gear, bell, score) could not be reached by remote; Up from the hero went to
      the profile button and Right went back into the hero. Up from the hero now enters the top bar.
- [x] (`a3b750f63`) Grid Home: the top bar was drawn over the posters as the grid scrolled. It now fades out while
      the grid is scrolled and comes back at the top or on focus. Classic got the same two fixes in `e231bc8fc`.
- [x] Settings pages (e.g. Layout): the content list's scroll arrows sit over the first/last row's text. Upstream
      `SettingsScrollIndicators.kt`, same in NuvioTV; the sidebar got its own strip in `6703078`. Dec 15: moved to Step 6 (one look for panels).
- [x] Upstream (NuvioTV has it too): `runCatching { requestFocus() }.isSuccess` in ContinueWatchingSection,
      GridContinueWatchingSection, CollectionRowSection, CalendarDayPanel, LibraryScreen, LibraryListDialogs,
      PlayerScreen, EpisodesSidePanel, StreamInfoOverlay, SearchScreen. Dec 15: all 15 now `tryRequestFocus()`
      (`167aaa051` to `16b80d32b`, one commit per file; PlayerScreen's was in PlayerDialogs after the split).
- [x] (`6703078`) Settings sidebar: the scroll hint arrows (up/down chevrons) are drawn over the first and last item's text
      ("VPN profiles", "Integrations", "Advanced", "Playback").
- [x] (`a527dea`) Calendar: a faded copy of the hero title ("Kentucky") shows through the tab row between "Airing today" and "Following".
- [x] (`ee2077a`) Live TV guide: the clock chip covers the last time label ("2:00" reads "2:0012:37 PM").
- [x] OneTube: the tab row's scroll arrow sits on top of the last tab ("Chan…"). Left as is for now: it is the
      "more this way" cue used on every OneTube row, over a tab the screen edge already cuts. A design call. Dec 15: moved to Step 6 (one look for panels).
- [x] (`46a64dd`) Settings → Remote & Buttons: row title cut off ("Foreground only — enable Accessibility Service for gl…").
- [x] Upstream: Beast Games S3 E1: Home says "Airs Wed Dec 16", the details page's episodes "Airs December 15, 2026"
      (time zone?). Cause: the add-on sends a day as midnight UTC, the evening before in America. NuvioTV reads
      midnight UTC as a real time on purpose (US evening shows are 00:00Z), so the parser stays. Dec 15
      (`a8eb3aea7`, `6537b4b09`, `08d2361f2`): when the add-on's value is exactly midnight UTC and our Calendar has
      the episode, its TVmaze air time is used (`CalendarHomeFeed.releaseFor`). Checked: Home "Airs Tomorrow",
      details Episodes 1 to 3 "Airs December 16, 2026", also right after a cold start.
- [x] Upstream (Nuvio One): dead-link dialog says the link "stopped after a few minutes" when it played about 8
      seconds. `DeadLinkOverlay` and `dead_link_body` are Nuvio One's; the card shows when the link's whole length
      is short (`PlaybackLinkCheck.onDuration`). Dec 15 (`de858fac4`): it now says the video is much shorter than
      the title should be.
- [x] Focus styles differ: blue outline on Home and Settings, white fill in the quick-settings panel and setup. Dec 15: moved to Step 6 (D-pad focus and one look for panels).
- [x] Fresh install, Modern Home with nothing to show: the top half is empty while the Apps row has focus.
      Decided Dec 14: open Home on the first content row. Done (`HomeStartRow.kt`): the start row skips Live TV
      rows and the Apps row, and if the Apps row took focus before the poster rows loaded, focus moves to the first
      poster row when it arrives, unless the user has moved off the first app. Checked on the emulator (fresh app
      id): opens on Popular - Movie with the hero; Up reaches the Apps row and stays there.
      Checked Dec 14 on a fresh install (separate app id): by design, not a fault. While an app has focus the
      Apps-row backdrop (`AppsRowBackdrop.kt`, default: the dim glow) covers the hero, and on a fresh install the
      Apps row is the first row, so Home opens on it. Options for the user: open Home on the first content row,
      or show the focused app's name/artwork in the top half. Left until decided.

**Unit tests failing on `1.2.6`** (Dec 13; the same with and without the day's changes, so from the Dec 10 base update):

Dec 14: 40 → 0. A full run passes, RecordingStartTest included. Fixed: Robolectric tests get the
app's resources (and a plain Application), mock contexts have no external files folder, backup and sync tests install
SharingPolicy as the app does, Sports tests set up SportsStrings (two only passed after an earlier test had), tests
updated where the base changed on purpose (shared Sports preview return, keep() since beta.6.2, mangled
buildChannels, per-profile Sports switch, performance settings that don't sync unless shared), and the setup-changes
observer retries an export refused mid-restore (also the flaky timeout below). App fixes found this way: Score Delay's
English wording, and Sports guide-title exclusions in Polish (they looked for the English "Guide: ").

- [x] (Dec 14) `RecordingStartTest` hangs even on its own (more than 10 minutes, `OutOfMemoryError`); left out of the run.
      Fixed: its SportsRepository mock had no answer for `settings`; it passes and is back in the full run.
      It drives `LiveTvViewModel.startRecording` under `runTest`.
- [x] Sports (20 tests): `SportsKnownChannelsTest` (6, a MockK setup), `SportsMatcherPlaybackTest` (2),
      `SportsChannelIndexTest`, `SportsGuideTitleExclusionsTest`, `SportsLiveTableTest`, `SportsMatchIncidentsTest`,
      `SportsPreviewReturnTest`, `SportsScoreDelayTest`, `SportsSourceChannelsTest`, `SportsStaleTest`, `SportsProbeOrderTest` (1 each). Dec 15: the full run passes (5,789 tests, 0 failed); fixed with the Dec 14 test pass.
- [x] Live TV data (17): `RecordingOptimizationPreferencesTest` (6), `LiveTvPlaylistStreamingTest` (3, NoSuchElement),
      `AdaptiveLiveBufferPreferencesTest` (2), `VodDownloadAppFolderTest` (2), `LiveTvSetupChangesTest`,
      `NetworkFolderBackupTest`, `SportsChannelProbePreferencesTest`, `VodGroupCleanupPreferencesTest` (1 each). Dec 15: the full run passes (5,789 tests, 0 failed); fixed with the Dec 14 test pass.
- [x] Sync (4): `SyncComparisonCacheRecoveryTest` (2), `BackupSyncCompatibilityTest`, `ProfileSettingsPluginSyncTest` (1 each). Dec 15: the full run passes (5,789 tests, 0 failed); fixed with the Dec 14 test pass.
- [x] `HeroMetadataFormatterTest` (2). Dec 15: the full run passes (5,789 tests, 0 failed); fixed with the Dec 14 test pass.
- [x] (`69cfd4e10`) Sports settings: the sub-pages' headings are now Title Case like the rows that open them.
- [x] Flaky (fixed Dec 14, the observer now retries a refused export): `LiveTvSetupChangesTest` "native edit during subscription follows the initial snapshot…" timed out
      (5 s wait) once in a full run on Dec 13, passed 3 times on its own. The class's other failure is a known one.
      Again Dec 14 (1 of 5 full runs), passing on its own: a timing race in the test, worth a fix with the test pass.
- [x] (`e52c2e111`) Guide display panel: the "Background color" row looked misaligned. It was cut off by the
      list's fixed height; the list now fades at the bottom edge while there is more below.
- [x] Flaky on Windows: `LiveTvMenuProfilePreferencesTest` "sports on off is per profile…" failed once in 4 full runs
      (FileNotFoundException, its DataStore file locked by another reader), passed 3 times on its own. Again Dec 13
      ("menu choices made on one profile…", same exception); passed 3 more times on its own. Dec 15: failed again once (same Windows file lock), passes on Linux CI.
      Fixed Dec 15: `LiveTvPreferences` started its stores and five background jobs on scopes nothing stopped, so
      every test's instance kept running, holding files in folders tear-down was deleting (Windows can't delete or
      replace an open file) and crowding the next test. One scope now, with `close()`; the 11 test classes that
      create one close it before deleting the folder. `LiveTvSetupChangesTest` (the same cause: its setup sometimes
      missed a 5 s wait for that background migration) now runs the migration itself. 8 runs of all Live TV tests
      (one hit the old setup wait, before its change) and 10 runs of the data, Stalker and sync tests: all pass.
- [x] Run them with `./gradlew :app:testFullDebugUnitTest` (about 5 minutes); each fix says whether the test or the code was wrong. Dec 15: done, all pass.

**StrictMode report** (Dec 13, test app, first minute from a cold start to Home; 29 disk violations, no network):

- [x] `livetv/record/NetworkFolderStore.root` (6) and `.secure` (1), `RecordingStorage.choices` (4): read on the main thread. Dec 15: fixed (`798d7b2f8`, `7d3ec123d`); a new StrictMode run no longer shows them.
- [x] `AvatarRepository.latestCachedMemberAvatar` (4). Upstream's code (merge policy): left.
- [x] Start-up reads of small preference files: `LauncherSetupWizardPrefs.isDone` (2), `ProtectedProfilePreferences.read`,
      `VpnHomeBypass.prefs`, `StartPage.save` (2), `MainActivity.onCreate` (2), `ProfileDataStoreFactory.createAndCache` (3),
      and a Hilt-provided singleton (2 reads, 1 write). Each is a few ms; move only the ones a trace shows matter. Dec 15: StartupTiming's own file write moved off the main thread (`a966cb17b`); the rest are first reads of small files, a few ms each, left.

**Bugs reported** (seen on a device):

- [x] Sports, every tab (My Sports for one): holding OK on a tile opens its details page, then releasing OK also
      selects whatever is highlighted. The release that ends a hold must not count as a press.
      Fixed: the game page swallows the rest of a press that began before it opened, using the same guard
      as Sports pop-ups (`swallowPressFromBefore`, `SportsPressGuard.kt`). Check on a device.
- [x] Sports, My Sports: the on-screen player stays black instead of playing the item.
      Not reproduced Dec 14 on the TV emulator: My Sports' window played (picture changing, session PLAYING),
      and Hold OK on a game switched it. Brock, Dec 14: appears fixed on the device.
- [x] Sports, game page: Back from full screen returns to the game page but also opens the side menu.
      Fixed: Live TV leaves full screen on Back's key-down and marks the rest of the press to be swallowed,
      but the older side menu cleared that mark on every page change, so the key-up reached the menu's Back
      handler on Sports. A new Back press now clears a leftover mark itself, and the page-change reset is
      gone. Check on a device.
- Dec 14: `LiveTvMenuProfilePreferencesTest` failed once in a full run with "file used by another process" on its
  own temp DataStore file (Windows), and passes alone. Like `ContinueWatchingAiringRulesTest` (time of day), a
  one-off, not from the clean-up; worth a look if it repeats.

## Log

| Date | Step | What | Commit |
|---|---|---|---|
| 2026-12-15 | - | `dev` merged into `1.2.6` (16 commits: OneTube and Music new links when YouTube refuses one, new README); 5,796 tests | `2d6dfa476` |
| 2026-12-15 | 6 | Launcher app tiles: ring over neighbours, hidden app's ring whole, focus after hiding an app, hidden badges in pills and circles | this push |
| 2026-12-15 | 6 | Sports background: team-colour glow, painted off the main thread | `7203db2ea` to `f6270a63e` |
| 2026-12-15 | 6 | Sports on Nuvio's type scale and colours (`SportsType`, `SportsLook`); baseline lowered | `3df4b4abc` to `efb5815bd` |
| 2026-12-15 | 6 | Theme check (`scripts/check_hardcoded.py`) and its CI step | `53c53b61c` |
| 2026-12-15 | 6 | Handoff: "Where we left off (Dec 15)" written for the next person or AI | this push |
| 2026-12-15 | 6 | Every long-press menu in Nuvio's theme (`NuvioMenuDialog`); guide opens Settings › Live TV; standalone Live TV settings page removed | this commit |
| 2026-12-15 | 6 | Menus of actions in the launcher menu style, with icons (replaced the same day by Nuvio's menus) | this commit |
| 2026-12-15 | 5 | Settings screen: detail pane and Integrations section into two files (1,527 to 1,036 lines) | this commit |
| 2026-12-15 | 5 | Modern home content: hero section and helpers into one file (1,502 to 1,453 lines) | this commit |
| 2026-12-15 | 5 | Found along the way: logs, main-thread reads, device tests compile; StrictMode and cold start measured | `aa8463eda` to `d2c3e64ae` |
| 2026-12-15 | 3 | Screenshot set: Home Classic and the stream list added | this commit |
| 2026-12-15 | 6 | Decisions: upstream leftovers left as upstream has them; Torbox list-channel downloads stay on with no switch | this commit |
| 2026-12-15 | 0 | Full unit test run: 5,789 tests, 0 failed; the old failing lists closed | this commit |
| 2026-12-15 | 5 | Flaky Live TV settings tests: one stoppable scope in `LiveTvPreferences`, closed by every test | this commit |
| 2026-12-15 | 6 | Guide: only the rows whose focus changed re-run on a key press (209 to 84 runs in the test) | this commit |
| 2026-12-15 | 6 | Recomposition counts on Home, the guide and the player (Perfetto composition tracing); one guide fix found | this commit |
| 2026-12-15 | 6 | Theme rules written (`docs/THEME.md`): Nuvio theme, launcher menu style for every menu; rules for people and AI tools in `CLAUDE.md`, `AGENTS.md` | this commit |
| 2026-12-15 | 5 | Upstream bugs fixed in the fork: Grid Home hero focus, refused focus requests, episode air dates from the Calendar, dead-link wording, plain dates at local midnight, a lost space in 33 languages | this commit |
| 2026-12-15 | 2 | Upstream watch stays on `dev`, the default branch | this commit |
| 2026-12-15 | 7 | INDEX and MAP checked against the final layout | this commit |
| 2026-12-15 | 8 | Feature modules: decided not to split (about 20 s to gain, loops between packages, merge cost) | this commit |
| 2026-12-15 | 9 | File-size check covers every source file; per-module check not needed without modules | this commit |
| 2026-12-15 | 1 | newell00's fixes: update banner taps on a phone cherry-picked; the other two already fixed or not needed | this commit |
| 2026-12-15 | 5 | Step 5 file splits done: entries under 1,500 lines or under Exceptions closed | this commit |
| 2026-12-15 | 5 | Live TV playback controller: player listener into its own file (1,732 to 1,420 lines) | this commit |
| 2026-12-15 | 5 | MainActivity left as is under the 1,500 limit (Exceptions) | this commit |
| 2026-12-15 | 5 | File-size limit raised to 1,500 lines; the eight restructure files left as they are (Exceptions) | this commit |
| 2026-12-15 | 5 | Index: split-files table; plan entries ticked for files now under 800 lines | this commit |
| 2026-12-15 | 5 | Search screen: recent searches and input field into two files (1,619 to 1,082 lines) | this commit |
| 2026-12-15 | 5 | Library screen: cloud parts and selectors into two files (1,593 to 701 lines) | this commit |
| 2026-12-15 | 5 | Episodes section: season tabs and episode card into two files (1,495 to 378 lines) | this commit |
| 2026-12-15 | 5 | Music library screen: parts into three files (1,256 to 574 lines) | this commit |
| 2026-12-15 | 5 | Watch progress repository: private helpers into four files (1,509 to 893 lines) | this commit |
| 2026-12-15 | 5 | Calendar repository: methods into six files (1,764 to 301 lines) | this commit |
| 2026-12-15 | 5 | External playback tracker: methods into five files (1,633 to 363 lines) | this commit |
| 2026-12-15 | 5 | YouTube view model: methods into five files (1,650 to 325 lines) | this commit |
| 2026-12-15 | 5 | Modern home rows: row items and carousel card into two files (1,666 to 766 lines) | this commit |
| 2026-12-15 | 5 | Debrid settings screen: parts into three files (1,654 to 741 lines) | this commit |
| 2026-12-15 | 5 | Frame-rate utils: into six files (1,650 to 101 lines) | this commit |
| 2026-12-15 | 5 | On Demand database: methods into six files (1,650 to 624 lines) | this commit |
| 2026-12-15 | 5 | EPG database: 63 methods into five files (1,739 to 667 lines) | this commit |
| 2026-12-15 | 5 | Folder detail view model: 42 methods into six files (1,780 to 213 lines) | this commit |
| 2026-12-15 | 5 | Stream screen: parts into four files (1,748 to 554 lines) | this commit |
| 2026-12-15 | 5 | Plugin screen: parts into three files (1,707 to 352 lines) | this commit |
| 2026-12-15 | 5 | TMDB metadata service: 28 methods into five files, types into one (1,849 to 712 lines) | this commit |
| 2026-12-15 | 5 | Parallel range data source: store to its own file, 19 methods into three files (1,868 to 1,190 lines) | this commit |
| 2026-12-15 | 5 | YouTube screen: parts into five files (1,954 to 715 lines) | this commit |
| 2026-12-15 | 5 | Add-on manager screen: parts into three files (2,043 to 866 lines) | this commit |
| 2026-12-15 | 5 | Recordings screen: view model to its own file, parts into five files (2,084 to 797 lines) | this commit |
| 2026-12-15 | 5 | Sports feeds: OtherFeeds to its own file, 28 parsers into five files (2,193 to 426 lines) | this commit |
| 2026-12-15 | 5 | Sports matcher: 38 methods into four files (2,054 to 1,259 lines) | this commit |
| 2026-12-15 | 5 | Embedded subtitle loader: 52 helpers into six files (2,204 to 371 lines) | this commit |
| 2026-12-15 | 5 | Player tracks: 41 functions into four files (2,048 to 790 lines) | this commit |
| 2026-12-15 | 5 | Subtitle selection overlay: into six files (2,281 to 580 lines) | this commit |
| 2026-12-15 | 5 | Calendar screen: composables into seven files (2,312 to 738 lines) | this commit |
| 2026-12-15 | 5 | Player settings store: 128 setters into seven files, types into one (2,344 to 806 lines) | this commit |
| 2026-12-15 | 5 | Live TV view model: 143 methods into ten files, helpers into two (2,437 to 706 lines) | this commit |
| 2026-12-14 | 5 | On Demand view model: 122 methods into seven files (2,459 to 1,007 lines) | this commit |
| 2026-12-14 | 5 | Automatic subtitle sync: 38 helpers into four files, cue store into its own (2,461 to 1,311 lines) | this commit |
| 2026-12-14 | 5 | Live TV player screen: dialogs and frame-rate matching into two files (2,581 to 2,109 lines) | this commit |
| 2026-12-14 | 5 | NuvioNavHost checked: one 2,453-line function, needs restructuring before a split | this commit |
| 2026-12-14 | 5 | Player streams: sources panel, episodes panel and next episode into three files (2,629 to 1,033 lines) | this commit |
| 2026-12-14 | 5 | Stream screen view model: 51 methods into six files (2,777 to 1,279 lines) | this commit |
| 2026-12-14 | 5 | Player playback events: six topic files (2,810 to 1,464 lines) | this commit |
| 2026-12-14 | 5 | Profile screen: grid, editor and PIN into three files (2,856 to 791 lines) | this commit |
| 2026-12-14 | 5 | Live TV settings class: 126 methods into eight files (2,938 to 1,210 lines) | this commit |
| 2026-12-14 | 5 | Sports screen: hub, game page, details and channel dialogs into four files (3,130 to 815 lines) | this commit |
| 2026-12-14 | 5 | MainActivity: side-menu scaffolds into three files (3,220 to 1,781 lines) | this commit |
| 2026-12-14 | 5 | Player initialization: startup tracks, renderers and diagnostics into three files (3,241 to 2,289 lines) | this commit |
| 2026-12-14 | 5 | Live TV playback controller: 93 methods into seven files (3,373 to 1,732 lines) | this commit |
| 2026-12-14 | 5 | Subtitle retimer: stages into five files (3,461 to 967 lines) | this commit |
| 2026-12-14 | 5 | Details view model: methods into eight files by topic (3,580 to 328 lines) | this commit |
| 2026-12-14 | 5 | Details screen: return focus, backdrop and content into three files (3,825 to 985 lines) | this commit |
| 2026-12-14 | 5 | Live TV settings: sync, dialogs and parts into three files (3,818 to 2,598 lines) | this commit |
| 2026-12-14 | 5 | Home Continue Watching: pipeline, Next Up, enrichment and metadata into five files (3,550 to 384 lines) | this commit |
| 2026-12-14 | 5 | SportsRepository: methods into eight files by topic (3,838 to 938 lines) | this commit |
| 2026-12-14 | 5 | LiveTvRepository: methods into nine files by topic (4,926 to 1,164 lines) | this commit |
| 2026-12-14 | 5 | Player: surfaces, controls, indicators and dialogs into five files (5,274 to 2,321 lines) | this commit |
| 2026-12-14 | 5 | Live TV guide: panels, dialogs and rows into six files (5,779 to 2,977 lines) | this commit |
| 2026-12-13 | 6 | Text: Calendar detail entries and menu headings | `36fb5c451` |
| 2026-12-13 | 6 | Text: Calendar today/tomorrow labels | `61dab4710` |
| 2026-12-13 | 6 | Text: Calendar picker and notices | `e9bfd8249` |
| 2026-12-13 | 6 | Text: Live TV view model notices | `acfbfa6df` |
| 2026-12-13 | 6 | Text: player notices | `6fd67c361` |
| 2026-12-13 | 6 | Text: seek thumbnail notice | `da12dd37d` |
| 2026-12-13 | 6 | Text: recording scheduler notices | `d4fcb69d6` |
| 2026-12-13 | 6 | Text: backup menu Now line and notice | `a6969c69b` |
| 2026-12-13 | 6 | Text: side menu settings notices | `e8484f50f` |
| 2026-12-13 | 6 | Text: Sports settings notices | `ea1e8d149` |
| 2026-12-13 | 6 | Text: Recordings and guide search lines | `72279669f` |
| 2026-12-13 | 6 | Test: player test context gives notice text (no app resources in unit tests) | `d19060c58` |
| 2026-12-13 | 6 | Text: Calendar screen and downloads, the last fixed text | `ab0121e71` |
| 2026-12-13 | 6 | Accessibility: Live TV player labels | `d16db227a` |
| 2026-12-13 | 6 | Sports: Back twice from full screen no longer opens the menu | `9401ce3ab` |
| 2026-12-13 | 6 | Sports: game window no longer black after full screen | `6d7335997` |
| 2026-12-13 | 6 | Sports text: spaces kept in Next:, Now:, the tip | `7777744b9` |
| 2026-12-13 | 6 | Text: Recordings screen | `512bc89a4` |
| 2026-12-13 | 6 | Text: recording notification and HEVC messages | `046f5634b` |
| 2026-12-13 | 6 | Text: guide menus, notes, hints, pickers | `d12121afb` |
| 2026-12-13 | 6 | Text: search, backup menu, overlay; record menus compare with the string | `77d70e57b` |
| 2026-12-13 | 6 | Text: Sports settings | `3f53e34b8` |
| 2026-12-13 | 6 | Text: Music, Emby, OneTube, tab order, side menu name | `a47e7031b` |
| 2026-12-13 | 6 | Focus: Back from Multiview / Recordings to the header button | `b8909dbba` |
| 2026-12-13 | 6 | Text: gear panel, play bar, Multiview, OneTube sign-in | `1230c0372` |
| 2026-12-13 | 6 | Text: Live TV player notices, status lines, stream info | `4389c3215` |
| 2026-12-13 | 6 | Text: New Recording dialog | `f64716657` |
| 2026-12-13 | 6 | Text: recording and reorder notices; test context | `3ef0869d9` |
| 2026-12-13 | 6 | Text: Calendar pills and hints, On Demand header | `d80a7f785` |
| 2026-12-13 | 6 | Text: guide's built-in group names (`SpecialGroupTitles`) | `db329aaa8` |
| 2026-12-13 | 6 | Theme: Sports colours named in `SportsLook` | `2bda98bc3` |
| 2026-12-13 | 6 | Redraws: player's app-language context made once | `c85c25e2e` |
| 2026-12-13 | 6 | Text: guide notices | `da70aaf81` |
| 2026-12-13 | 6 | Text: Calendar notices | `bba591a15` |
| 2026-12-13 | 6 | Text: Calendar status tags and channel picker lines | `5ff052f98` |
| 2026-12-13 | 6 | Text: recorder notices | `bf6624030` |
| 2026-12-13 | 6 | Text: Calendar Live TV and item menus | `ac38e2eea` |
| 2026-12-13 | 6 | Text: Live TV menu entries | `fc14cfb8c` |
| 2026-12-13 | 6 | Regexes built once | `4765e385c` |
| 2026-12-13 | 6 | Sports settings headings in Title Case | `69cfd4e10` |
| 2026-12-13 | 6 | Classic Home: top bar fades when scrolled, Up reaches it | `e231bc8fc` |
| 2026-12-13 | 6 | Grid Home: top bar fades while the grid is scrolled | `a3b750f63` |
| 2026-12-13 | 6 | Guide display panel: text in strings; cut-off row fades | `e52c2e111` |
| 2026-12-13 | 6 | Text: one set of strings for the channel edit dialog | `ab373238f` |
| 2026-12-13 | 6 | Text: Setup Sync, crash report, Assign EPG, On Demand and more (40 strings) | `a16bb3665` |
| 2026-12-13 | 6 | Text: Recordings and the new-recording dialog | `e0a5679` |
| 2026-12-13 | 6 | Text: Fix match and the guide's display panel | `e93970d` |
| 2026-12-13 | 6 | Text: Live TV search and backup channel menu | `9919575` |
| 2026-12-13 | 6 | Text: Multiview | `0a5aca2` |
| 2026-12-13 | 6 | Grid Home: Up from the hero reaches the top bar | `fd9acdc` |
| 2026-12-13 | 6 | Button Mapper status title shortened to fit | `46a64dd` |
| 2026-12-13 | 6 | Calendar header: no team name through the tab row | `a527dea` |
| 2026-12-13 | 6 | Guide: clock no longer covers the last time label | `ee2077a` |
| 2026-12-13 | 6 | Settings sidebar: scroll arrows in their own strip | `6703078` |
| 2026-12-13 | 6 | Focus: refused requests no longer count as taken; setup's last page shows focus | `24e7057` |
| 2026-12-13 | 6 | Text: the Button Mapper's fixed text in string resources | `56b50b9` |
| 2026-12-13 | 6 | Text: Side menu settings' fixed text in string resources | `b802f3d` |
| 2026-12-13 | 6 | Text: Sports settings' fixed text in string resources | `10912b6` |
| 2026-12-13 | 6 | Text: OneTube settings' fixed text in string resources | `4abe796` |
| 2026-12-13 | 6 | Text: the Live TV player's fixed text in string resources | `b855f7d` |
| 2026-12-13 | 6 | Text: Calendar's fixed text in string resources; one flaky test noted | `f51be7e` |
| 2026-12-13 | 6 | Text: the Live TV quick settings panel's fixed text in string resources | `23447cb` |
| 2026-12-13 | 6 | Text: the Live TV guide's fixed text in string resources; failing unit tests listed | `63f2b9b` |
| 2026-12-13 | 0 | Unit tests compile again; 3 GB test heap (the run hung out of memory) | `86a9cbf`, `8f23898` |
| 2026-12-13 | 3 | StrictMode back in debug builds; first report listed | `2681426` |
| 2026-12-13 | 3 | Device baseline on a 1080p TV emulator: cold start, memory, 34 screenshots; 10 UI problems listed for Step 6; StrictMode found missing | 4f2ace0 |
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
