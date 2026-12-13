<div align="center">

  <img src="../../assets/brand/app_logo_wordmark_readme.png" alt="Nuvio TV Launcher" width="340" />

# Nuvio TV Launcher

**A real Android TV home screen built on [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One): your apps, your Live TV guide, Sports, Calendar, recordings, YouTube (OneTube) and Music, all in one launcher for Google TV, Android TV and Fire TV. Sign in with your Nuvio account and your setup follows you.**

[![Latest release](https://img.shields.io/github/v/release/Br0ck25/NuvioTVLauncher?label=latest%20release&style=for-the-badge)](https://github.com/Br0ck25/NuvioTVLauncher/releases/latest)
[![Latest beta](https://img.shields.io/github/v/release/Br0ck25/NuvioTVLauncher?include_prereleases&label=latest%20beta&style=for-the-badge&color=orange)](https://github.com/Br0ck25/NuvioTVLauncher/releases)
[![Downloads](https://img.shields.io/github/downloads/Br0ck25/NuvioTVLauncher/total?style=for-the-badge)](https://github.com/Br0ck25/NuvioTVLauncher/releases)
[![License](https://img.shields.io/badge/license-GPL--3.0-blue?style=for-the-badge)](../../LICENSE)
[![Support on Ko-fi](https://img.shields.io/badge/support-Ko--fi-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/nuviotvlauncher)
[![Based on Nuvio One](https://img.shields.io/badge/based%20on-Nuvio%20One-8A2BE2?style=for-the-badge)](https://github.com/zoga2o3-ops/Nuvio-One)

[Download](#installation) · [Setup](#getting-started) · [Home screen](#use-it-as-your-home-screen) · [Live TV](#live-tv-features) · [Sports](#sports-hub) · [Calendar](#calendar) · [OneTube](#onetube-youtube-built-in) · [Music](#music) · [Sync](#your-setup-everywhere) · [Remote controls](../../CONTROLS.md) · [FAQ](#faq) · [Report a bug](#reporting-bugs-and-requesting-features) · [Support](#support-the-project)

</div>

**Nuvio TV Launcher uses Trakt but is not endorsed or certified by Trakt.** See the [privacy page](../../PRIVACY.md).

---

## Built on Nuvio One

Nuvio TV Launcher is a fork of **[Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One)** by zoga2o3, which is itself built on [Nuvio](https://github.com/NuvioMedia/NuvioTV) and [NuvioPlusIPTV](https://github.com/homelessbrian/NuvioPlusIPTV). From Nuvio One this app gets **OneTube** (YouTube built in), **Music**, the Live TV guide, Sports hub, recordings and On Demand, and Nuvio One's sync and sports data services. On top of that it adds the launcher: it can be your TV's Home screen, with a phone-driven setup, an Apps row and page, remote button mapping and more.

---

## Installation

1. Open the **[latest release](https://github.com/Br0ck25/NuvioTVLauncher/releases/latest)**.
2. Download the APK for your device:

   | Device | APK |
   |---|---|
   | Most Google TV / Android TV devices | `arm64-v8a` |
   | Fire TV (all models), older or budget boxes | `armeabi-v7a` |
   | Not sure (works everywhere) | `universal` |

3. Install it with a file manager or **Downloader** (by AFTVnews), allowing installs from unknown sources when asked.
4. Open **Nuvio TV Launcher**. A short setup walks you through making it your Home screen (see [Use it as your Home screen](#use-it-as-your-home-screen)). Installing does not make it your Home app by itself.

**Install with Downloader (no computer needed):**

1. On your TV, install **Downloader** by AFTVnews from the Google Play Store (Android TV / Google TV) or the Amazon Appstore (Fire TV).
2. Open Downloader and allow the file access prompt if it appears.
3. In the URL box, enter the code **`2057622`** (or `aftv.news/2057622`) and select **Go**. It always downloads the newest stable release.
4. When the download finishes, select **Install**. If Android says it can't install apps from this source, select **Settings**, turn on **Install unknown apps** for Downloader, go back, and select **Install** again.
5. Select **Open** when it finishes. You can delete the downloaded APK when Downloader offers to.

Requires **Android 7.0 or newer** (Fire OS 6 or later). It has its own app ID (`com.nuvio.tv.launcher`), so it installs **alongside** the official Nuvio app and *Nuvio + IPTV*. If you already have Nuvio TV Launcher 1.1.x, this updates it in place (Settings → About, or install over it) and keeps your sign-in.

**Updating:** updates appear **inside the app** (Settings → About) from this repository's releases. Stable releases go to everyone. Beta builds are marked **Pre-release** on the releases page and are only offered to people who opted in to betas.

---

## Getting started

1. On first run, follow the short **launcher setup** (Home app, Home button, notifications), then sign in with your Nuvio account. You can redo it later in **Settings → Default launcher**.
2. Open **Settings → Live TV**.
3. Choose **Add M3U Playlist** or **Add Xtream Codes Login**. For Xtream, pick **Include TV channels** and/or **Include movies & series**.
4. Optionally **Add EPG Source** for an extra TV guide.
5. Open **Live TV**, **On Demand** or **Sports** from the side menu. The first load can take a minute on big providers; a small progress bubble shows what's happening.
6. Optional, all in **Settings → Live TV**:
   - choose the page the app opens on (**Settings → Menu & Features → Open the App On**)
   - turn on the **home screen row**
   - choose where recordings are saved under **Recordings**
   - set a parental **PIN**
   - turn on **Setup Sync** (signed in to Nuvio)
7. In **Sports**, press **Follow Teams & Leagues** to pick your teams. Set your region and reminders under **Settings → Sports**.
8. Open **Calendar** and ring the bell on the shows you watch.

---

## Use it as your Home screen

Nuvio TV Launcher is a real Android Home app, the same way FLauncher and ArcLauncher are. It is not set as your Home app automatically: the first-run setup (and **Settings → Default launcher**) does it. Once it is your Home app:

- **Home** goes to the launcher's home page, scrolled to the top, from anywhere (another app, a detail page, the player). Any open panel closes.
- **Double-tap Home** opens the profile switcher.
- **Back** never leaves the launcher: on the home screen it only opens and closes the side menu. (When the app is not your Home app, Back still exits as usual.)
- **Apps** is a page in the side menu and a row on Home: every installed app, TV apps with their banner. OK opens one. **Press and hold** for Open, Rename, Move earlier, Move later and App info (uninstall); the order and names are shared by the page, the row and the top-right panel. The row is placed like any other Home row: open **Reorder Home Catalogs** (Settings) and move **Apps** up or down, or switch it off there. Until you move it, it sits first, right under Continue Watching.
- **Hide apps from the Home row** (1.2.1 and later): press and hold an app and choose **Hide from Home** so the row shows only the apps you want. Hidden apps stay on the Apps page and in the top-right panel (dimmed), where **Show on Home** brings them back.
- **Remote Apps button** opens the Apps page instead of the TV's own app list.
- **Button Mapper** (1.2.1 and later): **Settings → Remote & Buttons** gives any remote button (red, green, YouTube, Netflix and so on, but not the D-pad, Back, volume or power) its own single-press, double-press and long-press action: open an app, Search, Library, Settings, the Apps page, Live TV, the TV guide and more. Mappings work from inside other apps too once the accessibility service is on. The Home button keeps its usual behaviour unless you change it there.
- **Top right of Home:** TV inputs, notifications (the bell) and a settings panel with **Apps**, **Launcher settings** and **Android settings**.

### Simple setup: from the TV and your phone, no computer

The first-run setup shows the steps, and everything is also in **Settings → Default launcher → Set up without a computer**. The TV shows a phone address; open it on a phone on the same Wi-Fi. On the TV turn on **Developer options → Wireless debugging** and open **Pair device with pairing code**, then type the port and code into the phone page and tap **Pair and set up**. The TV runs the commands itself (a phone can't run ADB), so there is nothing to copy:

| Button on the phone page | What it does on the TV |
|---|---|
| Pair and set up | Pairs once, lets the app keep its accessibility setting on, makes it the Home app, turns on notifications |
| Make this the Home app | `cmd package set-home-activity` |
| Turn on Home button override | Turns on the app's accessibility setting (it stays on after a restart) so Home still opens the launcher on TVs that won't switch Home apps |
| Turn on notifications | `cmd notification allow_listener` for the bell at the top right of Home |
| Which launcher is Home now? | `cmd package resolve-activity` (read-only) |
| Switch back to the original launcher | Finds the stock launcher and points Home back at it |
| Turn off the stock launcher | FLauncher's `pm disable-user` for Google TV's launcher (optional and risky: with it off, Google TV can show a black screen or loop on a recovery screen, and the remote's YouTube button stops working; Button Mapper can remap it). Asks you to confirm first |
| Turn the stock launcher on | `pm enable` for Google TV's launcher and its setup service. Use it to undo the button above or if Home shows a black screen |

On **Google TV**, Android usually keeps Google's own launcher as Home even after "Make this the Home app"; the Home button override is what makes Home open Nuvio TV Launcher there. Turning the stock launcher off is a last resort, only if the override does not work for you; read its warning first. Already paired? Leave the port and code empty. The page also lists every command, with this TV's address filled in (`adb -s IP:PORT shell ...`), for anyone who would rather run them from a computer. Needs Android 11+ Wireless debugging and the `full` build; some TV firmware (many Fire TVs) refuses a different Home app however it is set.

### Install with Tellyscope (no computer needed)

[Tellyscope](https://github.com/man15h/tellyscope) is an ADB-based installer that runs on its own. After installing the release APK with it, open Nuvio TV Launcher, go to **Settings → Default launcher** and choose **Make this launcher the Home app**, then confirm the system dialog. Installing does not select Nuvio TV Launcher as Home by itself. Some TV firmware blocks third-party Home apps however they are installed; if the native Home setting works, the accessibility service is optional.

### Fallback: manual ADB from a computer

Use this only if your TV has no Wireless debugging option or the phone setup did not work. You can also try **Settings → Default launcher → Make this launcher the Home app** first.

Before you start:

- Download and extract Google's [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) and open PowerShell or Terminal in its `platform-tools` folder.
- Put the computer and TV on the same trusted Wi-Fi network (no guest-network isolation).
- The package is `com.nuvio.tv.launcher` and the Home activity is `com.nuvio.tv.launcher/com.nuvio.tv.MainActivity`.
- Commands use `./adb`; in Windows PowerShell use `.\adb.exe`. Only authorize computers you trust. Menu names vary by TV and firmware, especially on Fire TV.

**Method A: secure pairing (Wireless debugging with a pairing code, Android 11+)**

1. On the TV: **Settings → System → About**, press **OS Build** 7 times, then **Settings → System → Developer options** and turn on **Wireless debugging**.
2. Open **Pair device with pairing code** and keep the popup open. Note the 6-digit code and the address with the pairing port (for example `192.168.68.27:34197`).
3. On the computer:

   ```bash
   ./adb pair IP_ADDRESS:PAIRING_PORT
   ```

   Enter the 6-digit code. Wait for "Successfully paired".
4. Find the connection:

   ```bash
   ./adb devices
   ```

   Copy the identifier of the TV with status `device`. If it isn't listed, use the address and connection port from the main Wireless debugging screen (usually not the pairing port):

   ```bash
   ./adb connect IP_ADDRESS:CONNECTION_PORT
   ```
5. If Android blocks the accessibility switch ("restricted setting"), allow it, then set Nuvio TV Launcher as Home. Replace `YOUR_DEVICE_STRING` with the identifier from `adb devices`:

   ```bash
   ./adb -s YOUR_DEVICE_STRING shell appops set com.nuvio.tv.launcher ACCESS_RESTRICTED_SETTINGS allow
   ```

   ```bash
   ./adb -s YOUR_DEVICE_STRING shell cmd package set-home-activity com.nuvio.tv.launcher/com.nuvio.tv.MainActivity
   ```

   If the first command reports an unknown operation, that firmware has no such restriction.
6. Press Home on the TV to check. If Home still opens the stock launcher, turn on the accessibility override (below).

**Method B: traditional ADB (no pairing code, older Android TV and some Fire TV)**

1. Turn on **USB debugging / ADB debugging** (and **Network debugging** if listed) in Developer options (Fire TV: **Settings → My Fire TV → About**, press the device name 7 times). Find the TV's IP address in its network settings.
2. Connect, and accept **Allow USB/Network debugging?** on the TV:

   ```bash
   ./adb connect IP_ADDRESS:5555
   ```

   Port 5555 is common but not guaranteed. If this firmware has no network ADB, this method can't be used.
3. With one device connected you can drop `-s`:

   ```bash
   ./adb shell appops set com.nuvio.tv.launcher ACCESS_RESTRICTED_SETTINGS allow
   ```

   ```bash
   ./adb shell cmd package set-home-activity com.nuvio.tv.launcher/com.nuvio.tv.MainActivity
   ```

Some Fire TV and vendor firmware blocks replacement Home apps. A successful install or ADB connection doesn't guarantee the TV honors it, and you should not disable or uninstall the stock launcher to work around a failed command.

**Accessibility override and final checks**

- The accessibility service is `com.nuvio.tv.launcher/com.nuvio.tv.core.launcher.LauncherAccessibilityService`.
- Prefer turning it on in the TV's UI (**Settings → System → Accessibility**, or **Settings → Default launcher → Home button override**). Don't run `settings put secure enabled_accessibility_services ...` by hand: it replaces the whole enabled list and can switch off TalkBack. The phone setup page merges it safely for you.
- Test Home from another app and from inside Nuvio TV Launcher, and double-Home for the profile switcher (some firmware reserves double-Home).
- To go back, choose the original launcher in the TV's Default apps / Home app settings, or use **Switch back to the original launcher** on the phone setup page, and turn off the override.
- When finished, disconnect ADB and turn off wireless debugging. Never expose ADB ports to the internet.

---

## OneTube: YouTube, built in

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
- **Separate from Music:** OneTube and Music each keep their own YouTube sign-in and profile, so changing one never changes the other.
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
YouTube is handled by **MediaServiceCore**, the engine behind SmartTube, vendored in `mediaservicecore/`. The app plays through a small loopback server so Nuvio's ExoPlayer gets a proper DASH manifest. The OneTube code lives in `app/src/main/java/com/nuvio/tv/youtube/`.

---

## Music

Music has its own page in the side menu, with top tabs, an Up Next list and plain Back navigation for the remote.

- **Ad-free** listening.
- **YouTube Music:** sign in for your playlists, liked songs and a personalised home. Likes sync across your devices.
- **Spotify playlists:** paste a public playlist's link to import it.
- **Navidrome and WebDAV:** connect your own music server and stream your collection.
- **Local music:** play from the TV, a USB drive or a network share.
- **Downloads and offline playback.**
- **Synced lyrics and music videos:** follow the lyrics, then jump between the song and its video.
- **Playlists, queue, radio and shuffle,** plus **Explore** for moods and genres and a search for any track.
- **Last.fm scrobbling** and **Party mode** for listening together.
- **Its own YouTube sign-in,** separate from OneTube.

---

---

## Live TV features

### A proper TV guide
- **TiviMate-style guide:** channels down the side, a timeline across, and a line marking "now" (which you can hide). It fits **8 or more channels** on screen.
- **Guide Size:** Compact, Standard, Large or Extra Large. It sets the size of overlay mode too.
- **Fast browsing:** hold Left to step back through earlier shows at double speed.
- **Group list:**
  - **Opening it:** it slides out with a tap of Left.
  - **Grouping:** optionally grouped by playlist.
  - **Browse by channel name** (satellite-box style).
- **Open on Last Group:** Live TV opens on the group you were last watching.
- **Info panel** with a big show poster (or just the channel logo, if you prefer), time left, the description (as much as fits), the playlist it comes from, and a live preview window.
- **Make room for more channels:** a smaller info panel, and hiding numbers, logos, names or episode numbers.
- **Badges:** catch-up icons on channels that support it, and 4K / FHD / HD / SD badges on channels you've watched.
- **Change Logo:** pick a channel's logo from your playlists, your guides, logo libraries or TMDB, search for one, or send a link from your phone.
- **Playing channel:** a red outline marks the channel you're watching (you can turn it off).

### Overlay mode (while watching)
- Press **Left** in full screen for a see-through guide over the video: the group's channels, the highlighted channel's schedule, and the show's details.
- **Left again** switches groups. **Right** opens the channel's full schedule, with a date picker.
- **Grouped by playlist** (when you have more than one), with headings you can fold, as in the guide.

### Your sources, your way
- **Multiple M3U playlists** and **multiple XMLTV guides,** merged into one guide.
- **Xtream Codes logins:**
  - **Pick what to include:** TV channels, movies & series, or both.
  - **Stream format:** Auto, TS or HLS. M3U link playlists have it too, including Dispatcharr.
  - **Account details:** expiry date, status and connections in use, with a warning before it runs out.
- **Smart guide matching:** real listings always beat "Programming" placeholders. Fine-tune any channel with **Assign EPG**.
- **Catch-up:**
  - **Watch past shows** with a seek bar, or **restart what's on now**. Skips land where you aimed, even with providers that are slow to jump.
  - **Follow-on playback:** carries straight on into the next show.
  - **Guide time shift** and **Catch-up time shift** for providers that are off by an hour or more.
- **Backup channels:** a button on the info bar lists the other copies of the channel you're watching, hidden ones included, so you can switch when one is having trouble. Copies match even when the name has a sound layout like 5.1.
- **Channel name editor** (like TiviMate): strip "USA:", "HD", "24/7" and similar from channel names. Prefixes followed by just a space ("USA ESPN") are removed too when a playlist uses them on lots of channels.

### Recordings
- **Record a show, or a whole series,** from the guide. Series recordings skip repeats of episodes already recorded. Shows on catch-up channels are saved from catch-up after they end, which is the most reliable way.
- **Save to this device or a USB drive.** Choose what happens when space runs low: stop recording, or delete the oldest.
- **Choose the padding:** how early recordings start and how long they keep going after the show.
- **Recordings carry on with the app closed or the box in standby**, and catch-up saves wait for the connection to come back.
- **Watch while it records,** with skipping back and forward.
- **Recordings button** (the red dot) next to the guide's settings gear.
- **Size and details** for every recording: channel, air time, length, size and where it's saved.

### Channel management
- **Manage visibility** and **reorder** for channels *and* groups. Move several groups at once.
- **Copy, rename and renumber** channels, **create your own groups,** and **number channels 1, 2, 3…** in each group.
- **Channel numbers from your playlist** are used when it has them.
- **Favorites** and **Recently watched,** with sorting that works everywhere. **Pick favorites** ticks many channels in a group at once.

### On Demand
- **What it is:** movies and series from your Xtream providers, with **categories or genres**, **Recently added**, **Search** and **Sort by**.
- **Your posters, not the provider's:** posters and details come from your own addons. Matched titles open on Nuvio's normal details page, with watched marks and the usual long-press menu.
- **On Demand** in Nuvio's stream list, with quality, codec and audio badges. Choose where its tab goes, and whether auto-play may pick it.
- **Each title once:** duplicates are merged, and a picker lets you choose the version when there are several. Your provider's copies are listed best quality first, with quality tags.
- **Play Straight from My Provider:** Play skips the source list for titles you opened from On Demand.
- **Adult titles** never appear in Continue watching.

### Watching
- **Start in Full Screen:** open the app straight into the last channel you watched.
- **Zap** with Up/Down, type a channel number, or jump to the **last channel**.
- **Pause and rewind live TV**, even on channels without catch-up.
- **Reminders:** "Remind me" on any upcoming show, with a pop-up and a Watch button.
- **Player menu:** audio, **closed captions**, screen size, **picture shape**, stream info, **sleep timer**, record, find & stream, and watch from the beginning.
- **Your audio choice is remembered for each channel** (a second language, or 5.1 over stereo).
- **Rewind and fast-forward on the remote** skip 30 seconds in catch-up and paused live TV; hold to go faster.
- **On-screen clock** in any corner, if you want one.
- **Smooth playback:**
  - **Keeps the TV awake** while you watch (no screen saver).
  - **Match frame rate** (Off, On start, or On start/stop, as in Nuvio's player) and **audio passthrough** settings.
  - **Auto-reconnect,** plus automatic recovery from frozen or stuck streams, with the reason shown when a stream fails.

### Parental controls
- **PIN locks:** a PIN that locks any group or category. Adult content locks automatically.

### Part of Nuvio, not bolted on
- **In the side menu:** Live TV, Sports, On Demand, Recordings and the Calendar sit in Nuvio's side menu, with their settings inside Nuvio's own Settings.
- **Menu & Features:** turn pages on or off for each profile (including Live TV, Sports, On Demand and Recordings), put the side menu in your order, and put Discover in the menu or inside Search. **How the Menu Looks** adds a line above Live TV and **Shrink the Menu to Fit**.
- **Open the App On:** start straight on Home, Live TV, Sports, the Calendar, On Demand and more.
- **Home screen row:** your favorite channels and what's on now, next to Continue watching.
- **Rows on your TV's home screen:** Live Now in Sports, Favorite Channels and Recently Watched Channels for Google TV, Projectivy and similar launchers, with Wide, Tall or Square cards.
- **One search** for movies, shows, channels and On Demand.
- **Live TV in Nuvio search:**
  - **Your order:** choose which results come first.
  - **Preview behind search:** live channels play in the background while you search.
- **Find & stream in Nuvio:** see a movie in the guide, and stream it through your own addons and debrid.
- **Setup Sync** (or Google Drive sync): your setup on every TV and phone, combined correctly when you use more than one.
- **Settings in order:** Live TV, On Demand, Sports and Calendar sit together under Playback.

---

## Sports hub

Sports in the side menu shows scores and schedules, and works out **which of your own channels are showing each game**. No more scrolling through sports channels to find the match.

### Your teams, front and center
- **My Sports:**
  - **The big card:** your next games in your teams' colors. Left and Right flip through them.
  - **Live & Upcoming,** then a row for every team, country, league and name you follow.
  - **Your order:** arrange the rows how you like.
- **All Events:** every game in your region's leagues plus every league and team you follow (scores for every league, wherever you are), with a live count. **Day tabs** run from a week back to a week ahead.
- **Choose Leagues:** a bar on All Events turns any league on or off.
- **Follow anything:**
  - **Teams, countries, whole leagues,** or a **name** (a player, driver or fighter) to catch any show that mentions it.
  - **One search** finds teams and leagues alike.
  - **Following a club includes its cups** and European games.
- **Where they stand:** each team's row on My Sports says where it is in its league ("2nd in Premier League").

### Tables
- **Tables** in the Sports top bar: your leagues across the top, the table below, opened on your team. The video keeps playing beside it.
- **Football:** played, won, drawn, lost, goal difference and points, the **last five** as coloured squares, **▲ / ▼ place changes** since the last round, and coloured edges for **Champions League, Europa League and relegation** places.
- **US sports:** **Division / Conference / League** views, clinched marks (x, y, z, e) and **playoff lines** (Play-In too for the NBA).
- **Racing:** F1, NASCAR and IndyCar drivers' standings, with points behind the leader.
- **Team colours** on every row, and your team outlined in gold.
- **Team cards:** OK on a team for its record, home and away form, last three results, next game, **Watch now** (or Remind me), **Follow**, and **all its games**.
- **Players:** a team's page has a **Players** list and player profiles.
- **From a game:** OK on a game's Table panel opens the whole table with both teams marked.

### League Networks
- **Each league's own channel in one place:** NFL Network, NFL RedZone, NBA TV, MLB Network, MLB Strike Zone, NHL Network, Golf Channel, Tennis Channel, LaLiga TV and more, found in your own playlists.
- **What's on now and next** on each one, with HD, FHD and SD copies combined.
- **Pick a different channel by hand** (hold OK) if the app chose the wrong one, or go back to automatic. A network the app couldn't find still has its tile: press OK on it to choose the channel yourself.

### 200+ leagues and competitions
- **Your region first:** each region gets its own leagues by default (NFL and NBA show by default in the US and Canada). Follow any league to add it.
- **US sports:** NFL, NBA, NHL, MLB, WNBA, MLS, college football, basketball, hockey and baseball, plus CFL, UFL and G League.
- **More hockey and baseball:** AHL, ECHL, PWHL, OHL, WHL, QMJHL, USHL and Minor League Baseball, with scores, tables and game pages. Also the World Baseball Classic, the Little League World Series and Caribbean winter baseball.
- **College:** lacrosse, soccer, softball, volleyball and field hockey too.
- **Football (soccer):**
  - **The UK:** Premier League down to the National League, the FA Cup, Carabao Cup, Scottish leagues and cups, and the WSL.
  - **Europe:** the Champions League, Europa League, LaLiga, Serie A, Bundesliga, Ligue 1, Eredivisie, Primeira Liga, and their cups.
  - **Further afield:** the Libertadores, Brazil, Argentina and leagues across South and Central America, the Saudi Pro League, J1, the A-League and more.
- **National teams:** follow England, France, USA and others for every game, from friendlies to the World Cup. Women's internationals have their own list.
- **Rugby:** the Six Nations, Nations Championship, Rugby Championship, World Cup, Premiership, URC, Champions Cup, Top 14 and Super Rugby. **AFL** too.
- **Cricket:** IPL, Big Bash, SA20, Major League Cricket and international Tests, ODIs and T20s.
- **Events:** UFC, PFL, F1, NASCAR, IndyCar, PGA Tour, DP World Tour, LPGA, LIV, and ATP and WTA tennis, with leaderboards, results and full fight cards. Fights are matched to your channels by both fighters' names.
- **Beyond ESPN:** from TheSportsDB, with scores about every 15 minutes on match days:
  - **non-league football:** the National League and the step below
  - **rugby league:** Super League, NRL and State of Origin
  - **cricket:** the T20 Blast
  - **ice hockey:** the Elite Ice Hockey League
  - **Gaelic games:** the National Football League
  - **netball:** the UK Netball Superleague and Super Netball
- **Wrestling and boxing schedules.** WWE and AEW shows are matched to your channels by show name.
- **Your TV guide fills the gaps:** darts, snooker, horse racing, cycling and cricket internationals are found in your own guide.

### Sports addons
Have a sports addon installed in Nuvio, like **HighFly** or **StremVerse**? Sports now uses it too. There's nothing to set up.
- **Found automatically:** open a game and the app looks for it in your sports addons. While the page is open and nothing has shown up yet, it keeps checking, since streams usually appear close to the start.
- **Live streams in the channel list:** a game that's on shows the addons' streams in its channel list, after your own channels.
- **Replays & Highlights:** a finished game gets its own list of replays, highlights and recaps from your addons.
- **Start times** are read correctly whatever time zone the addon uses.
- **Recording and Fix Channel** work on your own playlist channels, not on an addon's streams.

### Watching
- **Watch on your channels:**
  - **Every channel showing the game,** best match first, with the playlist it comes from. HD, FHD and SD copies of a channel share one row.
  - **Your country's channels:** TV listings for each game add your own country's channels, and outside the US they come first. The channel airing the game at its start time is picked first.
  - **Labels:** each channel is marked **SHOWING IT** or **MAYBE**.
  - **Channels from:** show only one region's or language's channels (UK, US, Ireland, Canada, Australia, English, or a language), with the rest one click away. Game reminders and Watch now use them first too.
- **Switch when a channel fails:** during a live game, if a channel won't start, drops or keeps freezing, the next channel showing it takes over.
- **Fix Channel:** pick the right channel once, for one game, every game on that network, or every game for a team. It's remembered. Each network can have its own link, listed under **Your Channel Links**, and games with a link skip the guide search.
- **Video window:** hold OK on a game to watch it on the Sports page while you keep browsing. Hold Back for full screen.
- **Watch from the start** on channels with catch-up.
- **Game pages:**
  - the score by period, and the latest scoring as it happens
  - **before it starts:** form, the last meetings, match info, win chance and the table
  - **once it's on:** team stats, top performers or line-ups, and win chance as it changes
  - race and golf leaderboards, tennis matches and fight cards
  - **Up to a team** and OK for its team card
- **Scores everywhere:**
  - the score shows on Live TV's info bar when you're watching a game
  - **scoring alerts** pop up in the corner when your team scores, wherever you are in the app, and a **Full time / Final** alert shows the final score
  - **Score alerts on any game:** turn them on from a game's page, even for teams you don't follow
- **Spoiler-free:** **Hide Scores** keeps results off the screen until you're ready.

### Never miss it
- **Remind me** on any game, and automatic reminders for your teams.
- **Switch automatically:** a minute before kick-off, with 10 seconds to cancel.
- **Record a game:** pick the channel and how long to record (1 to 6 hours, for overtime and extra time). Games set to record show **REC**.
- **On every TV and phone:** your teams, leagues and Sports settings follow your Nuvio account.

---

## Calendar

**Calendar** in the side menu shows what's coming for the things you care about.

- **What's on it:** new episodes of the shows you follow, when your movies come out in theaters and at home, and games for the teams you follow in Sports.
- **Works with Trakt and Simkl:** shows in your Trakt or Simkl library and shows you're watching are added automatically, no bells needed. MDBList works too.
- **Your Country:** sets which country's TV schedule Airing Today shows, and the movie release dates you see.
- **Views:** List, Week or Month. Choose the one it opens on under **Settings → Calendar → Opens In**.
- **Filters:** All, Shows, Movies, Sports and **On my TV**.
- **Airing today** (news and talk shows can be left out) and **Recently aired** (with **Unwatched only**).
- **Following:** a poster wall of everything you follow, with an info bar. Hold OK for Watch live, Record and Remind, on games too.
- **Follow a show:** ring the bell on its page, in Live TV or in Search. New episodes get a card in Continue Watching (with **Not today** to put it away until tomorrow), and Home's **Upcoming** row shows what's coming this week.
- **Hide Spoilers:** episodes past the next one you'd watch don't show their titles or pictures.
- **On my TV:** episodes that are in your Live TV guide. Watch live, record one, record every new episode, or get a reminder, even before it's in your guide.
- **The right channel:** choose the channel for a show or a whole network once. Change or forget them in **Settings → Calendar → Saved Channels**.

---

## Your setup, everywhere

- **Setup Sync (Nuvio Account Sync):** sign in to Nuvio and your Live TV setup (playlists, guides, favorites, hidden and renamed channels, reminders, Sports and Calendar follows and settings) is restored and kept in sync on every TV and phone with that account. You can **choose what to sync**.
- **A new TV in minutes:** sign in with the QR code and everything comes back by itself.
- **Encrypted:** your saved setup, including your IPTV logins, is encrypted before it's stored. Nothing is written to Nuvio's own servers.
- **In your control:** **Settings → Live TV → Setup Sync** has Sync Now, Restore Earlier Copy, Turn Off and Delete Saved Setup.
- **Coming from Google Drive sync?** **Import from Google Drive** moves your Drive backup over in one step. Drive sync keeps working too.

---

## Profiles: what is shared and what is yours

The launcher follows Nuvio One here, so profiles work the same way as in Nuvio One.

**Each profile has its own:**
- Name, picture and PIN
- Watch history, Continue Watching, library and reminders
- Nuvio's own settings: theme, layout, player and the Apps row
- Live TV favorites, recent channels, hidden channels and groups, and group order
- OneTube and Music use the settings and sign-ins of the whole app

**Shared by every profile:**
- Live TV playlists, guides, Live TV settings, channel renames and numbers, guide (EPG) choices and parental locks

**Keep profiles the same (optional):** long-press a profile on **Manage Profiles**, choose **Copy Settings**, pick the profile to copy from and switch on **Keep Matched**. A change on one matched profile then changes all of them. Name, picture, PIN, watch history, Continue Watching, library and reminders always stay each profile's own.

---

## Remote controls

Every button for the guide, full screen, Sports, the Calendar, On Demand and Recordings: see **[CONTROLS.md](../../CONTROLS.md)**.

---

## Reporting bugs and requesting features

Please search [existing issues](https://github.com/Br0ck25/NuvioTVLauncher/issues) first.

| I want to... | Link |
|---|---|
| **Report something that isn't working** | [Report a bug](https://github.com/Br0ck25/NuvioTVLauncher/issues/new?template=live_tv_bug.yml) |
| **Request a new feature** | [Request a feature](https://github.com/Br0ck25/NuvioTVLauncher/issues/new?template=live_tv_feature.yml) |
| **Suggest a look or layout improvement** | [Suggest a UI / UX improvement](https://github.com/Br0ck25/NuvioTVLauncher/issues/new?template=live_tv_ui.yml) |

**If the app crashes,** scan the QR code on the crash screen with your phone and paste the text into your report.

**If something doesn't load** (a playlist, the guide or catch-up), open **Settings → Live TV → Help → Start-Up Report** and include it in your report. Usernames and passwords are hidden in it.

**If something in Sports or the Calendar is wrong,** say which game or show and which channel you expected.

Problems with Nuvio's movies, shows, addons or accounts that also happen in the official app belong with [Nuvio](https://github.com/NuvioMedia/NuvioTV/issues).

---

## FAQ

<details>
<summary><b>Where do sports scores come from?</b></summary>

ESPN's public feed, FotMob's league data through Nuvio One's sports data service, TheSportsDB, WWE/AEW/TNA and boxing schedules, and sporting-events.org. Sports they don't cover are found in your own TV guide.
</details>

<details>
<summary><b>Does this include any channels or movies?</b></summary>

No. It only plays what you add yourself: your own playlists, guides, Xtream logins, addons and debrid services.
</details>

<details>
<summary><b>I don't see On Demand.</b></summary>

Turn on movies & series for your Xtream login under **Settings → Live TV → On Demand**. On Demand appears in the side menu once the first import finishes.
</details>

<details>
<summary><b>Sports shows the wrong channel for a game, or none at all.</b></summary>

Open the game and press **Fix channel**. Pick the right channel for that game, for every game on that network, or for every game a team plays. It's remembered from then on. **MAYBE** means the app wasn't sure; a channel whose guide lists the game is marked **SHOWING IT**.
</details>

<details>
<summary><b>I can't find my team or league in Sports.</b></summary>

Search for it in **Follow Teams & Leagues**: search covers every league, not just your region's. If it still isn't there, follow it as a name, and any show in your TV guide with that name in the title appears on My Sports.
</details>

<details>
<summary><b>Why doesn't a league show under Tables?</b></summary>

Tables lists the leagues you follow and your teams' leagues that have a table. Cups and knockout competitions don't have one, and neither do golf, tennis or fights. Turn off **Hide Scores** under **Settings → Sports** to see tables.
</details>

<details>
<summary><b>League Networks doesn't find a channel I have, or picks the wrong one.</b></summary>

It looks for each network by its channel name. If your provider names it differently, press OK on the network's tile (or hold OK if it picked the wrong one) and choose the channel yourself. It's remembered.
</details>

<details>
<summary><b>Where did NFL or NBA go?</b></summary>

Outside the US and Canada they're no longer shown by default. Follow the league (or a team) in **Follow Teams & Leagues** and its games come back.
</details>

<details>
<summary><b>A game lists too many channels from other countries.</b></summary>

Use **All regions** on the game's page, or **Settings → Sports → Channels From**, to show one region's or language's channels first. Channels whose name doesn't say a region count as "other regions".
</details>

<details>
<summary><b>The Calendar can't find a show in my guide, or picks the wrong channel.</b></summary>

Choose the channel from the episode's Live TV options. It's remembered for that show (or the whole network). Change or forget saved channels in **Settings → Calendar → Saved Channels**.
</details>

<details>
<summary><b>Where do the scores come from?</b></summary>

Scores, schedules, tables, team logos and colors come from ESPN's free public feed. Minor-league and junior hockey come from HockeyTech and Minor League Baseball from MLB's stats service. Non-league football, rugby league, UK ice hockey, Gaelic games, netball, and the wrestling and boxing schedules come from TheSportsDB, and some event dates from sporting-events.org. Sports they don't cover are found in your own TV guide.
</details>

<details>
<summary><b>Some channels show "Programming" or the wrong listings.</b></summary>

Long-press the channel and choose **Assign EPG**. Press Left to search, or pick a TV guide from the buttons at the top. If every channel is off by the same amount, use **Guide time shift**.
</details>

<details>
<summary><b>Catch-up plays the wrong show (an hour or more off).</b></summary>

Run **Update now** on that playlist once, so the app learns your provider's time zone. If it's still off, set **Catch-Up Time Shift** under **Settings → Live TV → Watching**.
</details>

<details>
<summary><b>A channel looks stretched or squashed.</b></summary>

Long-press OK while it's playing and choose **Picture shape**. Try **Use real size**; the app remembers it for that channel. **Screen size** in the same menu changes how the picture fills the screen on every channel.
</details>

<details>
<summary><b>My USB drive doesn't show up for recordings.</b></summary>

Open **Save Recordings To** under **Settings → Live TV → Recordings**. Drives the app can't use are listed with the reason, usually that the drive is formatted as NTFS (read-only on most TV boxes) or isn't set up as storage yet. **Drive Not Listed?** in the same list explains what to do.
</details>

<details>
<summary><b>Will recordings work if I close the app or turn the TV off?</b></summary>

Yes, as long as the box is in standby and not fully powered off or unplugged. Shows on catch-up channels are saved from catch-up after they end, and they're retried when the connection comes back.
</details>

<details>
<summary><b>Sound cuts out or stops on Fire TV with Echo speakers.</b></summary>

Turn off **Audio passthrough** under **Settings → Live TV → Watching**.
</details>

<details>
<summary><b>What does Nuvio Account Sync store, and where?</b></summary>

Your Live TV setup (playlists, guides, logins, favorites and settings), encrypted, linked to your Nuvio account and kept only to copy it between your devices. It is stored on the sync service of Nuvio + IPTV (run by homelessbrian), not on Nuvio's servers, so that service has to stay online for Setup Sync to work. **Delete Saved Setup** removes it at any time. It works only with the official Nuvio server. See the [privacy policy](https://homelessbrian.github.io/privacy.html).
</details>

<details>
<summary><b>My setup didn't come over to my other TV or phone.</b></summary>

Make sure both are signed in to the same Nuvio account and **Setup Sync** is on in **Settings → Live TV**, then press **Sync Now**.
</details>

<details>
<summary><b>What does Google Drive sync store, and where?</b></summary>

Your Live TV setup, in a private app folder in your own Google Drive that only this app can see. See the [privacy policy](https://homelessbrian.github.io/privacy.html).
</details>

---

## Credits

- **[Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One)** by zoga2o3: the app this launcher is a fork of. OneTube, Music, the Live TV guide, Sports hub, recordings and On Demand integration, and the sync and sports data services this app uses all come from Nuvio One. A big thank you: without it there is no launcher.
- **[Nuvio](https://github.com/NuvioMedia/NuvioTV)** by the NuvioMedia team, which Nuvio One and this app are built on.
- **[Nuvio + IPTV](https://github.com/homelessbrian/NuvioPlusIPTV)** by [homelessbrian](https://github.com/homelessbrian): the Live TV guide, Sports hub, Calendar, recordings, On Demand and sync that Nuvio One is built on.
- **[ghbarker](https://github.com/ghbarker)**: made the original [phone port](https://github.com/ghbarker/NuvioMobile-IPTV) that the phone app is built on, and the built-in VPN in Nuvio + IPTV.
- **[SmartTube](https://github.com/yuliskov/SmartTube) / [MediaServiceCore](https://github.com/yuliskov/MediaServiceCore)** by Yurii Liskov (MIT licence): the YouTube engine. **[BitChord](https://github.com/kushagrasinghx/BitChord)** by Kushagra Singh (GPL-3.0): the YouTube Music catalogue client and the Music section's design. **[SponsorBlock](https://sponsor.ajay.app)** and **[DeArrow](https://dearrow.ajay.app)** by Ajay Ramachandran and their communities (CC BY-NC-SA 4.0).
- The launcher itself (Home screen, Apps, the phone-driven setup) takes its approach from [FLauncher](https://gitlab.com/flauncher/flauncher) and [ArcLauncher](https://github.com/meddouribadis/arclauncher).
- Guide and overlay design inspired by **TiviMate**.
- Channel logo libraries from **[iptv-org](https://github.com/iptv-org)** and **[tv-logos](https://github.com/tv-logo/tv-logos)**.
- Sports data through Nuvio One's sports data service, from ESPN's public feed, [TheSportsDB](https://www.thesportsdb.com), [FotMob](https://www.fotmob.com) (unofficial), [WWE.com](https://www.wwe.com), [All Elite Wrestling](https://www.allelitewrestling.com), [TNA Wrestling](https://tnawrestling.com), boxing schedules and sporting-events.org. Show schedules from [TVmaze](https://www.tvmaze.com).
- Built with Kotlin, Jetpack Compose, TV Material 3 and Media3 / ExoPlayer.

Nuvio TV Launcher is an unofficial fork and is **not affiliated with or endorsed by Nuvio One, NuvioMedia, homelessbrian, SmartTube, SponsorBlock, DeArrow, TiviMate, Google or YouTube**. YouTube is a trademark of Google LLC. Please report issues here, not to those projects.

## Support the project

Nuvio TV Launcher: [Ko-fi](https://ko-fi.com/nuviotvlauncher). The app it is a fork of is made by zoga2o3: [Nuvio One on Ko-fi](https://ko-fi.com/zoga2o3).

## Releasing

Releases are built by the **Release** workflow (Actions tab → Release → Run workflow): pick the branch, type the version (higher than the last release, `1.2.4-beta.6` for a beta) and tick **Pre-release** for the Beta update channel. It signs the APKs and publishes them as a GitHub release; the in-app updater reads this repo's releases.

It needs these repository secrets: `NUVIO_RELEASE_KEYSTORE_BASE64`, `NUVIO_RELEASE_KEY_ALIAS`, `NUVIO_RELEASE_KEY_PASSWORD`, `NUVIO_RELEASE_STORE_PASSWORD` (or the `LAUNCHER_*` equivalents), and `TMDB_API_KEY` for artwork and logos, plus `NUVIO_BACKEND_URL` / `NUVIO_BACKEND_KEY` for the Nuvio account. Without `TMDB_API_KEY` the app shows titles as plain text instead of logos.

**Branches.** `dev` is the release branch: it holds what is shipped, and stable releases are built from it (run the Release workflow on `dev` with **Pre-release** off and a plain version like `1.2.5`). A change is made on its own branch, and a beta is built from that branch (tick **Pre-release**, version like `1.2.5-beta.1`). When a beta has been tested, merge the branch into `dev`. `main` is only a mirror of Nuvio One's `main`; nothing is built from it. The workflow refuses a stable build from any branch but `dev`, a beta from `main`, and a version whose suffix doesn't match.

The **Sync upstream** workflow tries merging [Nuvio One](https://github.com/zoga2o3-ops/Nuvio-One)'s release branch (`hotfix/17.2.1` at the moment; set the repository variable `NUVIOONE_SYNC_BRANCH` when they release from another branch) into this repo every 6 hours and pushes a clean merge to `sync/nuvioone` for review.

## Legal

This app is a client-side player. It does not host, store or distribute any media, and it ships with no channels, playlists or content sources. Only use sources you own or are authorized to access. See Nuvio's [legal and DMCA information](https://github.com/NuvioMedia/NuvioTV#legal--dmca), which applies here as well.

Licensed under the **GNU General Public License v3.0**, like Nuvio One and Nuvio. See [LICENSE](../../LICENSE).
