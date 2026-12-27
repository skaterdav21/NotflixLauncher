# Mobile version (`mobile` branch)

**Mobile means portrait.** It is the same app held upright: the TV screens stay as they are, and in portrait a few
screens change at the edges by asking `MobileMode.isMobileView` (or `rememberIsMobileView()` in Compose). In landscape
a phone gets the TV layout, with touch: ask `rememberIsPhoneDevice()` (or `MobileMode.phoneDevice` outside Compose) for
anything a finger does. On a TV every hook below does nothing. All mobile code lives in this package, `com.nuvio.tv.mobile`.

| File here | What it holds |
|---|---|
| `MobileMode.kt` | `MobileMode.isMobileView / isPortrait`, `rememberIsMobileView()`, `rememberIsPhoneDevice()` (a phone, or a tablet with a real touchscreen) |
| `MobileWelcome.kt` | The first screen on a phone or tablet: sign in to Nuvio or skip, in the TV setup's look; the same page signs in from Settings |
| `MobileLinkSignIn.kt` | The sign-in itself: a short code, approved on Nuvio's page in the browser, so the password never reaches the app |
| `MobileSetupSync.kt` | Setup Sync's page after signing in, in the same look (`SetupSyncPage` calls it) |
| `MobileScaffold.kt` | The bottom bar that replaces the side menu: four pages with their names (Home, Search, Library, Live TV; nuTube, Sports, Music or Calendar step in for one that is off the menu), then More (`MobileMoreSheet`): the profile with Settings, and the other pages. Apps page left out; Search below the status bar |
| `MobileStatusBar.kt` | A menu or dialog leaves the status bar as the page has it (`rememberStatusBarShown`, `KeepStatusBar`): use both in every new kind of window |
| `MobileSheet.kt` | A menu that slides up from the bottom (`MobileSheet`, `MobileSheetRow`): the look for a phone's menus |
| `MobileDetailHero.kt` | What stands under a title's logo on a phone, kept short: facts, Play, four named buttons, three ratings, three lines of the story; the rest behind More (`mobileActions`) |
| `MobileRowDrag.kt` | `mobileRowDrag` and `rowDragHandle`: dragging a row of a `TvReorderList` by the lines at its end |
| `MobileTuning.kt` | `mobileTap` (finger tap and long press), `mobileScrub` (sliders), `mobileReorderDrag` (moving a picked-up row), `mobileScrollX`, `mobileRowScroll`, `mobileHomeRowPadding`, `mobileHomeRowsFraction` |
| `MobileSemanticTap.kt` | Tap and press-and-hold for every TV button, either way up (`mobileSemanticTap`, `MobileTouch`) |
| `MobileTouchDialog.kt` | `MobileTouchDialog` (import it `as Dialog`: a dialog is its own window and needs its own touch), `mobileDialogMargin`, `mobileDialogScroll` |
| `MobileFullscreen.kt` | Players sideways, and the cover that hides the app while the phone turns back (`MobileOrientationHold`, `MobileRotationCover`) |
| `MobileHold.kt` | `mobileHold`: press and hold on a card whose menu only answered the remote's OK key |
| `MobileMenuPill.kt` | Held sideways: the side menu's floating pill is always there (`menuLook`), a page's top row starts beside it (`besideMenuPill`) or the page below it (`underMenuPill`), and the app keeps clear of Android's taskbar (`besideSystemButtons`) |
| `MobileHomeHero.kt` | `MobileHomeHero`: the top of Home upright, a layout of its own (picture, text, View Details, dots). What it shows comes from `PhoneHero` in `ui/screens/home/PhoneHero.kt` |
| `MobileHeroTurn.kt` | Which title that hero shows (`MobileHeroTurn`), and turning it as a finger drags (`mobileHeroDrag`) |
| `BackdropFaces.kt` | The faces in a picture, from Android's own face finder, counted into `BackdropFocus.kt`'s choice |
| `BackdropFocus.kt` | Finds the subject of a wide picture, so an upright phone shows that part of it (`rememberBackdropFocusState`, `focusedAlignment`) |
| `MobileHomeRows.kt` | The ">" at the end of a row's title line (`MobileRowArrow`); a collection page's top (`MobileFolderHeader`) |
| `MobileHeroSwipe.kt` | `mobileHeroSwipe`: a swipe turns Home's hero (sideways); `rememberTouchHome`: Home's hero and rows scroll as one page |
| `MobileRowStart.kt` | `MobileRowShowsNewFirst`: Continue Watching goes to its start when a new card is first |
| `MobileBarRoom.kt` | The room pages keep for the bottom bar (`LocalMobileBarRoom`) and the clock |
| `MobileBackRow.kt` | The Back button above every page opened from another one, and above a page inside a page (`MobileInnerPage()`, one line in it); beside the menu's pill where that shows, and in nuTube's own top line (`beside = true`), where the video and Shorts have it too. Upright, Discover has none (`routesWithoutBackRow`) |
| `MobileTopLine.kt` | The top of every page upright: tabs that slide, the page's buttons fixed at the end, no page name |
| `MobileStatusBarRoom.kt` | `behindStatusBar()` and `pageBackground()`: a page's picture and colours reach up behind the clock |
| `MobileDetailPicture.kt` | The title page's picture upright, across the top and framed on its subject, and its shading, also while it loads (`mobileDetailPictureHeight`) |
| `MobileSharedPages.kt` | The app's pages as one piece that moves between the upright and sideways layouts, so turning the phone keeps what was open (`AppPages`, `LocalPhonePages`) |
| `PhonePicture.kt` | Picture settings a TV needs and a phone doesn't, left out on phones; Live TV over other apps |
| `PhoneTurn.kt` | How the phone is held, and what that does to Live TV: sideways full screen, upright the channel over its list (`livetv/ui/GuidePhonePreview.kt`) |
| `MobileFilmUpright.kt` | A film or show on an upright phone: its buttons on the picture, and the page under it |
| `PhoneFilmWindow.kt` | A film, show or recording in the small window inside Nuvio: its page leaves the screen with its view model kept, and comes back to it |
| `MobilePlayer.kt` | The player's picture-in-picture and its Back and full-screen buttons |
| `MobileRedesign.kt` | The redesigned pages (`livetv/mui/`) on a phone, held either way (`RedesignedPage`); only Live TV keeps an upright page of its own (`redesignedPage`) |
| `MobilePlayBar.kt`, `MobileOverlayList.kt` | Touch for Live TV's play bar and for its channel list over the video, whose highlight is drawn by hand (`PlayBarTouch`, `overlayTap`, `mobileTapBeside`) |
| `MobilePip.kt` | The picture-in-picture window's size and moving it with a finger |
| `MobileCameras.kt` | Cameras from the phone's Settings, and a swipe to the next camera |
| `MobileNuTubeFeed.kt`, `MobileNuTubeCards.kt` | nuTube's pages upright, laid out as the YouTube app's: one large video under the other (`MobileNuTubePages`), Shorts and channels in rows, a channel's top (`MobileNuTubeChannel`). What a page lists is worked out in `youtube/NuTubePhoneFeed.kt` |
| `MobileDiscover.kt` | Margins, scrolling and the two-line top row of the Discover pages |

