#!/usr/bin/env python3
"""The text of the pull request that .github/workflows/engine-update.yml opens for a newer SmartTube engine.

usage: engine_report.py OLD NEW COMMITS_FILE BUILD_LOG OUTCOME ASSETS_FILE   (OUTCOME: success or failure)
COMMITS_FILE has one "sha date subject" a line, ASSETS_FILE one changed asset. Prints Markdown.
"""
import re
import sys

MAX_COMMITS = 150


def plain(text):
    """Other people's words go in a code block, where nothing links, mentions or formats."""
    return re.sub(r"[`\x00-\x08\x0b-\x1f]", "", text)


def stale_files(log):
    """The files the build says SmartTube changed under our own versions (prepareEngineSources)."""
    return sorted(set(re.findall(r"^\s+(\S+/\S+) \(SmartTube's is now (?:[0-9a-f]{40}|missing)\)", log, re.M)))


def errors(log):
    found = [l.strip() for l in log.splitlines() if re.match(r"\s*(e: |FAILURE:|> Task .* FAILED|.* > .* FAILED)", l)]
    return [re.sub(r"file://\S*/(?=[^/\s]+\.(?:kt|java))", "", l)[:300] for l in dict.fromkeys(found)][:30]


def report(old, new, commits, log, passed, assets=()):
    files = stale_files(log)
    if passed:
        verdict = "**It builds, and the nuTube and Music tests pass.** Try it on a device before merging (list below)."
    elif files:
        verdict = f"**It needs merging by hand.** SmartTube changed {len(files)} file(s) we keep our own version of, so it doesn't build yet."
    else:
        verdict = "**It doesn't build, or a test failed.** The errors are below."
    out = [f"SmartTube's engine has {len(commits)} new change(s): `{old[:10]}` to `{new[:10]}`.", "", verdict, ""]
    if files:
        out += ["### Files to merge", "How: docs/NUTUBE_ENGINE.md, \"Moving the pin\".", ""] + [f"- [ ] `{plain(f)}`" for f in files] + [""]
    if assets:
        out += ["### Scripts to copy", "Our copies are in `mediaservicecore/<module>/src/main/assets`; the build doesn't notice when these are old.", ""]
        out += [f"- [ ] `{plain(a)}`" for a in assets] + [""]
    problems = [] if passed or files else errors(log)
    if problems:
        out += ["### Errors", "```"] + [plain(p) for p in problems] + ["```", ""]
    out += ["### Try before merging"] + [f"- [ ] {t}" for t in (
        "Sign in to nuTube", "Play a video for two minutes, skip around, change quality", "Play a live video", "Open comments and a channel",
        "Download a video", "Music: play a song, open Liked Music")] + [""]
    out += ["### What's new in SmartTube's engine", "```"] + [plain(c) for c in commits[:MAX_COMMITS]]
    if len(commits) > MAX_COMMITS:
        out.append(f"... and {len(commits) - MAX_COMMITS} more")
    out += ["```", "", f"https://github.com/yuliskov/MediaServiceCore/compare/{old}...{new}"]
    return "\n".join(out)


if __name__ == "__main__":
    old, new, commits, log, outcome, assets = sys.argv[1:7]
    lines, changed = ([l.strip() for l in open(p, encoding="utf-8", errors="replace") if l.strip()] for p in (commits, assets))
    try:
        with open(log, encoding="utf-8", errors="replace") as f:
            text = f.read()
    except FileNotFoundError:
        text = ""
    sys.stdout.reconfigure(encoding="utf-8")
    print(report(old, new, lines, text, outcome == "success", changed))
