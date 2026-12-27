#!/usr/bin/env python3
"""Stops rows whose ends cut off a highlighted button (docs/THEME.md, "Nothing cut off or covered").

A highlighted button grows about 10%, and a row that scrolls sideways cuts off whatever passes its ends. So every
such row needs room at both ends, inside the part that scrolls:
  .horizontalScroll(state).padding(horizontal = NUVIO_TAB_LIFT_ROOM)     (start and end both given is fine too)
  LazyRow(contentPadding = PaddingValues(horizontal = NUVIO_TAB_LIFT_ROOM))

  scripts/check_clipping.py     check (CI)

A row that holds nothing that grows (plain text, a grid): write "clip-check: ok: <why>" on its line or the one above.
This reads the code only. How a page really looks is checked by assertNothingCutOff (app/src/test, ui/testing).
"""
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SOURCES = ("app/src/main/java/", "app/src/full/java/", "app/src/playstore/java/", "music-tv/kotlin/")
ROW = re.compile(r"(?<!fun )\bLazyRow\s*(?=[({])|\.horizontalScroll(?=\()")
PADDING = re.compile(r"\s*\.padding(?=\()")
NEXT_CALL = re.compile(r"\s*\.\w+\s*(?=[({])")
OTHERWISE = re.compile(r"\s*else\s+(?:this|Modifier)\s*\)")  # (if (phone) Modifier.horizontalScroll(state) else Modifier).padding(...)
MARK = "clip-check: ok"


def without_comments(text):
    """The code with comments and strings blanked out, every other character where it was."""
    blank = lambda m: re.sub(r"[^\n]", " ", m.group(0))
    return re.sub(r'""".*?"""|"(?:\\.|[^"\\\n])*"|//[^\n]*|/\*.*?\*/', blank, text, flags=re.S)


def closing(code, start):
    """The index just past the bracket that closes the one at [start]."""
    depth = 0
    for i in range(start, len(code)):
        if code[i] in "({[":
            depth += 1
        elif code[i] in ")}]":
            depth -= 1
            if depth == 0:
                return i + 1
    return len(code)


def both_ends(args):
    """Whether padding's arguments leave room at the left and the right."""
    named = set(re.findall(r"\b(\w+)\s*=(?!=)", args))
    if not named:
        return bool(args.strip())  # padding(12.dp), or a PaddingValues made elsewhere
    return "horizontal" in named or "all" in named or {"start", "end"} <= named


def problems(text):
    """[(line, what is wrong)] for one file's text."""
    code = without_comments(text)
    lines = text.splitlines()
    out = []
    for m in ROW.finditer(code):
        line = code.count("\n", 0, m.start()) + 1
        if any(MARK in l for l in lines[max(0, line - 2):line]):
            continue
        end = closing(code, m.end()) if m.end() < len(code) and code[m.end()] == "(" else m.end()
        if m.group(0).startswith("LazyRow"):
            if "contentPadding" not in code[m.end():end]:
                out.append((line, "LazyRow without contentPadding"))
            continue
        # The calls chained after the scroll: one of them must be the padding.
        roomy = False
        while not roomy:
            pad = PADDING.match(code, end)
            if pad:
                after = closing(code, pad.end())
                roomy = both_ends(code[pad.end() + 1:after - 1])
                end = after
                continue
            otherwise = OTHERWISE.match(code, end)
            if otherwise:
                end = otherwise.end()
                continue
            call = NEXT_CALL.match(code, end)
            if not call:
                break
            end = closing(code, call.end())
        if not roomy:
            out.append((line, "horizontalScroll without padding at both ends after it"))
    return out


def sources():
    """The app's Kotlin files, new ones not committed yet included."""
    files = subprocess.run(["git", "ls-files", "--cached", "--others", "--exclude-standard", "*.kt"],
                           cwd=ROOT, check=True, capture_output=True, text=True).stdout.splitlines()
    return sorted({f for f in files if f.startswith(SOURCES) and (ROOT / f).exists()})


if __name__ == "__main__":
    found = [f"  {f}:{line}: {what}" for f in sources()
             for line, what in problems((ROOT / f).read_text(encoding="utf-8", errors="replace"))]
    if found:
        print("These rows cut off a highlighted button at their ends (docs/THEME.md, \"Nothing cut off or covered\"):")
        print("\n".join(found))
        print("Leave NUVIO_TAB_LIFT_ROOM at both ends, inside the scroll. Nothing in it grows: \"// clip-check: ok: <why>\".")
        sys.exit(1)
    print("Every row that scrolls sideways leaves room at its ends.")