New phone code goes here. A file outside this package gets one line that calls in.

## Which layout a screen gets

One app, three layouts. Only `MobileMode.kt` decides which, so no screen works it out from sizes itself:

| Held | Ask | Layout |
|---|---|---|
| Phone or tablet, upright | `rememberIsMobileView()` | The phone's |
| Tablet, sideways | neither | The TV's sizes, with touch (`rememberIsPhoneDevice()`) |
| Phone, sideways | `rememberIsCompact()` for sizes | The TV's, smaller, with touch |
| TV | none of them | The TV's |

- A page that differs a lot upright gets a composable of its own here (`MobileHomeHero`), chosen by one `if` where the
  page is drawn. Don't put a phone `if` on every alignment and size inside the TV's composable.
- What the layouts show is worked out once, outside them (a view model, or plain functions such as `phoneHeroTitles`),
  and handed to each as finished values. A layout only draws and reports taps.
- Never change the TV's or a sideways tablet's look while fixing the phone's: render both after.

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
| `ui/screens/account/AuthQrSignInScreen.kt` | an Open button under the QR code (`OpenLinkButton`, on every device), and `mobileTap` on its three buttons (Refresh QR / Sign out, Continue without account, email sign-in) |
| `ui/screens/ExperienceModeSelectionScreen.kt` | `mobileTap` on the two cards, `mobileHomeRowPadding` for the side margin |
| `ui/screens/player/PlayerScreen.kt`, `PlayerProgressControls.kt`, `PlayerIndicators.kt`, `PlayerDialogs.kt` | `mobileTap` on the player root (tap toggles the controls); `mobileTap` on the shared control, overlay and dialog buttons and the option cards; `SkipIntroButton.kt` has one too; `mobileSeek` + `mobileSeekHeight` on the progress bar (tap or drag to seek) |
| `ui/screens/settings/SettingsDesignSystem.kt`, `SettingsValueRows.kt` | `mobileTap` on the shared settings cards (rail items, tabs, toggle, action, option, multi-select and value rows), so most settings pages take taps |
| `ui/screens/settings/SettingsScrollIndicators.kt` | The horizontal scroll arrows over the tab rail are not drawn in the mobile view |
| `ui/screens/profile/ProfileSelectionScreen.kt`, `ProfileSelectionGrid.kt`, `ProfileSelectionEditor.kt`, `ProfileSelectionPin.kt` | `mobileTitleLineHeight` on the "Who's watching?" title so it does not overlap when it wraps; `MobileWrapRow` in place of the tiles' `Row` so all profiles and the + tile show (two per line) |
| `ui/screens/account/AccountSettingsContent.kt` | `mobileDp` narrows the name columns of the sync overview so the stat labels fit; labels never wrap |
| `ui/screens/home/ModernHomeContent.kt` (hero) | Upright: `PhoneHero` in place of the TV's hero, and the rows pushed down under it |
| `ui/screens/CatalogSeeAllScreen.kt`, `home/HomeScreen.kt`, `ModernHomeRows.kt`, `HomeViewModelPresentationPipeline.kt`, `collection/FolderDetailViewModel.kt` | phone: ">" after a row title opens the See-all grid (3 across, 2 with Landscape Poster Mode, back arrow, no highlight); touched card does not expand |
| `ui/screens/collection/CollectionEditorControls.kt` (`NuvioTextField`) | a finger tap starts typing (Settings search and other TV text fields) |
| `ui/screens/detail/HeroSection.kt` | `mobileTap` on the Play button and the action icon buttons (library, notify, watched, trailer, shuffle); `RatingActionButton.kt` the same for the rate button |
| `ui/screens/player/` (`AudioSelectionOverlay`, `SubtitleSelectionOverlay` (+ `SubtitleSelection*`), `SubtitleStyle*`, `SubtitleTimingDialog`, `VideoZoomDialog`, `ChaptersSidePanel`, `EpisodesSidePanel`, `StreamComponents`, `StreamInfoOverlay`, `PostPlayRecommendationOverlay`, `VodDownloadDialog`) | `mobileTap` on their cards and buttons; the audio and subtitle panels get narrower rails (`mobileDp`) and scroll sideways (`mobileScrollX`) |
| `ui/screens/library/LibraryScreen.kt`, `LibrarySelectors.kt` | `mobileTap` on the filter dropdowns and Saved/Cloud tabs; 140dp adaptive grid and status-bar padding in mobile |
| `ui/screens/detail/EpisodesSeasonTabs.kt` | `mobileTap` on the season tabs |
| `ui/screens/settings/*` and `ui/screens/account/*` (31 files with their own cards, buttons and dialogs) | `mobileTap` next to each `onClick` on Card/Button/Surface |
| `ui/screens/settings/ThemeSettingsScreen.kt`, `SectionScalingSettingsCard.kt` | Settings Style cards and Section scaling controls/preview stack vertically in mobile |
| `ui/screens/account/InputField.kt` | focus sets editing so the cursor shows after a finger tap |
| `ui/screens/addon/AddonManagerEntryCards.kt` (`ManageFromPhoneCard`), `ui/screens/plugin/PluginCards.kt` (`ManageFromPhoneCard`) | "Manage from phone" QR card renders nothing in mobile |
| `MainActivity.kt` (second hook) | passes the active profile to `MobileScaffold` for the bar avatar |
| `ui/screens/settings/SettingsDesignSystem.kt` (`SettingsWorkspaceSurface`) | no rounded frame on the phone; `SettingsScreen` outer padding is zero there |
| `ui/screens/CatalogSeeAllScreen.kt`, `home/HomeScreen.kt`, `ModernHomeRows.kt`, `HomeViewModelPresentationPipeline.kt`, `collection/FolderDetailViewModel.kt` | phone: ">" after a row title opens the See-all grid (3 across, 2 with Landscape Poster Mode, back arrow, no highlight); touched card does not expand |
| `ui/screens/collection/CollectionEditorControls.kt` (`NuvioTextField`) | a finger tap starts typing (Settings search and other TV text fields) |
| `ui/screens/detail/HeroSection.kt`, `MetaDetailsScreen.kt` | phone detail page: tall picture, centred logo, then `MobileDetailHero`; back arrow (`MobileBackArrow`) |
| `livetv/calendar/CalendarScreen.kt` (+ `MuiCalendar`), `livetv/sports/SportsHub.kt`, `livetv/sports/SportsGamePage.kt`, `livetv/sports/SportsMyTeams.kt`, `livetv/ui/LiveTvGuideScreen.kt`, `livetv/ui/LiveTvGuideGrid.kt` | the TV side margins (`start = 56..64.dp` etc.) use `mobileDp` (12dp on the phone) |
| `ui/screens/settings/SettingsScreen.kt` | Horizon (top-tab) style on the phone, plus: the phone shows a grouped section list first (`MobileSettingsList.kt`), the opened section gets a back header (`MobileSettingsHeader`), the tab rail is zero height, a search hit opens its section, and the Default launcher and Remote buttons sections are hidden |

