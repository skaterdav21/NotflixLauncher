# Nuvio TV Launcher

Android TV launcher layer on top of Nuvio One (fork of NuvioTV). Kotlin, Compose for TV, Hilt.

## Finding code
Read `docs/INDEX.md` (task → files, packages) and `docs/MAP.md` (our files and declarations) before searching. Grep only inside the package they point to. Never sweep the whole repo.

## Hard rules
- Don't edit Nuvio One's code (`LAUNCHER_RULES.md` section 0), in this order:
  1. Launcher code in our own files, or changes from outside their files: `app/launcher.gradle` (build, packaging, R8 rules), launcher resource and manifest overrides.
  2. Nuvio One bugs or slop: report them upstream, don't fix them here.
  3. When an edit is unavoidable, make it a small hook recorded in `LAUNCHER_TOUCHPOINTS.md`. `scripts/check_touchpoints.py` fails CI on a new edited file or one past `max(baseline, 30)` added lines.
- Changes must work from a plain APK install (no ADB) and need nothing hosted in this repo.
- APK size trims live in `app/launcher.gradle`, and CI fails if they regress (`LAUNCHER_RULES.md` section 6).
- After adding or removing a file of ours, run `scripts/gen_map.py`. CI fails if `docs/MAP.md` is stale.
- Don't trigger builds or push unless asked.

## Working rules
- State assumptions. If a request is ambiguous, ask instead of guessing.
- Do the simplest thing that meets the request. Add no speculative features, options or abstractions.
- Make surgical changes. Touch only what the task needs: no drive-by reformatting, renaming or refactoring.
- Define what "done" means and verify it (build, test, or reason through the exact code path) before claiming it.

## Keep the code small
- Look for an existing helper or component before writing a new one.
- Delete code your change made unused.
- Keep our files under about 800 lines. Don't add to one already past that: split it by responsibility first.
