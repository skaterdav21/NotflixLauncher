# Notflix Launcher

Nuvio TV Launcher with the Notflix look.

This is a personal build that combines two GPL-3.0 forks of [NuvioTV](https://github.com/NuvioMedia/NuvioTV):

- **[Nuvio TV Launcher](https://github.com/Br0ck25/NuvioTVLauncher)** by Br0ck25 (built on Nuvio One): this is the base. It brings the Home-screen launcher, Live TV guide and recordings, Sports, Calendar, OneTube (YouTube), Music, the Apps page and remote button mapping.
- **[Notflix](https://github.com/DaoeZ/notflix)** by DaoeZ: the Netflix-style presentation layer. It is the default look. You can switch back to the stock Nuvio look for each profile in Settings → Appearance.

When the Notflix look is on, the launcher's pages appear in Notflix's top bar.

## Install

Get the APK for your device from the latest release on the [Releases](../../releases/latest) page:

| Device | APK |
|---|---|
| Google TV, Android TV, Shield, onn, Chromecast | `Notflix-arm64-v8a.apk` |
| Fire TV, older boxes | `Notflix-armeabi-v7a.apk` |
| Not sure | `Notflix-universal.apk` |

The app ID is `com.nuvio.tv.notflixlauncher`, so it installs alongside Nuvio, Notflix and Nuvio TV Launcher. Updates show up inside the app.

## Builds

- Every push to `main` builds the APKs and publishes them as a release (`.github/workflows/build.yml`).
- Once a day, `.github/workflows/sync-upstream.yml` merges new work from both projects. If a merge is clean, it is pushed and a build starts. If a merge needs a person, an issue is opened instead.

You can add these optional repository secrets:

- `TMDB_API_KEY`, `TRAKT_CLIENT_ID`, `TRAKT_CLIENT_SECRET`, `MDBLIST_CLIENT_ID` and `SIMKL_CLIENT_ID`. TMDB and Trakt keys can also be entered in the app.
- `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`, to sign with your own key. Without them, builds use the fixed key that ships in the repo.

## License

GPL-3.0. See [LICENSE](LICENSE). This project is not affiliated with Nuvio, Netflix, Trakt or any streaming service.
