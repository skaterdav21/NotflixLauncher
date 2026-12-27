#!/usr/bin/env python3
"""Translations left behind: finds texts whose English changed, or that are new, while a language did not follow.

Translations are written texts inside the app, so they cannot follow the English by themselves. This names what is
missing, so it can be translated before a push.

    python scripts/check_translations.py                  what changed since origin/1.2.6-brock (committed or not)
    python scripts/check_translations.py --since <ref>    since another commit, for example before a merge

Exit code 1 when anything is left behind. A reworded English text whose translations are still right (a spelling fix):
name it with --ok <key> [<key>...].
"""
import argparse
import re
import subprocess
import sys
from collections import defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
RES = "app/src/main/res"
TEXT = re.compile(r'<string name="([^"]+)"([^>]*)>(.*?)</string>', re.S)
COMMENT = re.compile(r"<!--.*?-->", re.S)
VALUES = re.compile(r"/(values[^/]*)/[^/]+\.xml$")
MIN_TEXTS = 500  # fewer: a folder for night colours or a screen size, not a language
# A regional language shows the general one's text where it has none of its own.
PARENT = {"values-b+es+419": "values-es", "values-pt-rBR": "values-pt"}


def texts(files):
    """{folder: {name: text}} of [(path, content)]; names not meant for translating are under "values" as None."""
    found = defaultdict(dict)
    for path, content in files:
        folder = VALUES.search("/" + path)
        if not folder:
            continue
        for name, attributes, text in TEXT.findall(COMMENT.sub("", content)):
            fixed = 'translatable="false"' in attributes or text.startswith("@string/")
            found[folder[1]][name] = None if fixed else " ".join(text.strip().strip('"').split())
    return found


def files_now():
    return [(p.relative_to(ROOT).as_posix(), p.read_text(encoding="utf-8")) for p in (ROOT / RES).glob("values*/*.xml")]


def files_at(ref):
    git = lambda *a, **k: subprocess.run(["git", *a], cwd=ROOT, capture_output=True, check=True, **k).stdout
    names = [n for n in git("ls-tree", "-r", "--name-only", ref, RES).decode().splitlines() if VALUES.search("/" + n)]
    raw = git("cat-file", "--batch", input="\n".join(f"{ref}:{n}" for n in names).encode())
    files, at = [], 0
    for name in names:
        line = raw.index(b"\n", at)
        size = int(raw[at:line].split()[2])
        files.append((name, raw[line + 1:line + 1 + size].decode("utf-8")))
        at = line + size + 2
    return files


def left_behind(before, now, ok=()):
    """[(name, "new" or "reworded", [languages that did not follow])]"""
    languages = sorted(f for f in now if f != "values" and len(now[f]) >= MIN_TEXTS)
    result = []
    for name, english in now["values"].items():
        old = before.get("values", {}).get(name)
        if english is None or name in ok or english == old:
            continue
        behind = []
        for language in languages:
            text = now[language].get(name)
            if text is None:
                if name not in now.get(PARENT.get(language), {}):
                    behind.append(language)
            elif old is not None and text == before.get(language, {}).get(name):
                behind.append(language)
        if behind:
            result.append((name, "new" if old is None else "reworded", behind))
    return result


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    options = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    options.add_argument("--since", default="origin/1.2.6-brock")
    options.add_argument("--ok", nargs="*", default=[])
    chosen = options.parse_args()
    now = texts(files_now())
    found = left_behind(texts(files_at(chosen.since)), now, set(chosen.ok))
    for name, kind, behind in found:
        print(f"{kind}: {name}: {now['values'][name][:80]}")
        print(f"    {len(behind)} to translate: {', '.join(b[len('values-'):] for b in behind)}")
    print(f"{len(found)} texts left behind." if found else "Every new or reworded text is translated.")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main())
