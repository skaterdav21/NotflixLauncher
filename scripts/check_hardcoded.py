#!/usr/bin/env python3
"""Stops new hard-coding in our own files (docs/THEME.md, "No new hard-coding").

Three things are counted in each Kotlin file of the app (Nuvio's files too: an upstream merge brings its own,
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
SOURCES = ("app/src/main/java/", "app/src/full/java/", "app/src/playstore/java/")
KINDS = ("text", "sizes", "colours")

# A string handed to something that shows it. Group 1 is the literal's body.
TEXT = re.compile(
    r'(?:\b\w*Text\(\s*|\bOneLine\(\s*|\bToast\.makeText\([^,]+,\s*'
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
            if WORD.search(TEMPLATE.sub("", m.group(1))):
                n["text"] += 1
        n["sizes"] += len(SIZE.findall(line))
        n["colours"] += len(COLOUR.findall(line))
    return n


def current():
    return {f: counts((ROOT / f).read_text(encoding="utf-8", errors="replace")) for f in sources()}


def read_baseline():
    known = {}
    if BASELINE.exists():
        for l in BASELINE.read_text(encoding="utf-8").splitlines():
            if l.strip() and not l.startswith("#"):
                t, s, c, f = l.split(maxsplit=3)
                known[f] = {"text": int(t), "sizes": int(s), "colours": int(c)}
    return known


def write_baseline(now):
    rows = sorted((f, n) for f, n in now.items() if any(n.values()))
    BASELINE.write_text(
        "# Hard-coded UI text, text sizes and colours in the app's files when last recorded (scripts/check_hardcoded.py).\n"
        "# The check fails if a file has more than this, or a file not listed has any. Lower it with --update.\n"
        "# text sizes colours file\n"
        + "".join(f"{n['text']} {n['sizes']} {n['colours']} {f}\n" for f, n in rows), encoding="utf-8")
    total = {k: sum(n[k] for _, n in rows) for k in KINDS}
    print(f"Wrote {BASELINE.relative_to(ROOT).as_posix()}: {len(rows)} files; "
          f"{total['text']} text, {total['sizes']} sizes, {total['colours']} colours.")


def problems(now, known):
    out = []
    zero = dict.fromkeys(KINDS, 0)
    for f, n in sorted(now.items()):
        was = known.get(f, zero)
        grew = [f"{k} {was[k]} -> {n[k]}" for k in KINDS if n[k] > was[k]]
        if grew:
            out.append(f"  {f}: " + ", ".join(grew))
    return out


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
