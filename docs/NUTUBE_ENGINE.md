# nuTube engine (MediaServiceCore): pinning plan

Decision (Dec 16): nuTube stays bundled. SmartTube's engine (MediaServiceCore + SharedModules, MIT) is pinned
unchanged, so a YouTube fix upstream reaches us by moving the pin, not by hand-copying. Music plays through the same
engine (streams, sign-in, library: `MusicStreamResolver`, `MusicAccountRepository`), so this comes before the Music
redesign's P2.5.

## Where we are (audit, Dec 16)

`mediaservicecore/` is a copy, not a submodule, with our own Gradle files. Closest upstream:
MediaServiceCore `4010903f` (Nov 6; 369 of 408 source files identical) and SharedModules `5b6b5d1` (Nov 2).
Since then we deleted 92 unused upstream files (cleanup pass, `73eaf6d`) and changed 44, added 1:

| Kind | Files | Under a pin |
|---|---|---|
| OkHttp 4 syntax (`response.code` for `code()`) | 6 Kotlin files, `DohProviders`, `RetrofitOkHttpHelper` | Not needed if the engine compiles against OkHttp 3's API (to check) |
| Clean-up (commons-io, unused strings, deleted files) | `FileHelpers`, `JsonPathSkipTypeAdapter`, 4 `strings.xml` | Not needed: upstream compiles as is; R8 drops what we don't reach |
| Already upstream | `RxHelper` | Go back to SmartTube's |
| General fixes SmartTube could take | sign-in polling backoff and Cancel (`AuthService`), account-list retries and token-only sign-in (`YouTubeAccountManager`), comment replies (`CommentsResult`, `CommentGroupImpl`, `CommentItemImpl`), channel cards in lockups (`CommonHelper`, `CommonItems`, `ItemWrapper`), subtitle labels in the MPD, translation languages merged (`VideoInfoService`, `InnertubeService`), visitor data per client, the web's for app clients (`ClientVisitorService`, `VideoInfo*`), visionOS user agent, `getPlaylist`, `refreshAccounts`, `getNewestCommentsKey`, VPN-bypass socket factory (`OkHttpManager`), device region default (`LocaleManager`) | Patch, then offer upstream as pull requests; each one merged is a patch dropped |
| Ours only | multi-profile `exportAccounts`/`importAccounts`, `YouTubeMediaItem.fromIds`, public `AppClient`, `resetPlaybackClient`, VISIONOS asked first and TV_DOWNGRADED second (`FormatInfoWrapper`), region override, "Liked music" title for Music | Patch for good, or move into app code where the API allows |
| Unclear | `WatchNextHelper`, `MediaItemMetadataImpl`, `CommonItems` lack upstream's newer subscribe-button parsing | Check whether we reverted it on purpose |

## How it works (step 1 done, Dec 16)

- `third_party/MediaServiceCore` is a git submodule at `4e0f0f40` (Dec 21; it pins SharedModules `4307bd0` itself). Never edit
  it. Clone with submodules (GitHub Desktop does; on the command line `git submodule update --init --recursive`).
- `mediaservicecore/<module>/` keeps our Gradle file, manifest, resources, assets and native libraries. Its Java and
  Kotlin come from the pin.
- Our changed files (44) and our one added file live in `mediaservicecore/<module>/ours/`, at the same paths.
  `mediaservicecore/engine-files.txt` lists them, each with a fingerprint of the SmartTube file ours was made from,
  plus the 73 SmartTube files we don't compile.
- `prepareEngineSources` (root `build.gradle.kts`) puts the pin's sources, minus those, plus `ours/`, in
  `build/engine/<module>`, which the modules compile. If SmartTube's copy of a file we changed no longer matches its
  fingerprint, the build stops and names it. No git or other tool is needed at build time.
- Step 1 compiles exactly the sources we had before (checked file by file), so nothing should behave differently.

## Moving the pin

Every Thursday morning `.github/workflows/engine-update.yml` looks for a newer engine, tries it, and opens (or refreshes)
one pull request against `dev` from the branch `engine-update`: what is new, whether it builds, and the files to merge.
It never merges. Do the steps below on that branch; once someone else has committed there, the check leaves it alone.

1. In `third_party/MediaServiceCore`, check out the new commit (and `git submodule update` for SharedModules).
2. Copy the scripts SmartTube changed in `src/main/assets` to ours (`mediaservicecore/<module>/src/main/assets`): the build
   doesn't notice old ones. Build. For each file the build names: merge SmartTube's change into ours, put the new fingerprint (the build
   prints it) on its line. A file SmartTube removed or moved shows as "missing".
3. If a new SmartTube file doesn't compile because it needs one we don't compile, take it off the `removed` list.
4. Test nuTube and Music (sign-in, playback, comments, Liked Music), then release.

Moved: Nov 6 to Dec 21 (59 commits) in 1.3.0-beta.3. Files that could go back to SmartTube's: the OkHttp 4 syntax,
`RxHelper`.
