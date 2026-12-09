# Launcher touchpoints

How to add code without growing this list: see `LAUNCHER_RULES.md`.

This branch is the Nuvio One release in `NUVIO_ONE_BASE` (now `1.2.0-beta.5`, commit `9804bf57a`)
plus the launcher layer. The edits listed below are the only changes to Nuvio One's files.

To check whether a bug is ours or Nuvio One's, build that tag. If the bug is there, it is theirs.

## New files (ours, no conflicts with Nuvio One)

| Feature | Files |
|---|---|
| Home button, accessibility takeover, phone setup, ADB setup, Button Mapper | `core/launcher/*`, `app/src/full` and `app/src/playstore` `LocalAdbSetupFactory`, `LoopbackAdbSetup` |
| Installed apps, hiding, renaming, icon packs | `core/apps/*`, `InstalledApp*` and `AppIconChoiceDialog`, `AppMoveMode` in `ui/components` |
| Apps page | `ui/screens/apps/AppsScreen.kt` |
| Notifications | `core/notification/*`, `ui/screens/home/NotificationsDrawer.kt` |
| Top-right clock, bell and settings gear | `HomeTopBarHeader.kt`, `HomeSettingsDrawer.kt` |
| Setup wizard | `ui/screens/setup/LauncherSetupWizard.kt` |
| Settings pages | `ButtonMapper*`, `ButtonCaptureDialog`, `DefaultLauncherSettingsContent`, `IconPackPickerDialog`, `LocalAdbSetupDialog` |
| Launcher strings | `res/values/strings_launcher.xml` (Nuvio One's `strings.xml` is untouched) |
| Activity hooks (Home/Apps keys, Button Mapper, navigation requests) | `core/launcher/LauncherHost.kt`, `ui/screens/setup/LauncherHostCompose.kt` |
| Apps row in Modern Home, Home top-right panels, side-menu profile picture | `ui/screens/home/ModernAppsRow.kt`, `ui/screens/home/LauncherHomeOverlays.kt`, `ui/components/LauncherSidebarProfile.kt` |
| Settings → Launcher (Home button, Apps row look, icon pack, Now Playing, troubleshooting) in the panel look | `ui/screens/settings/DefaultLauncherSettingsContent.kt`, `ui/components/LauncherPanel.kt`, `IconPackSettingsSection.kt` (its ViewModel), `IconPackPickerDialog.kt` |
| Apps row catalog pipeline | `ui/screens/home/HomeViewModelInstalledApps.kt` |
| Live TV manual zoom (per channel; reuses the movie player's zoom dialog) | `livetv/player/LiveVideoZoomViewModel.kt`; hooks in `LivePictureShape`, `LivePlayerSurface`, the Live TV player screen, the guide and the gear panel |
| Media-server items in an external player (follow the Player setting; report where it stopped) | `data/mediaserver/ServerExternalPlayback.kt`; hooks: two lines in `StreamScreen` (`routePlayback`, `routeAutoPlay`), one in `StreamScreenViewModel.launchExternalPlayer`, one in `MainActivity` (the external-player result) |
| Separate subtitle style for ASS/SSA with a "Customize ASS/SSA styling" switch (libmpv; ExoPlayer ASS stays styled by the file): ported as-is from NuvioTV, not our own code | NuvioMedia/NuvioTV commits `233dd1f3b`, `4db6cbabd`, `8efa5ca57`, `8ce69c2a1` (PRs #4768, #4779); files: `NuvioMpvSurfaceView`, `SubtitleStyleSidePanel`, `SubtitleSelectionOverlay`, `PlayerSettingsDataStore`, `PlayerScreen`, `PlayerUiState`, `PlayerRuntimeController*`. Nuvio One 1.2.0-beta.4.2.1 does not have them yet: when it does, take its version |
| Home rows stay at their start when items are added in front | `ui/screens/home/LauncherRowStartKeeper.kt` |
| Merge-driver setup for files that are wholly ours | `.gitattributes`, `scripts/setup-merge-drivers.sh` |
| Manifest entries (HOME/ALL_APPS filters, services, boot receiver, queries) and Gradle settings | `app/src/launcher/AndroidManifest.xml`, `app/launcher.gradle` |
| Tests | `core/apps/*Test`, `core/launcher/*Test`, `core/sync/LauncherHomeCatalogSyncTest` |

## Nuvio One files we edit (keep each edit small; re-check on every Nuvio One update)

| File | What the hook does |
|---|---|
| `MainActivity.kt` | One `LauncherHost` property and about 10 one-line calls into it (`onCreate`, `onResume`, `onPause`, `onDestroy`, `onNewIntent`, `onWindowFocusChanged`, `onDispatchKeyEvent`, `onMappedKeyEvent`, `suppressAppExit`), plus `LauncherSetupGate`, `LauncherNavigationEffects`, `LauncherProfileSwitchEffect`, `attachListChannelsToProfile`, the Apps and Settings menu entries, sidebar `launcherMode`, the floating-pill profile and `hideSidebarRail` (two lines, `Fork:`: only Music hides the side menu rail / floating pill; Nuvio One 1.2.0-beta.4 hides them in every section, which left "Collapse sidebar", "Hide floating pill" and "Floating Pill Shows Profile" with nothing to control). The logic is in `core/launcher/LauncherHost.kt` and `ui/screens/setup/LauncherHostCompose.kt` |
| `music/MusicSettings.kt` | "Keep music playing" defaults to on (one token), so Music carries on in the background behind the Now playing card |
| `MainActivity.kt` (`setContent`) | `setContent` became `setLauncherContent(this)` (`core/launcher/AccessibilityTreeGate.kt`): the same content, with the accessibility tree switched off while only the launcher's own service is running (no screen reader) |
| `MainActivity.kt`, `ModernSidebarBlurPanel.kt` | Hold OK on a side-menu app: `onLongClick` on `SidebarNavigationItem` and `LegacySidebarButton` asks `LauncherSidebarAppMenuRequest`, and one `LauncherSidebarAppMenu()` call after `LauncherNavigationEffects` shows the app menu (`launcher/LauncherSidebarAppMenu.kt`) |
| `MainActivity.kt`, `updater/ui/UpdateDialogs.kt` | Update banners instead of Nuvio One's update card: MainActivity calls `LauncherUpdateBannerHost` (in `LauncherUpdateBanner.kt`; a stub in playstore) in place of `UpdateBannerHost` and no longer calls `WhatsNewPopupHost`. The wrapper runs Nuvio One's `UpdateBannerHost` unchanged, with `showBanner = false`, and draws the banner over the content. `UpdateReleaseNotesDialog` calls `readableNotes()` (keeps the notes' line breaks) |
| `PlayerSettingsDataStore.kt`, `PlaybackPlayerSettings.kt`, `app/build.gradle.kts` | Built-in VLC left out (APK size): packaging excludes `libvlc.so`/`libvlcjni.so` unless `-PincludeVlc=true`; a saved VLC choice reads as Auto and the option is hidden when the library isn't installed (`launcher/LauncherVlc.kt`). One line in each Kotlin file |
| `audiosync/asr/AsrModel.kt`, `app/build.gradle.kts` | Audio sync's speech engine downloaded with the model instead of bundled: four one-line hooks in `AsrModel` call `launcher/SherpaRuntime.kt`; the sherpa-onnx AAR is no longer a dependency, its Kotlin API is vendored in `com/k2fsa/sherpa/onnx` (only the library-loading line changed) |
| `NuvioApplication.kt` | Heavy services made lazy and started off the main thread so the accessibility service can bind early; `LauncherIdleCompile.arm` (a waiting speed-up compile runs at the next standby); `LauncherImageLimits.capToScreen` in the image loader (no picture decoded larger than the screen) |
| `AndroidManifest.xml` | `MainActivity` launch mode `singleTask`, and the app-icon aliases (Nuvio One's icon activities became `activity-alias`). Everything else of ours is in `app/src/launcher/AndroidManifest.xml` |
| `full/AndroidManifest.xml` | `WRITE_SECURE_SETTINGS` permission (full flavor only) |
| `app/build.gradle.kts` | One `apply(from = "launcher.gradle")` at the end. App id, update repo, default Nuvio account server and key, ADB libraries and test deps are all in `app/launcher.gradle` |
| `HomeScreen.kt` | One `LauncherHomeOverlays(...)` call (top bar, settings and notifications drawers; the code is in `LauncherHomeOverlays.kt`; Nuvio One's Downloads button is the first button in our bar and keeps its `downloadsFocusRequester`), the `onNavigateToSettings` and `onOpenLibrary` parameters (the gear panel's Library button), and `hasInstalledAppsContent` in the loading and empty-state checks |
| `ModernHomeRows` | Four calls into `ModernAppsRow.kt` (`rememberModernAppsRow`, `ModernAppsRowEffects`, `moveKeysModifier`, `ModernAppsRowTile`), one `LauncherKeepRowAtStart` call (`Fork:`) and the `InstalledApp` branches of exhaustive `when`s |
| `ClassicHomeContent`, `GridHomeContent`, `ModernHomeContent`, `ModernHomeRowsList`, `ModernHomeModels`, `ModernHomePresentation` | The Apps row as a row type (`when` branches, `InstalledAppsHomeRow` call) and "Home key / second Back goes to the top" (`focusTopOfHome`, still inline: it uses these files' local state) |
| `ModernHomeRowsList.kt`, `livetv/home/LiveTvHomeRow.kt` | Up from the top row opens a Live TV row tucked above it directly (`LiveTvHomeReveal.revealFromBelow()`, the reveal spot's `FocusRequester`; `liveTvOnTopRow()` says when it is tucked there, also with the row set below Continue watching and none showing) before a plain move Up, which could reach the launcher's top-right buttons |
| `HomeViewModel`, `HomeViewModelCatalogPipeline`, `HomeViewModelCatalogUtils`, `HomeUiState`, `CatalogOrderViewModel` | The Apps row is a catalog entry, so it can be reordered and turned off in Reorder Home Catalogs |
| `NuvioNavHost.kt`, `Screen.kt` | Apps route, settings navigation, `onOpenLibrary` for Home, side-menu room on Curio |
| `SettingsScreen`, `SettingsCatalog`, `SettingsSearch`, `SideMenuSettingsContent`, `CalendarModels` (`SideMenuPages`) | Default Launcher and Remote Buttons settings, Apps, Curio and Settings menu toggles |
| `LayoutPreferenceDataStore`, `LayoutSettingsViewModel`, `LayoutCardSettings`, `LayoutHomeSettings` | Tile size and "pill shows profile" settings |
| `ModernHomeRows.kt` (row scroll), `InstalledAppsHomeRow` | `rememberRowEndEase(...)` around the row's `BringIntoViewSpec`: near a row's end the scroll asks for no more than is left, so it eases into the end instead of stopping hard (`Fork:`) |
| `ModernHomeRows.kt` (`ModernCarouselCard`), `CollectionRowSection.kt` | `rememberSettledFocus(isFocused)` decides when a collection card's focus GIF starts: only after focus rests about half a second (`Fork:`) |
| `ui/navigation/NuvioNavHost.kt` (`rootComposable`) | `LauncherSectionBack(route)` for menu pages: Back on Search, Library, Discover and Apps opens the side menu, like the Live TV pages (`Fork:`) |
| `MainActivity.kt` (side menu Back) | `launcherMode` and the menu's Back in `dispatchKeyEvent` follow `suppressAppExit()` (the launcher never exits), not whether Home is confirmed. As the Home app: Home's last Back opens the Modern menu too (the classic drawer already did); with either menu open, Back from another page goes Home, on Home it just closes the menu (`Fork:`) |
| `ui/screens/account/AuthQrSignInScreen.kt` | `PhoneSignInBridge.Hook(...)`: hands the sign-in link and the first-run Skip to the phone setup page (`core/launcher/PhoneSetupExtras.kt`) (`Fork:`) |
| `youtube/YouTubeScreen.kt` | `OneTubeAutoSignIn(...)`: signed out, where a tab would show the "sign in" message, sign-in starts once per visit so the code/QR card shows straight away; the page's spinner branch also covers the wait for the code (`OneTubeAutoSignInState.covering`) (`Fork:`) |
| `livetv/data/BackgroundWork.kt` | `awaitIdle()` first waits for `LauncherInFront.await()`: Live TV's keep-up-to-date work (Home rows' 30 s refresh, guide clean-up, On Demand imports) also waits while another app is in front, not just Nuvio's own player (`Fork:`) |
| `AndroidTvChannelSyncService.kt`, `livetv/home/LiveTvLauncherRows.kt` | Early return on `LauncherHomeChannels.publish()` (false) in `start()`, `onForegroundChanged()` and `doRefresh()`: no rows for the TV's own Home screen. Their receivers, job and provider are removed in `app/src/launcher/AndroidManifest.xml` (`Fork:`) |
| `ui/screens/settings/SportsSettingsContent.kt` | One `WatchedGameAlertsSetting()` call under Score Delay (Watching): the "No Score Alerts for the Game You're Watching" switch. The switch and the alert logic are in `core/launcher/LauncherWatchedGameAlerts.kt` (`Fork:`) |
| `MainActivity.kt` (screensaver wiring), `HomeScreen.kt`, `PosterOptionsDialog.kt`, `MetaDetailsScreen.kt` (Rate) | Nuvio One fixes until upstream has them, in `launcher/LauncherNuvioFixes.kt`: `rememberMusicActive()` instead of reading Music's whole state, which ticks with the play position and redrew the app's frame several times a second; `&& rememberCurioOn()` on the three Curio Rate buttons, which showed with Curio switched off (`Launcher:`) |
| `data/local/BadStreamLinks.kt`, `livetv/data/LiveTvRepository.kt` (`linkShapeSummary`), `core/network/LineSpeedTest.kt`, `core/player/PlaybackLinkCheck.kt` | Speed fixes until upstream has them: bad-link keys hexed with `lowerHex` (same text, no `String.format` per byte, on every stream of every sort); the playlist link counts use `LinkShapes`' regexes built once, not four per line at every start; the speed test opens 20 downloads at once, not 60; no stack trace taken on every playback start (`Launcher:`) |

## Our sign-in code (kept as on `dev`)

| What | Where |
|---|---|
| Trakt sign-in with PKCE, no client secret needed (secret optional) | `TraktAuthService.kt`, `TraktAuthDtos.kt` |
| Current profile for the Apps row's own per-profile order and hidden apps (not accounts) | `core/profile/ActiveProfile.kt` (new), `ProfileManager.kt` (sets it), `HeroBackdropState.kt` (reset hook) |
| Default Nuvio account server and public key | `app/build.gradle.kts` |
| Where each service gets its credentials from CI secrets: Trakt, Simkl, MDBList, Google Drive, Last.fm, Spotify, TMDB, IntroDB default | `.github/workflows/release.yml` |
| Spotify phone-link pages, Google OAuth branding pages | `site/`, `.github/workflows/pages.yml` |

MDBList, Simkl, Premiumize and the Nuvio account sign-in code are identical to Nuvio One's; only the
credentials differ, and those come from `release.yml`.

Branding: the app icons (all colour variants), logo, wordmark, TV banner and the app name "Nuvio TV Launcher" are ours.

## Left out on purpose (still only on `dev`)

- Anything from unreleased Nuvio One work (`fix/livetv-green`) and edits we made to Nuvio One's Live TV, Music and YouTube code.
- Continue Watching and Upcoming card resizing, and collection-folder scaling (the Tile size setting now only sizes the apps row).
- Essential-mode override in `SettingsScreen` (Nuvio One's behavior kept).
- Live TV list channels (made from Home rows, collection folders and library lists; no mylistsaddon.com sync).
- Per-profile YouTube, Music and Spotify sign-ins, and the Google Drive sign-in changes and logging (Nuvio One's versions kept).
- Docs, and `sync-upstream.yml` (still follows Nuvio One's `main`; to be repointed at release tags).

## Mobile view (branch `mobile`)

One app: the mobile view is the same UI in portrait. All of its code is in `app/src/main/java/com/nuvio/tv/mobile/`;
the hooks it needs in other files are listed in `mobile/README.md`.
