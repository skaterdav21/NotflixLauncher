# Links

Links other apps can open (Home Assistant, a remote's button, `adb`). They all start with `nuvio://`. Spaces may be typed as they are or
as `%20`. A link opened while the profile picker is showing waits until a profile is picked.

| Link | What it does |
|---|---|
| `nuvio://tmdb/movie/<id>`, `nuvio://tmdb/tv/<id>`, `nuvio://imdb/movie/<id>` | Opens a movie's or show's page |
| `nuvio://search?q=<text>` | Search, across everything |
| `nuvio://livetv/channel/<name, number or id>` | Tunes to a channel. When several match, the closest name wins, then the best quality |
| `nuvio://livetv/search?q=<text>` | Search, in Live TV |
| `nuvio://music/playlist/<name or id>` | Plays a playlist: yours in Library, your YouTube Music account's, your Navidrome server's (`navidrome:<id>`), or any public YouTube playlist id. `liked` plays your Liked Songs |
| `nuvio://music/song/<id>` | Plays a song: a YouTube video id, `navidrome:<id>`, or words to search for |
| `nuvio://music/play?q=<text>` | Plays the playlist of that name, else the first song found. Without `q`, carries on with what was playing |
| `nuvio://music/search?q=<text>` | Music's search |
| `nuvio://nutube/video/<id>` | Plays a video |
| `nuvio://nutube/playlist/<id>` | Plays a playlist from the start, in order |
| `nuvio://nutube/channel/<id>` | Opens a channel's page (the id starting with `UC`) |
| `nuvio://nutube/search?q=<text>` | nuTube's search |

Two standard Android requests work too: `android.intent.action.SEARCH` (the main search) and
`android.media.action.MEDIA_PLAY_FROM_SEARCH` (Music), each with the words in the `query` extra. While Music is open, its media session also
takes "play from search".

Trying one with `adb`:

```
adb shell am start -a android.intent.action.VIEW -d "nuvio://music/playlist/Road%20Trip"
```

In the code: `core/deeplink/AreaLink.kt` reads these, `launcher/AreaLinks.kt` opens them; movies, shows, add-ons and watch parties are in
`core/deeplink/DeepLinkParser.kt`.
