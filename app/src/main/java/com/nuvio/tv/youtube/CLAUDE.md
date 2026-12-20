# youtube/ (OneTube)

From Nuvio One (hard fork: ours now). Files and declarations: `docs/MAP.md`. The YouTube backend (InnerTube API,
the J2V8 JavaScript engine for stream signatures) is SmartTube's, pinned unchanged in
`third_party/MediaServiceCore`; our changes to it are in `mediaservicecore/<module>/ours/`. See `docs/ONETUBE_ENGINE.md`
before touching it.

- Browse: `YouTubeScreen` (parts in `YouTubeScreen<Part>.kt`: Content, Panels, Chips, Menu, Cards) + `YouTubeViewModel` (Home, tabs, channels, search; methods in `YouTubeViewModel<Part>.kt`: Browse, Rows, Menu, Items, Playback), account in `YouTubeAccountViewModel`.
- Play: `YouTubePlayerViewModel`, the side panel `YouTubePlayerPanel`, entry from elsewhere `YouTubePlaybackEntryPoint`;
  DASH manifests are served locally by `YouTubeMpdServer`; start-up buffering `OneTubeStartupBufferPolicy`.
- Captions: `YouTubeCaption*`, `YouTubeAutoCaptions`; live chat `YouTubeChatOverlay`; SponsorBlock, Up Next, thumbnails.
- Colours: `OneTubeColors`. Settings: `YouTubeSettings`. Strings: `res/values/strings_youtube.xml`.
