# Notflix skin

Nuvio TV Launcher 1.2.5 (stable) with the Notflix look. Playback, streams, debrid, sync, Live TV, Music and
Home's loading, scrolling and focus are the launcher's own code, unchanged. `scripts/check_skin_only.sh` enforces it in CI.

What the skin changes: name, icons, banners and wordmarks; red-on-black theme with a white card outline (default theme);
startup and setup colors; and Home's defaults (full-screen art, small card corners, no add-on name in row titles, the
selected card opens to 16:9 after 7 seconds and plays its trailer muted). Every Home default can be changed in Settings > Layout.

Two fixes on top of 1.2.5, both for Home jumping back to the top while browsing: a Home press is acted on once
(the launcher's own later fix), and the after-boot check does nothing when the launcher is already in front.
