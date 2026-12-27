[← Back to the README](../README.md)

# nuTube and Music

## nuTube: YouTube, built in

YouTube has its own page in the side menu. **Nothing from YouTube shows up on Nuvio's Home or in Continue Watching.** Your YouTube watching stays on the YouTube page.

### Browsing
- **Tabs:** Home, Subscriptions, History, Playlists, Live, Music, Gaming, News, Sports, Shorts and Channels. Turn any tab on or off and put them in any order under **Settings → YouTube**.
- **Remember the last tab:** open on the tab you were on, or always start on Home.
- **Search** with suggestions as you type, plus your search history.
- **Channel pages and playlists,** with endless scrolling in the feeds.
- **Clear messages** when something can't load or a video can't play, instead of a blank screen.

### Accounts
- **Sign in with a QR code:** scan it with your phone and approve. No typing on the TV.
- **Several accounts and channel profiles:** the account button at the top of the page switches between them.
- **Background audio and Picture-in-Picture:** two buttons in the player. The headphones keep the sound going while you use Nuvio; Picture-in-Picture keeps the video too, in a small window (hold **Back** to go to it). Live streams have neither yet.
- **Separate from Music:** nuTube and Music each keep their own YouTube sign-in and profile, so changing one never changes the other.
- **Watch progress goes back to YouTube,** so History and the "resume" bar match what you see on other devices.

### Playing
- **Nuvio's own player,** so the controls, subtitles and remote behave the way they do for everything else in the app. The Watch Party and Sources buttons are hidden for YouTube, where they make no sense.
- **Quality picker** (up to 4K) and a **video format choice** (for example AV1, VP9 or H.264), with a remembered default for each.
- **Fast start:** the next video is looked up ahead of time, and stream links are refreshed if they have gone stale.
- **Chapters,** shown on the seek bar and skippable from the player.
- **Loop** a video.
- **Autoplay** with an **up-next card** in the corner showing the next video's thumbnail and title.
- **Playback speed is remembered** between videos.
- **Captions** through the player's usual subtitle menu.
- **Live streams** play too, with **live chat** as an overlay.

### The player panel
Open the YouTube button in the player for:
- **Like and dislike,** as buttons of their own.
- **Subscribe,** and a **Channel** button that shows the channel's profile picture and opens the channel.
- **Save to a playlist.**
- **Comments:** sort by **Top** or **Newest**, open replies, and scroll with the remote without losing your place.
- **Hide this channel.**

### Skipping and cleaning up
- **SponsorBlock:** skip sponsors, intros, outros, self-promotion and more automatically, or have the app **ask first** with a skip card. Choose what to skip under **Settings → YouTube**.
- **DeArrow:** community-written titles and real thumbnails in place of clickbait. Each part can be turned on or off.
- **No ads** in playback.
- **Feed filters:** hide Shorts, watched videos and upcoming premieres.
- **Hidden words and channels:** anything matching a word or phrase, or coming from a channel you hide, is removed from the feeds.

### How it works
YouTube is handled by **MediaServiceCore**, the engine behind SmartTube, vendored in `mediaservicecore/`. The app plays through a small loopback server so Nuvio's ExoPlayer gets a proper DASH manifest. The nuTube code lives in `app/src/main/java/com/nuvio/tv/youtube/`.

---

## Music

Music has its own page in the side menu, with top tabs, an Up Next list and plain Back navigation for the remote.

- **Ad-free** listening.
- **YouTube Music:** sign in for your playlists, liked songs and a personalised home. Likes sync across your devices.
- **Spotify:** sign in to see your playlists and Liked Songs right in Music, kept up to date. No Premium needed: songs play from YouTube Music. You can also paste a public playlist's link to copy it.
- **Navidrome and WebDAV:** connect your own music server and stream your collection.
- **Local music:** play from the TV, a USB drive or a network share.
- **Downloads and offline playback.**
- **Synced lyrics and music videos:** follow the lyrics, then jump between the song and its video.
- **Playlists, queue, radio and shuffle,** plus **Explore** for moods and genres and a search for any track.
- **Last.fm scrobbling** and **Party mode** for listening together.
- **Its own YouTube sign-in,** separate from nuTube.

---

---