## Checking the hooks

`grep -rn "tv.mobile" app/src --include=*.kt` lists every place outside this package that calls in.
| `ui/screens/home/ModernHomeRowsList.kt` | No blank scroll past the last row on a phone (`contentPadding` bottom) |
| `ui/screens/collection/FolderDetailScreen.kt` | Back arrow over the collection page on a phone (Modern layout) |
| `livetv/sports/SportsScreen.kt`, `SportsHub.kt`, `SportsGamePage.kt` | Phone: Follow Teams in the scrolling chip bar, player stacked under the bars, no Multiview chip |
| `livetv/sports/SportsMyTeams.kt` | Phone: player sits under the hero card at full width |
| `livetv/sports/SportsPicker.kt` | Phone: stacked header, sports as a chip row, 2-wide team grid, status-bar padding |
| `livetv/ui/LiveTvGuideScreen.kt`, `LiveTvGuideGrid.kt`, `LiveTvGuideScale.kt` | Phone: logos-only channel column, small header, no preview, 90-minute window |
| `youtube/YouTubeScreen.kt`, `YouTubeScreenContent.kt` | Upright: the tabs, then Search and the profile on one line; Search opens over it; the page is `MobileNuTubePages` |
| `music/MusicScreen.kt`, `music/MusicHomeScreen.kt` | Phone: tabs scroll beside the buttons (Back in their place on an album, playlist or list), what is playing along the bottom; Now Playing's window keeps clear of the clock and camera; smaller hero record; hero buttons wrap |
| `mobile/MobileTuning.kt` | New `mobileSp(tv, mobile)` text-size helper |
| `ui/screens/home/ModernHomeCarouselCard.kt` | No focus glow on a phone |
| `ui/screens/home/ModernHomeContent.kt`, `HeroLanding.kt`, `ui/components/HeroCarousel.kt` | Either way up: swipe the hero to change title (`mobileHeroSwipe`); the hero scrolls away with the rows (`HeroPeek.touchScroll` for the full one) and its buttons take taps |
| `ui/util/AccessibilitySemantics.kt` | `quietTap` / `tapBehind`: a panel's own tap gives way to the TV button under the finger |
| `MainActivity.kt`, `MainSidebarModern.kt`, `ui/screens/settings/LayoutHomeSettings.kt` | Sideways: always the modern side menu with its pill, also on Search |
| `ui/screens/detail/*Section.kt`, `HeroSection.kt` | Phone: 16dp side margins; Play button doesn't grow past the screen |
| `livetv/ui/LiveTvGuideScreen.kt` | Phone: tap a channel or show to play; swipe the list; no "now" chip |
| `livetv/sports/*` | Phone: tap opens details, hold plays in the window on All Events; Sports starts with nothing playing; hero swipe; Tables, League Networks and game page stack |
| `ui/screens/profile/ProfileSelectionScreen.kt`, `ProfileSelectionGrid.kt`, `ProfileSelectionEditor.kt`, `ProfileSelectionPin.kt` | Phone: touch buttons (`MobileButton`), finger long-press manages a profile, Edit Profile stacks and scrolls |
| `MainActivity.kt` | Phone: no idle return to the profile picker; `MobileMode.switchProfile` feeds the Settings "Switch profile" row |
| `ui/screens/player/PlayerScreen.kt` | Phone: back button top-left exits the player; Skip button lifted clear of the control bar |
| `ui/screens/settings/SettingsDesignSystem.kt`, `ui/components/GridContentCard.kt` | Phone: no focus ring; long Settings row titles wrap |
| `ui/theme/Theme.kt`, `ui/components/NuvioDialog.kt` | Phone touch bridge (`mobileSemanticTap`): a tap nothing else handled triggers the TV widget's click action under the finger |
| `ui/navigation/NuvioNavHost.kt` (FolderDetail) | Phone: provides `LocalMobileSeeAll` so a folder's row ">" opens the list |
| `youtube/YouTubeScreenPanels.kt` (`SignInPanel`), `music/MusicAccountScreen.kt` | Phone: YouTube's page opens by itself over the app with the code copied (`MobileSignIn`), and the app comes back when it's approved (`SignInPage`, for any sign-in page) |
| `youtube/YouTubeSettings.kt` | Phone: nuTube grids and rows are two posters wide |
| `ui/screens/collection/FolderDetailScreen.kt` | Phone: a folder row's ">" opens that row's items as a grid (`MobileFolderSeeAll`) |
| `ui/screens/account/AuthQrSignInScreen.kt` | Phone and tablet: `MobileWelcome` (a code approved on Nuvio's page in the browser; a password only for someone's own server) instead of the QR code |
| `mobile/MobileScaffold.kt` | Phone: floating back button on menu pages with none of their own |
| `mobile/MobileScaffold.kt` | Phone: menu pages (Live TV, Music, nuTube, Sports, About, ...) sit below the status bar |
| `ui/screens/player/PlayerScreen.kt` | Phone: player locks to landscape and restores the orientation on exit; touch (tap, seek, back) works in landscape too (`rememberIsPhoneDevice`) |
| `AndroidManifest.xml`, `MainActivity.kt`, `ui/screens/player/PlayerScreen.kt` | Phone: player is full screen, double-tap skips 10s, home button shrinks it to picture-in-picture (`MobileMode.pipReady`) |
| `livetv/ui/LiveTvGuideScreen.kt`, `livetv/ui/LiveTvPlayerScreen.kt` | Phone: Live TV and Sports full screen plays in landscape; swipe up or down changes channel (`mobileSwipeVertical`) |
| `ModernSidebarBlurPanel.kt` | Phone: finger tap on the side menu's items (landscape) |
| `livetv/ui/LiveTvPlayerScreen.kt` | Phone: back button (sends a Back key) and tap the picture to show or hide the bar |
| `core/launcher/LauncherSetup.kt` | the automatic and after-update launcher-role offers return null on a phone or tablet |
| `MainActivity.kt` | `MobileRotationCover` over the whole app; it also hides the status bar while the app is sideways |
| Every file that opens a dialog | `import com.nuvio.tv.mobile.MobileTouchDialog as Dialog` in place of Compose's `Dialog` |
| `ui/components/NuvioDialog.kt`, `livetv/ui/LiveTvComponents.kt`, `livetv/sports/SportsDesign.kt` | `mobileDialogMargin`, `mobileDialogScroll` |
| `youtube/NuTubeUpright.kt`, `ui/screens/player/PlayerScreen.kt` | Phone: nuTube plays upright unless switched off; full-screen button; comments and playlists open under the video |
| `ui/screens/player/PlayerControlsOverlay.kt` | Phone: button rows wider than the screen scroll sideways |
| `livetv/ui/LiveTvGuideScreen.kt`, `LiveTvGuidePhone.kt` | Phone, either way up: tap, hold and scroll the guide; swipe sideways to move through the day (`guidePhoneSwipe`) |
| `livetv/ui/LiveTvGuideGrid.kt`, `LiveTvGuideDialogs.kt`, `LiveTvPlayerScreen.kt`, `livetv/sports/SportsGameParts.kt` | Phone: no Multiview |
| `livetv/ui/LiveTvPlayerScreen.kt` | Phone: a `BackHandler`, since Android 16 sends no Back key |
| `livetv/sports/SportsGamePanel.kt`, `ui/screens/detail/RatingStars.kt`, `ui/screens/detail/SharedTrailerOverlay.kt`, `ui/components/SevenBandEqualizerFaders.kt`, `ui/components/TvReorderList.kt`, `ui/screens/settings/YouTubeTabOrderEditor.kt` | Phone: touch for controls that only took remote keys |
| `ui/screens/settings/SettingsValueRows.kt`, `ThemeColorPicker.kt` | Phone: sliders follow a finger (`mobileScrub`) |
| `livetv/ui/LiveTvGearPanel.kt`, `livetv/record/ManualRecordingDialog.kt`, `music/MusicSettingsScreen.kt` | Phone: the arrows beside a value can be tapped (`mobileStepTap`) |
| `livetv/ui/LiveTvPlayerPanel.kt` | Phone: tap or drag the timeline to seek (`mobileSeek`) |
| `youtube/YouTubePlayerPanel.kt` | Phone: comments, replies and playlists take taps and press-and-hold, and load more as they scroll |
| `livetv/ui/LiveTvGuidePhoneList.kt`, `LiveTvGuideScreen.kt` | Upright: a list of what's on now (`GuidePhoneRow`) or the timeline, groups as buttons along the top (`GuidePhoneTop`); sideways: the guide with the small info panel. Taps and holds go through `guidePhoneTouch` |
| `livetv/calendar/MuiCalendarPhone.kt` | Upright: the launcher's Calendar with its cards two across; Week and Month are a strip or a small month of days over them |
| `livetv/record/MuiRecordings.kt` | Upright: the list of titles alone; a show opens its own page (`RecordedShowPage`, stacked there) |
| `livetv/sports/SportsMyTeams.kt`, `SportsHub.kt` | Upright: the big card or the player, never both, and no table beside them; team names under their logos |
| `music/MusicPhoneLayout.kt` | Now Playing upright; the mini player on its own line |
| `ui/screens/home/ModernHomeCarouselCard.kt`, `ui/components/ContinueWatchingSection.kt`, `ui/screens/detail/EpisodesCard.kt`, `youtube/YouTubeScreenCards.kt` | `mobileHold` for the card's options |
| `ui/screens/stream/StreamScreen.kt`, `StreamScreenSections.kt` | `MobileSourcesLayout`: upright, the title above the source list; `mobileSourcesPadding` for the room around it |
| `MainSidebarLegacy.kt`, `MainSidebarModern.kt`, `MainActivity.kt` | Show `AppPages` instead of `NuvioNavHost`. Anything these pass that differs between upright and sideways must reach the pages as state (`rememberUpdatedState` in `NuvioNavHost.kt`), or the NavHost builds every page again. Between there and a page (`mobilePage`), draw one way for both: an `if` upright and an `else` sideways makes the page again from nothing |
| `youtube/NuTubeFullScreenDrag.kt`, `ui/screens/player/PlayerScreen.kt` | nuTube: drag up on the video for full screen, down to leave it; upright, down shrinks it to the small window at the bottom right |
| `youtube/NuTubeTouch.kt`, `ui/screens/player/PlayerScreen.kt` | nuTube: hold the video for 2x, keep tapping to skip more, pinch in full screen to fill it |
| `mobile/MobilePip.kt`, `launcher/PipWindowHost.kt` | The small window follows the finger; thrown off its side or the bottom it closes |
| `youtube/NuTubeUprightPage.kt` | Share and Download, times to tap, hold a related video for the queue |
| `livetv/ui/GuideGearPanel.kt` | Upright: solid back, taller list, a tap outside closes it |
| `ui/screens/search/SearchInputField.kt`, `SearchDiscoverSection.kt` | Upright: narrower side room in the search box; long filter values leave room for the arrow |
| `livetv/sports/SportsTables.kt`, `SportsDesign.kt` | Upright: the streak instead of the last five squares; the two teams under each other |
| `ui/screens/settings/SettingsScreen.kt` | A page that asks for one section opens it, not the section list (`mobileDetailOpen`) |
| `livetv/mui/MuiKit.kt`, `ui/navigation/NuvioNavHost.kt`, `livetv/calendar/CalendarScreen.kt`, `livetv/record/RecordingsScreen.kt` | `redesignedPage()` for Live TV, `RedesignedPage { }` for the others; `mobileMuiFactor` sizes them |
| `livetv/mui/MuiGuide.kt`, `MuiLiveTv.kt` | Sideways: the day heading opens the groups; full screen by touch |
| `livetv/ui/ModernPlayBar.kt`, `LiveTvPlayerScreen.kt`, `LiveTvBackupFlyout.kt`, `livetv/mui/MuiBackups.kt`, `MuiGamePanel.kt` | Phone: buttons, seek line, Quick Channels, backups and game tabs by touch |
| `livetv/ui/LiveTvOverlayMode.kt` | Phone: `MobileOverlayTouch` and `overlayTap` on each row |
| `launcher/PipWindowHost.kt`, `cameras/CameraView.kt`, `youtube/ShortsPlayer.kt` | Phone: picture-in-picture, cameras and Shorts by touch |
| `ui/components/AppMoveMode.kt` | Phone: a picked-up tile goes where you tap (`placeAt`) |
| `ui/screens/discover/*` | Phone: Discover upright and by touch |
| `NuvioApplication.kt`, `ui/screens/settings/SettingsScreen.kt` | Notifications: `PhoneAlerts.start`, and their page in Settings (`alerts/`) |
| Any hint about remote keys | Hidden, or said for touch (`keyHintsShown`, `touchHint`) |
