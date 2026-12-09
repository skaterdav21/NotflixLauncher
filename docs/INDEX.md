# Index: start here to find code

`tv/` = `app/src/main/java/com/nuvio/tv/`. **(L)** = launcher layer (ours); the rest is Nuvio One.
Every file of ours with its declarations: `docs/MAP.md` (generated). Our hooks in Nuvio One files: `LAUNCHER_TOUCHPOINTS.md`.
Read these before grepping; grep only inside the package they point to.

## Common tasks

| Task | Start in |
|---|---|
| Home key, Apps key, key handling | `core/launcher/LauncherHost.kt` (all `MainActivity` hooks), `LauncherAccessibilityService.kt`, `HomeKeyGesture.kt` |
| Button Mapper | `core/launcher/ButtonMapping*.kt`, `ButtonActionExecutor.kt`; UI `ui/screens/settings/ButtonMapper*` |
| Phone / ADB setup, grants, compile | `core/launcher/LauncherSetupPage.kt` (phone page), `PhonePairingSession.kt`, `LocalAdbSetup.kt`; `src/full/.../LoopbackAdbSetup.kt`; TV popup `ui/screens/settings/LocalAdbSetupDialog.kt` |
| Setup wizard | `ui/screens/setup/LauncherSetupWizard.kt` |
| Apps row, tiles, icon packs, backdrop | `ui/screens/home/ModernAppsRow.kt`, `AppsRowBackdrop.kt`; `core/apps/*`; `ui/components/InstalledAppCard*` |
| Apps page | `ui/screens/apps/AppsScreen.kt` |
| Top bar clock, weather, bell, gear panel | `ui/screens/home/HomeTopBarHeader.kt`, `HomeTopBarWeather.kt`, `HomeSettingsDrawer.kt`, `HomeQuickSettings.kt`, `NotificationsDrawer.kt`; wiring `LauncherHomeOverlays.kt` |
| Top bar Now Playing / sports score card | `ui/screens/home/HomeTopBarPlayingSlot.kt`, `HomeSportsCard.kt`; no alerts for the game being watched `core/launcher/LauncherWatchedGameAlerts.kt` (switch hooked into Sports settings) |
| Settings → Launcher page | `ui/screens/settings/DefaultLauncherSettingsContent.kt` (+ `LauncherPanel.kt`) |
| Side menu (entries, pinned apps, long-press) | `launcher/LauncherMenu.kt`, `launcher/LauncherSidebarAppMenu.kt`; `MainActivity.kt` (`LegacySidebarButton`), `ModernSidebarBlurPanel.kt` |
| Update banner / release notes | `src/full/.../updater/ui/LauncherUpdateBanner.kt`; Nuvio One's `UpdateDialogs.kt`, `UpdateViewModel.kt` |
| Home rows, layouts, Home landing | `ui/screens/home/HomeScreen.kt`, `ModernHomeContent.kt` / `ClassicHomeContent.kt` / `GridHomeContent.kt`, `HomeViewModel*.kt` |
| Live TV on Home | `livetv/home/*` (`LiveTvHomeRow.kt`, `LiveTvHomeReveal`) |
| Live TV guide / player | `livetv/ui/LiveTvGuideScreen.kt`, `livetv/ui/LiveTvPlayerScreen.kt`, `livetv/player/*`; playlists/EPG `livetv/data/*` |
| Movie/series player | `ui/screens/player/PlayerScreen.kt`, `PlayerRuntimeController*.kt`; settings `data/local/PlayerSettingsDataStore.kt`, `ui/screens/settings/Playback*Settings.kt` |
| Subtitles | `ui/screens/player/Subtitle*.kt`, `PlayerLibassCompat.kt`; style `ui/screens/settings/SubtitleAppearanceEditor.kt` |
| Audio sync (speech engine download) | `ui/screens/player/audiosync/`, `.../asr/AsrModel.kt`; `launcher/SherpaRuntime.kt` |
| Navigation routes | `ui/navigation/Screen.kt`, `NuvioNavHost.kt` |
| A setting's stored value | `data/local/*DataStore.kt` (search the key name there) |
| Strings | ours `res/values/strings_launcher.xml`; Nuvio One `strings.xml` |
| Build / APK size / CI | `app/launcher.gradle`, `scripts/check-apk-size.sh`, `.github/workflows/livetv-build.yml` |
| Ship a beta or release to Brock (merge latest Nuvio One + Brock's newest version branch, Claude only on conflict/failure, build, PR) | `.github/workflows/launcher-ship-beta.yml`, `launcher-ship-release.yml`, shared `launcher-prepare.yml`; `scripts/launcher_send_pr.sh`; quick check `scripts/launcher_quick_check.sh`, `launcher-quick-check.yml` |
| Startup speed of our code (install-time compile list) | `app/src/main/baselineProfiles/launcher-baseline-prof.txt` (Nuvio One's generated profiles leave the launcher out) |
| Work paused while another app is in front | `core/launcher/LauncherInFront.kt` (hooked into Live TV's `BackgroundWork.awaitIdle`) |

## Packages

## Modules (`settings.gradle.kts`)

| Module | What |
|---|---|
| `app` | The app. Flavors: `src/full` (sideload: updater, plugins, self-ADB), `src/playstore` (stubs). `src/launcher/AndroidManifest.xml` **(L)** merged into every variant; `app/launcher.gradle` **(L)** Gradle overrides |
| `mediaservicecore/*` | YouTube backend (youtubeapi, j2v8 JS engine, shared utils, commons-io) |
| `vpn-core`, `vpn-android` | Playback VPN (OpenVPN native) |
| `ffmpeg-decoder-downmix` | FFmpeg audio decoder with downmix |
| `baselineprofile` | Baseline profile generator |
| Not modules | `DV7/` (libdovi), `ci/` (benchmarks, checks), `scripts/`, `site/` (privacy page), `.github/workflows/` (`livetv-build.yml` test builds, `release.yml`) |

## `tv/` packages

| Package | What |
|---|---|
| `MainActivity.kt`, `NuvioApplication.kt`, `ModernSidebarBlurPanel.kt` | Activity, app init, side menu |
| `launcher/` **(L)** | Sidebar app menu, menu names, VLC switch-off, sherpa download, app icon aliases |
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
| `livetv/` | IPTV: `data` (playlists, EPG), `player`, `ui` (guide), `home` (Home live rows), `multiview`, `record`, `sports`, `calendar`, `ondemand` (VOD), `stalker`, `sync` |
| `music/` | Music section (Spotify, Emby, local, downloads) |
| `youtube/` | YouTube player, captions, chat |
| `updater/` + `src/full/.../updater/` | In-app updater; `ui/LauncherUpdateBanner.kt` **(L)** |
| `ui/navigation/` | `NuvioNavHost`, `Screen` routes |
| `ui/theme/` | Tokens, colours, type |
| `ui/components/` | Shared composables (cards, rows, sidebar); `InstalledApp*`, `AppIconChoiceDialog`, `AppMoveMode`, `LauncherPanel` **(L)** |
| `ui/screens/home/` | Home (Modern/Classic/Grid layouts, `HomeViewModel*`); **(L)**: `ModernAppsRow`, `AppsRowBackdrop`, `HomeTopBar*`, `HomeSettingsDrawer`, `HomeQuickSettings`, `LauncherHomeOverlays`, `NotificationsDrawer`, `LauncherRowStartKeeper` |
| `ui/screens/player/` | Player UI and runtime (`PlayerScreen`, `PlayerRuntimeController*`); `audiosync/` (speech-based subtitle sync), `autosync/`, `seekpreview/` |
| `ui/screens/settings/` | All settings pages (`SettingsScreen`, `SettingsCatalog`); **(L)**: `DefaultLauncherSettingsContent`, `ButtonMapper*`, `IconPack*`, `AppTileStyleDialog`, `LocalAdbSetupDialog` |
| `ui/screens/apps/` **(L)**, `ui/screens/setup/` **(L)** | Apps page; setup wizard and `LauncherHostCompose` |
| other `ui/screens/*` | detail, stream (source list), search, library, account, addon, collection, profile, party, ambient |
| `com/k2fsa/sherpa/onnx/` **(L)** | Vendored sherpa-onnx Kotlin API (audio sync) |
