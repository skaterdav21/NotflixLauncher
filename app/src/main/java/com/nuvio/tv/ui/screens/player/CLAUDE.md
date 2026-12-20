# ui/screens/player/ (movie and series player)

Came with NuvioPlusIPTV (from NuvioTV). Files and declarations: `docs/MAP.md`.

- `PlayerScreen.kt`: the Compose UI. Its parts: `PlayerSurfaces` (video views, subtitle layout), `PlayerControlsOverlay`,
  `PlayerProgressControls` (progress bar, seek), `PlayerIndicators`, `PlayerDialogs` (error, speed, disc titles). `PlayerViewModel` hands everything to `PlayerRuntimeController`.
- `PlayerRuntimeController.kt` holds the state; each topic is its own `PlayerRuntimeController<Topic>.kt` file of
  extension functions (Initialization, Tracks, Streams, PlaybackEvents, Mpv, Scrobble, ErrorRecovery, ...).
  New behaviour goes in the topic's file, or a new topic file, not the controller itself.
- Engines: ExoPlayer (`PlayerMediaSourceFactory`, the `*DataSource` and `Bdav*` readers for discs) and mpv
  (`Mpv*`, `NuvioMpvSurfaceView`); `PlayerRuntimeControllerEngineFailover` switches between them.
- Overlays and side panels: `*Overlay.kt`, `*SidePanel.kt`; subtitles `Subtitle*.kt`, `PlayerLibassCompat.kt`.
- `audiosync/` (subtitle timing from speech), `autosync/` (subtitle timing from other subtitle tracks).
- Settings it reads: `data/local/PlayerSettingsDataStore.kt` (keys, flows, `migrateProfile`; its setters in
  `PlayerSettingsDataStore<Topic>.kt`: Audio, Playback, AutoPlay, Languages, Decoder, Subtitles, Buffer; the
  settings types and enums in `PlayerSettingsTypes.kt`).
- Live TV has its own player in `livetv/player/` and `livetv/ui/LiveTvPlayerScreen.kt`; OneTube in `youtube/`.
