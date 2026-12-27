# youtube/ (nuTube)

From Nuvio One (hard fork: ours now). Files and declarations: `docs/MAP.md`. The YouTube backend (InnerTube API,
the J2V8 JavaScript engine for stream signatures) is SmartTube's, pinned unchanged in
`third_party/MediaServiceCore`; our changes to it are in `mediaservicecore/<module>/ours/`. See `docs/NUTUBE_ENGINE.md`
before touching it.

- Browse: `YouTubeScreen` (parts in `YouTubeScreen<Part>.kt`: Content, Panels, Chips, Menu, Cards, Overlays; the search box is `NuTubeSearchBox.kt`, which Music uses too) + `YouTubeViewModel` (Home, tabs, channels, search; methods in `YouTubeViewModel<Part>.kt`: Browse, Rows, Menu, Items, Playback), account in `YouTubeAccountViewModel`.
- Play: the buttons over the video `ui/screens/player/PlayerNuTubeActions.kt`, `YouTubePlayerViewModel`, the side panel `YouTubePlayerPanel`, entry from elsewhere `YouTubePlaybackEntryPoint`;
  DASH manifests are served locally by `YouTubeMpdServer`; start-up buffering `NuTubeStartupBufferPolicy`.
- Phone: upright pages `mobile/MobileNuTubeFeed.kt` (what they list: `NuTubePhoneFeed`; channels' round pictures: `NuTubeChannelPictures`); upright player `NuTubeUpright`; drag on the video for full screen or the small window `NuTubeFullScreenDrag`.
- Phone: your own pages (You, from your picture; the bell) `NuTubeYours`, drawn by `mobile/MobileNuTubeYou`; Like, Comments and Save under a video `NuTubeQuickActions`; the video in view previews `mobile/MobileNuTubePreviews`; Back shrinks the video (`NuTubeShrink.onBack`).
- On the video itself: hold OK or a finger for 2x, tap on to skip more, pinch to fill: `NuTubeTouch` (speed `PlayerHeldSpeed`, which never saves it).
- Play queue: `NuTubeQueue` (kept until the app closes, per profile); goes before a playlist and Autoplay's pick in `pickNext`; first row on Home with Play Queue (`withQueue`).
- Times in descriptions and comments: `NuTubeTimes`.
- Comments: `NuTubeComments` (one comment, both layouts); the TV reads them in `YouTubePlayerPanel`, a phone in `NuTubeCommentsSheet` (also the card under the video) with threads, dislikes and posting in `YouTubeCommentThreads`. Posting, a channel's introduction, its tabs and posts: the engine's `community/YouTubeCommunity` (ours).
- Channel page: `NuTubeChannelPage` (TV header, details), `mobile/MobileNuTubeChannel` (phone) and its tabs `NuTubeChannelTabs`.
- The Library tab `NuTubeLibrary` (rows from `NuTubeYours`; an upright phone draws it as the You page), in place of History and Playlists tabs; TV: the row of other videos under the player's buttons `NuTubePlayerRow`, and the page of them Down opens `NuTubeRelatedPage`; phone: sideways swipe between tabs `mobile/MobileTabSwipe`.
- Carrying on after the player closes (audio, or the picture-in-picture window): `NuTubeBackground`, picture `NuTubeWindowPicture`;
  the window itself is `launcher/PipWindow*.kt`, shared with Live TV (`livetv/ui/LiveTvPip.kt`).
- From NuvioPlusIPTV 1.2.0: the full-screen Shorts player (`ShortsPlayer`), search filters (`NuTubeSearch`), the Subscriptions page
  (`NuTubeSubscriptions`), pictures while seeking (`NuTubeSeekPictures`) and downloads (shown on the shared Downloads page).
- Captions: `YouTubeCaption*`, `YouTubeAutoCaptions`; live chat `YouTubeChatOverlay`; SponsorBlock, Up Next, thumbnails.
- Colours: `NuTubeColors`. Settings: `YouTubeSettings`. Strings: `res/values/strings_youtube.xml`.
