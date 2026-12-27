#!/usr/bin/env python3
"""Stops new hard-coding in our own files (docs/THEME.md, "No new hard-coding").

Three things are counted in each Kotlin file of the app and of Music (Nuvio's files too: an upstream merge brings its own,
so after a merge run --update, which takes them in as they came):
  text     English written into the UI: Text("..."), label = "...", contentDescription = "..." and the like,
           instead of a string resource (stringResource / R.string), so it can be translated.
  sizes    text sizes written out (14.sp) instead of the theme's type (MaterialTheme.typography...).
  colours  colours written out (Color(0xFF...), Color.White...) instead of the theme's (NuvioTheme.colors...).

Today's counts are the baseline (scripts/hardcoded_baseline.txt). The check fails when a file has more of any of
the three than its baseline, or a new file has any. When the theme pass removes some, run --update to lower it.

  scripts/check_hardcoded.py            check (CI)
  scripts/check_hardcoded.py --update   rewrite the baseline from the files as they are

Allowed on purpose:
  a line with "theme-check: ok" in it (say why: a QR code's white, a brand colour...);
  a whole file with "theme-check: off" in its first 40 lines (files that are tables of colours: team colours,
  the theme itself).
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BASELINE = ROOT / "scripts/hardcoded_baseline.txt"
SOURCES = ("app/src/main/java/", "app/src/full/java/", "app/src/playstore/java/", "music-tv/kotlin/")
KINDS = ("text", "sizes", "colours")

# A string handed to something that shows it. Group 1 is the literal's body.
TEXT = re.compile(
    r'(?:\b(?!(?:get|read|write|append|child)Text\()\w*Text\(\s*|\bOneLine\(\s*|\bToast\.makeText\([^,]+,\s*'
    r'|\b(?:text|label|title|subtitle|description|contentDescription|hint|placeholder|message|confirmText|dismissText)\s*=\s*)'
    r'"((?:[^"\\]|\\.)*)"'
)
TEMPLATE = re.compile(r"\$\{[^}]*\}|\$[A-Za-z_]\w*")
WORD = re.compile(r"[A-Za-z]{2,}")
SIZE = re.compile(r"(?<![\w.])\d+(?:\.\d+)?f?\.sp\b")
COLOUR = re.compile(
    r"\bColor\(\s*0x[0-9A-Fa-f]{6,8}\s*\)"
    r"|\bColor\(\s*(?:red|0\.\d+f?|\d+)\s*[,=]"
    r"|\bColor\.(?:White|Black|Red|Green|Blue|Yellow|Gray|Grey|LightGray|DarkGray|Cyan|Magenta)\b"
)
ANIMATION_NAME = re.compile(r"[a-z]+(?:[A-Z]\w*|(?:-[a-z]+)+)$")
LINE_OK = "theme-check: ok"
FILE_OFF = "theme-check: off"


def git(*args):
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def sources():
    """The app's Kotlin files, new ones not committed yet included."""
    files = git("ls-files", "--cached", "--others", "--exclude-standard", "*.kt").splitlines()
    return sorted({f for f in files if f.startswith(SOURCES) and (ROOT / f).exists()})


def strip_comment(line):
    """The code part of a line: drops a // comment that isn't inside a string."""
    quoted = False
    i = 0
    while i < len(line):
        c = line[i]
        if c == "\\" and quoted:
            i += 2
            continue
        if c == '"':
            quoted = not quoted
        elif not quoted and line.startswith("//", i):
            return line[:i]
        i += 1
    return line


def counts(text):
    """{kind: n} for one file's text."""
    lines = text.splitlines()
    if any(FILE_OFF in l for l in lines[:40]):
        return dict.fromkeys(KINDS, 0)
    n = dict.fromkeys(KINDS, 0)
    in_block = False
    for raw in lines:
        if LINE_OK in raw:
            continue
        line = raw
        # Block comments (KDoc): skipped.
        if in_block:
            if "*/" not in line:
                continue
            line = line.split("*/", 1)[1]
            in_block = False
        if "/*" in line and '"/*' not in line:
            head, _, rest = line.partition("/*")
            if "*/" in rest:
                line = head + rest.split("*/", 1)[1]
            else:
                line, in_block = head, True
        line = strip_comment(line)
        if line.lstrip().startswith(("import ", "package ")):
            continue
        for m in TEXT.finditer(line):
            # An animation's name ("sidebarItemScale", "page-scroll") or a web page's script is never shown as it is.
            if ANIMATION_NAME.match(m.group(1)) or m.group(1).startswith("' + "):
                continue
            if WORD.search(TEMPLATE.sub("", m.group(1))):
                n["text"] += 1
        n["sizes"] += len(SIZE.findall(line))
        n["colours"] += len(COLOUR.findall(line))
    return n


def current():
    return {f: counts((ROOT / f).read_text(encoding="utf-8", errors="replace")) for f in sources()}


def read_counts(path, kinds):
    known = {}
    if path.exists():
        for l in path.read_text(encoding="utf-8").splitlines():
            if l.strip() and not l.startswith("#"):
                *n, f = l.split(maxsplit=len(kinds))
                known[f] = dict(zip(kinds, map(int, n)))
    return known


def write_counts(path, kinds, now, what, script):
    rows = sorted((f, n) for f, n in now.items() if any(n.values()))
    path.write_text(
        f"# {what} in the app's files when last recorded (scripts/{script}).\n"
        "# The check fails if a file has more than this, or a file not listed has any. Lower it with --update.\n"
        f"# {' '.join(kinds)} file\n"
        + "".join(" ".join(str(n[k]) for k in kinds) + f" {f}\n" for f, n in rows), encoding="utf-8")
    print(f"Wrote {path.relative_to(ROOT).as_posix()}: {len(rows)} files; "
          + ", ".join(f"{sum(n[k] for _, n in rows)} {k}" for k in kinds) + ".")


def grown(now, known, kinds):
    """One line for each file that has more of a kind than it had."""
    out = []
    zero = dict.fromkeys(kinds, 0)
    for f, n in sorted(now.items()):
        was = known.get(f, zero)
        more = [f"{k} {was[k]} -> {n[k]}" for k in kinds if n[k] > was[k]]
        if more:
            out.append(f"  {f}: " + ", ".join(more))
    return out


def read_baseline():
    return read_counts(BASELINE, KINDS)


def write_baseline(now):
    write_counts(BASELINE, KINDS, now, "Hard-coded UI text, text sizes and colours", "check_hardcoded.py")


def problems(now, known):
    return grown(now, known, KINDS)


if __name__ == "__main__":
    now = current()
    if "--update" in sys.argv:
        write_baseline(now)
        sys.exit(0)
    found = problems(now, read_baseline())
    if found:
        print("New hard-coding in these files (docs/THEME.md, \"No new hard-coding\"):")
        print("\n".join(found))
        print("Use a string resource for text, MaterialTheme.typography for sizes and NuvioTheme.colors for colours.\n"
              "Meant on purpose: mark the line \"// theme-check: ok: <why>\". After removing some: --update.")
        sys.exit(1)
    print("No new hard-coded text, text sizes or colours.")
