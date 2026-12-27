# Nuvio One Privacy Policy

Last updated: December 25, 2026

Nuvio One is a client application for playing media from sources you provide. It does not host, store or distribute media, and it ships with no channels, playlists or content sources.

## Account

Nuvio One uses a Nuvio account for sign-in. Account authentication is handled by Nuvio's service. The app receives the account identifier and email address needed to identify your account and to keep your settings in sync. Your Nuvio password is never handled by Nuvio One.

## Setup Sync (optional)

If you turn on Setup Sync, the app keeps a copy of your setup on our own server, so your devices stay the same: playlist and EPG definitions, favorites, hidden groups, sports and calendar choices, look and layout settings, Discover ratings, channels you made there and saved questions, and VPN profiles if you turn that part on. IPTV usernames and passwords are part of it unless you turn that part off.

**It is locked on your device before it is sent.** The key stays on your own devices. We can't open your setup, and neither can the company that runs the server for us (Cloudflare). We also can't recover it: if you lose all your devices and have no recovery code, nobody can open it.

What the server keeps:

- your setup and the list of your devices, both locked, with their size and version
- your Nuvio account's ID, scrambled so that the database alone doesn't show whose it is
- a public key for each device, and the last day it synced
- check values that show a device or recovery code is the right one, but don't open anything

It does not keep your email address, your Nuvio login, or the names of your devices or profiles. Only while you turn Setup Sync on, the app shows the server your current Nuvio login, so it can check the account is yours. The login isn't stored. Your internet address is counted for a short time to stop floods of requests, and isn't stored with your setup.

You can choose what is synced, turn Setup Sync off, remove a device, or delete the saved copy at any time in Settings → Account & Profiles → Sync to your other devices. Deleting takes it off the server at once. Cloudflare can bring back an earlier state of the database for up to 30 days, so it is gone for good after that. A device you remove can't open the saved copy any more, but it keeps the setup it already has.

If you use your own Nuvio server, Setup Sync uses your Google Drive instead: the setup is stored in a private app folder there, protected by your Google account, and the app adds no lock of its own.

## Google Drive (optional)

If you connect Google Drive, Music uploads go to a folder the app creates in your Drive. Google OAuth tokens are kept on the device. If you synced your setup through Google Drive before, the app reads that copy once to bring it along, and doesn't delete it. You can disconnect Google Drive at any time; the files remain in your Drive until you delete them.

## Seekr seek pictures (optional)

If you add your own Seekr API key under Settings → Playback → Seek Thumbnails, the app asks Seekr (seekr.tv) for preview pictures of each movie or episode you play. Seekr receives your key, the title's ID, its season and episode, its length and how far in you are. The key is kept on the device. Without a key, nothing is sent to Seekr.

## Diagnostics

The app may offer optional debug or playback reports to help diagnose problems. Those reports are only sent when you choose to send them. Nuvio One does not sell personal data.

## Contact

For privacy questions, open an issue at https://github.com/Br0ck25/NuvioTVLauncher/issues.