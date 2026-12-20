# livetv/ (Live TV, Sports, Calendar, Recordings, On Demand)

Came with NuvioPlusIPTV; our changes sit on top. Files and declarations: `docs/MAP.md`.

## Where things live
- `data/`: playlists, EPG, settings (`LiveTvRepository`, `LiveTvPreferences`). The repository's state is in `LiveTvRepository.kt`; its work is
  extension functions in `LiveTvRepository<Topic>.kt`: Sources (adding and editing lists), Refresh, Downloads,
  Providers (Xtream, Stalker, add-ons), Channels, GuideBuild, GuideMatch, GuideRead, GuideRanges; `BackgroundWork` (heavy downloads and saves pause while a player is on screen).
  `LiveTvPreferences.kt` holds the stored settings and the calls tests use; the rest is in `LiveTvPreferences<Topic>.kt`:
  Profiles, Sources, Calendar, Channels, ChannelState, Extras (Sports, reminders, On Demand), Sync, Json.
- `ui/`: the guide (`LiveTvGuideScreen`, `LiveTvViewModel`, whose work is in `LiveTvViewModel<Topic>.kt`: Controls,
  Backups, Channels, RecordingPlayback, Catchup, Editing, Guide, Details, Recording, Zap, BuildUi, BackupNames;
  the guide's parts in `LiveTvGuide<Part>.kt`: `Grid` rows and
  header, `Groups` column, `EpgPanel`, `LogoPanel`, `Dialogs`, `Scale`), search, gear panel, the Live TV player screen. Phone-only guide pieces: `LiveTvGuidePhone.kt`.
- `player/`: playback (`LiveTvPlaybackController`; its work also in `LiveTvPlayback<Topic>.kt`: Shift, Recording,
  Tune, Stall, Tracks, Engine, Recovery), buffers, catch-up.
- `home/`: the Live TV rows on Home. `multiview/`, `record/` (recorder, schedules, Recordings screen: `RecordingsScreen`, `RecordingsViewModel`, parts in
  `Recordings<Part>.kt`: Cards, Tabs, Schedule, Dialogs, Labels), `calendar/`,
  `sports/` (hub, game page, feeds (`SportsFeeds`, parsers in `SportsFeeds<Topic>.kt`, `SportsOtherFeeds`), matcher; `SportsRepository` state in its own file, its work in
  `SportsRepository<Topic>.kt`: Updates, Fetch, Matching, Scores, Settings, Games, Events, Lifecycle; `SportsMatcher` with its
  Guide, Table, Store and Terms work in `SportsMatcher<Topic>.kt`; `probe/` checks which channels carry a game), `ondemand/` (VOD),
  `stalker/`, `sync/` (backups), `thumbs/` (channel previews), `crash/`.

## Use what's here
- Dialogs: `LiveDialog` (`ui/LiveTvComponents.kt`); in Sports, `SportsDialog` (`sports/SportsDesign.kt`). Don't add a third frame.
- Colours: `GuideColors` (`ui/GuideColors.kt`), `guideSurface()` / `guideSurfaceVariant()`, `SportsLook` in Sports.
- Text: `stringResource` in composables, `sportsText(...)` in Sports, `context.withAppLocale()` elsewhere (so the
  app's chosen language wins). Strings go in `res/values/strings_iptv_*.xml` (Sports: `strings_sports_*.xml`).
- Phone: gate phone-only UI on `MobileMode.scaffoldShown`; touch-worded hints via `touchHint(tv, touch)`
  (`mobile/MobileTouchHints.kt`). The TV layout must stay unchanged.

## Watch out
- Big files (the guide is over 5,000 lines): read the part you need with an offset, don't add to them; split first.
- Tests that build a `LiveTvRecordingScheduler` must give the mock Context `getString`: the alarm fires in the background.
