# Install Notflix on iPhone and iPad

Notflix isn't on the App Store, so you install it yourself. This is called **sideloading**. It's free, it needs no jailbreak, and it uses your own Apple ID to sign the app on your device.

There is one catch. Apple lets apps installed this way run for **7 days** at a time. After that you **refresh** them, which takes a few seconds and keeps all your data. New Notflix versions show up as updates inside the app you installed it with.

> **First time?** Pick a method from the table below, then follow its steps from top to bottom. The computer part takes about 15–20 minutes. You never need to understand what's happening under the hood.

> 🧪 **The iPhone version is in beta.** These are the standard sideloading methods. We haven't tested each one on a real iPhone with this version of Notflix yet, and the tools change often. If something doesn't match what you see, tell us on [r/NotflixTV](https://www.reddit.com/r/NotflixTV/) and we'll fix the guide.

---

## Before you start

You need:

- **An iPhone or iPad on iOS 16.1 or newer.** To check, open Settings › General › About › iOS Version.
- **A computer, for the first setup only.** Any of these works:
  - Windows 10 or 11, 64-bit (Windows on ARM won't work);
  - a Mac;
  - Linux;
  - a Chromebook.
- **A USB cable** for your iPhone or iPad.
- **An Apple ID.** A free one is enough. Your usual Apple ID works; some people prefer to create a second, free Apple ID just for sideloading.
- **Wi-Fi.** Mobile data isn't enough: Wi-Fi is needed every time you install, update or refresh an app.

### Which method?

| | **1. SideStore** | **2. AltStore Classic** | **3. Sideloadly** |
|---|---|---|---|
| Best for | No computer after setup | Anyone on iOS 17.4+ with a computer at home | The quickest first try |
| Computer | Only for the first setup | On, on the same Wi-Fi, for refreshes | Every install, update and refresh |
| Refresh every 7 days | From the iPhone; can be fully automatic | Automatic while the computer is on | Plug in and install again |
| Notflix updates | One tap in SideStore | One tap in AltStore | Download the new file and install again |
| iOS | 16.1+ (the daily automation needs 17+) | 17.4+ | 16.1+ |
| Extra requirement | A helper VPN app: **LocalDevVPN** or **WireGuard** (see below) | AltServer on a Windows PC or Mac | — |
| Tested by us on a real iPhone | Not yet | Not yet | Not yet |

> ⚠️ **About LocalDevVPN (December 2026).** SideStore needs a small helper VPN app to install and refresh apps on the iPhone. The usual one, LocalDevVPN, was removed from the App Store.
> - **If you downloaded it before,** you can get it back: App Store › your profile picture › **Purchased** › search for **LocalDevVPN**.
> - **If not,** use the free **WireGuard** app instead. SideStore's documentation lists it as the older alternative (step 7 explains both).

---

## Method 1: SideStore

**Before you start:**
- Use **SideStore 0.7.0 or newer**. SideStore 0.6.4 and older can't sign in anymore (Apple changed its servers in September 2026).
- Decide which helper VPN you'll use: **LocalDevVPN** if it's in your App Store **Purchased** list, otherwise **WireGuard**.
- **iOS 26.4 or newer:** SideStore's own docs report extra problems on these versions (see Troubleshooting). If you're on iOS 26.4+, Method 2 may be easier for now.

### Part A — On the computer (only once)

1. **Windows only:** install **iTunes** from Apple's website or the **Apple Devices** app from the Microsoft Store.
2. Download and install **iloader** from [iloader.app](https://iloader.app). It's the official tool that puts SideStore on your iPhone.
3. Plug your iPhone into the computer and unlock it. If it asks **"Trust This Computer?"**, tap **Trust** and enter your passcode.
4. Open iloader and **sign in with your Apple ID**. The password is case-sensitive. If you have two-factor authentication, type the code that appears on your devices.
5. Select your iPhone, then click **Install SideStore (Stable)**. Wait until it finishes.
   - Later, in SideStore › Settings, check that the version is **0.7.0 or newer**. If it isn't, see Troubleshooting.
6. Still in iloader, click **Manage Pairing File**, then **Place** next to SideStore. This lets SideStore talk to your iPhone later without the computer.

You can unplug the iPhone now.

### Part B — On the iPhone

7. **Set up the helper VPN.** It isn't a normal VPN: it never sends your traffic anywhere. SideStore uses it to install and refresh apps on the iPhone itself. Choose one:
   - **LocalDevVPN** (if it's in your Purchased list): install it from App Store › your profile picture › **Purchased**. Open it, tap **Connect**, then **Allow** when iOS asks to add a VPN configuration, and enter your passcode.
   - **WireGuard** (free on the App Store):
     1. Install **WireGuard** from the App Store.
     2. On the iPhone, download SideStore's tunnel file, **[SideStore.conf](https://github.com/SideStore/SideStore/releases/download/0.3.1/SideStore.conf)**. It comes from SideStore's official GitHub releases.
     3. Open WireGuard, tap **+** (or **Add a Tunnel**) › **Create from file or archive**, and pick **SideStore.conf** from Downloads.
     4. Tap **Allow** when iOS asks to add a VPN configuration, and enter your passcode.
     5. Switch the **SideStore** tunnel on.
     6. Later, in SideStore › Settings, if you see a choice of connection, pick the **WireGuard** one (it may be called **EMProxy (WireGuard) Server**).
   - Whenever these steps say "connect LocalDevVPN", WireGuard users switch the SideStore tunnel on instead.
8. **Trust your Apple ID as a developer.** Go to Settings › General › **VPN & Device Management**. Under *Developer App*, tap your Apple ID, then **Trust**.
   - On iOS 18 and newer, the button says **Allow & Restart**.
9. **Turn on Developer Mode.** Go to Settings › **Privacy & Security**, scroll to the bottom, tap **Developer Mode** and switch it on. The iPhone restarts. After the restart, tap **Turn On** and enter your passcode.
10. Open **LocalDevVPN** (or the SideStore tunnel in **WireGuard**) and make sure it's connected. Then open **SideStore** and sign in with the **same Apple ID** you used in iloader.
11. In SideStore, go to **My Apps** and tap the **7 DAYS** counter next to SideStore. This first refresh finishes the setup.
    - If it asks to revoke or create a certificate, tap **Yes** (or **Refresh Now**).
    - You'll be sent back to the Home Screen with a notification when it's done.

### Part C — Add Notflix

12. **Add the Notflix source.** Use the first option that works for you:
    - **Easiest:** on your iPhone, open the page **https://daoez.github.io/notflix/ios/** and tap **Add to SideStore**.
    - **Or copy the source address** below, then in SideStore open **Sources**, tap **+** and paste it:
      ```
      https://raw.githubusercontent.com/DaoeZ/notflix/main/ios/store.json
      ```
    - **Or paste this into Safari's address bar** and tap Go:
      ```
      sidestore://source?url=https://raw.githubusercontent.com/DaoeZ/notflix/main/ios/store.json
      ```
13. Find **Notflix** in the source and tap the button to install it (about 90 MB).
    - Keep LocalDevVPN connected and stay on Wi-Fi until it finishes.
14. Open Notflix from your Home Screen. 🎉
    - **Next step:** Notflix comes with no content of its own, so you need to add a source add-on. The pinned guide on [r/NotflixTV](https://www.reddit.com/r/NotflixTV/) walks you through it.

### Keep it working: refresh every 7 days

- In SideStore › **My Apps**, each app shows how many days it has left.
- SideStore tries to refresh in the background. To be safe, **open SideStore once or twice a week**:
  1. Connect LocalDevVPN, and make sure you're on Wi-Fi.
  2. In My Apps, tap the days counter or **Refresh All**.
- Even better: set up the **automatic daily refresh** below, and you never have to think about it.
- **If you miss it,** Notflix just won't open until you refresh. Your data is still there. **Don't delete the app:** open SideStore and refresh.

### Automatic daily refresh at 5:00 AM (iOS 17 or newer)

This makes your iPhone refresh SideStore and Notflix by itself every morning while you sleep. You build a shortcut once, then tell iOS to run it every day at 5:00.

**Part 1 — Build the shortcut** (Shortcuts app, about 2 minutes)

1. Open the **Shortcuts** app, go to the **Shortcuts** tab and tap **+**.
2. Tap the name at the top and call it **Refresh Notflix**.
3. Tap **Add Action**, search for **LocalDevVPN** and choose the **LocalDevVPN** action. Set **Operation** to **Enable**.
   - If your LocalDevVPN shows no actions, skip this step and leave LocalDevVPN connected all the time.
   - **WireGuard users:** skip this step. Instead, in WireGuard, open the **SideStore** tunnel › **Edit** › turn on **On-Demand** for **Wi-Fi**, then **Save**. The tunnel then switches itself on whenever you're on Wi-Fi.
4. Search for **Wait**, add it, and set it to **5 seconds**. This gives the VPN time to connect.
5. Search for **SideStore** and add **Refresh All Apps**.
6. Search for **Show Notification**, add it, and type: **Notflix refreshed ✅**
   - This step only runs if the refresh worked. If the refresh fails, the shortcut stops there, so the notification never appears.
7. Tap **Done**, then tap the shortcut once to test it.
   - Keep the iPhone unlocked and on Wi-Fi during the test.
   - You should see **Notflix refreshed ✅**.
   - In SideStore › My Apps, Notflix should be back to **7 days**.

**Part 2 — Run it every day at 5:00**

1. In Shortcuts, go to the **Automation** tab and tap **+** (on a first automation: **New Automation**).
2. Choose **Time of Day**, set **5:00 AM** and **Daily**.
3. Select **Run Immediately**. Leave **Notify When Run** off if you want it silent.
4. Tap **Next**, pick **Refresh Notflix**, and you're done.

**Check that it worked**

- In the morning, look in Notification Centre for **Notflix refreshed ✅**.
- Or open SideStore › My Apps: the counter next to Notflix should say **7 days**.
- If you see an error notification instead, or the counter keeps going down, look up the error in the troubleshooting section below.
- Once a week is enough to be safe, so if one morning fails, the next one fixes it.

**For it to work at 5:00:**

- **Stay on Wi-Fi.** The iPhone must be on Wi-Fi, not mobile data.
- **Unlock after a restart.** After an iPhone restart, unlock it once. iOS keeps apps' data locked until then.
- **Low Power Mode** can delay background tasks. Charging overnight helps.
- **If the refresh takes longer than about 30 seconds,** iOS may ask to open SideStore to finish. Just open it once.
- **Your SideStore version:** the **Refresh All Apps** action comes from SideStore itself.
  - If you can't find it, update SideStore.
  - Some recent SideStore builds have reported problems with shortcuts. If the automation keeps failing, refresh by hand once a week.
- **Not tested by us yet.** This automation uses standard iOS and SideStore features, but we haven't run it on a real iPhone with Notflix. Check the result for the first few mornings.

### Getting new versions

When a new Notflix version comes out, SideStore shows it as an update in **My Apps**. Connect LocalDevVPN, tap **Update**, and you're done.

- Updating keeps your profiles, settings and downloads.
- **Never delete Notflix to update it:** deleting it erases its data on the iPhone.

---

## No computer at all? (iOS 27 only)

**SideInstaller** is a community app that installs SideStore directly on the iPhone. Its developer says it works without a computer only on **iOS 27 or newer**; older versions still need a computer once.
- We haven't tested it. It's made by another developer and isn't part of Notflix.
- Use only the official site, **[sideinstaller.net](https://sideinstaller.net)**, and its [GitHub page](https://github.com/FrizzleM/SideInstaller). Its developer warns that a copycat site with a similar name may contain malware.
- Once SideStore is installed, continue from **Part B, step 7** of Method 1.

---

## Method 2: AltStore Classic (iOS 17.4 or newer)

AltStore needs **AltServer** running on your computer. Your apps refresh by themselves whenever the iPhone and the computer are on the same Wi-Fi.

**On a Windows PC**
1. Install **iTunes** and **iCloud** from Apple's website.
2. Download **AltServer for Windows** from [altstore.io](https://altstore.io). Unzip it and run **Setup.exe**.
3. Search for **AltServer** in the Start menu and choose **Run as administrator**. If Windows asks, allow it on private networks.
4. Plug in the iPhone and unlock it (tap **Trust** if asked).
5. Open iTunes, select your iPhone and turn on **Sync with this iPhone over Wi-Fi**.
6. Click the **AltServer** icon near the clock › **Install AltStore** › your iPhone. Type your Apple ID and password, and wait for the notification saying it's installed.

**On a Mac (macOS 11 or newer)**
1. Download **AltServer for macOS** from [altstore.io](https://altstore.io), move it to Applications and open it. Its icon appears in the menu bar.
2. Plug in the iPhone and unlock it (tap **Trust** if asked).
3. In Finder, select your iPhone and turn on **Show this iPhone when on Wi-Fi**.
4. Click the **AltServer** icon › **Install AltStore** › your iPhone.
   - If it asks to install the **Mail plug-in**, follow the steps it shows: open Mail, go to **Manage Plug-ins…**, turn on **AltPlugin**, then click **Apply and Restart Mail**.
5. Type your Apple ID and password, and wait for the notification.

**On the iPhone**
1. Trust your Apple ID: Settings › General › VPN & Device Management.
2. Turn on Developer Mode: Settings › Privacy & Security › Developer Mode. The iPhone restarts.
3. Open AltStore, go to the **Sources** tab, tap **+** and paste:
   ```
   https://raw.githubusercontent.com/DaoeZ/notflix/main/ios/store.json
   ```
4. Open the Notflix source and install **Notflix**.

**Refreshing:**
- Keep AltServer running on the computer.
- AltStore refreshes in the background whenever the iPhone and the computer are on the same Wi-Fi. You can also tap **Refresh All** in **My Apps**.

**Updates:** new versions appear in **My Apps**.

---

## Method 3: Sideloadly (always with the computer)

1. Install **Sideloadly** on your computer from [sideloadly.io](https://sideloadly.io).
   - On Windows it also needs **iTunes and iCloud from Apple's website**. The Microsoft Store versions don't work with it.
2. Download **`Notflix.ipa`** from the [latest release](https://github.com/DaoeZ/notflix/releases/latest).
3. Plug in your iPhone (tap **Trust** if asked), open Sideloadly, drag `Notflix.ipa` in, type your Apple ID and press **Start**. Type your password and, if asked, the two-factor code.
4. On the iPhone, trust your Apple ID: Settings › General › VPN & Device Management.
5. Turn on Developer Mode: Settings › Privacy & Security › Developer Mode. The iPhone restarts.

**Every 7 days:** plug in the iPhone and repeat step 3 with the **same Apple ID**. Your data stays.

**New version:** download the new `Notflix.ipa` and repeat step 3 with the same Apple ID. Your data stays.

---

## Important: stick to one method and one Apple ID

Once Notflix is installed, keep updating and refreshing it with **the same tool and the same Apple ID**.

If you switch (for example from Sideloadly to SideStore or AltStore, or to another Apple ID), one of two things can happen:
- iOS refuses the update with an error like *"Mismatched application identifier entitlement"*;
- you end up with a second copy that has none of your data.

If you need to switch anyway, sign in with your Nuvio account in Notflix first. Your add-ons, profiles, library and progress are then saved in your account, and you get them back after reinstalling.

## Using Notflix and Nuvio on the same iPhone

You can have both: they're separate apps and don't share data.

- With a free Apple ID, each one counts as one of your **3 sideloaded apps**, and SideStore counts too. So SideStore + Notflix + Nuvio uses all three.
- Notflix uses its own links (`notflix://`), so coming back from **Infuse**, the downloads **Live Activity** and notifications open Notflix, never Nuvio. **Simkl** and **Trakt** sign in with a code, so they don't depend on links either.
- **Watch Party** invites are web links on nuvio.tv, shared by both apps. Whoever receives one can also type the 6-character code from the invite in Notflix.

## Free Apple ID limits

These limits come from Apple, not from Notflix:

| Limit | What it means |
|---|---|
| **7 days** | Apps need a refresh at least once a week. |
| **3 apps at once** | Counting SideStore itself. Remove an app you don't use to make room. |
| **10 App IDs per 7 days** | Notflix uses 2: the app and its downloads widget. Installing and deleting lots of different apps uses them up; they free up 7 days later. |

A paid Apple developer account ($99 a year) removes the 3-app limit, and apps then last a year. You don't need one to use Notflix.

---

## Troubleshooting

| Problem | Fix |
|---|---|
| **Can't find LocalDevVPN** in the App Store | Apple removed it in December 2026. Get it back from App Store › your profile picture › Purchased, or use **WireGuard** instead (Method 1, step 7). |
| **SideStore can't sign in** (error **503**), or it's version **0.6.4 or older** | Those versions stopped working with Apple's servers. Install SideStore **0.7.0 or newer** with iloader, or from [SideStore's releases](https://github.com/SideStore/SideStore/releases). |
| **WireGuard is on but SideStore still fails** | 1. Check that the **SideStore** tunnel is switched on, not another one.<br>2. In SideStore › Settings, pick the WireGuard connection if there's a choice.<br>3. If it keeps failing, try LocalDevVPN (if it's in your Purchased list) or Method 2. |
| **The 5:00 AM automation didn't run** | 1. Make sure the iPhone was on Wi-Fi.<br>2. Unlock it once after a restart.<br>3. Tap the **Refresh Notflix** shortcut by hand to see the error.<br>4. In the automation, check that **Run Immediately** is selected. |
| AltStore: **"AltServer could not be found"** (1200) | 1. Make sure AltServer is running on the computer.<br>2. Put both on the same Wi-Fi, or plug in the cable.<br>3. Allow AltServer in the Windows firewall.<br>4. Public or work Wi-Fi often blocks it: try at home. |
| **"Untrusted Developer"** when opening Notflix | Settings › General › VPN & Device Management › your Apple ID › Trust. |
| **"Developer Mode Required"** | Settings › Privacy & Security › Developer Mode › on, then restart. |
| **Notflix opens and closes at once**, or won't open after a week | It expired. Open SideStore with LocalDevVPN connected and refresh. Don't delete the app. |
| SideStore says **no Wi-Fi / LocalDevVPN**, **AFC connection failure**, or **error 1414 / 27** | 1. Connect to Wi-Fi and connect LocalDevVPN.<br>2. Turn off any other VPN, ad blocker or DNS blocker.<br>3. Close SideStore and LocalDevVPN and open them again.<br>4. If it still fails, make a new pairing file on the computer with iloader: **Delete Stored Pairing**, then **Manage Pairing File › Place**. |
| **Error 27 on iOS 26.4 or newer** | Install the **nightly** version of SideStore, as the SideStore docs advise. |
| Problems **after updating iOS** | iOS updates can invalidate the pairing file. Make a new one with iloader, as in the row above. |
| **"You cannot register more than 10 App IDs within a 7-day period"** (error 1009) | Wait until App IDs free up. SideStore › My Apps shows when. Avoid deleting and reinstalling apps over and over. |
| **3-app limit reached** | Remove a sideloaded app you don't use, or deactivate it in SideStore. |
| **Can't sign in to SideStore**: *"The provided anisette data is invalid"* (3021), or errors **503**, **-22441**, **-45063** | 1. Check that the date and time are correct.<br>2. In SideStore › Settings, change the **Anisette server**, for example to *SideStore (new)*.<br>3. Try again later: these servers sometimes go down for a while. |
| **Installation gets stuck** | Keep SideStore open and wait. If you're updating SideStore itself and it stops near the end, go to the Home Screen to let it finish. |
| **"Mismatched application identifier entitlement; rejecting upgrade"** | Notflix was installed with another tool or Apple ID. Update with the same one you used before, or see the section on sticking to one method. |
| **Play only finds trailers** | Notflix has no content of its own: add a source add-on. The pinned guide on [r/NotflixTV](https://www.reddit.com/r/NotflixTV/) explains how. |

**Still stuck?**
- **Notflix:** ask on [r/NotflixTV](https://www.reddit.com/r/NotflixTV/). Say which iPhone or iPad you have, your iOS version, the method you used and the exact error.
- **SideStore itself:** see the [SideStore docs](https://docs.sidestore.io/).
- **AltStore:** see the [AltStore FAQ](https://faq.altstore.io/).
- **iloader:** the SideStore docs point to the idevice Discord.

---

## Is this safe?

- **No jailbreak.** Notflix is signed on your device with your own Apple ID, like an app a developer installs for testing.
- **Open source.** Notflix is open source, and the iPhone file is built by GitHub from the public code in this repository.
  - Each version in the source lists its SHA-256 checksum, so anyone can check the file.
- **Only install Notflix from this repository or its source.**
  - Avoid websites that offer "free certificates" or "no computer" installs: Apple revokes those often and you lose access without warning.
