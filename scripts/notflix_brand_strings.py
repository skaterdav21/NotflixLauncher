#!/usr/bin/env python3
"""Renames the app in on-screen text after an upstream merge: "Nuvio" becomes "Notflix".

Run from the repo root; running it again changes nothing. Mentions of the Nuvio account and its sync,
of NuvioTV / Nuvio One / Nuvio + IPTV as other projects, and the licence credits stay as they are.
A translation follows its English string: it is renamed only when the English one is.
"""
import glob
import re

KEEP_NAMES = re.compile(r"^(notflix_|licenses_|trakt_watch_progress_source_nuvio)")
KEEP_TEXT = re.compile(
    r"(?<=in to )Nuvio\b|Nuvio(?= (?:account|One\b|Sync\b|sync\b|sign-in|\+ IPTV|catalogs|addons|or shared))"
    r"|(?<=[Ss]ign in to )Nuvio|(?<=[Ss]igned in to )Nuvio|(?<=[Ss]igned into )Nuvio|(?<=your )Nuvio(?= (?:account|addons))"
)
WORD = re.compile(r"\bNuvio\b")
ENTRY = re.compile(r'(<(string|plurals|string-array)\s+[^>]*?name="([^"]+)"[^>]*>)(.*?)(</\2>)', re.S)


def brand(text):
    kept = []

    def hide(match):
        kept.append(match.group(0))
        return "\0%d\0" % (len(kept) - 1)

    text = text.replace("Nuvio TV Launcher", "Notflix Launcher")
    text = WORD.sub("Notflix", KEEP_TEXT.sub(hide, text))
    return re.sub("\0(\\d+)\0", lambda m: kept[int(m.group(1))], text)


def rewrite(path, change):
    with open(path, encoding="utf8") as f:
        old = f.read()
    new = change(old)
    if new != old:
        with open(path, "w", encoding="utf8") as f:
            f.write(new)
        print("branded", path)


def main():
    keeps_nuvio = set()

    def english(m):
        body = m.group(4) if KEEP_NAMES.match(m.group(3)) else brand(m.group(4))
        if WORD.search(body):
            keeps_nuvio.add(m.group(3))
        return m.group(1) + body + m.group(5)

    def translated(m):
        if m.group(3) in keeps_nuvio or KEEP_NAMES.match(m.group(3)):
            return m.group(0)
        return m.group(1) + WORD.sub("Notflix", m.group(4)) + m.group(5)

    for path in sorted(glob.glob("app/src/*/res/values/*.xml")):
        rewrite(path, lambda s: ENTRY.sub(english, s))
    for path in sorted(glob.glob("app/src/*/res/values-*/*.xml")):
        rewrite(path, lambda s: ENTRY.sub(translated, s))


if __name__ == "__main__":
    main()
