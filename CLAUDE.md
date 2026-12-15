# Nuvio TV Launcher

Android TV launcher built on a hard fork of NuvioPlusIPTV (itself a fork of NuvioTV), with OneTube and Music from Nuvio One. Kotlin, Compose for TV, Hilt.

## Finding code
Read `docs/INDEX.md` (task → files, packages) and `docs/MAP.md` (the launcher's own files and declarations) before searching. Grep only inside the package they point to. Never sweep the whole repo.

## Hard rules
- This is a hard fork (`LAUNCHER_RULES.md` section 0). We don't merge upstream releases, so all code here is ours to change directly. To take a fix from NuvioPlusIPTV (or Nuvio One for OneTube/Music), copy it over by hand and name its tag in the commit message.
- A clean-up is in progress: `docs/CLEANUP_PLAN.md`. Work from it, and tick each item there in the same commit that finishes it.
- Changes must work from a plain APK install (no ADB) and need nothing hosted in this repo.
- APK size trims live in `app/launcher.gradle`, and CI fails if they regress (`LAUNCHER_RULES.md` section 3).
- After adding or removing a launcher file, run `scripts/gen_map.py`. CI fails if `docs/MAP.md` is stale.
- Don't trigger builds or push unless asked.

## Working rules
- State assumptions. If a request is ambiguous, ask instead of guessing.
- Do the simplest thing that meets the request. Add no speculative features, options or abstractions.
- Make surgical changes. Touch only what the task needs: no drive-by reformatting, renaming or refactoring.
- Define what "done" means and verify it (build, test, or reason through the exact code path) before claiming it.
- Settings titles, labels and section headers are Title Case ("Return to Profile Picker After"); descriptions are sentences.

## Keep the code small
- Look for an existing helper or component before writing a new one.
- Delete code your change made unused.
- Keep files under about 800 lines. Don't add to one already past that: split it by responsibility first.
