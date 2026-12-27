# Nuvio Launcher

Android TV launcher built on a hard fork of NuvioPlusIPTV (itself a fork of NuvioTV), with nuTube, our YouTube app on SmartTube's engine. Kotlin, Compose for TV, Hilt.
These rules apply to everyone who changes the code, people and AI tools alike (`AGENTS.md` points here).

## Finding code (cheaply)
- Start at `docs/INDEX.md` (task → files). It is small; read it.
- `docs/MAP.md` lists every file and its declarations, but it is about 63k tokens: **grep it** for a name or a folder, never read it whole.
- The big packages (`livetv/`, `ui/screens/player/`, `music/`, `youtube/`) have their own `CLAUDE.md`. Read the one for the folder you work in.
- Grep only inside the package INDEX points to. Never sweep the whole repo, and leave out `build/`.
- Read only the part of a file you need: `grep -n` first, then read that range. Don't read a file over 800 lines whole, and don't re-read a file you just edited.

## Reuse before writing
- Before writing a helper or component, grep `docs/HELPERS.md` (every shared helper, one line each). Use what's there; extend it with a parameter rather than copying it.
- UI follows `docs/THEME.md`: Nuvio's stock theme (the redesigned Live TV, Sports, On Demand, Recordings, Downloads, Calendar and Discover pages keep their layouts, drawn with Nuvio's colours, buttons and pop-ups), Nuvio's menus (`NuvioMenuDialog` + `NuvioMenuRow`) for every menu of actions, `NuvioDialog` for other dialogs. No hard-coded UI text, text sizes or colours: `python scripts/check_hardcoded.py` checks it (CI runs it); never raise its baseline to let new ones in. No home-made buttons, highlights, corners or fonts either: `python scripts/check_shared_parts.py`.
- Nothing cut off or covered: a UI change isn't done until every button, menu, tile and setting it touches has been drawn and checked, highlighted and not (`docs/THEME.md`, "Nothing cut off or covered"). Run `python scripts/check_clipping.py`, and `assertNothingCutOff` in a test of the page.
- A new shared helper gets a one-line KDoc (that's what HELPERS.md shows).
- Delete code your change made unused. Don't leave old and new side by side.

## Hard rules
- Code from another branch or app (a merge, a port) is restyled to our theme, menus and card sizes before it lands: `docs/THEME.md` sections 8 and 9.
- This is a hard fork (`docs/LAUNCHER_RULES.md` section 0). We don't merge upstream releases, so all code here is ours to change, upstream bugs included: fix them here. To take a fix from NuvioPlusIPTV (or Nuvio One for nuTube/Music), copy it over by hand and name its tag in the commit message.
- Files allowed over 1,500 lines, gotchas and open notes: `docs/LAUNCHER_RULES.md` sections 4 to 6.
- Changes must work from a plain APK install (no ADB) and need nothing hosted in this repo.
- APK size trims live in `app/launcher.gradle`, and CI fails if they regress (`docs/LAUNCHER_RULES.md` section 3).
- Panels, menus and highlights follow the user's theme (Classic or Glass): draw them with the shared pieces in `docs/THEMES.md`, then run `scripts/gen_theme_surfaces.py` (CI checks it).
- After adding or removing a file, or changing a shared helper, run `scripts/gen_map.py`. CI fails if `docs/MAP.md` or `docs/HELPERS.md` is stale, or any source file passes 1,500 lines (or grows past its size in `scripts/file_size_baseline.txt`; after a split, `scripts/gen_map.py --sizes-update`).
- Don't trigger builds or push unless asked.

## Working rules
- State assumptions. If a request is ambiguous, ask instead of guessing.
- Do the simplest thing that meets the request. Add no speculative features, options or abstractions.
- Make surgical changes. Touch only what the task needs: no drive-by reformatting, renaming or refactoring.
- Define what "done" means and verify it (build, test, or reason through the exact code path) before claiming it.
- Settings titles, labels, menu rows and section headers are Title Case ("Return to Profile Picker After"); descriptions are sentences.
- All visible text goes in string resources. Phone-only changes are gated (`mobile/README.md`); the TV must not change.

## Keep the work cheap
- Batch related edits, then build once: `./gradlew :app:assembleFullDebug -PdevAbi=arm64-v8a`.
- Test only what you touched (`--tests 'com.nuvio.tv.<package>.*'`); run the full unit suite once before a push.
- Run Gradle with `-q` and filter its output to errors (`^e: `) and failures. Don't paste whole logs.
- Keep files under 1,500 lines (aim for about 800). Don't add to one already past that: split it by responsibility first.
