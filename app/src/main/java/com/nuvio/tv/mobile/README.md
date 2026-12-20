# Mobile version (`mobile` branch)

**Mobile means portrait.** It is the same app held upright: the TV screens stay as they are, and in portrait a few
screens change at the edges by asking `MobileMode.isMobileView` (or `rememberIsMobileView()` in Compose). In landscape,
and on a TV, every hook below does nothing. All mobile code lives in this package, `com.nuvio.tv.mobile`.

| File here | What it holds |
|---|---|
| `MobileMode.kt` | `MobileMode.isMobileView / isPortrait`, `rememberIsMobileView()` |
| `MobileScaffold.kt` | The bottom bar that replaces the side menu: up to five pages, or four plus a More button that lists every page (Settings is always in the list, even if hidden from the menu). Apps page left out; Search below the status bar |
| `MobileTuning.kt` | `mobileTap` (finger tap and long press), `mobileScrollX`, `mobileHomeRowPadding`, `mobileHomeRowsFraction` |

New phone code goes here. A file outside this package gets one line that calls in.

## Hooks in other files (keep each one line)

| File | Hook |
|---|---|
| `MainActivity.kt` | `if (rememberIsMobileView())` branch that shows `MobileScaffold` instead of the side menu |
| `core/apps/AppsRowVisibility.kt` | `shown` is false while the mobile scaffold is on screen (`MobileMode.scaffoldShown`): no Apps row; `refresh()` lets the scaffold make Home re-read it when the view changes |
| `ui/screens/home/ModernHomeContent.kt` | `mobileHomeRowPadding` (side margin), `mobileHomeRowsFraction` (rows' share of the height) |
| `ui/screens/home/HomeTopBarHeader.kt`, `ModernHomeRows.kt`, `ModernHomeRowsList.kt` | `mobileHomeRowPadding` for the header end margin, row titles, row start, Live TV row start |
| `ui/components/LightweightCard.kt`, `ContentCard.kt`, `GridContentCard.kt` | One `.mobileTap(...)` each: TV cards only took D-pad select |
| `ui/screens/detail/MetaDetailsScreen.kt`, `MetaDetailsBackdrop.kt` | `mobileScrollX()` on the details tab row, `mobileTap` on each tab, and a tap-to-close surface over the trailer (both the controls surface and the hero trailer without controls) |
| `ui/screens/setup/LauncherHostCompose.kt` | `LauncherSetupGate` returns early in the mobile view (and marks the setup done): no launcher setup |
| `ui/screens/home/LauncherHomeOverlays.kt` | The Home top bar (bell, settings gear, clock) is not drawn in the mobile view |
| `ui/screens/account/AuthQrSignInScreen.kt` | `mobileOpenLink` on the "go to nuvio.tv/link" line (a phone cannot scan its own QR), and `mobileTap` on its three buttons (Refresh QR / Sign out, Continue without account, email sign-in) |
| `ui/screens/ExperienceModeSelectionScreen.kt` | `mobileTap` on the two cards, `mobileHomeRowPadding` for the side margin |
| `ui/screens/player/PlayerScreen.kt`, `PlayerProgressControls.kt`, `PlayerIndicators.kt`, `PlayerDialogs.kt` | `mobileTap` on the player root (tap toggles the controls); `mobileTap` on the shared control, overlay and dialog buttons and the option cards; `SkipIntroButton.kt` has one too; `mobileSeek` + `mobileSeekHeight` on the progress bar (tap or drag to seek) |
| `ui/screens/settings/SettingsDesignSystem.kt`, `SettingsValueRows.kt` | `mobileTap` on the shared settings cards (rail items, tabs, toggle, action, option, multi-select and value rows), so most settings pages take taps |
| `ui/screens/settings/SettingsScrollIndicators.kt` | The horizontal scroll arrows over the tab rail are not drawn in the mobile view |
| `ui/screens/profile/ProfileSelectionScreen.kt`, `ProfileSelectionGrid.kt`, `ProfileSelectionEditor.kt`, `ProfileSelectionPin.kt` | `mobileTitleLineHeight` on the "Who's watching?" title so it does not overlap when it wraps; `MobileWrapRow` in place of the tiles' `Row` so all profiles and the + tile show (two per line) |
| `ui/screens/account/AccountSettingsContent.kt` | `mobileDp` narrows the name columns of the sync overview so the stat labels fit; labels never wrap |
| `ui/screens/home/ModernHomeContent.kt` (hero) | phone: full-width hero picture, rows pushed down, `MobileHomeHeroActions` (View Details, page dots) from `mobile/MobileHomeHero.kt` |
| `ui/screens/CatalogSeeAllScreen.kt`, `home/HomeScreen.kt`, `ModernHomeRows.kt`, `HomeViewModelPresentationPipeline.kt`, `collection/FolderDetailViewModel.kt` | phone: ">" after a row title opens the See-all grid (3 across, back arrow, no highlight); posters always vertical; touched card does not expand |
| `ui/screens/collection/CollectionEditorControls.kt` (`NuvioTextField`) | a finger tap starts typing (Settings search and other TV text fields) |
| `ui/screens/detail/HeroSection.kt` | `mobileTap` on the Play button and the action icon buttons (library, notify, watched, trailer, shuffle); `RatingActionButton.kt` the same for the rate button |
| `ui/screens/player/` (`AudioSelectionOverlay`, `SubtitleSelectionOverlay` (+ `SubtitleSelection*`), `SubtitleStyle*`, `SubtitleTimingDialog`, `VideoZoomDialog`, `ChaptersSidePanel`, `EpisodesSidePanel`, `StreamComponents`, `StreamInfoOverlay`, `PostPlayRecommendationOverlay`, `VodDownloadDialog`) | `mobileTap` on their cards and buttons; the audio and subtitle panels get narrower rails (`mobileDp`) and scroll sideways (`mobileScrollX`) |
| `ui/screens/library/LibraryScreen.kt`, `LibrarySelectors.kt` | `mobileTap` on the filter dropdowns and Saved/Cloud tabs; 140dp adaptive grid and status-bar padding in mobile |
| `ui/screens/detail/EpisodesSeasonTabs.kt` | `mobileTap` on the season tabs |
| `ui/screens/settings/*` and `ui/screens/account/*` (31 files with their own cards, buttons and dialogs) | `mobileTap` next to each `onClick` on Card/Button/Surface |
| `ui/screens/settings/ThemeSettingsScreen.kt`, `SectionScalingSettingsCard.kt` | Settings Style cards and Section scaling controls/preview stack vertically in mobile |
| `ui/screens/account/InputField.kt` | focus sets editing so the cursor shows after a finger tap |
| `ui/screens/addon/AddonManagerEntryCards.kt` (`ManageFromPhoneCard`), `ui/screens/plugin/PluginCards.kt` (`ManageFromPhoneCard`) | "Manage from phone" QR card renders nothing in mobile |
| `MainActivity.kt` (third hook) | `LocalLandscapePosterMode` is forced off on the phone, so posters are always vertical |
| `MainActivity.kt` (second hook) | passes the active profile to `MobileScaffold` for the bar avatar |
| `ui/screens/settings/SettingsDesignSystem.kt` (`SettingsWorkspaceSurface`) | no rounded frame on the phone; `SettingsScreen` outer padding is zero there |
| `ui/screens/search/SearchScreen.kt`, `SearchDiscoverSection.kt` | on the phone Discover shows under the search field (`MobileDiscoverInline.kt`), the compass button is hidden, the grid is 3 across, and the filter dropdowns take taps |
| `ui/screens/home/ModernHomeContent.kt` (hero) | phone: full-width hero picture, rows pushed down, `MobileHomeHeroActions` (View Details, page dots) from `mobile/MobileHomeHero.kt` |
| `ui/screens/CatalogSeeAllScreen.kt`, `home/HomeScreen.kt`, `ModernHomeRows.kt`, `HomeViewModelPresentationPipeline.kt`, `collection/FolderDetailViewModel.kt` | phone: ">" after a row title opens the See-all grid (3 across, back arrow, no highlight); posters always vertical; touched card does not expand |
| `ui/screens/collection/CollectionEditorControls.kt` (`NuvioTextField`) | a finger tap starts typing (Settings search and other TV text fields) |
| `ui/screens/detail/HeroSection.kt`, `MetaDetailsScreen.kt` | phone detail page: tall picture, centred logo and genres, full-width Play (`MobileActionRow`), meta line before the description, back arrow (`MobileBackArrow`) |
| `livetv/calendar/CalendarScreen.kt` (+ `CalendarHero`, `CalendarWeek`, `CalendarGrids`, `CalendarParts`), `livetv/sports/SportsHub.kt`, `livetv/sports/SportsGamePage.kt`, `livetv/sports/SportsMyTeams.kt`, `livetv/ui/LiveTvGuideScreen.kt`, `livetv/ui/LiveTvGuideGrid.kt` | the TV side margins (`start = 56..64.dp` etc.) use `mobileDp` (12dp on the phone) |
| `ui/screens/settings/SettingsScreen.kt` | Horizon (top-tab) style on the phone, plus: the phone shows a grouped section list first (`MobileSettingsList.kt`), the opened section gets a back header (`MobileSettingsHeader`), the tab rail is zero height, a search hit opens its section, and the Default launcher and Remote buttons sections are hidden |

## Checking the hooks

`grep -rn "tv.mobile" app/src --include=*.kt` lists every place outside this package that calls in.
| `ui/screens/home/ModernHomeRowsList.kt` | No blank scroll past the last row on a phone (`contentPadding` bottom) |
| `ui/screens/home/ModernHomeHero.kt` | Phone hero: centred logo and meta, bigger logo, no description |
| `ui/screens/home/ModernHomeContent.kt` | Phone hero is static: first catalog row's first title; full-width centred text; asks for its artwork once |
| `ui/screens/collection/FolderDetailScreen.kt` | Back arrow over the collection page on a phone (Modern layout) |
| `livetv/calendar/CalendarScreen.kt` (+ `CalendarHero`, `CalendarGrids`, `CalendarParts`) | Phone: centred hero, scrolling tab and filter rows, 3-wide poster grids |
| `livetv/sports/SportsScreen.kt`, `SportsHub.kt`, `SportsGamePage.kt` | Phone: Follow Teams in the scrolling chip bar, player stacked under the bars, no Multiview chip |
| `livetv/sports/SportsMyTeams.kt` | Phone: player sits under the hero card at full width |
| `livetv/sports/SportsPicker.kt` | Phone: stacked header, sports as a chip row, 2-wide team grid, status-bar padding |
| `livetv/ui/LiveTvGuideScreen.kt`, `LiveTvGuideGrid.kt`, `LiveTvGuideScale.kt` | Phone: logos-only channel column, small header, no preview, 90-minute window |
| `youtube/YouTubeScreen.kt` | Phone: header is mark + search/settings/account; no clock, bug button or scroll arrows |
| `music/MusicScreen.kt`, `music/MusicHomeScreen.kt` | Phone: tab pill scrolls beside the buttons; smaller hero record; hero buttons wrap |
| `mobile/MobileTuning.kt` | New `mobileSp(tv, mobile)` text-size helper |
| `ui/screens/home/ModernHomeCarouselCard.kt` | No focus glow on a phone |
| `ui/screens/home/ModernHomeContent.kt` | Swipe the phone hero to change title (watches touches in the hero area without consuming them) |
| `ui/screens/detail/*Section.kt`, `HeroSection.kt` | Phone: 16dp side margins; Play button doesn't grow past the screen |
| `livetv/ui/LiveTvGuideScreen.kt` | Phone: tap a channel or show to play; swipe the list; no "now" chip |
| `livetv/sports/*` | Phone: tap opens details, hold plays in the window on All Events; Sports starts with nothing playing; hero swipe; Tables, League Networks and game page stack |
| `ui/screens/profile/ProfileSelectionScreen.kt`, `ProfileSelectionGrid.kt`, `ProfileSelectionEditor.kt`, `ProfileSelectionPin.kt` | Phone: touch buttons (`MobileButton`), finger long-press manages a profile, Edit Profile stacks and scrolls |
| `ui/screens/settings/ProfileSettingsContent.kt`, `MainActivity.kt` | Phone: no "Return to profile picker after" row and no idle return; `MobileMode.switchProfile` feeds the Settings "Switch profile" row |
| `ui/screens/player/PlayerScreen.kt` | Phone: back button top-left exits the player; Skip button lifted clear of the control bar |
| `ui/screens/settings/SettingsDesignSystem.kt`, `ui/components/GridContentCard.kt` | Phone: no focus ring; long Settings row titles wrap |
| `ui/theme/Theme.kt`, `ui/components/NuvioDialog.kt` | Phone touch bridge (`mobileSemanticTap`): a tap nothing else handled triggers the TV widget's click action under the finger |
| `ui/navigation/NuvioNavHost.kt` (FolderDetail) | Phone: provides `LocalMobileSeeAll` so a folder's row ">" opens the list |
| `youtube/YouTubeScreenPanels.kt` (`SignInPanel`), `music/MusicAccountScreen.kt` | Phone: sign-in shows code boxes and a tappable link (`MobileSignIn`) instead of a QR code |
| `youtube/YouTubeSettings.kt` | Phone: OneTube grids and rows are two posters wide |
| `ui/screens/collection/FolderDetailScreen.kt` | Phone: a folder row's ">" opens that row's items as a grid (`MobileFolderSeeAll`) |
| `ui/screens/account/AuthQrSignInScreen.kt` | Phone: email and password form, stacked and scrollable, instead of the QR code |
| `mobile/MobileScaffold.kt` | Phone: floating back button on menu pages with none of their own; Live TV is the sixth bar icon |
| `mobile/MobileScaffold.kt` | Phone: menu pages (Live TV, Music, OneTube, Sports, About, ...) sit below the status bar |
| `ui/screens/player/PlayerScreen.kt` | Phone: player locks to landscape and restores the orientation on exit; touch (tap, seek, back) works in landscape too (`rememberIsPhoneDevice`) |
| `AndroidManifest.xml`, `MainActivity.kt`, `ui/screens/player/PlayerScreen.kt` | Phone: player is full screen, double-tap skips 10s, home button shrinks it to picture-in-picture (`MobileMode.pipReady`) |
| `livetv/ui/LiveTvGuideScreen.kt`, `livetv/ui/LiveTvPlayerScreen.kt` | Phone: Live TV and Sports full screen plays in landscape; swipe up or down changes channel (`mobileSwipeVertical`) |
| `ModernSidebarBlurPanel.kt` | Phone: finger tap on the side menu's items (landscape) |
| `livetv/ui/LiveTvPlayerScreen.kt` | Phone: back button (sends a Back key) and tap the picture to show or hide the bar |
| `core/launcher/LauncherSetup.kt` | the automatic and after-update launcher-role offers return null on a phone (smallest width under 600dp) |
