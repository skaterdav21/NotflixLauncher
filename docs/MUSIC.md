# Music

NuvioPlusIPTV's Music, taken whole in the 1.2.0 port (`UPSTREAM_BASE`). It is a port of
[BitChord](https://github.com/kushagrasinghx/BitChord) (GPL-3.0; credit in the README and `MEDIA_CREDITS.md`).

- Code: `music-tv/` (its own source folder, built into the app). Keep it close to upstream's, so later releases port easily.
- The app's side: `app/src/main/java/com/nuvio/tv/mediaextras/` (one session per profile, own files, WebDAV, Navidrome,
  songs on the shared Downloads page).
- Its look is Nuvio's (`docs/THEME.md`), not upstream's: keep that when porting. Buttons, filters, player buttons,
  highlights, page headers and panels all come from `MusicControls.kt`; colours from `MusicPalette` (`MusicLook.kt`),
  text sizes from `MusicType`. Menus and pop-ups are `MuiMenu` / `NuvioDialog`. No page draws its own button.
- Larger tiles are in `MusicTiles.kt`: tall cards and mix tiles in their cover's own colour (`MusicArtColors.kt`), the
  two-column song list (`MusicLayoutShelf` picks it for songs) and the tab's name (`MusicTabTitle`).
- Home's hero (`MusicHero.kt`) shows picks from the first shelves; its picture is drawn behind the tabs by `MusicScreen`.
- A mix, album or playlist always opens its song list; only a song or Play starts anything. New (`MusicNewScreen`) and Liked Songs open
  from a card on Discover and Home (`MusicCardPage`), not from tabs.
- Search is nuTube's box (`youtube/NuTubeSearchBox.kt`) at the start of the top bar; `MusicSearchScreen.kt` is only the results. Before a search, `MusicTab.SEARCH` shows the moods.
- A page about one collection (album, playlist, artist, Liked Songs, History) is built from `MusicCollectionPage.kt`; what is
  behind it is a `MusicPageArt`, drawn behind the tabs by `MusicScreen`. Now Playing's right side is `MusicNowPlayingPanels.kt`, its lyrics
  `MusicLyricsPanel.kt`.
- Music videos play in nuTube's player, never one of Music's own: `MusicVideoSession.kt` keeps the queue, the starting
  point and the way back to the song. The player's side is in `NuvioNavPlayerRoute.kt` and `NuTubeBackgroundPlayerHooks`.
- Phones: every page works by touch, upright and sideways (`MusicPageHeader`, `MusicPair`, `MusicTextAndActions` and
  `NowPlayingHalves` stack there). Upright, Now Playing is a layout of its own (`MusicNowPlayingUpright.kt`, with the parts it shares in
  `MusicNowPlayingControls.kt`), what is playing is `MusicMiniPlayer` along the bottom, and a collection's Back is in the top line (`MusicPageArt.back`). A new hold-OK menu needs `mobileHold` beside its key handler.
- Ours, not upstream's (keep them when porting): Emby / Jellyfin as a source (`MusicEmby*.kt`; song ids `emby:<id>`);
  Spotify (`MusicSpotify*.kt`, `SpotifyLoginActivity.kt`, `spotifyweb/`): sign in on Spotify's own page
  (`SpotifyLoginActivity`), and your playlists and Liked Songs are live pages in Home and Library, not copies. `spotifyweb/`
  is from BitChord Desktop Revived: an unseen WebView reads the web player's own token (never sign one ourselves, Spotify
  refuses those). `MusicSpotifyMatcher` finds each song on YouTube Music and remembers it; until then a row's id is `sp:` or
  `sp-miss:`, which nothing may play, like or download. One public playlist can still be copied by its link;
  Gemini picks (`MusicGemini*.kt`, `GeminiKeyStore.kt`): rows on Music's home, from your own key in Integrations.
  ListenBrainz (`MusicListenBrainz*.kt`): sent beside Last.fm by `MusicScrobbler.kt`, also to a server that speaks its language.
