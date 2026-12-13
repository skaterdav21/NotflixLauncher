[← Back to the README](../README.md)

# Install and set up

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
