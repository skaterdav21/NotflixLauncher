# Index: start here to find code

`tv/` = `app/src/main/java/com/nuvio/tv/`. **(L)** = launcher layer; the rest came from NuvioPlusIPTV (`UPSTREAM_BASE`), OneTube and Music from Nuvio One (hard fork: all of it is ours now).
Every launcher file with its declarations: `docs/MAP.md` (generated). Clean-up in progress: `docs/CLEANUP_PLAN.md`.
Read these before grepping; grep only inside the package they point to.

## Common tasks

| Task | Start in |
|---|---|
| Home key, Apps key, key handling | `core/launcher/LauncherHost.kt` (all `MainActivity` hooks), `LauncherAccessibilityService.kt` (Fire TV: `FireTvHomeCover.kt`), `HomeKeyGesture.kt`, focus lost after the TV wakes `WakeFocusRescue.kt` |
| Button Mapper | `core/launcher/ButtonMapping*.kt`, `ButtonActionExecutor.kt`; UI `ui/screens/settings/ButtonMapper*` |
| Phone / ADB setup, grants, compile | `core/launcher/LauncherSetupPage.kt` (phone page), `PhonePairingSession.kt`, `LocalAdbSetup.kt`; `src/full/.../LoopbackAdbSetup.kt` (Fire TV: `AdbTunnelVpnService`, since Fire OS refuses the TV's own connection) |
| Setup wizard | `ui/screens/setup/LauncherSetupWizard.kt` (stages; order set in `MainActivity` via `LauncherSetupGate`: sign-in first); QR first screen `PhoneSetupWelcome.kt` (phone signs in first: `SetupPhoneSignIn.kt`), its `PreflightChecklist.kt`; TV-step fallback `SetupComputerSteps.kt`; end `SetupSuggestions.kt`, then `SetupFinish.kt` (optimize now or at standby: `core/launcher/LauncherIdleCompile.kt`); launcher tools in Settings `settings/LauncherDeviceTools.kt` |
| Apps row, tiles, icon packs, backdrop | `ui/screens/home/ModernAppsRow.kt`, `AppsRowBackdrop.kt`; `core/apps/*`; `ui/components/InstalledAppCard*` |
| Apps page | `ui/screens/apps/AppsScreen.kt` |
| Top bar clock, weather, gear panel and its notifications | `ui/screens/home/HomeTopBarHeader.kt`, `HomeTopBarWeather.kt`, `HomeSettingsDrawer.kt`, `HomeQuickSettings.kt`, `HomeNotifications.kt` (the panel's Notifications section); clock and weather on/off `LauncherClockVisibility.kt`, in Settings `settings/LauncherClockWeatherSettings.kt`; wiring `LauncherHomeOverlays.kt` |
| Top bar Now Playing / sports score card | `ui/screens/home/HomeTopBarPlayingSlot.kt`, `HomeSportsCard.kt`; no alerts for the game being watched `core/launcher/LauncherWatchedGameAlerts.kt` (switch hooked into Sports settings) |
| Settings → Launcher page | `ui/screens/settings/DefaultLauncherSettingsContent.kt` |
| Side menu (entries, pinned apps, long-press) | `launcher/LauncherMenu.kt`, `launcher/LauncherSidebarAppMenu.kt`; `MainSidebarLegacy.kt` (`LegacySidebarButton`), `MainSidebarModern.kt`, `MainSidebarParts.kt`, `ModernSidebarBlurPanel.kt` |
| Update banner / release notes | `src/full/.../updater/ui/LauncherUpdateBanner.kt`; `UpdateDialogs.kt`, `UpdateViewModel.kt` |
| Home rows, layouts, Home landing | `ui/screens/home/HomeScreen.kt`, `ModernHomeContent.kt` / `ClassicHomeContent.kt` / `GridHomeContent.kt`, `HomeViewModel*.kt`; Continue Watching and Next Up: `HomeViewModelContinueWatching.kt`, `HomeViewModelCw*.kt` (Pipeline, Enrichment, Meta), `HomeViewModelNextUp*.kt` |
| Live TV on Home | `livetv/home/*` (`LiveTvHomeRow.kt`, `LiveTvHomeReveal`) |
| Live TV guide / player | `livetv/ui/LiveTvGuideScreen.kt` (+ `LiveTvGuide*.kt` parts), `livetv/ui/LiveTvPlayerScreen.kt` (dialogs in `LiveTvPlayerScreenDialogs.kt`, frame-rate matching in `LiveTvPlayerFrameRate.kt`), `livetv/player/*`; playlists/EPG `livetv/data/*` |
| Movie/series player | `ui/screens/player/PlayerScreen.kt` (+ `PlayerSurfaces`, `PlayerControlsOverlay`, `PlayerProgressControls`, `PlayerIndicators`, `PlayerDialogs`), `PlayerRuntimeController*.kt`; settings `data/local/PlayerSettingsDataStore.kt` (+ `PlayerSettingsDataStore<Topic>`, `PlayerSettingsTypes`), `ui/screens/settings/Playback*Settings.kt` |
| Subtitles | `ui/screens/player/Subtitle*.kt`, `PlayerLibassCompat.kt`; style `ui/screens/settings/SubtitleAppearanceEditor.kt` |
| Audio sync (speech engine download) | `ui/screens/player/audiosync/`, `.../asr/AsrModel.kt`; `launcher/SherpaRuntime.kt` |
| Navigation routes | `ui/navigation/Screen.kt`, `NuvioNavHost.kt` |
| A setting's stored value | `data/local/*DataStore.kt` (search the key name there) |
| Strings | launcher `strings_launcher.xml` (+ `strings_button_mapper_more.xml`); Live TV `strings_iptv_*.xml`; Sports `strings_sports_*.xml`; phone `strings_mobile_touch_hints.xml`, `strings_iptv_phone.xml`; the rest `strings.xml` and its siblings. Composables use `stringResource`, Sports `sportsText`, other code `context.withAppLocale()` |
| Phone layout (portrait phone only; the TV never sees it) | `mobile/` (`MobileMode.scaffoldShown`, its `README.md` lists the hooks); touch-worded hints `mobile/MobileTouchHints.kt`; phone guide `livetv/ui/LiveTvGuidePhone.kt` |
| UI rules: theme, menus, dialogs, focus | `docs/THEME.md`; menus `ui/components/NuvioMenu.kt` (`NuvioMenuDialog`, `NuvioMenuRow`), dialogs `ui/components/NuvioDialog.kt` |
| Colours of our screens | `ui/theme` (Nuvio's); named sets `livetv/sports/SportsDesign.kt` (`SportsLook`), `GuideColors` and backdrops in `livetv/ui/LiveTvComponents.kt`, `youtube/OneTubeColors.kt` |
| Build / APK size / CI | `app/launcher.gradle`, `scripts/check-apk-size.sh`, `.github/workflows/livetv-build.yml` |
| Ship to Brock (Brock's newest version branch + his dev + your work branch, Claude only on conflict/failure, quick check, PR) | `.github/workflows/launcher-ship.yml`; `scripts/launcher_send_pr.sh`; quick check `scripts/launcher_quick_check.sh`, `launcher-quick-check.yml` |
| Startup speed of our code (install-time compile list) | `app/src/main/baselineProfiles/launcher-baseline-prof.txt` (the generated profiles leave the launcher out) |
| Work paused while another app is in front | `core/launcher/LauncherInFront.kt` (hooked into Live TV's `BackgroundWork.awaitIdle`) |

## Packages

## Split files (Dec 2026, `1.2.6-splits`)

A big file's parts sit next to it as `<Name><Part>.kt` in the same package. A class's methods become `internal fun Class.method()` extensions there, so `vm.load()` still reads the same; an object's or companion's become `Obj.fn` extensions (callers outside the package import them by name). Look in the main file for state and the constructor, and in the parts for behaviour.

| Main file | Parts (`<Name><Part>.kt`, same folder) |
|---|---|
| `livetv/data/LiveTvRepository` | Channels, Downloads, GuideBuild, GuideMatch, GuideRanges, GuideRead, Providers, Refresh, Sources |
| `livetv/data/LiveTvPreferences` | Calendar, ChannelState, Channels, Extras, Json, Profiles, Sources, Sync |
| `livetv/data/EpgDatabase` | Revisions, Reads, Sources, Writes, Sports (`scanListingsGrouped`, `scanSportsRows` stay in the class: Sports tests look for them on the call stack) |
| `livetv/ui/LiveTvViewModel` | BackupNames, Backups, BuildUi, Catchup, Channels, Controls, Details, Editing, Guide, Recording, RecordingPlayback, Zap |
| `livetv/ui/LiveTvGuideScreen` | `LiveTvGuide`: Dialogs, EpgPanel, Grid, Groups, LogoPanel, Scale |
| `livetv/ui/LiveTvPlayerScreen` | `LiveTvPlayerScreenDialogs`, `LiveTvPlayerFrameRate` |
| `livetv/player/LiveTvPlaybackController` | `LiveTvPlayback`: Engine, Listener (the player listener), Recording, Recovery, Shift, Stall, Tracks, Tune |
| `livetv/ondemand/OnDemandViewModel` | Browse, HomeActions, HomeCache, HomePaging, HomeRows, Match, Tidy |
| `livetv/ondemand/OnDemandDatabase` | Learning, Posters, Import, Genres, Episodes, Queries |
| `livetv/sports/SportsRepository` | Events, Fetch, Games, Lifecycle, Matching, Scores, Settings, Updates |
| `livetv/sports/SportsMatcher` | Guide, Store, Table, Terms |
| `livetv/sports/SportsFeeds` | Football, Wrestling, Espn, Races, Summary; other feeds `SportsOtherFeeds` |
| `livetv/sports/SportsScreen` | `SportsHub`, `SportsGamePage`, `SportsGameDetails`, `SportsChannelDialogs` |
| `livetv/calendar/CalendarScreen` | `Calendar`: DayRows, Games, Grids, Hero, Month, Parts, Week |
| `livetv/calendar/CalendarRepository` | Follow, Build, Episodes, Guide, Recording, Live |
| `livetv/record/RecordingsScreen` | `RecordingsViewModel`; `Recordings`: Cards, Tabs, Schedule, Dialogs, Labels |
| `ui/screens/player/PlayerScreen` | `PlayerSurfaces`, `PlayerControlsOverlay`, `PlayerProgressControls`, `PlayerIndicators`, `PlayerDialogs` |
| `ui/screens/player/PlayerRuntimeController*` | Tracks: SubtitleAutoSelect, SubtitleMatching, TrackRestore, VideoFormat. Events: AudioDelay, IssueReport, Overlays, ScrobbleEvents, StreamInfo, WatchProgress. Stream switching: EpisodesPanel, NextEpisode, SourcePanel. Initialization: Diagnostics, Renderers, StartupTracks |
| `ui/screens/player/SubtitleSelectionOverlay` | `SubtitleSelection`: Cards, Controls, Focus, Items, Rails, StyleRail |
| `ui/screens/player/ParallelRangeDataSource` | `ParallelRange`: Chunks, InFlight, Reads; `PrefetchWindowStore` |
| `ui/screens/player/autosync/*` | `AutoSyncRetime`: Activity, DelayOnly, Dp, GroupedReply, Sparse. `AutoSyncReference`: Prepare, Profiles, Ranking; `AutoSyncSubtitleLoading`, `EmbeddedSubtitleCueStore`. `EmbeddedSubtitleTimelineLoader` → `EmbeddedSubtitle`: Cues, Ebml, Fetch, Matroska, Mp4, Pgs |
| `core/player/FrameRateUtils` | `FrameRate`: Cache, Display, Detect, Containers, HttpProbe, Local |
| `core/player/ExternalPlaybackTracker` | `ExternalPlayback`: Launch, Result, Persist, AutoNext, Progress |
| `core/tmdb/TmdbMetadataService` | `TmdbMetadata`: Trailers, Related, Entity, Images, People, Models |
| `data/local/PlayerSettingsDataStore` | Audio, AutoPlay, Buffer, Decoder, Languages, Playback, Subtitles; `PlayerSettingsTypes` |
| `data/repository/WatchProgressRepositoryImpl` | `WatchProgressRepository`: Sync, Metadata, Providers, History |
| `ui/screens/detail/MetaDetailsViewModel` | Comments, Library, Load, NextToWatch, Observe, Related, Trailer, Watched |
| `ui/screens/detail/MetaDetailsScreen` | `MetaDetails`: Backdrop, Content, ReturnFocus |
| `ui/screens/detail/EpisodesSection` | `Episodes`: SeasonTabs, Card |
| `ui/screens/home/HomeViewModel` (Continue Watching) | `HomeViewModelCw`: Pipeline, Enrichment, Meta; `HomeViewModelNextUp`, `NextUpEpisodes` |
| `ui/screens/home/ModernHomeRows` | `ModernHome`: RowItems, CarouselCard |
| `ui/screens/home/ModernHomeContent` | `ModernHomeContentHelpers` (hero section, item relocation, read scope) |
| `ui/screens/stream/StreamScreen` | Backdrop, Sections, List, Card |
| `ui/screens/stream/StreamScreenViewModel` | `StreamScreen`: Badges, External, Filter, Playback, Resolve, SourceChips |
| `ui/screens/collection/FolderDetailViewModel` | Load, Layout, Paging, FocusState, Sources, Preview |
| `ui/screens/library/LibraryScreen` | `Library`: Cloud, Selectors |
| `ui/screens/search/SearchScreen` | `Search`: Recent, InputField |
| `ui/screens/addon/AddonManagerScreen` | `AddonManager`: EntryCards, Dialogs, Cards |
| `ui/screens/plugin/PluginScreen` | `Plugin`: Cards, Dialogs, Repos |
| `ui/screens/profile/ProfileSelectionScreen` | `ProfileSelection`: Grid, Editor, Pin |
| `ui/screens/settings/LiveTvSettingsContent` | `LiveTvSettings`: Dialogs, Parts, Sync |
| `ui/screens/settings/SettingsScreen` | `SettingsDetailPane`, `SettingsIntegrations` |
| `ui/screens/settings/DebridSettingsScreen` | `DebridSettings`: Dialogs, Rules, Auth |
| `youtube/YouTubeScreen` / `YouTubeViewModel` | Screen: Content, Panels, Chips, Menu, Cards. View model: Browse, Rows, Menu, Items, Playback |
| `music/MusicLibraryScreen` | `MusicLibrary`: Rail, Tiles, Playlist |
| `MainActivity` (side menu) | `MainSidebarLegacy`, `MainSidebarModern`, `MainSidebarParts` |

## Modules (`settings.gradle.kts`)

| Module | What |
|---|---|
| `app` | The app. Flavors: `src/full` (sideload: updater, plugins, self-ADB), `src/playstore` (stubs). `src/launcher/AndroidManifest.xml` **(L)** merged into every variant; `app/launcher.gradle` **(L)** Gradle overrides |
| `mediaservicecore/*` | YouTube backend (youtubeapi, j2v8 JS engine, shared utils): SmartTube's, pinned in `third_party/MediaServiceCore`, our changes in `*/ours/`; see `docs/ONETUBE_ENGINE.md` |
| `vpn-core`, `vpn-android` | Playback VPN (OpenVPN native) |
| `ffmpeg-decoder-downmix` | FFmpeg audio decoder with downmix |
| `baselineprofile` | Baseline profile generator |
| Not modules | `DV7/` (libdovi), `ci/` (benchmarks, checks), `scripts/`, `site/` (privacy page), `.github/workflows/` (`livetv-build.yml` test builds, `release.yml`, `launcher-ship.yml`) |

## `tv/` packages

| Package | What |
|---|---|
| `MainActivity.kt`, `NuvioApplication.kt`, `MainSidebar*.kt`, `ModernSidebarBlurPanel.kt` | Activity, app init, side menu |
| `launcher/` **(L)** | Sidebar app menu, menu names, sherpa download, app icon aliases |
| `core/launcher/` **(L)** | Home key (accessibility service), Button Mapper, phone/self-ADB setup, boot receiver, idle compile, volume keys, `LauncherHost` (all MainActivity hooks) |
| `core/apps/` **(L)** | Installed apps, tile shape/size/art, backdrops, icon packs, hidden apps |
| `core/notification/` **(L)** | Notification listener for the bell |
| `core/player/` | Playback plumbing: DV/HDR, AFR, external players, autoplay selection, trailers |
| `core/sync/` | Cloud sync of addons, library, profiles, settings, plugins |
| `core/tracking/`, `core/trakt/`, `data/simkl/`, `data/mdblist/` | Trakt/Simkl/MDBList progress and lists |
| `core/debrid/`, `core/cloud/`, `core/torrent/` | Debrid, cloud libraries, torrent engine |
| `core/server/` | Local web pages for phone config (addons, posters, debrid formatter) |
| `core/auth/`, `core/profile/` | Supabase account, profiles |
| `core/di/` | Hilt modules |
| other `core/*` | network, image loading, diagnostics, deeplinks, party (watch together), tmdb, streams badges, VPN |
| `data/local/` | DataStores (all settings: `PlayerSettingsDataStore`, `LayoutPreferenceDataStore`, `ThemeDataStore`, ...) |
| `data/repository/`, `data/remote/`, `data/mapper/` | Addon/catalog/meta/stream repositories, APIs, DTO mapping |
| `data/mediaserver/` | Plex, Jellyfin, Emby, Silo |
| `domain/` | Models and repository interfaces |
| `livetv/` | IPTV: `data` (playlists, EPG), `player`, `ui` (guide), `home` (Home live rows), `multiview`, `record`, `sports`, `calendar`, `ondemand` (VOD), `stalker`, `sync`; smaller: `model`, `thumbs` (channel previews), `crash` (crash reports), `lists`, `branding` (logos), `parental`, `profile`, `reminders`, `startup`, `guide` |
| `mobile/` | Phone layout: scaffold, bottom bar, hero, settings list, touch hints (`MobileMode`) |
| `music/` | Music section (Spotify, Emby, local, downloads) |
| `youtube/` | OneTube: screen, player, captions, chat; colours `OneTubeColors` |
| `updater/` + `src/full/.../updater/` | In-app updater; `ui/LauncherUpdateBanner.kt` **(L)** |
| `ui/navigation/` | `NuvioNavHost`, `Screen` routes |
| `ui/theme/` | Tokens, colours, type |
| `ui/components/` | Shared composables (cards, rows, sidebar); `InstalledApp*`, `AppIconChoiceDialog`, `AppMoveMode`, `NuvioMenu` **(L)** |
| `ui/screens/home/` | Home (Modern/Classic/Grid layouts, `HomeViewModel*`); **(L)**: `ModernAppsRow`, `AppsRowBackdrop`, `HomeTopBar*`, `HomeSettingsDrawer`, `HomeQuickSettings`, `HomeNotifications`, `LauncherClockVisibility`, `LauncherHomeOverlays`, `LauncherRowStartKeeper` |
| `ui/screens/player/` | Player UI and runtime (`PlayerScreen`, `PlayerRuntimeController*`); `audiosync/` (speech-based subtitle sync), `autosync/` |
| `ui/screens/settings/` | All settings pages (`SettingsScreen`, `SettingsCatalog`); **(L)**: `DefaultLauncherSettingsContent`, `ButtonMapper*`, `IconPack*`, `AppTileStyleDialog`, `LauncherDeviceTools` |
| `ui/screens/apps/` **(L)**, `ui/screens/setup/` **(L)** | Apps page; setup wizard and `LauncherHostCompose` |
| other `ui/screens/*` | detail, stream (source list), search, library, account, addon, collection, profile, party, ambient |
| `com/k2fsa/sherpa/onnx/` **(L)** | Vendored sherpa-onnx Kotlin API (audio sync) |
